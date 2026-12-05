package io.github.xhr666.openclashlink;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Lightweight, dependency-free skeleton with a restrained 2s shimmer. */
public class SkeletonView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float phase = 0f;
    private ValueAnimator animator;
    private int cardColor = Color.parseColor("#111821");
    private int hiColor = Color.parseColor("#1B2531");

    public SkeletonView(Context context) {
        this(context, null);
    }

    public SkeletonView(Context context, AttributeSet attrs) {
        super(context, attrs);
        if (!ThemeManager.isDark(context)) {
            cardColor = Color.parseColor("#E7EDF4");
            hiColor = Color.parseColor("#F5F8FC");
        }
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void ensureAnimator() {
        if (animator != null) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(2000);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getVisibility() == VISIBLE) start();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) start();
        else stop();
    }

    public void start() {
        ensureAnimator();
        if (animator != null && !animator.isStarted()) animator.start();
    }

    public void stop() {
        if (animator != null) animator.cancel();
        animator = null;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = dp(20);
        float right = getWidth() - dp(20);
        if (right <= left) return;
        float top = dp(116);
        float cardH = dp(104);
        float gap = dp(12);
        float radius = dp(18);
        for (int i = 0; i < 4 && top + cardH < getHeight(); i++) {
            rect.set(left, top, right, top + cardH);
            paint.setShader(null);
            paint.setColor(cardColor);
            canvas.drawRoundRect(rect, radius, radius, paint);

            float sweep = getWidth() * 0.9f;
            float x = left - sweep + phase * (right - left + sweep * 2);
            paint.setShader(new LinearGradient(x - sweep / 2, 0, x + sweep / 2, 0,
                    new int[]{cardColor, hiColor, cardColor},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(rect, radius, radius, paint);
            paint.setShader(null);

            float lineTop = top + dp(22);
            paint.setColor(Color.parseColor("#26313D"));
            canvas.drawRoundRect(left + dp(16), lineTop, left + dp(150), lineTop + dp(9),
                    dp(4), dp(4), paint);
            canvas.drawRoundRect(left + dp(16), lineTop + dp(20), left + dp(220),
                    lineTop + dp(27), dp(3), dp(3), paint);

            top += cardH + gap;
        }
    }
}
