package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ProfilesActivity extends Activity {
    private static final int REQ_EDIT = 1;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Profile> profiles = new ArrayList<>();
    private LinearLayout container;
    private TextView emptyText;
    private int generation = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profiles);
        Ui.applyInsets(this, findViewById(R.id.profilesScroll));
        container = findViewById(R.id.profilesContainer);
        emptyText = findViewById(R.id.emptyText);
        Ui.primary(findViewById(R.id.addProfileButton));
        findViewById(R.id.addProfileButton).setOnClickListener(v -> openEdit(null));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void openEdit(String profileId) {
        Intent i = new Intent(this, ProfileEditActivity.class);
        if (profileId != null) i.putExtra("profile_id", profileId);
        startActivityForResult(i, REQ_EDIT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EDIT && resultCode == RESULT_OK) refresh();
    }

    private void refresh() {
        profiles.clear();
        profiles.addAll(ProfileStore.load(this));
        container.removeAllViews();
        emptyText.setVisibility(profiles.isEmpty() ? View.VISIBLE : View.GONE);
        final int gen = ++generation;
        for (Profile p : profiles) {
            View card = buildCard(p, gen);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(this, 12);
            container.addView(card, lp);
            probe(p, card, gen);
        }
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

        TextView more = new TextView(this);
        more.setText("⋮");
        more.setTextColor(Color.parseColor("#93A1B3"));
        more.setTextSize(24);
        more.setGravity(Gravity.CENTER);
        more.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 4), 0);
        more.setOnClickListener(v -> showMenu(more, p));
        top.addView(more);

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
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("编辑");
        menu.getMenu().add("删除");
        menu.setOnMenuItemClickListener(item -> {
            if ("编辑".contentEquals(item.getTitle())) {
                openEdit(p.id);
            } else {
                confirmDelete(p);
            }
            return true;
        });
        menu.show();
    }

    private void confirmDelete(Profile p) {
        new AlertDialog.Builder(this)
                .setTitle("删除设备")
                .setMessage("删除「" + p.name + "」？不会修改路由器配置。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    ProfileStore.delete(this, p.id);
                    refresh();
                })
                .show();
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
            // Do not let a single transient timeout turn a working device into
            // "unreachable"; retry once before publishing the result.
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
            final boolean ok = reachable;
            main.post(() -> {
                if (gen != generation) return;
                String state = ok ? "可达" : "未响应 · 点进去重试";
                int color = ok ? Color.parseColor("#35D07F") : Color.parseColor("#5B6B7D");
                status.setText("●  " + state + " · 最近连接：" + lastSeen(p.lastConnected));
                status.setTextColor(color);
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
