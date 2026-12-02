package com.termux.app.mcp;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraManager;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.telephony.SmsManager;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * MCP 工具定义 + 执行。用 Android 原生 API 实现，不依赖 termux-api 命令行。
 * 工具调用返回 MCP tools/call result: { content: [{type:"text", text:...}], isError?:bool }
 */
public final class McpTools {
    private static final String TAG = "termux-mcp-tools";
    static final int TOOL_COUNT = 14;

    private static final String HOME =
            System.getenv("HOME") != null ? System.getenv("HOME") : "/data/data/com.termux/files/home";
    private static final String SHELL =
            System.getenv("PREFIX") != null ? System.getenv("PREFIX") + "/bin/sh" : "/system/bin/sh";

    private McpTools() {}

    // ---------- 工具元数据 ----------
    static JSONArray listTools() throws JSONException {
        JSONArray tools = new JSONArray();
        tools.put(tool("exec_command", "在 Termux 上执行任意 shell 命令, 返回 stdout/stderr/退出码",
                obj("command", str()).put("cwd", optStr())));
        tools.put(tool("install_package", "pkg install 安装软件包",
                obj("packages", str())));
        tools.put(tool("read_file", "读取文件内容",
                obj("path", str())));
        tools.put(tool("write_file", "写入文件(覆盖)",
                obj("path", str()).put("content", str())));
        tools.put(tool("list_dir", "列出目录内容",
                obj("path", optStr())));
        tools.put(tool("termux_notification", "发送系统通知",
                obj("title", str()).put("content", str())));
        tools.put(tool("termux_toast", "显示 Toast 提示",
                obj("text", str())));
        tools.put(tool("termux_clipboard_get", "读取剪贴板", obj()));
        tools.put(tool("termux_clipboard_set", "设置剪贴板",
                obj("text", str())));
        tools.put(tool("termux_battery_status", "电池状态(电量/温度/充电)", obj()));
        tools.put(tool("termux_vibrate", "震动",
                obj("duration_ms", optInt()).put("force", optBool())));
        tools.put(tool("termux_location", "GPS 定位(需定位权限)",
                obj("provider", optStr())));
        tools.put(tool("termux_sms_send", "发送短信(需短信权限)",
                obj("number", str()).put("message", str())));
        tools.put(tool("termux_flash", "手电筒开关(需相机权限)",
                obj("on", boolSchema())));
        return tools;
    }

    // ---------- 工具执行 ----------
    static JSONObject call(Context ctx, String name, JSONObject args) throws Exception {
        String result;
        switch (name) {
            case "exec_command":
                result = execShell(args.getString("command"),
                        args.has("cwd") ? resolve(args.getString("cwd")) : HOME);
                break;
            case "install_package":
                result = execShell("pkg install -y " + args.getString("packages"), HOME);
                break;
            case "read_file":
                result = readFile(resolve(args.getString("path")));
                break;
            case "write_file":
                result = writeFile(resolve(args.getString("path")), args.getString("content"));
                break;
            case "list_dir":
                result = listDir(args.has("path") ? resolve(args.getString("path")) : HOME);
                break;
            case "termux_notification":
                result = notify(ctx, args.getString("title"), args.getString("content"));
                break;
            case "termux_toast": {
                final String toastText = args.getString("text");
                new Handler(Looper.getMainLooper()).post(() ->
                        Toast.makeText(ctx, toastText, Toast.LENGTH_LONG).show());
                result = "{\"ok\":true}";
                break;
            }
            case "termux_clipboard_get":
                result = clipboardGet(ctx);
                break;
            case "termux_clipboard_set":
                clipboardSet(ctx, args.getString("text"));
                result = "{\"ok\":true}";
                break;
            case "termux_battery_status":
                result = batteryStatus(ctx);
                break;
            case "termux_vibrate":
                vibrate(ctx, args.optInt("duration_ms", 1000), args.optBoolean("force", false));
                result = "{\"ok\":true}";
                break;
            case "termux_location":
                result = location(ctx, args.optString("provider", "gps"));
                break;
            case "termux_sms_send":
                result = smsSend(ctx, args.getString("number"), args.getString("message"));
                break;
            case "termux_flash":
                result = flash(ctx, args.getBoolean("on"));
                break;
            default:
                return errorResult("unknown tool: " + name);
        }
        return okResult(result);
    }

    // ---------- 实现 ----------
    private static String execShell(String command, String cwd) {
        StringBuilder out = new StringBuilder();
        int code = -1;
        try {
            ProcessBuilder pb = new ProcessBuilder(SHELL, "-c", command);
            pb.directory(new File(cwd));
            pb.redirectErrorStream(false);
            Process p = pb.start();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            BufferedReader er = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) out.append(line).append('\n');
            StringBuilder err = new StringBuilder();
            while ((line = er.readLine()) != null) err.append(line).append('\n');
            p.waitFor();
            code = p.exitValue();
            JSONObject o = new JSONObject();
            o.put("ok", code == 0);
            o.put("code", code);
            o.put("stdout", out.toString());
            o.put("stderr", err.toString());
            return o.toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"code\":" + code + ",\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    private static String readFile(String path) {
        FileInputStream fis = null;
        try {
            File f = new File(path);
            byte[] buf = new byte[(int) f.length()];
            fis = new FileInputStream(f);
            int off = 0;
            int r;
            while (off < buf.length && (r = fis.read(buf, off, buf.length - off)) != -1) off += r;
            return new String(buf, 0, off, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        } finally {
            if (fis != null) try { fis.close(); } catch (Exception ignored) {}
        }
    }

    private static String writeFile(String path, String content) {
        FileOutputStream fos = null;
        try {
            File f = new File(path);
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            byte[] data = content.getBytes(StandardCharsets.UTF_8);
            fos = new FileOutputStream(f);
            fos.write(data);
            return "{\"ok\":true,\"path\":\"" + esc(path) + "\",\"bytes\":" + data.length + "}";
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        } finally {
            if (fos != null) try { fos.close(); } catch (Exception ignored) {}
        }
    }

    private static String listDir(String dir) {
        try {
            File f = new File(dir);
            StringBuilder sb = new StringBuilder();
            for (File c : f.listFiles()) {
                sb.append(c.isDirectory() ? "d " : c.isFile() ? "- " : "? ").append(c.getName()).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    private static String notify(Context ctx, String title, String content) {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        "termux-mcp", "Termux MCP", android.app.NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(ch);
            }
            android.app.Notification n = new android.app.Notification.Builder(ctx, "termux-mcp")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(title)
                    .setContentText(content)
                    .build();
            nm.notify((int) (System.currentTimeMillis() % Integer.MAX_VALUE), n);
            return "{\"ok\":true}";
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    private static String clipboardGet(Context ctx) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            return cm.hasPrimaryClip() ? cm.getPrimaryClip().getItemAt(0).getText().toString() : "";
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    private static void clipboardSet(Context ctx, String text) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("mcp", text));
    }

    private static String batteryStatus(Context ctx) {
        try {
            android.content.IntentFilter f = new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            android.content.Intent b = ctx.registerReceiver(null, f);
            JSONObject o = new JSONObject();
            int level = b.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1);
            o.put("level", scale > 0 ? (level * 100 / scale) : -1);
            o.put("temperature", b.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1) / 10.0);
            o.put("charging", b.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) > 0);
            o.put("technology", b.getStringExtra(android.os.BatteryManager.EXTRA_TECHNOLOGY));
            return o.toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    private static void vibrate(Context ctx, int duration, boolean force) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager vm = (VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                vm.getDefaultVibrator().vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
                v.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE));
            }
        } catch (Exception e) {
            Log.e(TAG, "vibrate failed", e);
        }
    }

    private static String location(Context ctx, String provider) {
        try {
            if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                return "{\"ok\":false,\"error\":\"no location permission\"}";
            }
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            Location loc = lm.getLastKnownLocation(provider);
            if (loc == null) return "{\"ok\":false,\"error\":\"no last known location\"}";
            JSONObject o = new JSONObject();
            o.put("latitude", loc.getLatitude());
            o.put("longitude", loc.getLongitude());
            o.put("altitude", loc.getAltitude());
            o.put("accuracy", loc.getAccuracy());
            o.put("provider", loc.getProvider());
            return o.toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    private static String smsSend(Context ctx, String number, String message) {
        try {
            if (ctx.checkSelfPermission(android.Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                return "{\"ok\":false,\"error\":\"no sms permission\"}";
            }
            SmsManager sm = SmsManager.getDefault();
            sm.sendTextMessage(number, null, message, null, null);
            return "{\"ok\":true}";
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    private static String flash(Context ctx, boolean on) {
        try {
            if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                return "{\"ok\":false,\"error\":\"no camera permission\"}";
            }
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            String id = cm.getCameraIdList()[0];
            cm.setTorchMode(id, on);
            return "{\"ok\":true,\"on\":" + on + "}";
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"" + esc(e.getMessage()) + "\"}";
        }
    }

    // ---------- helpers ----------
    private static String resolve(String p) {
        return new File(p).isAbsolute() ? p : new File(HOME, p).getAbsolutePath();
    }

    private static JSONObject okResult(String text) throws JSONException {
        return new JSONObject().put("content", new JSONArray()
                .put(new JSONObject().put("type", "text").put("text", text)));
    }

    private static JSONObject errorResult(String msg) throws JSONException {
        return new JSONObject().put("isError", true).put("content", new JSONArray()
                .put(new JSONObject().put("type", "text").put("text", msg)));
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    // JSON schema builders
    private static JSONObject tool(String name, String desc, JSONObject schema) throws JSONException {
        return new JSONObject().put("name", name).put("description", desc)
                .put("inputSchema", schema.put("type", "object"));
    }

    private static JSONObject obj() { return new JSONObject(); }
    private static JSONObject obj(String k, Object v) throws JSONException {
        return new JSONObject().put("properties", new JSONObject().put(k, v));
    }
    private static JSONObject str() throws JSONException { return new JSONObject().put("type", "string"); }
    private static JSONObject optStr() throws JSONException { return new JSONObject().put("type", "string"); }
    private static JSONObject optInt() throws JSONException { return new JSONObject().put("type", "integer"); }
    private static JSONObject optBool() throws JSONException { return new JSONObject().put("type", "boolean"); }
    private static JSONObject boolSchema() throws JSONException { return new JSONObject().put("type", "boolean"); }
}
