package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.graphics.Color;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ProfileEditActivity extends Activity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Profile profile;
    private EditText name;
    private EditText controllerUrl;
    private EditText controllerSecret;
    private EditText controlUrl;
    private EditText controlToken;
    private TextView error;
    private Button testSave;
    private FeedbackBar feedbackBar;
    private boolean busy = false;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeManager.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile_edit);
        Ui.applyInsets(this, findViewById(R.id.editScroll));
        ThemeManager.applyViewTheme(this, findViewById(R.id.editRoot));

        String id = getIntent().getStringExtra("profile_id");
        profile = id == null ? null : ProfileStore.find(this, id);
        boolean editing = profile != null;
        if (!editing) profile = new Profile();

        TextView title = findViewById(R.id.editTitle);
        title.setText(editing ? "编辑设备" : "添加设备");
        name = findViewById(R.id.profileName);
        controllerUrl = findViewById(R.id.profileControllerUrl);
        controllerSecret = findViewById(R.id.profileControllerSecret);
        controlUrl = findViewById(R.id.profileControlUrl);
        controlToken = findViewById(R.id.profileControlToken);
        error = findViewById(R.id.editError);
        testSave = findViewById(R.id.testSaveButton);
        feedbackBar = findViewById(R.id.feedbackBar);
        Ui.primary(testSave);

        name.setText(profile.name);
        controllerUrl.setText(profile.controllerUrl.isEmpty() ? "http://192.168.1.1:9090" : profile.controllerUrl);
        controllerSecret.setText(profile.controllerSecret);
        controlUrl.setText(profile.controlUrl);
        controlToken.setText(profile.controlToken);

        findViewById(R.id.backButton).setOnClickListener(v -> finish());
        findViewById(R.id.cancelButton).setOnClickListener(v -> finish());
        testSave.setOnClickListener(v -> testAndSave());
    }

    private void testAndSave() {
        if (busy) {
            Toast.makeText(this, "正在验证中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        hideError();
        final String n = name.getText().toString().trim();
        final String cUrl = normalize(controllerUrl.getText().toString());
        final String cSecret = controllerSecret.getText().toString().trim();
        String lUrl = normalize(controlUrl.getText().toString());
        controllerUrl.setText(cUrl);
        if (!lUrl.isEmpty()) controlUrl.setText(lUrl);
        final String lToken = controlToken.getText().toString().trim();
        if (n.isEmpty() || cUrl.isEmpty() || cSecret.isEmpty() || lToken.isEmpty()) {
            showError("名称、控制器 URL、API Secret、LeakGuard Token 都必须填写。");
            return;
        }
        if (lUrl.isEmpty()) {
            lUrl = ControlClient.deriveFromController(cUrl);
            controlUrl.setText(lUrl);
        }
        final String finalLUrl = lUrl;
        if (finalLUrl.isEmpty()) {
            showError("LeakGuard 控制 URL 无法推导，请手动填写。");
            return;
        }
        setBusy(true);
        executor.execute(() -> {
            String errorMessage = null;
            try {
                new ClashClient(cUrl, cSecret).configs();
            } catch (Exception e) {
                errorMessage = "控制器验证失败：" + readable(e);
            }
            if (errorMessage == null) {
                try {
                    new ControlClient(finalLUrl, lToken).status();
                } catch (Exception e) {
                    errorMessage = "LeakGuard 验证失败：" + readable(e);
                }
            }
            final String message = errorMessage;
            runOnUiThread(() -> {
                setBusy(false);
                if (message != null) {
                    showError(message);
                    return;
                }
                profile.name = n;
                profile.controllerUrl = cUrl;
                profile.controllerSecret = cSecret;
                profile.controlUrl = finalLUrl;
                profile.controlToken = lToken;
                ProfileStore.upsert(this, profile);
                Toast.makeText(this, "设备已保存：" + n, Toast.LENGTH_SHORT).show();
                setResult(RESULT_OK);
                finish();
            });
        });
    }

    private static String normalize(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return s;
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://" + s;
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private String readable(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) return e.getClass().getSimpleName();
        return m.length() > 220 ? m.substring(0, 220) : m;
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        testSave.setEnabled(!busy);
        testSave.setText(busy ? "验证中…" : "测试并保存");
        if (busy) {
            feedbackBar.showRunning("正在验证控制器与 LeakGuard 控制端…");
        }
    }

    private void showError(String text) {
        error.setText(text);
        error.setVisibility(View.VISIBLE);
        feedbackBar.showFailure(text);
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void hideError() {
        error.setVisibility(View.GONE);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
