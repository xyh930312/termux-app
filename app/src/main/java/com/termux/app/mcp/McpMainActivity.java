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
 * Material 3 卡片式设计（贴近变色龙 Chameleon GUI 风格），纯代码构建，零新增依赖。
 */
public class McpMainActivity extends AppCompatActivity {

    // ---- Material 3 动态色板（基线紫）----
    private static final int COLOR_PRIMARY = 0xFF6750A4;             // primary
    private static final int COLOR_PRIMARY_DARK = 0xFF21005D;        // onPrimaryContainer
    private static final int COLOR_PRIMARY_CONTAINER = 0xFFEADDFF;   // primaryContainer
    private static final int COLOR_SECONDARY_CONTAINER = 0xFFE8DEF8; // secondaryContainer
    private static final int COLOR_OK = 0xFF1B8A4B;                  // 成功绿
    private static final int COLOR_WARN = 0xFF9A6700;                // 警告黄
    private static final int COLOR_OFF = 0xFF79747E;                 // outline
    private static final int COLOR_CARD_BG = 0xFFFFFFFF;             // surface
    private static final int COLOR_TEXT = 0xFF1D1B20;                // onSurface
    private static final int COLOR_TEXT_SEC = 0xFF49454F;            // onSurfaceVariant
    private static final int COLOR_BG = 0xFFFDF7FF;                  // surface tint
    private static final int COLOR_SURFACE_CONTAINER = 0xFFE7E0EC;   // surfaceContainerHighest
    private static final int COLOR_OUTLINE_VARIANT = 0xFFCAC4D0;     // outlineVariant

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

    /** Material 3 顶部标题栏：surface 底 + 标题/副标题 + 状态徽标 */
    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int h = dp(72);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h));
        bar.setBackgroundColor(COLOR_CARD_BG);
        bar.setPadding(dp(20), dp(8), dp(20), dp(8));

        // 标题 + 副标题
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText("Termux MCP");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(null, Typeface.BOLD);
        titles.addView(title);

        TextView sub = new TextView(this);
        sub.setText("控制中心 · 终端 / MCP / 设置");
        sub.setTextColor(COLOR_TEXT_SEC);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        titles.addView(sub);
        bar.addView(titles);

        // 顶部状态徽标（药丸）
        TextView badge = new TextView(this);
        badge.setText("● 就绪");
        badge.setTextColor(COLOR_ON_PRIMARY);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_PRIMARY);
        bg.setCornerRadius(dp(20));
        badge.setBackground(bg);
        bar.addView(badge);

        // 底部分隔线
        View divider = new View(this);
        divider.setBackgroundColor(COLOR_OUTLINE_VARIANT);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return root;
    }
    private static final int COLOR_ON_PRIMARY = 0xFFFFFFFF;

    /** Material 3 底部导航：选中项药丸指示 + 图标 + 文字 */
    private View buildBottomNav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(COLOR_CARD_BG);
        nav.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(80)));
        nav.setPadding(dp(8), dp(8), dp(8), dp(12));

        View topLine = new View(this);
        topLine.setBackgroundColor(COLOR_OUTLINE_VARIANT);

        String[] icons = {"⌨", "◈", "⚙"};
        String[] labels = {"终端", "控制", "设置"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout btn = new LinearLayout(this);
            btn.setOrientation(LinearLayout.VERTICAL);
            btn.setGravity(Gravity.CENTER);
            btn.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));

            // 药丸指示背景
            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(6), dp(2), dp(6), dp(2));
            GradientDrawable pillBg = new GradientDrawable();
            pillBg.setCornerRadius(dp(20));
            pillBg.setColor(Color.TRANSPARENT);
            pill.setBackground(pillBg);

            TextView ic = new TextView(this);
            ic.setText(icons[i]);
            ic.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            ic.setGravity(Gravity.CENTER);
            pill.addView(ic);
            TextView t = new TextView(this);
            t.setText(labels[i]);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            t.setGravity(Gravity.CENTER);
            pill.addView(t);
            btn.addView(pill);

            btn.setTag(new Object[]{pill, pillBg, ic, t});
            btn.setOnClickListener(v -> switchTab(idx));
            tabBtns[i] = btn;
            nav.addView(btn);
        }
        // 把顶部分隔线套进外层容器
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(81)));
        wrapper.addView(topLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        wrapper.addView(nav, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return wrapper;
    }

    private void switchTab(int idx) {
        for (int i = 0; i < 3; i++) {
            tabPages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            Object[] tag = (Object[]) tabBtns[i].getTag();
            LinearLayout pill = (LinearLayout) tag[0];
            GradientDrawable pillBg = (GradientDrawable) tag[1];
            TextView ic = (TextView) tag[2];
            TextView t = (TextView) tag[3];
            boolean on = (i == idx);
            pillBg.setColor(on ? COLOR_SECONDARY_CONTAINER : Color.TRANSPARENT);
            int onColor = COLOR_PRIMARY_DARK;
            int offColor = COLOR_OFF;
            ic.setTextColor(on ? onColor : offColor);
            t.setTextColor(on ? onColor : offColor);
            t.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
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
        box.setPadding(pad, dp(12), pad, dp(24));

        // ---- 英雄状态卡：渐变主色背景 ----
        MaterialCardView hero = newCard();
        LinearLayout heroBody = new LinearLayout(this);
        heroBody.setOrientation(LinearLayout.VERTICAL);
        heroBody.setPadding(dp(20), dp(20), dp(20), dp(20));
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{COLOR_PRIMARY, COLOR_PRIMARY_DARK});
        heroBg.setCornerRadius(dp(20));
        hero.setCardBackgroundColor(Color.TRANSPARENT);
        hero.setBackground(heroBg);
        hero.setCardElevation(dp(4));

        TextView heroIcon = new TextView(this);
        heroIcon.setText("◈");
        heroIcon.setTextColor(Color.WHITE);
        heroIcon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        heroBody.addView(heroIcon);

        TextView heroTitle = new TextView(this);
        heroTitle.setText("MCP 服务");
        heroTitle.setTextColor(Color.WHITE);
        heroTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        heroTitle.setTypeface(null, Typeface.BOLD);
        heroTitle.setPadding(0, dp(4), 0, 0);
        heroBody.addView(heroTitle);

        statusBadge = new TextView(this);
        statusBadge.setText("检测中...");
        statusBadge.setTextColor(0xFFEADDFF);
        statusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusBadge.setPadding(0, dp(4), 0, 0);
        heroBody.addView(statusBadge);
        hero.addView(heroBody);
        box.addView(hero, cardLp());

        // ---- 服务开关（列表项：图标 + 标题 + 开关）----
        MaterialCardView svcCard = newCard();
        LinearLayout svRow = listItem("⏻", "MCP 服务", "开启后可通过网络调用工具");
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
        svRow.addView(sw, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        svcCard.addView(svRow);
        box.addView(svcCard, cardLp());

        // ---- 连接地址卡 ----
        MaterialCardView addrCard = newCard();
        LinearLayout ab = cardBody(addrCard);
        ab.addView(sectionTitle("连接地址"));
        addressText = new TextView(this);
        addressText.setText("http://127.0.0.1:8787/rpc");
        addressText.setTextColor(COLOR_PRIMARY_DARK);
        addressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        addressText.setTypeface(Typeface.MONOSPACE);
        addressText.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable abg = new GradientDrawable();
        abg.setColor(COLOR_PRIMARY_CONTAINER);
        abg.setCornerRadius(dp(12));
        addressText.setBackground(abg);
        ab.addView(addressText);
        Button copy = filledButton("复制地址", v -> {
            copyToClipboard(addressText.getText().toString());
            toast("已复制");
        });
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cblp.topMargin = dp(10);
        copy.setLayoutParams(cblp);
        ab.addView(copy);
        box.addView(addrCard, cardLp());

        // ---- 快捷测试：网格图标按钮 ----
        MaterialCardView testCard = newCard();
        LinearLayout tb = cardBody(testCard);
        tb.addView(sectionTitle("快捷测试"));
        LinearLayout trow = new LinearLayout(this);
        trow.setOrientation(LinearLayout.HORIZONTAL);
        trow.addView(gridButton("🔔", "通知", v -> sendTest("termux_notification", "{\"title\":\"MCP 控制中心\",\"content\":\"测试成功 ✅\"}")));
        trow.addView(gridButton("📳", "震动", v -> sendTest("termux_vibrate", "{\"duration_ms\":300}")));
        trow.addView(gridButton("💬", "Toast", v -> sendTest("termux_toast", "{\"text\":\"快捷测试 ✅\"}")));
        tb.addView(trow);
        box.addView(testCard, cardLp());

        // ---- 关于 ----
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
        statusBadge.setText(running ? "● 运行中 · 端口 8787" : "○ 服务已停止");
    }

    // ==================== Tab 3: 设置 ====================
    // 直接嵌入 Termux 官方设置 Fragment —— 稳定、完整、读写真实偏好，不再自绘易崩的开关。
    private LinearLayout buildSettingsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(COLOR_BG);

        // 顶部小提示 + 进入完整设置入口
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.WHITE);
        bar.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView tip = new TextView(this);
        tip.setText("Termux 设置（改动即时生效）");
        tip.setTextColor(COLOR_TEXT);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tip.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(tip);
        Button more = new Button(this);
        more.setText("完整设置 →");
        more.setTextColor(COLOR_PRIMARY);
        more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        more.setAllCaps(false);
        more.setBackgroundColor(Color.TRANSPARENT);
        more.setOnClickListener(v -> {
            try {
                startActivity(new Intent(this, com.termux.app.activities.SettingsActivity.class));
            } catch (Exception e) {
                toast("打开设置失败: " + e.getMessage());
            }
        });
        bar.addView(more);
        page.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 官方 TermuxPreferencesFragment 容器（内含字体/主题/终端外观等全部设置）
        FrameLayout container = new FrameLayout(this);
        container.setId(R.id.mcp_settings_fragment_container);
        container.setBackgroundColor(COLOR_BG);
        page.addView(container, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 嵌入官方设置 Fragment（只添加一次）
        if (savedInstanceStateFragment == null) {
            savedInstanceStateFragment = new com.termux.app.fragments.settings.TermuxPreferencesFragment();
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.mcp_settings_fragment_container, savedInstanceStateFragment)
                    .commit();
        }
        return page;
    }
    private androidx.fragment.app.Fragment savedInstanceStateFragment = null;

    private int getFontSize() {
        try {
            String s = prefs.getString("fontsize", null);
            if (s == null) return 14;
            int v = Integer.parseInt(s);
            return (v < 8 || v > 28) ? 14 : v;
        } catch (Exception e) {
            return 14;
        }
    }

    /** 切到设置页时：同步终端字体与屏幕常亮（官方设置Fragment负责持久化） */
    private void refreshSettings() {
        if (terminalView != null) terminalView.setTextSize(getFontSize());
        try {
            if (prefs.getBoolean("screen_always_on", false))
                getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else
                getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } catch (Exception ignored) {}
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
        card.setRadius(dp(20));
        card.setCardElevation(dp(1));
        card.setStrokeColor(COLOR_OUTLINE_VARIANT);
        card.setStrokeWidth(dp(1));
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
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    /** Material 3 列表项：圆形图标底 + 标题 + 副标题，返回可直接 addView 尾部控件 */
    private LinearLayout listItem(String icon, String title, String subtitle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));

        TextView ic = new TextView(this);
        ic.setText(icon);
        ic.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        ic.setGravity(Gravity.CENTER);
        ic.setTextColor(COLOR_PRIMARY_DARK);
        GradientDrawable icBg = new GradientDrawable();
        icBg.setShape(GradientDrawable.OVAL);
        icBg.setColor(COLOR_PRIMARY_CONTAINER);
        ic.setBackground(icBg);
        ic.setPadding(dp(10), dp(10), dp(10), dp(10));
        row.addView(ic);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(14), 0, dp(10), 0);
        texts.setLayoutParams(tlp);

        TextView tt = new TextView(this);
        tt.setText(title);
        tt.setTextColor(COLOR_TEXT);
        tt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tt.setTypeface(null, Typeface.BOLD);
        texts.addView(tt);

        TextView st = new TextView(this);
        st.setText(subtitle);
        st.setTextColor(COLOR_TEXT_SEC);
        st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        texts.addView(st);
        row.addView(texts);
        return row;
    }

    /** Material 3 Filled Button */
    private Button filledButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(COLOR_ON_PRIMARY);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_PRIMARY);
        bg.setCornerRadius(dp(20));
        b.setBackground(bg);
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setOnClickListener(l);
        return b;
    }

    /** Material 3 网格工具按钮：图标 + 文字，tonal 底 */
    private LinearLayout gridButton(String icon, String label, View.OnClickListener l) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(8), dp(12), dp(8), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(0, 0, dp(8), 0);
        cell.setLayoutParams(lp);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_SECONDARY_CONTAINER);
        bg.setCornerRadius(dp(16));
        cell.setBackground(bg);

        TextView ic = new TextView(this);
        ic.setText(icon);
        ic.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        ic.setGravity(Gravity.CENTER);
        cell.addView(ic);

        TextView tx = new TextView(this);
        tx.setText(label);
        tx.setTextColor(COLOR_PRIMARY_DARK);
        tx.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tx.setGravity(Gravity.CENTER);
        tx.setPadding(0, dp(4), 0, 0);
        cell.addView(tx);
        cell.setOnClickListener(l);
        return cell;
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
