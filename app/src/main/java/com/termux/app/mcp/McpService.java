package com.termux.app.mcp;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * McpService: 内嵌 MCP/SSE server 的 Android Service, 零第三方依赖。
 * 用原生 ServerSocket 实现 HTTP/SSE + JSON-RPC, 随 TermuxApplication 启动。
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
    private static McpService instance;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    /** 供控制面板查询服务是否在运行 */
    public static boolean isRunning() {
        return instance != null && instance.server != null && instance.server.isAlive();
    }

    /** 供控制面板本地调用工具 (绕过网络, 直接走 JSON-RPC 处理) */
    public static String callLocal(String jsonRpcBody) {
        if (instance == null || instance.server == null) return "{\"error\":\"server not running\"}";
        return instance.server.processJsonRpcLocal(jsonRpcBody);
    }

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
            server.stopServer();
            server = null;
        }
        instance = null;
        super.onDestroy();
    }

    /** 零依赖 HTTP/SSE server, 基于 ServerSocket */
    static class McpHttpServer extends Thread {
        private final Context ctx;
        private final ServerSocket serverSocket;
        private final Map<String, OutputStream> sseClients = new ConcurrentHashMap<>();
        private volatile boolean running = true;

        McpHttpServer(Context ctx, int port) throws IOException {
            this.ctx = ctx;
            this.serverSocket = new ServerSocket(port, 50, InetAddress.getByName("0.0.0.0"));
            setName("termux-mcp-http");
        }

        @Override
        public void run() {
            while (running) {
                try {
                    final Socket client = serverSocket.accept();
                    new Thread(() -> handleClient(client)).start();
                } catch (IOException e) {
                    if (running) Log.e(TAG, "accept failed", e);
                }
            }
        }

        void stopServer() {
            running = false;
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            for (OutputStream out : sseClients.values()) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
            sseClients.clear();
        }

        private void handleClient(Socket socket) {
            String sessionId = null;
            try {
                InputStream in = socket.getInputStream();
                OutputStream rawOut = socket.getOutputStream();

                String requestLine = readLine(in);
                if (requestLine == null || requestLine.isEmpty()) return;
                String[] req = requestLine.split(" ");
                String method = req.length > 0 ? req[0] : "";
                String target = req.length > 1 ? req[1] : "/";

                int contentLength = 0;
                String line;
                while ((line = readLine(in)) != null && !line.isEmpty()) {
                    if (line.toLowerCase().startsWith("content-length:")) {
                        try {
                            contentLength = Integer.parseInt(line.substring(15).trim());
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }

                String path = target.split("\\?")[0];
                int qi = target.indexOf('?');
                Map<String, String> query = (qi >= 0) ? parseQuery(target.substring(qi + 1)) : new HashMap<>();

                String body = "";
                if (contentLength > 0) {
                    byte[] buf = new byte[contentLength];
                    int total = 0;
                    while (total < contentLength) {
                        int r = in.read(buf, total, contentLength - total);
                        if (r < 0) break;
                        total += r;
                    }
                    body = new String(buf, 0, total, StandardCharsets.UTF_8);
                }

                if ("/health".equals(path)) {
                    sendJson(rawOut, "{\"ok\":true,\"name\":\"termux-mcp\",\"tools\":" + McpTools.TOOL_COUNT + "}");
                    socket.close();
                } else if ("/rpc".equals(path) && "POST".equals(method)) {
                    // 同步 JSON-RPC 端点: 直接返回结果 (兼容隧道/代理对 SSE 缓冲的场景)
                    String rpcResponse = processJsonRpc(body);
                    if (rpcResponse.isEmpty()) {
                        rpcResponse = "{\"jsonrpc\":\"2.0\",\"id\":null,\"result\":{}}";
                    }
                    sendJson(rawOut, rpcResponse);
                    socket.close();
                } else if ("/sse".equals(path) && "GET".equals(method)) {
                    sessionId = UUID.randomUUID().toString();
                    String headers = "HTTP/1.1 200 OK\r\n"
                            + "Content-Type: text/event-stream\r\n"
                            + "Cache-Control: no-cache\r\n"
                            + "Connection: keep-alive\r\n"
                            + "Access-Control-Allow-Origin: *\r\n"
                            + "\r\n";
                    rawOut.write(headers.getBytes(StandardCharsets.US_ASCII));
                    rawOut.flush();
                    OutputStream clientOut = new BufferedOutputStream(rawOut);
                    sseClients.put(sessionId, clientOut);
                    writeSse(clientOut, "event: endpoint\ndata: /messages?sessionId=" + sessionId + "\n\n");
                    // 保持连接: 阻塞读, 客户端断开则 read 返回 -1
                    while (running && in.read() != -1) {
                        // wait for client disconnect
                    }
                } else if ("/messages".equals(path) && "POST".equals(method)) {
                    String sid = query.get("sessionId");
                    String rpcResponse = processJsonRpc(body);
                    OutputStream clientOut = (sid != null) ? sseClients.get(sid) : null;
                    if (clientOut != null && !rpcResponse.isEmpty()) {
                        // MCP SSE 规范要求: event: message\ndata: <json>\n\n (空行结束事件)
                        writeSse(clientOut, "event: message\ndata: " + rpcResponse.replace("\n", " ") + "\n\n");
                    }
                    sendAccepted(rawOut);
                    socket.close();
                } else {
                    sendNotFound(rawOut);
                    socket.close();
                }
            } catch (Exception e) {
                Log.e(TAG, "handleClient error", e);
            } finally {
                if (sessionId != null) sseClients.remove(sessionId);
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }

        /** 供控制面板本地调用: 直接处理并返回结果字符串 */
        String processJsonRpcLocal(String body) {
            String result = processJsonRpc(body);
            return result.isEmpty() ? "{\"ok\":true}" : result;
        }

        /** 处理 MCP JSON-RPC, 返回要推回 SSE 的字符串 (notification 返回空串) */
        private String processJsonRpc(String body) {
            try {
                JSONObject req = new JSONObject(body);
                String method = req.optString("method", "");
                Object id = req.opt("id");
                if (id == null || id == JSONObject.NULL) return ""; // notification

                JSONObject result = new JSONObject();
                switch (method) {
                    case "initialize":
                        result.put("protocolVersion", "2024-11-05");
                        result.put("capabilities", new JSONObject().put("tools", new JSONObject()));
                        result.put("serverInfo", new JSONObject().put("name", "termux-mcp").put("version", "1.0.0"));
                        break;
                    case "tools/list":
                        result.put("tools", McpTools.listTools());
                        break;
                    case "tools/call": {
                        JSONObject params = req.optJSONObject("params");
                        if (params == null) {
                            result.put("isError", true);
                            result.put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "missing params")));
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
                            result.put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "tool error: " + e.getMessage())));
                        }
                        break;
                    }
                    default:
                        JSONObject resp = new JSONObject();
                        resp.put("id", id);
                        resp.put("error", new JSONObject().put("code", -32601).put("message", "method not found: " + method));
                        return resp.toString();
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

        // ---------- IO helpers ----------
        /** 逐字节读一行, 不预读body */
        private static String readLine(InputStream in) throws IOException {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) != -1) {
                if (b == '\n') break;
                if (b != '\r') baos.write(b);
            }
            return baos.toString("UTF-8");
        }

        private static Map<String, String> parseQuery(String q) {
            Map<String, String> m = new HashMap<>();
            if (q == null || q.isEmpty()) return m;
            for (String pair : q.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2) m.put(kv[0], kv[1]);
            }
            return m;
        }

        private static synchronized void writeSse(OutputStream out, String data) throws IOException {
            out.write(data.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        private static void sendJson(OutputStream out, String json) throws IOException {
            byte[] b = json.getBytes(StandardCharsets.UTF_8);
            String head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                    + b.length + "\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.write(b);
            out.flush();
        }

        private static void sendAccepted(OutputStream out) throws IOException {
            String head = "HTTP/1.1 202 Accepted\r\nContent-Length: 0\r\nAccess-Control-Allow-Origin: *\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }

        private static void sendNotFound(OutputStream out) throws IOException {
            String head = "HTTP/1.1 404 Not Found\r\nContent-Length: 9\r\n\r\nnot found";
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }
    }
}
