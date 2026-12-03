package com.termux.app.mcp;

import android.app.Activity;
import android.content.ComponentName;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.card.MaterialCardView;
import com.termux.R;
import com.termux.app.TermuxService;
import com.termux.shared.termux.shell.TermuxShellManager;
import com.termux.terminal.TerminalSession;
import com.termux.shared.termux.terminal.TermuxTerminalSessionClientBase;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;

/**
 * Termux MCP 集成主界面 —— 打开 App 直接进入。
 * 底部三个 Tab：终端（真内嵌）/ 控制台（MCP）/ 设置（Termux 偏好）。
 * 纯代码构建 UI，Material You 紫蓝风格，零新增依赖。
 */
public class McpMainActivity extends AppCompatActivity {

    private static final int COLOR_PRIMARY = 0xFF6750A4;
    private static final int COLOR_PRIMARY_DARK = 0xFF3F2B5E;
    private static final int COLOR_OK = 0xFF2E7D32;
    private static final int COLOR_OFF = 0xFF9E9E9E;
    private static final int COLOR_CARD_BG = 0xFFFFFFFF;
    private static final int COLOR_TEXT = 0xFF1C1B1F;
    private static final int COLOR_TEXT_SEC = 0xFF625B71;
    private static final int COLOR_BG = 0xFFF5F3FA;

    // Tab 页索引
    private static final int TAB_TERMINAL = 0;
    private static final int TAB_CONTROL = 1;
    private static final int TAB_SETTINGS = 2;

    private LinearLayout pageTerminal, pageControl, pageSettings;
    private View[] tabBtns = new View[3];
    private LinearLayout[] tabPages = new LinearLayout[3];

    // 终端
    private TerminalView terminalView;
    private TerminalSession terminalSession;
    private TermuxService termuxService;
    private boolean bound = false;

    // 控制页状态显示
    private TextView statusBadge;
    private View statusDot;
    private TextView addressText;

    // 偏好存储
    private SharedPreferences prefs;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            TermuxService.LocalBinder binder = (TermuxService.LocalBinder) service;
            termuxService = binder.service;
            bound = true;
            initTerminalSession();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            bound = false;
            termuxService = null;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("com.termux_preferences", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);

        // 顶部标题栏
        root.addView(buildTopBar());

        // 三个页面容器（等权重占满）
        FrameLayout pages = new FrameLayout(this);
        pages.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        pageTerminal = buildTerminalPage();
        pageControl = buildControlPage();
        pageSettings = buildSettingsPage();
        tabPages[0] = pageTerminal;
        tabPages[1] = pageControl;
        tabPages[2] = pageSettings;
        pages.addView(pageTerminal);
        pages.addView(pageControl);
        pages.addView(pageSettings);
        root.addView(pages);

        // 底部导航
        root.addView(buildBottomNav());

        setContentView(root);

        // 服务启动 + 绑定（终端需要）
        startService(new Intent(this, TermuxService.class));
        bindService(new Intent(this, TermuxService.class), connection, 0);

        switchTab(TAB_CONTROL); // 默认进控制台
    }

    /** 顶部渐变标题栏 */
    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int h = dp(64);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h));
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{COLOR_PRIMARY_DARK, COLOR_PRIMARY});
        bar.setBackground(grad);
        bar.setPadding(dp(20), 0, dp(20), 0);

        TextView title = new TextView(this);
        title.setText("Termux · MCP 控制中心");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(null, Typeface.BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        return bar;
    }

    /** 底部导航：终端 / 控制台 / 设置 */
    private View buildBottomNav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Color.WHITE);
        nav.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));
        int topLine = dp(1);
        nav.setPadding(0, topLine, 0, 0);

        String[] labels = {"⌨ 终端", "🎛 控制", "⚙ 设置"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout btn = new LinearLayout(this);
            btn.setOrientation(LinearLayout.VERTICAL);
            btn.setGravity(Gravity.CENTER);
            btn.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            TextView t = new TextView(this);
            t.setText(labels[i]);
            t.setTextColor(COLOR_OFF);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t.setGravity(Gravity.CENTER);
            btn.addView(t);
            btn.setTag(t);
            btn.setOnClickListener(v -> switchTab(idx));
            tabBtns[i] = btn;
            nav.addView(btn);
        }
        return nav;
    }

    private void switchTab(int idx) {
        for (int i = 0; i < 3; i++) {
            tabPages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            TextView t = (TextView) tabBtns[i].getTag();
            t.setTextColor(i == idx ? COLOR_PRIMARY : COLOR_OFF);
            t.setTypeface(null, i == idx ? Typeface.BOLD : Typeface.NORMAL);
        }
        if (idx == TAB_TERMINAL) {
            terminalView.post(() -> {
                terminalView.requestFocus();
                if (terminalSession != null) terminalView.attachSession(terminalSession);
                showKeyboard(terminalView);
            });
        }
        if (idx == TAB_CONTROL) refreshStatus();
        if (idx == TAB_SETTINGS) refreshSettings();
    }

    // ==================== Tab 1: 终端 ====================
    private LinearLayout buildTerminalPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xFF000000);

        // 终端工具条
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFF1C1B1F);
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));

        TextView hint = new TextView(this);
        hint.setText("Termux 终端");
        hint.setTextColor(0xFFAAAAAA);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hint.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(hint);

        bar.addView(smallButton("新会话", v -> newSession()));
        bar.addView(smallButton("复制", v -> copyTerminal()));
        bar.addView(smallButton("粘贴", v -> pasteTerminal()));
        page.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 真终端视图
        terminalView = new TerminalView(this, null);
        terminalView.setTerminalViewClient(new SimpleTerminalViewClient());
        terminalView.setTextSize(14);
        // 关键：允许获取焦点 + 触摸聚焦，否则输入法不会弹出
        terminalView.setFocusable(true);
        terminalView.setFocusableInTouchMode(true);
        terminalView.setLongClickable(true);
        // 点击终端区域主动唤起软键盘
        terminalView.setOnClickListener(v -> showKeyboard(terminalView));
        terminalView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        page.addView(terminalView);

        return page;
    }

    private Button smallButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setAllCaps(false);
        b.setBackgroundColor(0xFF3A3A3A);
        b.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, 0, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    /** 绑定服务成功后创建默认会话并 attach */
    private void initTerminalSession() {
        if (!bound || termuxService == null) return;
        runOnUiThread(() -> {
            try {
                com.termux.shared.termux.shell.command.runner.terminal.TermuxSession ts =
                        termuxService.createTermuxSession(null, null, null, null, false, null);
                if (ts != null) {
                    terminalSession = ts.getTerminalSession();
                    terminalSession.updateTerminalSessionClient(new TerminalClient());
                    terminalView.attachSession(terminalSession);
                    terminalView.requestFocus();
                }
            } catch (Exception e) {
                toast("终端初始化失败: " + e.getMessage());
            }
        });
    }

    private void newSession() {
        if (!bound || termuxService == null) return;
        try {
            com.termux.shared.termux.shell.command.runner.terminal.TermuxSession ts =
                    termuxService.createTermuxSession(null, null, null, null, false, null);
            if (ts != null) {
                terminalSession = ts.getTerminalSession();
                terminalSession.updateTerminalSessionClient(new TerminalClient());
                terminalView.attachSession(terminalSession);
                terminalView.requestFocus();
                toast("已新建终端会话");
            }
        } catch (Exception e) {
            toast("新建会话失败: " + e.getMessage());
        }
    }

    private void copyTerminal() {
        if (terminalSession == null) return;
        String text = terminalSession.getEmulator().getScreen().getTranscriptText();
        copyToClipboard(text);
        toast("终端内容已复制");
    }

    private void pasteTerminal() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && terminalSession != null) {
            ClipData.Item item = cm.getPrimaryClip().getItemAt(0);
            if (item != null && item.getText() != null) {
                byte[] bytes = item.getText().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                terminalSession.write(bytes, 0, bytes.length);
            }
        }
    }

    /** 会话回调：文本变化时刷新终端视图 */
    private class TerminalClient extends TermuxTerminalSessionClientBase {
        @Override
        public void onTextChanged(@NonNull TerminalSession changedSession) {
            if (changedSession == terminalSession) terminalView.onScreenUpdated();
        }
    }

    /** TerminalView 回调的极简实现 */
    private class SimpleTerminalViewClient implements TerminalViewClient {
        private final float[] mScale = new float[]{1f};
        @Override public float onScale(float scale) {
            mScale[0] *= scale;
            if (mScale[0] < 0.5f) mScale[0] = 0.5f;
            if (mScale[0] > 2f) mScale[0] = 2f;
            return mScale[0];
        }
        @Override public void onSingleTapUp(MotionEvent e) {}
        @Override public boolean shouldBackButtonBeMappedToEscape() { return false; }
        @Override public boolean shouldEnforceCharBasedInput() { return true; }
        @Override public boolean shouldUseCtrlSpaceWorkaround() { return false; }
        @Override public boolean isTerminalViewSelected() { return true; }
        @Override public void copyModeChanged(boolean copyMode) {}
        @Override public boolean onKeyDown(int keyCode, KeyEvent e, TerminalSession session) { return false; }
        @Override public boolean onKeyUp(int keyCode, KeyEvent e) { return false; }
        @Override public boolean onLongPress(MotionEvent event) { return false; }
        @Override public boolean readControlKey() { return false; }
        @Override public boolean readAltKey() { return false; }
        @Override public boolean readShiftKey() { return false; }
        @Override public boolean readFnKey() { return false; }
        @Override public boolean onCodePoint(int codePoint, boolean ctrlDown, TerminalSession session) { return false; }
        @Override public void onEmulatorSet() {}
        @Override public void logError(String tag, String message) {}
        @Override public void logWarn(String tag, String message) {}
        @Override public void logInfo(String tag, String message) {}
        @Override public void logDebug(String tag, String message) {}
        @Override public void logVerbose(String tag, String message) {}
        @Override public void logStackTraceWithMessage(String tag, String message, Exception e) {}
        @Override public void logStackTrace(String tag, Exception e) {}
    }

    // ==================== Tab 2: 控制台 ====================
    private LinearLayout buildControlPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, dp(24));

        box.addView(sectionTitle("服务状态"));
        MaterialCardView statusCard = newCard();
        LinearLayout sb = cardBody(statusCard);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        int ds = dp(10);
        statusDot.setLayoutParams(new LinearLayout.LayoutParams(ds, ds));
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(COLOR_OFF);
        statusDot.setBackground(dot);
        row.addView(statusDot);
        statusBadge = new TextView(this);
        statusBadge.setText("检测中...");
        statusBadge.setTextColor(COLOR_TEXT);
        statusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusBadge.setPadding(dp(8), 0, 0, 0);
        row.addView(statusBadge);
        sb.addView(row);
        box.addView(statusCard, cardLp());

        // MCP 服务开关（已修复：显式设文字）
        MaterialCardView svcCard = newCard();
        LinearLayout svb = cardBody(svcCard);
        svb.addView(sectionTitle("MCP 服务"));
        android.widget.Switch sw = makeSwitch(McpService.isRunning());
        sw.setOnCheckedChangeListener((btn, on) -> {
            if (on) {
                startService(new Intent(this, McpService.class));
                toast("MCP 服务已启动");
            } else {
                stopService(new Intent(this, McpService.class));
                toast("MCP 服务已停止");
            }
            refreshStatus();
        });
        svb.addView(sw);
        box.addView(svcCard, cardLp());

        // 连接地址
        MaterialCardView addrCard = newCard();
        LinearLayout ab = cardBody(addrCard);
        ab.addView(sectionTitle("连接地址"));
        addressText = new TextView(this);
        addressText.setText("http://127.0.0.1:8787/rpc");
        addressText.setTextColor(COLOR_PRIMARY);
        addressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        addressText.setTypeface(Typeface.MONOSPACE);
        addressText.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable abg = new GradientDrawable();
        abg.setColor(0xFFF3EFFB);
        abg.setCornerRadius(dp(10));
        addressText.setBackground(abg);
        ab.addView(addressText);
        Button copy = new Button(this);
        copy.setText("复制地址");
        copy.setTextColor(Color.WHITE);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(COLOR_PRIMARY);
        cb.setCornerRadius(dp(10));
        copy.setBackground(cb);
        copy.setAllCaps(false);
        copy.setOnClickListener(v -> { copyToClipboard(addressText.getText().toString()); toast("已复制"); });
        copy.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ab.addView(copy);
        box.addView(addrCard, cardLp());

        // 快捷测试
        MaterialCardView testCard = newCard();
        LinearLayout tb = cardBody(testCard);
        tb.addView(sectionTitle("快捷测试"));
        LinearLayout trow = new LinearLayout(this);
        trow.setOrientation(LinearLayout.HORIZONTAL);
        trow.addView(actionButton("🔔 通知", v -> sendTest("termux_notification", "{\"title\":\"MCP 控制中心\",\"content\":\"测试成功 ✅\"}")));
        trow.addView(actionButton("📳 震动", v -> sendTest("termux_vibrate", "{\"duration_ms\":300}")));
        trow.addView(actionButton("💡 Toast", v -> sendTest("termux_toast", "{\"text\":\"快捷测试 ✅\"}")));
        tb.addView(trow);
        box.addView(testCard, cardLp());

        // 关于
        MaterialCardView aboutCard = newCard();
        LinearLayout aboutBox = cardBody(aboutCard);
        aboutBox.addView(sectionTitle("关于"));
        TextView about = new TextView(this);
        about.setText("Termux MCP 集成版\n协议: MCP 2024-11-05 / JSON-RPC 2.0\n内置完整 Termux 终端内核，无需安装外部 Termux。");
        about.setTextColor(COLOR_TEXT_SEC);
        about.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        aboutBox.addView(about);
        box.addView(aboutCard, cardLp());

        scroll.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return page;
    }

    private void refreshStatus() {
        if (statusBadge == null) return;
        boolean running = McpService.isRunning();
        statusBadge.setText(running ? "● MCP 服务运行中 · 端口 8787" : "○ MCP 服务已停止");
        ((GradientDrawable) statusDot.getBackground()).setColor(running ? COLOR_OK : COLOR_OFF);
    }

    // ==================== Tab 3: 设置 ====================
    private android.widget.Switch fontSizeSwitch, toolbarSwitch, keyboardSwitch, screenOnSwitch, logSwitch;
    private TextView fontSizeLabel;

    private LinearLayout buildSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, dp(24));

        box.addView(sectionTitle("终端外观"));

        // 字体大小：减/显示/加
        MaterialCardView fontCard = newCard();
        LinearLayout fb = cardBody(fontCard);
        fontSizeLabel = new TextView(this);
        fontSizeLabel.setText("字体大小");
        fontSizeLabel.setTextColor(COLOR_TEXT);
        fontSizeLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        fb.addView(fontSizeLabel);
        LinearLayout frow = new LinearLayout(this);
        frow.setOrientation(LinearLayout.HORIZONTAL);
        frow.setPadding(0, dp(8), 0, 0);
        frow.addView(actionButton("A−", v -> changeFontSize(-1)));
        frow.addView(actionButton("A＋", v -> changeFontSize(1)));
        fb.addView(frow);
        box.addView(fontCard, cardLp());

        // 开关类设置
        MaterialCardView togglesCard = newCard();
        LinearLayout tb = cardBody(togglesCard);
        tb.addView(sectionTitle("终端行为"));
        toolbarSwitch = addToggleRow(tb, "显示扩展按键工具栏", "show_extra_keys", true);
        keyboardSwitch = addToggleRow(tb, "启用软键盘", "soft_keyboard_enabled", true);
        screenOnSwitch = addToggleRow(tb, "屏幕常亮", "screen_always_on", false);

        box.addView(togglesCard, cardLp());

        MaterialCardView miscCard = newCard();
        LinearLayout mb = cardBody(miscCard);
        mb.addView(sectionTitle("其他"));
        logSwitch = addToggleRow(mb, "详细日志", "mcp_verbose_log", false);
        TextView reset = new TextView(this);
        reset.setText("恢复默认设置");
        reset.setTextColor(COLOR_PRIMARY);
        reset.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        reset.setPadding(0, dp(14), 0, dp(4));
        reset.setOnClickListener(v -> resetSettings());
        mb.addView(reset);
        box.addView(miscCard, cardLp());

        scroll.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return page;
    }

    private android.widget.Switch addToggleRow(LinearLayout parent, String label, String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(t);
        android.widget.Switch sw = makeSwitch(safeGetBool(key, def));
        sw.setOnCheckedChangeListener((btn, on) -> {
            saveBool(key, on);
            applySetting(key, on);
        });
        row.addView(sw);
        parent.addView(row);
        return sw;
    }

    private void changeFontSize(int delta) {
        int cur = getFontSize();
        int next = Math.max(8, Math.min(28, cur + delta));
        prefs.edit().putString("fontsize", String.valueOf(next)).apply();
        if (terminalView != null) terminalView.setTextSize(next);
        refreshSettings();
    }

    private int getFontSize() {
        try {
            String s = prefs.getString("fontsize", null);
            if (s == null) return 14;
            return Integer.parseInt(s);
        } catch (Exception e) {
            return 14;
        }
    }

    private void saveBool(String key, boolean val) {
        prefs.edit().putBoolean(key, val).apply();
    }

    /** 安全读取布尔值：真实 Termux 偏好文件里同名 key 可能是别的数据类型，避免 ClassCastException。 */
    private boolean safeGetBool(String key, boolean def) {
        try {
            return prefs.getBoolean(key, def);
        } catch (Exception e) {
            return def;
        }
    }

    private void applySetting(String key, boolean on) {
        switch (key) {
            case "screen_always_on":
                if (on) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                break;
            case "show_extra_keys":
            case "soft_keyboard_enabled":
                toast("设置已保存，重启终端生效");
                break;
        }
    }

    private void resetSettings() {
        // 只清除本控制面板写入的 key，绝不清 Termux 自身配置
        SharedPreferences.Editor e = prefs.edit();
        e.remove("fontsize");
        e.remove("mcp_verbose_log");
        e.apply();
        refreshSettings();
        toast("已恢复默认设置");
    }

    private void refreshSettings() {
        if (fontSizeLabel == null) return;
        fontSizeLabel.setText("字体大小：" + getFontSize() + " sp");
        if (toolbarSwitch != null) toolbarSwitch.setChecked(safeGetBool("show_extra_keys", true));
        if (keyboardSwitch != null) keyboardSwitch.setChecked(safeGetBool("soft_keyboard_enabled", true));
        if (screenOnSwitch != null) screenOnSwitch.setChecked(safeGetBool("screen_always_on", false));
        if (logSwitch != null) logSwitch.setChecked(safeGetBool("mcp_verbose_log", false));
        if (terminalView != null) terminalView.setTextSize(getFontSize());
    }

    // ==================== 工具方法 ====================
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
        t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private Button actionButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(COLOR_PRIMARY);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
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

    /** 创建原生 Switch（不依赖 Material 主题，显式设颜色，避免开关不显示） */
    private android.widget.Switch makeSwitch(boolean checked) {
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(checked);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            android.content.res.ColorStateList thumbOn = android.content.res.ColorStateList.valueOf(COLOR_PRIMARY);
            sw.setThumbTintList(thumbOn);
            android.content.res.ColorStateList track = new android.content.res.ColorStateList(
                    new int[][]{
                            new int[]{android.R.attr.state_checked},
                            new int[]{}
                    },
                    new int[]{COLOR_PRIMARY, 0xFFBDBDBD});
            sw.setTrackTintList(track);
        }
        // 让开关有合适的大小
        int pad = dp(2);
        sw.setPadding(pad, pad, pad, pad);
        return sw;
    }

    /** 主动唤起软键盘 */
    private void showKeyboard(View view) {
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                view.requestFocus();
                imm.showSoftInput(view, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        } catch (Exception e) {
            // 忽略：部分设备无物理键盘模块
        }
    }

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("mcp", text));
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics());
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (bound) {
            try { unbindService(connection); } catch (Exception ignored) {}
        }
    }
}
