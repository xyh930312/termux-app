package com.termux.app.mcp;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.termux.R;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MCP 控制面板 —— Material You 风格，代码动态构建，零新增依赖。
 * 模块化结构：每个功能一个 add*Card() 方法，后续扩展只需加一个方法 + 在 buildUI() 里调用。
 *
 * 打开方式：am start -n com.termux/.app.mcp.McpControlActivity
 */
public class McpControlActivity extends AppCompatActivity {

    // 主题色（Material You 紫蓝渐变）
    private static final int COLOR_PRIMARY = 0xFF6750A4;
    private static final int COLOR_PRIMARY_DARK = 0xFF3F2B5E;
    private static final int COLOR_ACCENT = 0xFF03DAC6;
    private static final int COLOR_OK = 0xFF2E7D32;
    private static final int COLOR_OFF = 0xFF9E9E9E;
    private static final int COLOR_CARD_BG = 0xFFFFFFFF;
    private static final int COLOR_TEXT = 0xFF1C1B1F;
    private static final int COLOR_TEXT_SEC = 0xFF625B71;

    private LinearLayout container;
    private TextView statusBadge;
    private View statusDot;
    private MaterialSwitch serviceSwitch;
    private TextView addressText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("MCP 控制面板");

        // 根容器：垂直滚动
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFFF5F3FA);
        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        container.setPadding(pad, pad, pad, pad + dp(24));
        scroll.addView(container, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        buildHeader();
        buildUI();
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    /** 顶部渐变头部：标题 + 状态徽章 */
    private void buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(20), dp(24), dp(20), dp(24));
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{COLOR_PRIMARY_DARK, COLOR_PRIMARY, 0xFF8E7CC3});
        grad.setCornerRadius(dp(20));
        header.setBackground(grad);

        TextView title = new TextView(this);
        title.setText("Termux MCP 控制");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(title);

        TextView sub = new TextView(this);
        sub.setText("远程控制 · 原生集成 · 14 个工具");
        sub.setTextColor(0xDDFFFFFF);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setPadding(0, dp(4), 0, dp(16));
        header.addView(sub);

        // 状态徽章（圆点 + 文字）
        LinearLayout badge = new LinearLayout(this);
        badge.setOrientation(LinearLayout.HORIZONTAL);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(0x33FFFFFF);
        badgeBg.setCornerRadius(dp(12));
        badge.setBackground(badgeBg);
        badge.setPadding(dp(12), dp(8), dp(12), dp(8));

        statusDot = new View(this);
        int dotSize = dp(10);
        statusDot.setLayoutParams(new LinearLayout.LayoutParams(dotSize, dotSize));
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(COLOR_OFF);
        statusDot.setBackground(dot);
        badge.addView(statusDot);

        statusBadge = new TextView(this);
        statusBadge.setText("检测中...");
        statusBadge.setTextColor(Color.WHITE);
        statusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusBadge.setPadding(dp(8), 0, 0, 0);
        badge.addView(statusBadge);

        header.addView(badge);
        container.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** 组装所有卡片 —— 扩展时在这里加 add*Card() */
    private void buildUI() {
        addTerminalCard();      // 终端入口放最前，点图标进面板就能一键进 Termux
        addServiceCard();
        addAddressCard();
        addToolsCard();
        addQuickActionsCard();
        addAboutCard();
    }

    /** 卡片 0：打开 Termux 终端（把终端集成进控制面板） */
    private void addTerminalCard() {
        MaterialCardView card = newCard();
        LinearLayout box = cardBody(card);
        box.addView(sectionTitle("🖥️ Termux 终端"));

        TextView hint = new TextView(this);
        hint.setText("进入完整 Termux 终端，执行 shell 命令、管理文件与软件包。");
        hint.setTextColor(COLOR_TEXT_SEC);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        box.addView(hint);

        Button open = new Button(this);
        open.setText("打开终端 →");
        open.setTextColor(Color.WHITE);
        open.setAllCaps(false);
        GradientDrawable ob = new GradientDrawable();
        ob.setColor(COLOR_PRIMARY);
        ob.setCornerRadius(dp(10));
        open.setBackground(ob);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        open.setLayoutParams(lp);
        open.setOnClickListener(v -> {
            try {
                Intent i = new Intent(this, com.termux.app.TermuxActivity.class);
                startActivity(i);
            } catch (Exception e) {
                toast("打开终端失败: " + e.getMessage());
            }
        });
        box.addView(open);

        container.addView(card, cardLp());
    }

    /** 卡片 1：服务开关 */
    private void addServiceCard() {
        MaterialCardView card = newCard();
        LinearLayout box = cardBody(card);

        TextView t = sectionTitle("服务状态");
        box.addView(t);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, 0);

        TextView label = new TextView(this);
        label.setText("MCP Server（端口 8787）");
        label.setTextColor(COLOR_TEXT);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        label.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(label);

        serviceSwitch = new MaterialSwitch(this);
        // 修复崩溃：SwitchCompat 测量时若 textOn/textOff 为 null，
        // StaticLayout 会对 null 调用 length() 触发 NPE。显式设文字并关闭文字显示。
        serviceSwitch.setTextOn("开");
        serviceSwitch.setTextOff("关");
        serviceSwitch.setShowText(false);
        serviceSwitch.setChecked(true);
        serviceSwitch.setOnCheckedChangeListener((btn, on) -> {
            if (on) {
                startService(new Intent(this, McpService.class));
                toast("MCP 服务已启动");
            } else {
                stopService(new Intent(this, McpService.class));
                toast("MCP 服务已停止");
            }
            refreshStatus();
        });
        row.addView(serviceSwitch);
        box.addView(row);

        TextView hint = new TextView(this);
        hint.setText("随 App 自动启动。关闭后所有远程工具不可用。");
        hint.setTextColor(COLOR_TEXT_SEC);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hint.setPadding(0, dp(6), 0, 0);
        box.addView(hint);

        container.addView(card, cardLp());
    }

    /** 卡片 2：连接地址（可复制） */
    private void addAddressCard() {
        MaterialCardView card = newCard();
        LinearLayout box = cardBody(card);
        box.addView(sectionTitle("连接地址"));

        addressText = new TextView(this);
        addressText.setText("http://127.0.0.1:8787/sse");
        addressText.setTextColor(COLOR_PRIMARY);
        addressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        addressText.setTypeface(android.graphics.Typeface.MONOSPACE);
        addressText.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFF3EFFB);
        bg.setCornerRadius(dp(10));
        addressText.setBackground(bg);
        box.addView(addressText);

        Button copy = new Button(this);
        copy.setText("复制地址");
        copy.setTextColor(Color.WHITE);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(COLOR_PRIMARY);
        cb.setCornerRadius(dp(10));
        copy.setBackground(cb);
        copy.setAllCaps(false);
        copy.setOnClickListener(v -> {
            copyToClipboard(addressText.getText().toString());
            toast("地址已复制");
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(10);
        copy.setLayoutParams(blp);
        box.addView(copy);

        container.addView(card, cardLp());
    }

    /** 卡片 3：工具清单（可扩展：改 McpTools.TOOL_NAMES 即可） */
    private void addToolsCard() {
        MaterialCardView card = newCard();
        LinearLayout box = cardBody(card);
        box.addView(sectionTitle("可用工具 (" + McpTools.TOOL_COUNT + ")"));

        String[] tools = {
                "exec_command", "install_package", "read_file", "write_file", "list_dir",
                "termux_notification", "termux_toast", "termux_clipboard_get", "termux_clipboard_set",
                "termux_battery_status", "termux_vibrate", "termux_location", "termux_sms_send", "termux_flash"
        };
        String[] desc = {
                "执行 shell 命令", "安装软件包", "读文件", "写文件", "列目录",
                "系统通知", "Toast 提示", "读剪贴板", "写剪贴板",
                "电池状态", "震动", "GPS 定位", "发短信", "手电筒"
        };

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(6), 0, 0);
        for (int i = 0; i < tools.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            if (i % 2 == 0) {
                GradientDrawable rb = new GradientDrawable();
                rb.setColor(0xFFF8F6FC);
                rb.setCornerRadius(dp(8));
                row.setBackground(rb);
            }

            TextView name = new TextView(this);
            name.setText(tools[i]);
            name.setTextColor(COLOR_PRIMARY);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            name.setTypeface(null, android.graphics.Typeface.BOLD);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(name);

            TextView d = new TextView(this);
            d.setText(desc[i]);
            d.setTextColor(COLOR_TEXT_SEC);
            d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            row.addView(d);

            list.addView(row);
        }
        box.addView(list);
        container.addView(card, cardLp());
    }

    /** 卡片 4：快捷操作（扩展：加按钮即可） */
    private void addQuickActionsCard() {
        MaterialCardView card = newCard();
        LinearLayout box = cardBody(card);
        box.addView(sectionTitle("快捷测试"));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);

        row.addView(actionButton("🔔 通知", v -> {
            sendTest("termux_notification", "{\"title\":\"MCP 控制面板\",\"content\":\"测试通知成功 ✅\"}");
        }));
        row.addView(actionButton("📳 震动", v -> {
            sendTest("termux_vibrate", "{\"duration_ms\":300}");
        }));
        row.addView(actionButton("💡 Toast", v -> {
            sendTest("termux_toast", "{\"text\":\"MCP 快捷测试 ✅\"}");
        }));

        box.addView(row);
        container.addView(card, cardLp());
    }

    /** 异步调用一个工具（用线程，避免卡 UI） */
    private void sendTest(String tool, String argsJson) {
        new Thread(() -> {
            try {
                org.json.JSONObject req = new org.json.JSONObject();
                req.put("jsonrpc", "2.0");
                req.put("id", 1);
                req.put("method", "tools/call");
                org.json.JSONObject params = new org.json.JSONObject();
                params.put("name", tool);
                params.put("arguments", new org.json.JSONObject(argsJson));
                req.put("params", params);
                McpService.callLocal(req.toString());
                runOnUiThread(() -> toast("已触发: " + tool));
            } catch (Exception e) {
                runOnUiThread(() -> toast("失败: " + e.getMessage()));
            }
        }).start();
    }

    /** 卡片 5：关于 */
    private void addAboutCard() {
        MaterialCardView card = newCard();
        LinearLayout box = cardBody(card);
        box.addView(sectionTitle("关于"));

        TextView about = new TextView(this);
        about.setText("MCP server 原生集成于 Termux App\n协议: MCP 2024-11-05 / JSON-RPC 2.0\n本地端点: /rpc (同步) · /sse (标准)");
        about.setTextColor(COLOR_TEXT_SEC);
        about.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        about.setLineSpacing(dp(4), 1f);
        box.addView(about);
        container.addView(card, cardLp());
    }

    // ---------- UI helpers ----------

    private MaterialCardView newCard() {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(COLOR_CARD_BG);
        card.setRadius(dp(16));
        card.setCardElevation(dp(2));
        card.setUseCompatPadding(true);
        return card;
    }

    private LinearLayout cardBody(MaterialCardView card) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.addView(box);
        return box;
    }

    private TextView sectionTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(COLOR_PRIMARY_DARK);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private Button actionButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(COLOR_PRIMARY);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFF3EFFB);
        bg.setCornerRadius(dp(10));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(0, 0, dp(6), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        return lp;
    }

    /** 刷新服务状态显示 */
    private void refreshStatus() {
        boolean running = McpService.isRunning();
        statusBadge.setText(running ? "● 服务运行中" : "○ 服务已停止");
        GradientDrawable dot = (GradientDrawable) statusDot.getBackground();
        dot.setColor(running ? COLOR_OK : COLOR_OFF);
        if (serviceSwitch != null) serviceSwitch.setChecked(running);
    }

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("mcp-url", text));
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics());
    }
}
