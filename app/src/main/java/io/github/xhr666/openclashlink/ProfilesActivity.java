package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ProfilesActivity extends Activity {
    private static final int REQ_EDIT = 1;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Profile> profiles = new ArrayList<>();
    private LinearLayout container;
    private TextView emptyText;
    private SwipeRefreshLayout refreshLayout;
    private int generation = 0;
    private int probePending = 0;
    private boolean hasLoaded = false;
    private BroadcastReceiver leakReceiver;
    private Dialog leakDialog;
    private FeedbackBar feedbackBar;
    private final java.util.concurrent.atomic.AtomicBoolean controlInFlight =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeManager.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profiles);
        Ui.applyInsets(this, findViewById(R.id.profilesRoot));
        ThemeManager.applyViewTheme(this, findViewById(R.id.profilesRoot));
        container = findViewById(R.id.profilesContainer);
        emptyText = findViewById(R.id.emptyText);
        refreshLayout = findViewById(R.id.profilesRefresh);
        feedbackBar = findViewById(R.id.feedbackBar);
        refreshLayout.setColorSchemeColors(ThemeManager.accent(this));
        refreshLayout.setProgressBackgroundColorSchemeColor(ThemeManager.surface(this));
        refreshLayout.setProgressViewOffset(false, Ui.dp(this, 12), Ui.dp(this, 72));
        refreshLayout.setOnRefreshListener(() -> refresh(false));
        Ui.primary(findViewById(R.id.addProfileButton));
        findViewById(R.id.addProfileButton).setOnClickListener(v -> openEdit(null));
        findViewById(R.id.settingsButton).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh(!hasLoaded);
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
                Profile p = ProfileStore.getActive(ProfilesActivity.this);
                if (p == null) return;
                if (leakDialog != null && leakDialog.isShowing()) leakDialog.dismiss();
                leakDialog = LeakAlertDialog.show(ProfilesActivity.this,
                        title == null ? "检测到网络泄漏" : title,
                        text == null ? "" : text,
                        v -> runControl(p, "allow"),
                        v -> runControl(p, "block"));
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

    private void runControl(Profile p, String action) {
        if (!controlInFlight.compareAndSet(false, true)) {
            Toast.makeText(this, "正在发送操作，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        String label = "allow".equals(action) ? "允许继续使用" : "请求断网";
        feedbackBar.showRunning("正在发送：" + label + "…");
        executor.execute(() -> {
            try {
                new ControlClient(p.controlUrl, p.controlToken).action(action);
                String message = "allow".equals(action) ? "已允许继续使用" : "已请求断网";
                main.post(() -> {
                    controlInFlight.set(false);
                    feedbackBar.showSuccess(message);
                    Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                String message = "操作失败：" + (e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage());
                main.post(() -> {
                    controlInFlight.set(false);
                    feedbackBar.showFailure(message);
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void openEdit(String profileId) {
        Intent i = new Intent(this, ProfileEditActivity.class);
        if (profileId != null) i.putExtra("profile_id", profileId);
        startActivityForResult(i, REQ_EDIT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EDIT && resultCode == RESULT_OK) refresh(false);
    }

    private void refresh() {
        refresh(true);
    }

    private void refresh(boolean showSkeleton) {
        profiles.clear();
        profiles.addAll(ProfileStore.load(this));
        container.removeAllViews();
        emptyText.setVisibility(profiles.isEmpty() ? View.VISIBLE : View.GONE);
        if (showSkeleton || !hasLoaded) {
            refreshLayout.setRefreshing(true);
        }
        if (!profiles.isEmpty()) {
            feedbackBar.showRunning("正在检测设备状态…");
        } else {
            feedbackBar.clear();
        }
        final int gen = ++generation;
        probePending = profiles.size();
        if (probePending == 0) finishLoading();
        for (Profile p : profiles) {
            View card = buildCard(p, gen);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(this, 12);
            container.addView(card, lp);
            probe(p, card, gen);
        }
        ThemeManager.applyViewTheme(this, findViewById(R.id.profilesRoot));
        hasLoaded = true;
    }

    private void finishLoading() {
        refreshLayout.setRefreshing(false);
        if (!profiles.isEmpty() && !controlInFlight.get()) {
            feedbackBar.showSuccess("设备状态已刷新：" + profiles.size() + " 台");
        }
    }

    private void probeDone() {
        probePending--;
        if (probePending <= 0) finishLoading();
    }

    private View buildCard(Profile p, int gen) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 15), Ui.dp(this, 12), Ui.dp(this, 14));
        card.setBackground(Ui.card(this));
        card.setClickable(true);
        card.setOnClickListener(v -> openControl(p));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setOrientation(LinearLayout.HORIZONTAL);

        TextView name = new TextView(this);
        name.setText(p.name);
        name.setTextColor(Color.parseColor("#E8EEF6"));
        name.setTextSize(18);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setSingleLine(true);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        top.addView(name, nameLp);

        ImageView more = new ImageView(this);
        more.setImageResource(R.drawable.ic_more);
        more.setColorFilter(ThemeManager.muted(this));
        more.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        more.setContentDescription("更多");
        LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40));
        more.setOnClickListener(v -> showMenu(more, p));
        top.addView(more, moreLp);

        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextColor(Color.parseColor("#93A1B3"));
        arrow.setTextSize(28);
        arrow.setGravity(Gravity.CENTER);
        arrow.setPadding(Ui.dp(this, 6), 0, 0, 0);
        top.addView(arrow);

        card.addView(top);

        TextView url = new TextView(this);
        url.setText(p.controllerUrl);
        url.setTextColor(Color.parseColor("#93A1B3"));
        url.setTextSize(12);
        url.setSingleLine(true);
        url.setPadding(0, Ui.dp(this, 6), 0, 0);
        card.addView(url);

        TextView status = new TextView(this);
        status.setText("●  检测中…");
        status.setTextColor(Color.parseColor("#5B6B7D"));
        status.setTextSize(12);
        status.setTag("status");
        status.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(status);
        return card;
    }

    private void showMenu(View anchor, Profile p) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Ui.dp(this, 8), Ui.dp(this, 8),
                Ui.dp(this, 8), Ui.dp(this, 10));
        panel.setBackground(Ui.card(this));
        panel.addView(menuRow("编辑", v -> {
            dialog.dismiss();
            openEdit(p.id);
        }));
        panel.addView(menuRow("删除", v -> {
            dialog.dismiss();
            confirmDelete(p);
        }));
        panel.addView(menuRow("取消", v -> dialog.dismiss()));
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.55f;
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            window.setAttributes(lp);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
    }

    private TextView menuRow(String text, View.OnClickListener click) {
        TextView row = new TextView(this);
        row.setText(text);
        row.setTextColor(ThemeManager.text(this));
        row.setTextSize(16);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 15),
                Ui.dp(this, 14), Ui.dp(this, 15));
        row.setOnClickListener(click);
        return row;
    }

    private void confirmDelete(Profile p) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Ui.dp(this, 20), Ui.dp(this, 18),
                Ui.dp(this, 20), Ui.dp(this, 14));
        panel.setBackground(Ui.card(this));
        TextView title = new TextView(this);
        title.setText("删除设备");
        title.setTextColor(Color.parseColor("#E8EEF6"));
        title.setTextSize(18);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);
        TextView body = new TextView(this);
        body.setText("删除「" + p.name + "」？不会修改路由器配置。");
        body.setTextColor(Color.parseColor("#93A1B3"));
        body.setTextSize(14);
        body.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        panel.addView(body);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.END);
        TextView cancel = menuRow("取消", v -> dialog.dismiss());
        TextView delete = menuRow("删除", v -> {
            dialog.dismiss();
            String name = p.name;
            ProfileStore.delete(this, p.id);
            refresh();
            NoticeBar.show(this, "已删除设备：" + name);
            Toast.makeText(this, "已删除设备：" + name, Toast.LENGTH_SHORT).show();
        });
        delete.setTextColor(Color.parseColor("#FF6B6B"));
        buttons.addView(cancel);
        buttons.addView(delete);
        panel.addView(buttons);
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private void openControl(Profile p) {
        ProfileStore.setActive(this, p.id);
        startActivity(new Intent(this, ControlActivity.class)
                .putExtra("profile_id", p.id));
    }

    private void probe(Profile p, View card, int gen) {
        final TextView status = card.findViewWithTag("status");
        if (status == null) return;
        executor.execute(() -> {
            boolean reachable = false;
            boolean direct = false;
            boolean controlOk = false;
            String state = "未响应  点进去重试";
            int color = Color.parseColor("#5B6B7D");
            try {
                JSONObject s = new ControlClient(p.controlUrl, p.controlToken).status();
                controlOk = true;
                direct = s.optBoolean("direct", false)
                        || "direct".equals(s.optString("proxy_mode", ""));
                if (direct) {
                    reachable = true;
                    state = "直连模式  可达";
                }
            } catch (Exception ignored) {
            }
            if (!direct) {
                for (int attempt = 0; attempt < 2 && !reachable; attempt++) {
                    try {
                        new ClashClient(p.controllerUrl, p.controllerSecret).configs();
                        reachable = true;
                    } catch (Exception ignored) {
                        try {
                            Thread.sleep(350);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
                if (reachable) {
                    state = "可达";
                } else if (controlOk) {
                    state = "控制端可达  控制器未响应";
                    color = Color.parseColor("#F2B84B");
                }
            }
            if (reachable) color = Color.parseColor("#35D07F");
            final String finalState = state;
            final int finalColor = color;
            main.post(() -> {
                if (gen != generation) return;
                status.setText("●  " + finalState + "\n最近连接  " + lastSeen(p.lastConnected));
                status.setTextColor(finalColor);
                probeDone();
            });
        });
    }

    private String lastSeen(long millis) {
        if (millis <= 0) return "尚未连接";
        long delta = Math.max(0, System.currentTimeMillis() - millis);
        long min = delta / 60000;
        if (min < 1) return "刚刚";
        if (min < 60) return min + " 分钟前";
        long hour = min / 60;
        if (hour < 24) return hour + " 小时前";
        long day = hour / 24;
        return day + " 天前";
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
