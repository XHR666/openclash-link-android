package io.github.xhr666.openclashlink;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.ViewFlipper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import android.view.Window;
import android.view.WindowManager;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ControlActivity extends Activity {
    private static final String[] GROUP_TYPES = {
            "Selector", "URLTest", "Fallback", "LoadBalance", "Relay"
    };

    private SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private ClashClient clash;
    private ControlClient control;
    private Profile profile;
    private boolean suppressSettings = false;
    private boolean settingsReady = false;
    private boolean scanStarted = false;
    private String lastEnMode = "";
    private String lastChina = "";
    private String lastDns = "";
    private boolean lastSniffer = false;
    private boolean lastStream = false;
    private ViewFlipper pageFlipper;
    private SwipeRefreshLayout controlRefresh;
    private GestureDetector pageGesture;
    private TextView tabOverview;
    private TextView tabNodes;
    private TextView tabAdvanced;
    private int currentPage = 0;

    private TextView statusText;
    private TextView latencyText;
    private TextView profileNameTitle;
    private TextView profileUrlText;
    private TextView enModeSpinner;
    private TextView chinaSpinner;
    private TextView dnsSpinner;
    private CheckBox snifferCheck;
    private CheckBox streamCheck;
    private CheckBox notifySwitch;
    private CheckBox directSwitch;
    private boolean suppressDirect = false;
    private TextView leakStatus;
    private TextView ipText;
    private TextView dnsText;
    private TextView webRtcStatus;
    private TextView stunStatus;
    private TextView purityStatus;
    private TextView sitesStatus;
    private LinearLayout sitesContainer;
    private final java.util.concurrent.atomic.AtomicBoolean siteInFlight =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private LinearLayout groupsContainer;
    private final java.util.List<IpIntel.Source> puritySources = new java.util.ArrayList<>();
    private final java.util.concurrent.ExecutorService diagnosticsExecutor =
            java.util.concurrent.Executors.newCachedThreadPool();

    private final Map<String, Integer> latencies = new HashMap<>();
    private final Map<String, TextView> latencyViews = new HashMap<>();
    private final java.util.concurrent.atomic.AtomicBoolean checkInFlight =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private String lastIpDisplay = "IP: —";
    private String lastDnsDisplay = "DNS: —";
    private BroadcastReceiver leakReceiver;
    private Dialog leakDialog;
    private android.os.CountDownTimer runModeTimer;
    private Dialog runModeDialog;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeManager.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        Ui.applyInsets(this, findViewById(R.id.controlRoot));
        ThemeManager.applyViewTheme(this, findViewById(R.id.controlRoot));
        prefs = getSharedPreferences("openclash_link", MODE_PRIVATE);
        pageFlipper = findViewById(R.id.pageFlipper);
        controlRefresh = findViewById(R.id.controlRefresh);
        controlRefresh.setColorSchemeColors(ThemeManager.accent(this));
        controlRefresh.setProgressBackgroundColorSchemeColor(ThemeManager.surface(this));
        controlRefresh.setOnRefreshListener(() -> {
            if (!isFinishing()) connect();
        });
        controlRefresh.setOnChildScrollUpCallback((parent, child) -> {
            if (pageFlipper == null) return false;
            android.view.View page = pageFlipper.getCurrentView();
            return page != null && page.canScrollVertically(-1);
        });
        tabOverview = findViewById(R.id.tabOverview);
        tabNodes = findViewById(R.id.tabNodes);
        tabAdvanced = findViewById(R.id.tabAdvanced);
        setupPages();

        String id = getIntent().getStringExtra("profile_id");
        profile = ProfileStore.find(this, id);
        if (profile == null) profile = ProfileStore.getActive(this);
        if (profile == null) {
            finish();
            return;
        }
        ProfileStore.setActive(this, profile.id);

        statusText = findViewById(R.id.statusText);
        latencyText = findViewById(R.id.latencyText);
        profileNameTitle = findViewById(R.id.profileNameTitle);
        profileUrlText = findViewById(R.id.profileUrlText);
        enModeSpinner = findViewById(R.id.enModeSpinner);
        chinaSpinner = findViewById(R.id.chinaSpinner);
        dnsSpinner = findViewById(R.id.dnsSpinner);
        snifferCheck = findViewById(R.id.snifferCheck);
        streamCheck = findViewById(R.id.streamCheck);
        notifySwitch = findViewById(R.id.notifySwitch);
        directSwitch = findViewById(R.id.directSwitch);
        leakStatus = findViewById(R.id.leakStatus);
        ipText = findViewById(R.id.ipText);
        dnsText = findViewById(R.id.dnsText);
        webRtcStatus = findViewById(R.id.webrtcStatus);
        stunStatus = findViewById(R.id.stunStatus);
        purityStatus = findViewById(R.id.purityStatus);
        sitesStatus = findViewById(R.id.sitesStatus);
        sitesContainer = findViewById(R.id.sitesContainer);
        findViewById(R.id.siteTestButton).setOnClickListener(v -> runSiteProbes());
        groupsContainer = findViewById(R.id.groupsContainer);
        purityStatus.setOnClickListener(v -> showPuritySources());

        profileNameTitle.setText(profile.name);
        profileUrlText.setText(profile.controllerUrl);
        findViewById(R.id.backButton).setOnClickListener(v -> finish());
        setupSpinners();
        Ui.secondary(findViewById(R.id.modeRule));
        Ui.secondary(findViewById(R.id.modeGlobal));
        Ui.secondary(findViewById(R.id.modeDirect));
        Ui.secondary(findViewById(R.id.scanButton));
        Ui.secondary(findViewById(R.id.refreshButton));
        Ui.secondary(findViewById(R.id.checkButton));
        Ui.secondary(findViewById(R.id.allowButton));
        Ui.secondary(findViewById(R.id.blockButton));
        bindActions();
        setContentVisible(false);
        notifySwitch.setChecked(prefs.getBoolean("notify", false));

        connect();
        if (notifySwitch.isChecked()) {
            requestNotificationPermission();
            startForegroundService(new Intent(this, LinkService.class));
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        leakReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, android.content.Intent intent) {
                if (isFinishing() || isDestroyed()) return;
                String title = intent.getStringExtra("title");
                String text = intent.getStringExtra("text");
                if (leakDialog != null && leakDialog.isShowing()) leakDialog.dismiss();
                leakDialog = LeakAlertDialog.show(ControlActivity.this,
                        title == null ? "检测到网络泄漏" : title,
                        text == null ? "" : text,
                        v -> controlAction("allow", "已允许继续使用"),
                        v -> controlAction("block", "已请求断网"));
            }
        };
        IntentFilter filter = new IntentFilter(LinkService.ACTION_ALERT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(leakReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(leakReceiver, filter);
        }
    }

    @Override
    protected void onStop() {
        if (leakReceiver != null) {
            try { unregisterReceiver(leakReceiver); } catch (Exception ignored) {}
            leakReceiver = null;
        }
        if (leakDialog != null && leakDialog.isShowing()) leakDialog.dismiss();
        leakDialog = null;
        super.onStop();
    }

    private void setupSpinners() {
        setupChoice(enModeSpinner, R.array.en_mode_labels, R.array.en_mode_values, 0, "运行模式", "en_mode");
        setupChoice(chinaSpinner, R.array.china_labels, R.array.china_values, 0, "区域绕过", "china_ip_route");
        setupChoice(dnsSpinner, R.array.dns_labels, R.array.dns_values, 0, "DNS 代理", "dns_proxy");
    }

    private void setupChoice(TextView view, int labelsRes, int valuesRes, int initial,
                             String title, String key) {
        String[] labels = getResources().getStringArray(labelsRes);
        view.setTag(initial);
        view.setText(labels[initial]);
        view.setOnClickListener(v -> {
            int current = view.getTag() instanceof Integer ? (Integer) view.getTag() : 0;
            showChoice(title, labelsRes, current, index -> {
                view.setTag(index);
                view.setText(getResources().getStringArray(labelsRes)[index]);
                if (settingsReady && !suppressSettings) {
                    applyControl(key, getResources().getStringArray(valuesRes)[index], title);
                }
            });
        });
    }

    private void showChoice(String title, int labelsRes, int selected,
                            java.util.function.IntConsumer onPick) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Ui.dp(this, 10), Ui.dp(this, 10),
                Ui.dp(this, 10), Ui.dp(this, 12));
        panel.setBackground(Ui.card(this));
        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextColor(Color.parseColor("#93A1B3"));
        heading.setTextSize(12);
        heading.setPadding(Ui.dp(this, 10), Ui.dp(this, 4),
                Ui.dp(this, 10), Ui.dp(this, 8));
        panel.addView(heading);
        String[] labels = getResources().getStringArray(labelsRes);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView row = new TextView(this);
            row.setText(labels[i]);
            row.setTextSize(16);
            row.setTextColor(Color.parseColor(i == selected ? "#4F8CFF" : "#E8EEF6"));
            row.setPadding(Ui.dp(this, 14), Ui.dp(this, 14),
                    Ui.dp(this, 14), Ui.dp(this, 14));
            row.setOnClickListener(v -> {
                onPick.accept(index);
                dialog.dismiss();
            });
            panel.addView(row);
        }
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(android.view.Gravity.BOTTOM);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.55f;
            window.setAttributes(lp);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
    }

    private void showRunModeBlocked(String label) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        panel.setPadding(dp(18), dp(16), dp(18), dp(10));
        TextView title = new TextView(this);
        title.setText(label + " 暂不可用");
        title.setTextSize(17);
        title.setTextColor(ThemeManager.text(this));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);
        TextView body = new TextView(this);
        body.setText("实测 OpenClash 没有创建 utun，日志为 TUN Interface Start Failed。\n为避免断网，当前只允许增强模式。");
        body.setTextSize(13);
        body.setTextColor(ThemeManager.muted(this));
        body.setPadding(0, dp(8), 0, dp(8));
        panel.addView(body);
        TextView close = new TextView(this);
        close.setText("知道了");
        close.setTextSize(14);
        close.setTextColor(ThemeManager.accent(this));
        close.setPadding(dp(12), dp(12), dp(12), dp(12));
        close.setOnClickListener(v -> dialog.dismiss());
        panel.addView(close);
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(android.view.Gravity.BOTTOM);
        }
        dialog.show();
    }

    private void setupPages() {
        pageFlipper.setDisplayedChild(0);
        tabOverview.setOnClickListener(v -> showPage(0));
        tabNodes.setOnClickListener(v -> showPage(1));
        tabAdvanced.setOnClickListener(v -> showPage(2));
        pageGesture = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }

            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) < 72 || Math.abs(vx) < 220) return false;
                // Never turn a vertical pull/scroll into a page switch.
                if (Math.abs(dx) < Math.abs(dy) * 1.5 || Math.abs(vy) > Math.abs(vx)) return false;
                if (dx < 0) showPage(Math.min(2, currentPage + 1));
                else showPage(Math.max(0, currentPage - 1));
                return true;
            }
        });
        pageFlipper.setOnTouchListener((v, event) -> {
            pageGesture.onTouchEvent(event);
            return false;
        });
        showPage(0);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (pageGesture != null) pageGesture.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    private void showPage(int page) {
        currentPage = Math.max(0, Math.min(2, page));
        pageFlipper.setDisplayedChild(currentPage);
        TextView[] tabs = {tabOverview, tabNodes, tabAdvanced};
        for (int i = 0; i < tabs.length; i++) {
            boolean selected = i == currentPage;
            tabs[i].setTextColor(selected ? Color.WHITE : ThemeManager.muted(this));
            if (selected) {
                tabs[i].setBackgroundResource(R.drawable.bg_segment_selected);
            } else if (ThemeManager.isDark(this)) {
                tabs[i].setBackgroundResource(R.drawable.bg_segment);
            } else {
                tabs[i].setBackground(ThemeManager.lightSecondary(this));
            }
        }
    }

    private void highlightRunMode(String enMode) {
        String mode = enMode == null ? "" : enMode;
        boolean enhanced = mode.equals("fake-ip") || mode.equals("redir-host");
        boolean tun = mode.endsWith("-tun");
        boolean mixed = mode.endsWith("-mix");
        styleRunMode(findViewById(R.id.runEnhanced), enhanced);
        styleRunMode(findViewById(R.id.runTun), tun);
        styleRunMode(findViewById(R.id.runMixed), mixed);
    }

    private void styleRunMode(LinearLayout card, boolean selected) {
        if (card == null) return;
        if (selected) {
            card.setBackgroundResource(R.drawable.bg_segment_selected);
        } else if (ThemeManager.isDark(this)) {
            card.setBackgroundResource(R.drawable.bg_segment);
        } else {
            card.setBackground(ThemeManager.lightSecondary(this));
        }
        for (int i = 0; i < card.getChildCount(); i++) {
            View child = card.getChildAt(i);
            if (child instanceof TextView) {
                TextView tv = (TextView) child;
                if (i == 0) tv.setTextColor(selected ? Color.WHITE : ThemeManager.text(this));
                else tv.setTextColor(selected ? Color.parseColor("#DCE8FF") : ThemeManager.muted(this));
            }
        }
    }

    private void applyRunMode(String mode, String label) {
        if (control == null || !control.isConfigured()) {
            statusText.setText("请先配置 LeakGuard 控制端（8081）");
            return;
        }
        String current = lastEnMode == null ? "" : lastEnMode;
        String target;
        if ("tun".equals(mode)) target = current.startsWith("redir-host") ? "redir-host-tun" : "fake-ip-tun";
        else if ("mixed".equals(mode)) target = current.startsWith("redir-host") ? "redir-host-mix" : "fake-ip-mix";
        else target = current.startsWith("redir-host") ? "redir-host" : "fake-ip";
        if (target.equals(current)) {
            statusText.setText(label + "已在运行");
            return;
        }
        if (directSwitch.isChecked()) {
            statusText.setText("请先退出直连模式再切换运行模式");
            return;
        }
        if ("enhanced".equals(mode)) {
            doApplyRunMode(mode, label);
        } else {
            showRunModeConfirm(mode, label);
        }
    }

    private void showRunModeConfirm(String mode, String label) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        panel.setPadding(dp(18), dp(16), dp(18), dp(10));
        TextView title = new TextView(this);
        title.setText(label + " 会重建代理配置");
        title.setTextSize(17);
        title.setTextColor(ThemeManager.text(this));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);
        TextView body = new TextView(this);
        body.setText("会重启 OpenClash；若 55 秒内 utun 没建立，路由器会自动回滚。\n测试期间网络可能短暂中断。");
        body.setTextSize(13);
        body.setTextColor(ThemeManager.muted(this));
        body.setPadding(0, dp(8), 0, dp(8));
        panel.addView(body);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(android.view.Gravity.END);
        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextSize(14);
        cancel.setTextColor(ThemeManager.muted(this));
        cancel.setPadding(dp(12), dp(12), dp(12), dp(12));
        cancel.setOnClickListener(v -> dialog.dismiss());
        TextView go = new TextView(this);
        go.setText("继续");
        go.setTextSize(14);
        go.setTextColor(ThemeManager.accent(this));
        go.setPadding(dp(12), dp(12), dp(12), dp(12));
        go.setOnClickListener(v -> { dialog.dismiss(); doApplyRunMode(mode, label); });
        actions.addView(cancel);
        actions.addView(go);
        panel.addView(actions);
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(android.view.Gravity.BOTTOM);
        }
        dialog.show();
    }

    private void doApplyRunMode(String mode, String label) {
        setBusy(true, "正在切换到 " + label + "…");
        if ("tun".equals(mode) || "mixed".equals(mode)) {
            showRunModeProgress(mode, label);
        }
        executor.execute(() -> {
            try {
                control.runMode(mode);
                main.postDelayed(() -> {
                    loadControlStatus();
                    if (!"tun".equals(mode) && !"mixed".equals(mode)) {
                        setBusy(false, label + " 已提交，正在重建配置");
                    }
                }, 1800);
            } catch (Exception e) {
                main.post(() -> {
                    dismissRunModeProgress();
                    setBusy(false, label + " 切换失败：" + friendlyError(e));
                });
            }
        });
    }

    private void showRunModeProgress(String mode, String label) {
        dismissRunModeProgress();
        final Dialog dialog = new Dialog(this);
        runModeDialog = dialog;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        int p = dp(18);
        panel.setPadding(p, p, p, p);
        TextView title = new TextView(this);
        title.setText(label + " 启动中");
        title.setTextSize(17);
        title.setTextColor(ThemeManager.text(this));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);
        TextView body = new TextView(this);
        body.setText("正在重建 OpenClash 配置，并等待 utun。");
        body.setTextSize(13);
        body.setTextColor(ThemeManager.muted(this));
        body.setPadding(0, dp(6), 0, dp(6));
        panel.addView(body);
        TextView countdown = new TextView(this);
        countdown.setTextSize(14);
        countdown.setTextColor(ThemeManager.accent(this));
        countdown.setText("自动回滚倒计时  55s");
        panel.addView(countdown);
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(55);
        progress.setProgress(55);
        progress.setProgressDrawable(getDrawable(R.drawable.progress_green));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        lp.topMargin = dp(10);
        panel.addView(progress, lp);
        dialog.setContentView(panel);
        dialog.setCancelable(false);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(android.view.Gravity.BOTTOM);
        }
        dialog.show();
        runModeTimer = new android.os.CountDownTimer(55000, 1000) {
            @Override public void onTick(long remaining) {
                int sec = (int) Math.ceil(remaining / 1000.0);
                countdown.setText("自动回滚倒计时  " + sec + "s");
                progress.setProgress(sec);
            }
            @Override public void onFinish() {
                countdown.setText("等待回滚/确认状态…");
                progress.setProgress(0);
                loadControlStatus();
                setBusy(false, label + " 55 秒窗口结束，正在确认状态");
                dismissRunModeProgress();
            }
        }.start();
    }

    private void dismissRunModeProgress() {
        if (runModeTimer != null) {
            runModeTimer.cancel();
            runModeTimer = null;
        }
        if (runModeDialog != null) {
            try { runModeDialog.dismiss(); } catch (Exception ignored) {}
            runModeDialog = null;
        }
    }

    private String friendlyError(Exception e) {
        String m = e.getMessage();
        if (m == null) return e.getClass().getSimpleName();
        if (m.contains("Software caused connection abort")) return "控制器连接被重置，请重试";
        return m;
    }

    private void bindActions() {
        findViewById(R.id.scanButton).setOnClickListener(v -> startScan());
        findViewById(R.id.refreshButton).setOnClickListener(v -> connect());
        findViewById(R.id.modeRule).setOnClickListener(v -> applyMode("rule"));
        findViewById(R.id.modeGlobal).setOnClickListener(v -> applyMode("global"));
        findViewById(R.id.modeDirect).setOnClickListener(v -> applyMode("direct"));
        findViewById(R.id.runEnhanced).setOnClickListener(v -> applyRunMode("enhanced", "增强模式"));
        findViewById(R.id.runTun).setOnClickListener(v -> applyRunMode("tun", "TUN 模式"));
        findViewById(R.id.runMixed).setOnClickListener(v -> applyRunMode("mixed", "混合模式"));
        findViewById(R.id.directExitButton).setOnClickListener(v -> applyDirect(false));
        findViewById(R.id.directDiagButton).setOnClickListener(v -> diagnoseDirect());
        findViewById(R.id.subscriptionButton).setOnClickListener(v ->
                startActivity(new Intent(this, SubscriptionActivity.class)));
        findViewById(R.id.appSettingsButton).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.vpsConfigButton).setOnClickListener(v ->
                startActivity(new Intent(this, VpsConfigActivity.class)));

        findViewById(R.id.checkButton).setOnClickListener(v -> checkLeak());
        findViewById(R.id.allowButton).setOnClickListener(v -> controlAction("allow", "已允许继续使用"));
        findViewById(R.id.blockButton).setOnClickListener(v -> controlAction("block", "已请求断网"));

        notifySwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.edit().putBoolean("notify", isChecked).apply();
            if (isChecked) {
                requestNotificationPermission();
                startForegroundService(new Intent(this, LinkService.class));
            } else {
                stopService(new Intent(this, LinkService.class));
            }
        });
        directSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!suppressDirect) applyDirect(isChecked);
        });
    }

    private String getSpinnerValue(TextView view, int arrayRes) {
        String[] values = getResources().getStringArray(arrayRes);
        int index = view.getTag() instanceof Integer ? (Integer) view.getTag() : 0;
        return index >= 0 && index < values.length ? values[index] : values[0];
    }

    private void setSpinnerValue(TextView view, int arrayRes, String value) {
        String[] values = getResources().getStringArray(arrayRes);
        String[] labels = getResources().getStringArray(
                arrayRes == R.array.en_mode_values ? R.array.en_mode_labels
                        : arrayRes == R.array.china_values ? R.array.china_labels
                        : R.array.dns_labels);
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) {
                view.setTag(i);
                view.setText(labels[i]);
                return;
            }
        }
    }



    private void connect() {
        clash = new ClashClient(profile.controllerUrl, profile.controllerSecret);
        control = new ControlClient(profile.controlUrl, profile.controlToken);
        settingsReady = false;
        directSwitch.setEnabled(false);
        setBusy(true, "正在获取状态…");
        setContentVisible(false);

        executor.execute(() -> {
            JSONObject status = null;
            if (control.isConfigured()) {
                try {
                    status = control.status();
                } catch (Exception ignored) {
                }
            }
            final JSONObject initialStatus = status;
            boolean direct = status != null
                    && (status.optBoolean("direct", false)
                    || "direct".equals(status.optString("proxy_mode", "")));
            if (direct) {
                main.post(() -> {
                    applyStatusToUi(initialStatus);
                    setBusy(false, "直连模式  未使用代理");
                    showDirectOnly();
                    finishLoading();
                });
                return;
            }

            try {
                JSONObject configs = null;
                JSONObject proxies = null;
                // OpenClash can take several seconds after direct mode is
                // stopped; do not turn that startup window into an error.
                main.post(() -> statusText.setText("正在等待控制器…"));
                for (int attempt = 0; attempt < 12; attempt++) {
                    try {
                        configs = clash.configs();
                        proxies = clash.proxies();
                        break;
                    } catch (Exception e) {
                        if (attempt == 11) throw e;
                        Thread.sleep(1500);
                    }
                }
                if (configs == null || proxies == null) {
                    throw new IllegalStateException("控制器未就绪");
                }
                String mode = initialStatus != null
                        ? initialStatus.optString("proxy_mode", configs.optString("mode", "rule"))
                        : configs.optString("mode", "rule");
                if ("global".equals(mode)) ensureGlobalVps();
                final JSONObject finalProxies = proxies;
                main.post(() -> {
                    setBusy(false, "已连接  模式 " + mode);
                    highlightMode(mode);
                    showModeGroups();
                    finishLoading();
                    renderGroups(finalProxies);
                    if (!scanStarted) {
                        scanStarted = true;
                        startScan();
                    }
                    if (initialStatus != null) applyStatusToUi(initialStatus);
                    else {
                        statusText.setText("已连接控制器  LeakGuard 状态不可用");
                    }
                });
                main.post(() -> ProfileStore.touch(this, profile));
            } catch (Exception e) {
                main.post(() -> {
                    setBusy(false, "连接失败：" + e.getMessage());
                    setContentVisible(false);
                    finishLoading();
                });
            }
        });
    }

    private void finishLoading() {
    }

    private void showModeGroups() {
        findViewById(R.id.modeCard).setVisibility(View.VISIBLE);
        findViewById(R.id.groupsLabel).setVisibility(View.VISIBLE);
        findViewById(R.id.settingsCard).setVisibility(View.GONE);
        findViewById(R.id.leakCard).setVisibility(View.GONE);
    }

    private void showDirectOnly() {
        findViewById(R.id.modeCard).setVisibility(View.GONE);
        findViewById(R.id.settingsCard).setVisibility(View.GONE);
        findViewById(R.id.groupsLabel).setVisibility(View.GONE);
        findViewById(R.id.leakCard).setVisibility(View.GONE);
        findViewById(R.id.runModeCard).setVisibility(View.GONE);
        findViewById(R.id.sitesCard).setVisibility(View.GONE);
        findViewById(R.id.directNotice).setVisibility(View.VISIBLE);
        TextView chip = findViewById(R.id.statusChip);
        chip.setText("直连");
        chip.setTextColor(ThemeManager.text(this));
        groupsContainer.removeAllViews();
    }

    private void setContentVisible(boolean visible) {
        int v = visible ? View.VISIBLE : View.GONE;
        findViewById(R.id.modeCard).setVisibility(v);
        findViewById(R.id.settingsCard).setVisibility(v);
        findViewById(R.id.groupsLabel).setVisibility(v);
        findViewById(R.id.leakCard).setVisibility(v);
        findViewById(R.id.runModeCard).setVisibility(v);
        findViewById(R.id.sitesCard).setVisibility(v);
        findViewById(R.id.directNotice).setVisibility(View.GONE);
    }

    private void setBusy(boolean busy, String text) {
        if (!busy && controlRefresh != null) controlRefresh.setRefreshing(false);
        statusText.setText(text);
        findViewById(R.id.refreshButton).setEnabled(!busy);
        findViewById(R.id.scanButton).setEnabled(!busy);
        findViewById(R.id.modeRule).setEnabled(!busy);
        findViewById(R.id.modeGlobal).setEnabled(!busy);
        findViewById(R.id.modeDirect).setEnabled(!busy);
        findViewById(R.id.runEnhanced).setEnabled(!busy);
        findViewById(R.id.runTun).setEnabled(!busy);
        findViewById(R.id.runMixed).setEnabled(!busy);
        directSwitch.setEnabled(!busy);
    }

    private void renderGroups(JSONObject root) {
        groupsContainer.removeAllViews();
        latencyViews.clear();
        JSONObject proxies = root.optJSONObject("proxies");
        if (proxies == null) {
            groupsContainer.addView(emptyText("没有节点数据"));
            return;
        }
        JSONArray keys = proxies.names();
        if (keys == null) return;
        for (int i = 0; i < keys.length(); i++) {
            JSONObject group = proxies.optJSONObject(keys.optString(i));
            if (group == null) continue;
            String type = group.optString("type", "");
            if (!isGroupType(type)) continue;
            String name = group.optString("name", "");
            JSONArray all = group.optJSONArray("all");
            if (all == null || !hasRealNode(all)) continue;
            groupsContainer.addView(buildGroupView(group, all));
        }
        ThemeManager.applyViewTheme(this, findViewById(R.id.controlRoot));
    }

    private boolean isGroupType(String type) {
        for (String t : GROUP_TYPES) if (t.equals(type)) return true;
        return false;
    }

    private boolean hasRealNode(JSONArray all) {
        for (int i = 0; i < all.length(); i++) {
            if (NodeScanner.isRealNode(all.optString(i, ""))) return true;
        }
        return false;
    }

    private View buildGroupView(JSONObject group, JSONArray all) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card(this));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.topMargin = dp(10);
        card.setLayoutParams(cardParams);

        String groupName = group.optString("name", "");
        String now = group.optString("now", "");
        TextView header = new TextView(this);
        header.setText(groupName + "\n当前 " + (NodeScanner.isRealNode(now) ? now : "未选择")
                + "   选择  ›");
        header.setTextColor(ThemeManager.text(this));
        header.setTextSize(14);
        header.setPadding(dp(2), dp(2), dp(2), dp(2));
        header.setOnClickListener(v -> showGroupSheet(groupName, all, now));
        card.addView(header);
        return card;
    }

    private int latencyColor(Integer d) {
        if (d == null || d <= 0) return ThemeManager.tone(this, Color.parseColor("#C62828"));
        if (d < 200) return ThemeManager.tone(this, Color.parseColor("#35D07F"));
        if (d < 500) return ThemeManager.tone(this, Color.parseColor("#F2B84B"));
        return ThemeManager.tone(this, Color.parseColor("#FF5D5D"));
    }

    private void showGroupSheet(String groupName, JSONArray all, String now) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        panel.setPadding(dp(14), dp(12), dp(14), dp(10));

        TextView title = new TextView(this);
        title.setText(groupName);
        title.setTextColor(Color.parseColor("#E8EEF6"));
        title.setTextSize(18);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);
        TextView sub = new TextView(this);
        sub.setText("当前  " + now);
        sub.setTextColor(Color.parseColor("#93A1B3"));
        sub.setTextSize(12);
        sub.setPadding(0, dp(4), 0, dp(8));
        panel.addView(sub);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < all.length(); i++) {
            String nodeName = all.optString(i, "");
            if (!NodeScanner.isRealNode(nodeName)) continue;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(12), dp(10), dp(12));
            if (nodeName.equals(now)) {
                row.setBackgroundColor(Color.parseColor("#1A2638"));
            }
            TextView name = new TextView(this);
            name.setText(nodeName);
            name.setTextColor(nodeName.equals(now)
                    ? Color.parseColor("#4F8CFF") : Color.parseColor("#E8EEF6"));
            name.setTextSize(14);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            row.addView(name, nameLp);
            TextView latency = new TextView(this);
            Integer d = latencies.get(nodeName);
            latency.setText(d == null ? "--" : (d > 0 ? d + " ms" : "×"));
            latency.setTextColor(latencyColor(d));
            latency.setTextSize(12);
            row.addView(latency);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                if (!nodeName.equals(now)) switchNode(groupName, nodeName);
            });
            list.addView(row);
        }
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height);
            window.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.55f;
            window.setAttributes(lp);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
    }

    private void startScan() {
        if (clash == null || !clash.isConfigured()) {
            statusText.setText("请先连接控制器");
            return;
        }
        latencyText.setText("测速中…（不会自动切换节点）");
        executor.execute(() -> NodeScanner.scan(clash, new NodeScanner.Callback() {
            @Override
            public void onFinished(Map<String, Integer> result) {
                main.post(() -> {
                    latencies.clear();
                    latencies.putAll(result);
                    for (Map.Entry<String, TextView> e : latencyViews.entrySet()) {
                        Integer d = result.get(e.getKey());
                        e.getValue().setText(d == null ? "--" : (d > 0 ? d + "ms" : "×"));
                    }
                    latencyText.setText("测速完成：" + result.size() + " 个节点（仅显示，未切换）");
                });
            }

            @Override
            public void onError(Exception e) {
                main.post(() -> latencyText.setText("测速失败：" + e.getMessage()));
            }
        }));
    }

    private void switchNode(String group, String name) {
        setBusy(true, "切换节点中…");
        executor.execute(() -> {
            try {
                clash.selectProxy(group, name);
                String now = clash.proxyNow(group);
                if (!name.equals(now)) throw new IllegalStateException("确认失败，当前=" + now);
                main.post(() -> {
                    setBusy(false, "已切换到 " + name);
                    Toast.makeText(this, "已切换：" + name, Toast.LENGTH_SHORT).show();
                    connect();
                    startScan();
                });
            } catch (Exception e) {
                main.post(() -> setBusy(false, "切换失败：" + e.getMessage()));
            }
        });
    }

    private void highlightMode(String mode) {
        Button rule = findViewById(R.id.modeRule);
        Button global = findViewById(R.id.modeGlobal);
        Button direct = findViewById(R.id.modeDirect);
        for (Button b : new Button[]{rule, global, direct}) {
            boolean selected = (b == rule && "rule".equals(mode))
                    || (b == global && "global".equals(mode))
                    || (b == direct && "direct".equals(mode));
            if (selected) {
                b.setBackgroundResource(R.drawable.bg_segment_selected);
                b.setTextColor(Color.WHITE);
            } else if (ThemeManager.isDark(this)) {
                b.setBackgroundResource(R.drawable.bg_segment);
                b.setTextColor(Color.parseColor("#E8EEF6"));
            } else {
                b.setBackground(ThemeManager.lightSecondary(this));
                b.setTextColor(ThemeManager.text(this));
            }
        }
    }


    private void diagnoseDirect() {
        Toast.makeText(this, "正在诊断直连 DNS/站点…", Toast.LENGTH_SHORT).show();
        diagnosticsExecutor.execute(() -> {
            String baidu = probeHead("https://www.baidu.com/");
            String whoer = probeHead("https://whoer.net/");
            main.post(() -> showDirectDiag(baidu, whoer));
        });
    }

    private String probeHead(String urlText) {
        long start = System.currentTimeMillis();
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlText);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestMethod("HEAD");
            conn.setRequestProperty("User-Agent", "OpenClash-Link/2.0");
            int code = conn.getResponseCode();
            return "HTTP " + code + " · " + (System.currentTimeMillis() - start) + "ms";
        } catch (Exception e) {
            return "失败 · " + (System.currentTimeMillis() - start) + "ms · "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void showDirectDiag(String baidu, String whoer) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        panel.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 14));
        TextView title = new TextView(this);
        title.setText("直连网络诊断");
        title.setTextSize(18);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ThemeManager.text(this));
        panel.addView(title);
        TextView body = new TextView(this);
        body.setText("百度  " + baidu + "\nwhoer  " + whoer
                + "\n\n直连不经过代理。海外站点超时或 QUIC 报错通常来自运营商/防火墙；国内站点正常即说明本地网络可用。");
        body.setTextSize(13);
        body.setTextColor(ThemeManager.muted(this));
        body.setLineSpacing(Ui.dp(this, 3), 1f);
        body.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        panel.addView(body);
        TextView close = new TextView(this);
        close.setText("关闭");
        close.setTextSize(14);
        close.setTextColor(ThemeManager.accent(this));
        close.setGravity(Gravity.END);
        close.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        close.setOnClickListener(v -> dialog.dismiss());
        panel.addView(close);
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.55f;
            window.setAttributes(lp);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
    }

    private void applyDirect(boolean enable) {
        if (control == null || !control.isConfigured()) {
            suppressDirect = true;
            directSwitch.setChecked(false);
            suppressDirect = false;
            statusText.setText("LeakGuard 控制端未配置，不能切换直连");
            return;
        }
        setBusy(true, enable ? "正在切换直连…" : "正在退出直连…");
        executor.execute(() -> {
            String error = null;
            try {
                // Real direct mode stops OpenClash, so no proxy core is left
                // running. The control endpoint (uhttpd 8081) stays up.
                control.action(enable ? "direct_on" : "direct_off");
                boolean confirmed = false;
                for (int i = 0; i < 35; i++) {
                    try {
                        JSONObject s = control.status();
                        boolean isDirect = s.optBoolean("direct", false);
                        String core = s.optString("core_mode", "");
                        if (enable ? isDirect : (!isDirect && !"stopped".equals(core))) {
                            confirmed = true;
                            break;
                        }
                    } catch (Exception ignored) {
                    }
                    Thread.sleep(1000);
                }
                if (!confirmed) error = "切换已提交，但状态确认超时";
            } catch (Exception e) {
                error = e.getMessage();
            }
            final String finalError = error;
            main.post(() -> {
                setBusy(false, finalError == null
                        ? (enable ? "已进入全局直连" : "已退出全局直连")
                        : "直连切换失败：" + finalError);
                if (finalError == null) {
                    Toast.makeText(this, enable ? "已进入全局直连" : "已退出全局直连", Toast.LENGTH_SHORT).show();
                    connect();
                } else {
                    suppressDirect = true;
                    directSwitch.setChecked(!enable);
                    suppressDirect = false;
                }
            });
        });
    }


    /**
     * Mihomo global mode ignores rules and uses the built-in GLOBAL selector.
     * A persisted GLOBAL selection can still point at the old airport; pin it
     * to the VPS group so STUN/WebRTC and all other traffic use the same exit.
     */
    private String ensureGlobalVps() {
        if (clash == null || !clash.isConfigured()) return "";
        String[] candidates = {"Main-Select", "VPS-Select", "Airport-Select"};
        for (String group : candidates) {
            try {
                clash.selectProxy("GLOBAL", group);
                String now = clash.proxyNow("GLOBAL");
                if (group.equals(now)) {
                    AppLog.log("global", "GLOBAL selected " + group);
                    return "（GLOBAL: " + group + "）";
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    private void applyMode(String mode) {
        if (control == null || !control.isConfigured()) {
            statusText.setText("请先配置 LeakGuard 控制端（8081）");
            return;
        }
        setBusy(true, "切换模式…");
        executor.execute(() -> {
            try {
                control.set("proxy_mode", mode);
                boolean ok = false;
                for (int i = 0; i < 30; i++) {
                    try {
                        JSONObject s = control.status();
                        if (mode.equals(s.optString("proxy_mode"))) {
                            ok = true;
                            break;
                        }
                    } catch (Exception ignored) {
                    }
                    Thread.sleep(1000);
                }
                final boolean confirmed = ok;
                final String globalNote = confirmed && "global".equals(mode) ? ensureGlobalVps() : "";
                main.post(() -> {
                    setBusy(false, confirmed ? "模式已确认：" + mode + globalNote
                            : "模式切换提交，但确认超时");
                    if (confirmed) {
                        Toast.makeText(this, "模式已切换到 " + mode + globalNote, Toast.LENGTH_SHORT).show();
                        connect();
                    }
                });
            } catch (Exception e) {
                main.post(() -> setBusy(false, "模式切换失败：" + e.getMessage()));
            }
        });
    }

    private void applyControl(String key, String value, String label) {
        if (control == null || !control.isConfigured()) {
            statusText.setText("请先配置 LeakGuard 控制端（8081）");
            return;
        }
        setBusy(true, label + " 应用中…");
        executor.execute(() -> {
            try {
                control.set(key, value);
                boolean ok = false;
                for (int i = 0; i < 30; i++) {
                    try {
                        JSONObject s = control.status();
                        if (value.equals(s.optString(key))) {
                            ok = true;
                            break;
                        }
                    } catch (Exception ignored) {
                    }
                    Thread.sleep(1000);
                }
                final boolean confirmed = ok;
                main.post(() -> {
                    setBusy(false, confirmed ? label + " 已确认" : label + " 应用超时");
                    if (confirmed) loadControlStatus();
                });
            } catch (Exception e) {
                main.post(() -> setBusy(false, label + " 失败：" + e.getMessage()));
            }
        });
    }

    private void loadControlStatus() {
        if (control == null || !control.isConfigured()) return;
        executor.execute(() -> {
            try {
                JSONObject s = control.status();
                main.post(() -> applyStatusToUi(s));
            } catch (Exception ignored) {
            }
        });
    }

    private void applyStatusToUi(JSONObject s) {
        String proxyMode = s.optString("proxy_mode", "");
        boolean direct = "direct".equals(proxyMode) || s.optBoolean("direct", false);
        suppressDirect = true;
        directSwitch.setChecked(direct);
        suppressDirect = false;

        if (direct) {
            showDirectOnly();
            statusText.setText("直连模式  未使用代理");
            directSwitch.setEnabled(true);
            return;
        }

        suppressSettings = true;
        lastEnMode = s.optString("en_mode", "");
        lastChina = s.optString("china_ip_route", "0");
        lastDns = s.optString("dns_proxy", "0");
        lastSniffer = "1".equals(s.optString("sniffer", "0"));
        lastStream = "1".equals(s.optString("stream", "0"));
        String en = s.optString("en_mode", "");
        String china = s.optString("china_ip_route", "0");
        String dns = s.optString("dns_proxy", "0");
        String sniffer = s.optString("sniffer", "0");
        String stream = s.optString("stream", "0");
        if (!en.isEmpty()) setSpinnerValue(enModeSpinner, R.array.en_mode_values, en);
        if (!china.isEmpty()) setSpinnerValue(chinaSpinner, R.array.china_values, china);
        if (!dns.isEmpty()) setSpinnerValue(dnsSpinner, R.array.dns_values, dns);
        boolean oldSuppress = suppressSettings;
        suppressSettings = true;
        snifferCheck.setChecked("1".equals(sniffer));
        streamCheck.setChecked("1".equals(stream));
        suppressSettings = oldSuppress;
        suppressSettings = false;

        findViewById(R.id.modeCard).setVisibility(View.VISIBLE);
        findViewById(R.id.settingsCard).setVisibility(View.VISIBLE);
        findViewById(R.id.groupsLabel).setVisibility(View.VISIBLE);
        findViewById(R.id.leakCard).setVisibility(View.VISIBLE);
        findViewById(R.id.runModeCard).setVisibility(View.VISIBLE);
        findViewById(R.id.sitesCard).setVisibility(View.VISIBLE);
        findViewById(R.id.directNotice).setVisibility(View.GONE);
        highlightRunMode(s.optString("en_mode", ""));
        settingsReady = true;
        directSwitch.setEnabled(true);

        if (!proxyMode.isEmpty()) highlightMode(proxyMode);
        String state = s.optString("leak_state", "未配置");
        boolean dryRun = s.optBoolean("dry_run", false);
        TextView chip = findViewById(R.id.statusChip);
        boolean chipMismatch = s.optBoolean("mismatch", false)
                || (!countryCode(s.optString("egress_loc", "")).isEmpty()
                && !countryCode(s.optString("dns_geo", "")).isEmpty()
                && !countryCode(s.optString("egress_loc", "")).equals(countryCode(s.optString("dns_geo", ""))));
        if ("BLOCKED".equalsIgnoreCase(state)) {
            chip.setText("已断开");
            chip.setTextColor(ThemeManager.tone(this, Color.parseColor("#C62828")));
        } else if (chipMismatch) {
            chip.setText("不一致");
            chip.setTextColor(ThemeManager.tone(this, Color.parseColor("#A15C00")));
        } else if ("OK".equalsIgnoreCase(state) || "ALLOWED".equalsIgnoreCase(state)) {
            chip.setText("正常");
            chip.setTextColor(ThemeManager.tone(this, Color.parseColor("#0B8457")));
        } else {
            chip.setText("检测中");
            chip.setTextColor(ThemeManager.muted(this));
        }
        boolean mismatch = s.optBoolean("mismatch", false);
        String ipValue = s.optString("egress_ip", "");
        String locValue = s.optString("egress_loc", "");
        String dnsValue = s.optString("dns_geo", "");
        String dnsIpValue = s.optString("dns_ip", "");
        String ipCountry = countryCode(locValue);
        String dnsCountry = countryCode(dnsValue);
        if (!ipCountry.isEmpty() && !dnsCountry.isEmpty() && !ipCountry.equals(dnsCountry)) {
            mismatch = true;
        }
        if (mismatch && !"BLOCKED".equalsIgnoreCase(state)) {
            leakStatus.setText("基础状态：不一致" + (dryRun ? "  DRY-RUN" : ""));
        } else if ("OK".equalsIgnoreCase(state) || "ALLOWED".equalsIgnoreCase(state)) {
            leakStatus.setText("基础状态：IP/DNS 一致" + (dryRun ? "  DRY-RUN" : ""));
        } else {
            leakStatus.setText("状态：" + state + (dryRun ? "  DRY-RUN" : ""));
        }
        boolean showLeakActions = mismatch || "BLOCKED".equalsIgnoreCase(state)
                || "LEAK".equalsIgnoreCase(state) || "MISMATCH".equalsIgnoreCase(state);
        findViewById(R.id.allowButton).setVisibility(showLeakActions ? View.VISIBLE : View.GONE);
        findViewById(R.id.blockButton).setVisibility(showLeakActions ? View.VISIBLE : View.GONE);
        if (mismatch) {
            leakStatus.setTextColor(ThemeManager.tone(this, Color.parseColor("#F2B84B")));
        } else if ("OK".equalsIgnoreCase(state) || "ALLOWED".equalsIgnoreCase(state)) {
            leakStatus.setTextColor(ThemeManager.tone(this, Color.parseColor("#35D07F")));
        } else if ("LEAK".equalsIgnoreCase(state) || "MISMATCH".equalsIgnoreCase(state)
                || "SUSPECT".equalsIgnoreCase(state)) {
            leakStatus.setTextColor(ThemeManager.tone(this, Color.parseColor("#F2B84B")));
        } else if ("BLOCKED".equalsIgnoreCase(state)) {
            leakStatus.setTextColor(ThemeManager.tone(this, Color.parseColor("#FF5D5D")));
        } else {
            leakStatus.setTextColor(ThemeManager.text(this));
        }
        lastIpDisplay = "IP: " + (ipValue.isEmpty() ? "—" : ipValue + "  " + locValue);
        lastDnsDisplay = "DNS: " + (dnsValue.isEmpty() ? "—" : dnsValue + (dnsIpValue.isEmpty() ? "" : "  " + dnsIpValue));
        ipText.setText(lastIpDisplay);
        dnsText.setText(lastDnsDisplay);
    }

    private String countryCode(String value) {
        if (value == null) return "";
        String v = value.toUpperCase(java.util.Locale.US);
        if (v.contains("HONG KONG") || v.contains("香港")) return "HK";
        if (v.contains("TAIWAN") || v.contains("台湾")) return "TW";
        if (v.contains("SINGAPORE") || v.contains("新加坡")) return "SG";
        if (v.contains("CHINA") || v.contains("中国")) return "CN";
        if (v.contains("JAPAN") || v.contains("日本")) return "JP";
        if (v.contains("UNITED STATES") || v.contains("美国")) return "US";
        if (v.contains("KOREA") || v.contains("韩国")) return "KR";
        if (v.contains("GERMANY") || v.contains("德国")) return "DE";
        if (v.contains("UNITED KINGDOM") || v.contains("英国")) return "GB";
        return "";
    }

    private void startLocalDiagnostics(String egressIp) {
        webRtcStatus.setText("WebRTC: 检测中…");
        webRtcStatus.setTextColor(ThemeManager.muted(this));
        stunStatus.setText("STUN: 检测中…");
        stunStatus.setTextColor(ThemeManager.muted(this));
        purityStatus.setText("IP 纯净度: 检测中…");
        purityStatus.setTextColor(ThemeManager.muted(this));
        sitesStatus.setText("正在检测 GitHub / Google / YouTube / HuggingFace…");
        sitesContainer.removeAllViews();
        main.postDelayed(() -> {
            if (sitesStatus.getText().toString().startsWith("正在检测")) {
                sitesStatus.setText("站点检测超时，请稍后重试");
            }
        }, 15000);
        final String ip = egressIp == null ? "" : egressIp;
        WebRtcProbe.run(this, (ips, error) -> {
            if (error != null) {
                webRtcStatus.setText("WebRTC: 不可用");
                return;
            }
            String leak = "";
            for (String candidate : ips) {
                if (!candidate.equals(ip)) { leak = candidate; break; }
            }
            if (ips.isEmpty()) webRtcStatus.setText("WebRTC: 未获取候选");
            else if (!leak.isEmpty()) {
                webRtcStatus.setText("WebRTC: 泄漏 " + leak);
                webRtcStatus.setTextColor(ThemeManager.tone(this, Color.parseColor("#FF5D5D")));
                NoticeBar.show(ControlActivity.this, "检测到 WebRTC 泄漏：" + leak);
            } else {
                webRtcStatus.setText("WebRTC: 与出口一致");
                webRtcStatus.setTextColor(ThemeManager.tone(this, Color.parseColor("#35D07F")));
            }
        });
        StunProbe.run(diagnosticsExecutor, (mapped, server, error) -> main.post(() -> {
            if (mapped == null) {
                stunStatus.setText("STUN: 不可用");
            } else if (!ip.isEmpty() && !mapped.equals(ip)) {
                stunStatus.setText("STUN: 泄漏 " + mapped);
                stunStatus.setTextColor(ThemeManager.tone(this, Color.parseColor("#FF5D5D")));
                NoticeBar.show(ControlActivity.this, "检测到 STUN 泄漏：" + mapped);
            } else {
                stunStatus.setText("STUN: 与出口一致");
                stunStatus.setTextColor(ThemeManager.tone(this, Color.parseColor("#35D07F")));
            }
        }));
        diagnosticsExecutor.execute(() -> {
            java.util.List<IpIntel.Source> sources = IpIntel.run(diagnosticsExecutor, ip);
            main.post(() -> {
                puritySources.clear();
                puritySources.addAll(sources);
                int bad = 0;
                for (IpIntel.Source source : sources) if (source.bad) bad++;
                purityStatus.setText("IP 纯净度: " + sources.size() + " 个来源"
                        + (bad > 0 ? "  " + bad + " 个命中" : "  未命中") + "  点击查看");
                purityStatus.setTextColor(bad > 0
                        ? ThemeManager.tone(this, Color.parseColor("#F2B84B")) : ThemeManager.muted(this));
                if (bad > 0) NoticeBar.show(ControlActivity.this, "IP 纯净度有 " + bad + " 个命中，点击查看");
            });
        });
        runSiteProbes();
    }

    private void runSiteProbes() {
        if (!siteInFlight.compareAndSet(false, true)) return;
        sitesStatus.setText("正在检测 GitHub / Google / YouTube / HuggingFace…");
        sitesStatus.setTextColor(ThemeManager.muted(this));
        sitesContainer.removeAllViews();
        diagnosticsExecutor.execute(() -> {
            java.util.List<SiteProbe.Result> sites = SiteProbe.run(diagnosticsExecutor);
            main.post(() -> {
                siteInFlight.set(false);
                sitesContainer.removeAllViews();
                int ok = 0;
                for (SiteProbe.Result r : sites) {
                    if (r.code > 0) ok++;
                    TextView row = new TextView(this);
                    row.setText(r.name + "   " + (r.code > 0 ? r.ms + " ms" : "失败")
                            + (r.error == null ? "" : "  " + r.error));
                    row.setTextSize(12);
                    row.setTextColor(r.code > 0 ? ThemeManager.text(this) : ThemeManager.tone(this, Color.parseColor("#C62828")));
                    row.setPadding(0, dp(5), 0, dp(5));
                    sitesContainer.addView(row);
                }
                sitesStatus.setText(ok + "/" + sites.size() + " 个站点可达");
            });
        });
    }

    private void showPuritySources() {
        if (puritySources.isEmpty()) {
            statusText.setText("尚未完成 IP 纯净度检测");
            return;
        }
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        panel.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView title = new TextView(this);
        title.setText("IP 纯净度来源");
        title.setTextSize(17);
        title.setTextColor(ThemeManager.text(this));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);
        ScrollView scroll = new ScrollView(this);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        for (IpIntel.Source source : puritySources) {
            TextView row = new TextView(this);
            row.setText(source.name + "  " + source.status + "  " + source.ms + " ms\n" + source.detail);
            row.setTextSize(12);
            row.setTextColor(source.bad ? Color.parseColor("#C62828") : ThemeManager.muted(this));
            row.setPadding(0, dp(7), 0, dp(7));
            rows.addView(row);
        }
        scroll.addView(rows);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.65f));
            window.setGravity(android.view.Gravity.BOTTOM);
        }
        dialog.show();
    }

    private void checkLeak() {
        if (control == null || !control.isConfigured()) {
            statusText.setText("请先配置 LeakGuard 控制端（8081）");
            return;
        }
        if (!checkInFlight.compareAndSet(false, true)) return;
        TextView checkButton = findViewById(R.id.checkButton);
        checkButton.setEnabled(false);
        checkButton.setText("检测中…");
        statusText.setText("检测中…");
        executor.execute(() -> {
            try {
                JSONObject j = control.check();
                main.post(() -> {
                    statusText.setText("检测完成");
                    String ip = j.optString("ip", "");
                    String loc = j.optString("loc", "");
                    String dns = j.optString("dns_txt", "");
                    String dnsIp = j.optString("dns_google", "");
                    if (!ip.isEmpty()) lastIpDisplay = "IP: " + ip + "  " + loc;
                    if (!dns.isEmpty()) lastDnsDisplay = "DNS: " + dns + "  " + dnsIp;
                    ipText.setText(lastIpDisplay);
                    dnsText.setText(lastDnsDisplay);
                    checkInFlight.set(false);
                    checkButton.setEnabled(true);
                    checkButton.setText("检测");
                    loadControlStatus();
                    startLocalDiagnostics(ip);
                });
            } catch (Exception e) {
                main.post(() -> {
                    statusText.setText("检测失败：" + e.getMessage());
                    checkInFlight.set(false);
                    checkButton.setEnabled(true);
                    checkButton.setText("检测");
                });
            }
        });
    }

    private void controlAction(String action, String label) {
        if (control == null || !control.isConfigured()) {
            statusText.setText("请先配置 LeakGuard 控制端（8081）");
            return;
        }
        statusText.setText(label);
        executor.execute(() -> {
            try {
                control.action(action);
                main.post(() -> {
                    statusText.setText(label + " 已请求");
                    loadControlStatus();
                });
            } catch (Exception e) {
                main.post(() -> statusText.setText(label + " 失败：" + e.getMessage()));
            }
        });
    }

    private TextView emptyText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(ThemeManager.muted(this));
        tv.setPadding(dp(8), dp(12), dp(8), dp(12));
        return tv;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(12));
        return d;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 10);
        }
    }

    private static class SimpleItemSelected implements android.widget.AdapterView.OnItemSelectedListener {
        interface OnSelected { void onSelected(int position); }
        private final OnSelected selected;
        SimpleItemSelected(OnSelected selected) { this.selected = selected; }
        @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
            selected.onSelected(position);
        }
        @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String id = intent.getStringExtra("profile_id");
        Profile next = id == null ? null : ProfileStore.find(this, id);
        if (next == null) next = ProfileStore.getActive(this);
        if (next == null || (profile != null && next.id.equals(profile.id))) return;
        profile = next;
        ProfileStore.setActive(this, next.id);
        profileNameTitle.setText(next.name);
        profileUrlText.setText(next.controllerUrl);
        scanStarted = false;
        latencies.clear();
        groupsContainer.removeAllViews();
        connect();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        diagnosticsExecutor.shutdownNow();
        dismissRunModeProgress();
        super.onDestroy();
    }
}
