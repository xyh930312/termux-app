package com.termux.app.mcp;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import org.nanohttpd.NanoHTTPD;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * McpService: 内嵌 MCP/SSE server 的 Android Service。
 * 随 TermuxApplication 启动，监听 0.0.0.0:8787，暴露 termux 能力给 MCP 客户端。
 *
 * 端点:
 *   GET  /sse       SSE 长连接 (MCP transport)
 *   POST /messages  JSON-RPC 请求
 *   GET  /health    健康检查
 */
public class McpService extends Service {
    private static final String TAG = "termux-mcp";
    private static final int PORT = 8787;

    private McpHttpServer server;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (server == null) {
            try {
                server = new McpHttpServer(getApplicationContext(), PORT);
                server.start();
                Log.i(TAG, "MCP server started on port " + PORT);
            } catch (IOException e) {
                Log.e(TAG, "MCP server start failed", e);
            }
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (server != null) {
            server.stop();
            server = null;
        }
        super.onDestroy();
    }

    /** 内嵌 HTTP server，实现 MCP/SSE + JSON-RPC */
    static class McpHttpServer extends NanoHTTPD {
        private final Context ctx;
        private final Map<String, PipedOutputStream> sessions = new ConcurrentHashMap<>();

        McpHttpServer(Context ctx, int port) {
            super(port);
            this.ctx = ctx;
        }

        @Override
        public Response serve(IHTTPSession session) {
            String uri = session.getUri();
            Method method = session.getMethod();

            if ("/health".equals(uri)) {
                return newFixedLengthResponse(Response.Status.OK, "application/json",
                        "{\"ok\":true,\"name\":\"termux-mcp\",\"tools\":" + McpTools.TOOL_COUNT + "}");
            }
            if ("/sse".equals(uri) && method == Method.GET) {
                return handleSse();
            }
            if ("/messages".equals(uri) && method == Method.POST) {
                return handleMessages(session);
            }
            return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "not found");
        }

        private Response handleSse() {
            String sessionId = UUID.randomUUID().toString();
            PipedInputStream in = new PipedInputStream(64 * 1024);
            PipedOutputStream out;
            try {
                out = new PipedOutputStream(in);
            } catch (IOException e) {
                return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, e.getMessage());
            }
            sessions.put(sessionId, out);
            try {
                // MCP: 先推 endpoint 事件，告诉客户端 POST 到哪
                out.write(("event: endpoint\ndata: /messages?sessionId=" + sessionId + "\n\n").getBytes("UTF-8"));
                out.flush();
            } catch (IOException e) {
                Log.e(TAG, "sse init write failed", e);
            }
            Response r = newChunkedResponse(Response.Status.OK, "text/event-stream", in);
            r.addHeader("Cache-Control", "no-cache");
            r.addHeader("Connection", "keep-alive");
            r.addHeader("Access-Control-Allow-Origin", "*");
            return r;
        }

        private Response handleMessages(IHTTPSession session) {
            Map<String, List<String>> params = session.getParameters();
            List<String> sidList = params.get("sessionId");
            if (sidList == null || sidList.isEmpty()) {
                return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "missing sessionId");
            }
            String sessionId = sidList.get(0);

            // 读 POST body
            Map<String, String> files = new HashMap<>();
            try {
                session.parseBody(files);
            } catch (IOException | ResponseException e) {
                return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, e.getMessage());
            }
            String body = files.get("postData");
            if (body == null) body = "";

            String rpcResponse = processJsonRpc(body);
            PipedOutputStream out = sessions.get(sessionId);
            if (out != null && !rpcResponse.isEmpty()) {
                try {
                    out.write(rpcResponse.getBytes("UTF-8"));
                    out.flush();
                } catch (IOException e) {
                    Log.e(TAG, "sse write response failed", e);
                    sessions.remove(sessionId);
                }
            }
            return newFixedLengthResponse(Response.Status.ACCEPTED, MIME_PLAINTEXT, "");
        }

        /** 处理 MCP JSON-RPC，返回要推回 SSE 的字符串（notification 返回空串） */
        private String processJsonRpc(String body) {
            try {
                JSONObject req = new JSONObject(body);
                String method = req.optString("method", "");
                Object id = req.opt("id"); // null 表示 notification

                // notification 无需响应
                if (id == null || id == JSONObject.NULL) {
                    return "";
                }

                JSONObject result = new JSONObject();
                switch (method) {
                    case "initialize": {
                        result.put("protocolVersion", "2024-11-05");
                        result.put("capabilities", new JSONObject().put("tools", new JSONObject()));
                        result.put("serverInfo", new JSONObject()
                                .put("name", "termux-mcp")
                                .put("version", "1.0.0"));
                        break;
                    }
                    case "tools/list": {
                        result.put("tools", McpTools.listTools());
                        break;
                    }
                    case "tools/call": {
                        JSONObject params = req.optJSONObject("params");
                        if (params == null) {
                            result.put("isError", true);
                            result.put("content", new JSONArray().put(new JSONObject()
                                    .put("type", "text").put("text", "missing params")));
                            break;
                        }
                        String name = params.optString("name", "");
                        JSONObject args = params.optJSONObject("arguments");
                        if (args == null) args = new JSONObject();
                        try {
                            result = McpTools.call(ctx, name, args);
                        } catch (Exception e) {
                            result = new JSONObject();
                            result.put("isError", true);
                            result.put("content", new JSONArray().put(new JSONObject()
                                    .put("type", "text").put("text", "tool error: " + e.getMessage())));
                        }
                        break;
                    }
                    default: {
                        JSONObject resp = new JSONObject();
                        resp.put("id", id);
                        resp.put("error", new JSONObject()
                                .put("code", -32601)
                                .put("message", "method not found: " + method));
                        return resp.toString();
                    }
                }

                JSONObject resp = new JSONObject();
                resp.put("id", id);
                resp.put("result", result);
                return resp.toString();
            } catch (Exception e) {
                Log.e(TAG, "jsonrpc parse failed", e);
                return "";
            }
        }
    }
}
