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
    private final RectF clipRect = new RectF();
    private final ArgbEvaluator argb = new ArgbEvaluator();
    private final float density;
    private int color = 0xFFFF2C55;
    private int fromColor;
    private int toColor;
    private ValueAnimator anim;
    private boolean hasTarget = false;
    private float radiusDp = 22f;
    private float outsetDp = 0f;

    /** 让描边整体往外扩，卡片里的文字可以贴边而不会被描边压住。 */
    public void setOutsetDp(float v) {
        outsetDp = v;
        invalidate();
    }

    public void setRadiusDp(float r) {
        radiusDp = r;
        invalidate();
    }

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
    /** 隐藏焦点框（选中行滚出屏幕时用）。 */
    public void hide() {
        if (anim != null) anim.cancel();
        hasTarget = false;
        invalidate();
    }

    /** 只在行本身区域里描边：ListView 行会被裁到列表可视区，直接画会把框画到标题栏上。 */
    public void setClip(RectF clip) {
        if (clip == null) clipRect.setEmpty();
        else clipRect.set(clip);
        invalidate();
    }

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
        float cx = l + card.getWidth() / 2f;
        float cy = t + card.getHeight() / 2f;
        float sw = card.getWidth() * card.getScaleX();
        float sh = card.getHeight() * card.getScaleY();
        float r = cx + sw / 2f;
        float b = cy + sh / 2f;
        l = cx - sw / 2f;
        t = cy - sh / 2f;
        float out = dp(outsetDp);
        l -= out;
        t -= out;
        r += out;
        b += out;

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
        int saved = 0;
        if (!clipRect.isEmpty()) {
            saved = canvas.save();
            canvas.clipRect(clipRect);
        }
        float radius = dp(radiusDp);
        glowPaint.setStrokeWidth(dp(8));
        glowPaint.setColor((color & 0x00FFFFFF) | 0x33000000);
        canvas.drawRoundRect(rect, radius, radius, glowPaint);
        borderPaint.setStrokeWidth(dp(2));
        borderPaint.setColor(color);
        canvas.drawRoundRect(rect, radius, radius, borderPaint);
        if (saved != 0) canvas.restoreToCount(saved);
    }
}
