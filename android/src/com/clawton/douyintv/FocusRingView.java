package com.clawton.douyintv;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * 首页共享焦点框：在卡片之间平滑移动/缩放，避免每张卡各自跳变。
 */
public class FocusRingView extends View {
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF fromRect = new RectF();
    private final RectF toRect = new RectF();
    private final ArgbEvaluator argb = new ArgbEvaluator();
    private final float density;
    private int color = 0xFFFF2C55;
    private int fromColor;
    private int toColor;
    private ValueAnimator anim;
    private boolean hasTarget = false;

    public FocusRingView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        setFocusable(false);
        setClickable(false);
        setWillNotDraw(false);
        glowPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStyle(Paint.Style.STROKE);
    }

    private float dp(float v) {
        return v * density;
    }

    /** 把焦点框平滑移到 card 的位置；首次定位不播动画。 */
    public void focusOn(final View card, final int accent, final boolean animate) {
        if (card == null) return;
        if (card.getWidth() <= 0 || card.getHeight() <= 0) {
            card.postDelayed(new Runnable() {
                public void run() {
                    focusOn(card, accent, false);
                }
            }, 120);
            return;
        }
        int[] c = new int[2];
        int[] self = new int[2];
        card.getLocationInWindow(c);
        getLocationInWindow(self);
        float l = c[0] - self[0];
        float t = c[1] - self[1];
        float r = l + card.getWidth();
        float b = t + card.getHeight();

        if (animate && hasTarget) {
            fromRect.set(rect);
            toRect.set(l, t, r, b);
            fromColor = color;
            toColor = accent;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(190);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator a) {
                    float f = (Float) a.getAnimatedValue();
                    rect.left = fromRect.left + (toRect.left - fromRect.left) * f;
                    rect.top = fromRect.top + (toRect.top - fromRect.top) * f;
                    rect.right = fromRect.right + (toRect.right - fromRect.right) * f;
                    rect.bottom = fromRect.bottom + (toRect.bottom - fromRect.bottom) * f;
                    color = (Integer) argb.evaluate(f, fromColor, toColor);
                    invalidate();
                }
            });
            anim.start();
        } else {
            if (anim != null) anim.cancel();
            rect.set(l, t, r, b);
            color = accent;
            hasTarget = true;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!hasTarget) return;
        float radius = dp(22);
        glowPaint.setStrokeWidth(dp(8));
        glowPaint.setColor((color & 0x00FFFFFF) | 0x33000000);
        canvas.drawRoundRect(rect, radius, radius, glowPaint);
        borderPaint.setStrokeWidth(dp(2));
        borderPaint.setColor(color);
        canvas.drawRoundRect(rect, radius, radius, borderPaint);
    }
}
