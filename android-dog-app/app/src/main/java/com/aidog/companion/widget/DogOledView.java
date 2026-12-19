package com.aidog.companion.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.aidog.companion.logic.DogProtocol;

/**
 * 1.3 寸 SH1106 OLED 机器小狗虚拟表情屏 + 四角呼吸灯仿真组件。
 * 实时响应动作与灯光模式，让硬件组装前也能直观看到小狗的情绪和灯光变化。
 */
public class DogOledView extends View {

    private final Paint shellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eyePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ledPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF shellRect = new RectF();
    private final RectF screenRect = new RectF();
    private final RectF tmpRect = new RectF();

    private String expression = DogProtocol.EXPR_HAPPY;
    private String ledMode = "breathe_on";
    private String statusCaption = "待命中 · 站立";
    private float animPhase = 0f;
    private ValueAnimator animator;

    public DogOledView(Context context) {
        super(context);
        init();
    }

    public DogOledView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public DogOledView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        shellPaint.setColor(Color.parseColor("#FFFFFF"));
        shellPaint.setStyle(Paint.Style.FILL);

        screenPaint.setColor(Color.parseColor("#0D1720"));
        screenPaint.setStyle(Paint.Style.FILL);

        glowPaint.setColor(Color.parseColor("#38BDF8"));
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(6f);

        eyePaint.setColor(Color.parseColor("#67E8F9"));
        eyePaint.setStyle(Paint.Style.STROKE);
        eyePaint.setStrokeCap(Paint.Cap.ROUND);
        eyePaint.setStrokeJoin(Paint.Join.ROUND);

        ledPaint.setStyle(Paint.Style.FILL);

        subTextPaint.setColor(Color.parseColor("#7DD3FC"));
        subTextPaint.setTextAlign(Paint.Align.CENTER);
        subTextPaint.setTextSize(28f);

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(2400);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            animPhase = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animator != null && !animator.isStarted()) {
            animator.start();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
        }
        super.onDetachedFromWindow();
    }

    public void setDogVisual(String expression, String ledMode, String caption) {
        this.expression = expression == null ? DogProtocol.EXPR_HAPPY : expression;
        this.ledMode = ledMode == null ? "off" : ledMode;
        this.statusCaption = caption == null ? "" : caption;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float pad = Math.min(w, h) * 0.06f;
        shellRect.set(pad, pad, w - pad, h - pad);
        float corner = Math.min(w, h) * 0.18f;

        // 白色 3D 打印头部轮廓
        shellPaint.setShadowLayer(12f, 0f, 6f, Color.parseColor("#220F172A"));
        canvas.drawRoundRect(shellRect, corner, corner, shellPaint);

        // 黑色 1.3 寸 OLED 屏幕区
        float bezel = Math.min(w, h) * 0.11f;
        screenRect.set(shellRect.left + bezel, shellRect.top + bezel * 0.85f,
                shellRect.right - bezel, shellRect.bottom - bezel * 0.85f);
        canvas.drawRoundRect(screenRect, corner * 0.65f, corner * 0.65f, screenPaint);

        // 4 角呼吸灯模拟
        drawCornerLeds(canvas, shellRect);

        // 表情绘制
        float cx = screenRect.centerX();
        float cy = screenRect.centerY() - screenRect.height() * 0.05f;
        float sw = screenRect.width();
        float sh = screenRect.height();

        float pulse = (float) Math.sin(animPhase * Math.PI * 2.0);
        float bounceY = DogProtocol.EXPR_JUMP.equals(expression) ? -Math.abs(pulse) * sh * 0.12f
                : DogProtocol.EXPR_WALK.equals(expression) ? pulse * sh * 0.04f : 0f;
        float swayX = DogProtocol.EXPR_LOVE.equals(expression) ? pulse * sw * 0.05f : 0f;

        boolean blink = animPhase > 0.92f && !DogProtocol.EXPR_SLEEP.equals(expression);
        float stroke = Math.max(6f, sh * 0.065f);
        eyePaint.setStrokeWidth(stroke);

        float eyeOffsetX = sw * 0.22f;
        float eyeR = Math.min(sw, sh) * 0.14f;

        if (DogProtocol.EXPR_BATTERY.equals(expression)) {
            drawBatteryIcon(canvas, cx, cy, sw * 0.36f, sh * 0.32f);
        } else if (DogProtocol.EXPR_SLEEP.equals(expression)) {
            eyePaint.setStyle(Paint.Style.STROKE);
            drawArcEye(canvas, cx - eyeOffsetX, cy, eyeR, 15, 150);
            drawArcEye(canvas, cx + eyeOffsetX, cy, eyeR, 15, 150);
            // 小嘴巴 + zZz
            drawArcEye(canvas, cx, cy + eyeR * 0.9f, eyeR * 0.45f, 15, 150);
            subTextPaint.setTextSize(sh * 0.14f);
            canvas.drawText("zZz", cx + sw * 0.30f, cy - sh * 0.18f + pulse * 4f, subTextPaint);
        } else if (DogProtocol.EXPR_PROUD.equals(expression) || DogProtocol.EXPR_LOVE.equals(expression)) {
            eyePaint.setStyle(Paint.Style.STROKE);
            drawArcEye(canvas, cx - eyeOffsetX + swayX, cy + bounceY, eyeR, 195, 150);
            drawArcEye(canvas, cx + eyeOffsetX + swayX, cy + bounceY, eyeR, 195, 150);
            drawArcEye(canvas, cx + swayX, cy + bounceY + eyeR * 0.65f, eyeR * 0.55f, 15, 150);
        } else if (DogProtocol.EXPR_STRETCH.equals(expression)) {
            eyePaint.setStyle(Paint.Style.STROKE);
            canvas.drawLine(cx - eyeOffsetX - eyeR * 0.6f, cy - eyeR * 0.3f, cx - eyeOffsetX + eyeR * 0.6f, cy + eyeR * 0.2f, eyePaint);
            canvas.drawLine(cx - eyeOffsetX - eyeR * 0.6f, cy + eyeR * 0.4f, cx - eyeOffsetX + eyeR * 0.6f, cy + eyeR * 0.2f, eyePaint);
            canvas.drawLine(cx + eyeOffsetX + eyeR * 0.6f, cy - eyeR * 0.3f, cx + eyeOffsetX - eyeR * 0.6f, cy + eyeR * 0.2f, eyePaint);
            canvas.drawLine(cx + eyeOffsetX + eyeR * 0.6f, cy + eyeR * 0.4f, cx + eyeOffsetX - eyeR * 0.6f, cy + eyeR * 0.2f, eyePaint);
            drawArcEye(canvas, cx, cy + eyeR * 0.85f, eyeR * 0.45f, 0, 180);
        } else {
            if (blink) {
                eyePaint.setStyle(Paint.Style.STROKE);
                canvas.drawLine(cx - eyeOffsetX - eyeR * 0.7f, cy + bounceY, cx - eyeOffsetX + eyeR * 0.7f, cy + bounceY, eyePaint);
                canvas.drawLine(cx + eyeOffsetX - eyeR * 0.7f, cy + bounceY, cx + eyeOffsetX + eyeR * 0.7f, cy + bounceY, eyePaint);
            } else {
                eyePaint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx - eyeOffsetX + swayX, cy + bounceY, eyeR * 0.68f, eyePaint);
                canvas.drawCircle(cx + eyeOffsetX + swayX, cy + bounceY, eyeR * 0.68f, eyePaint);
            }
            eyePaint.setStyle(Paint.Style.STROKE);
            drawArcEye(canvas, cx + swayX, cy + bounceY + eyeR * 0.75f, eyeR * 0.48f, 15, 150);
        }

        // 底部 OLED 状态字
        if (statusCaption != null && !statusCaption.isEmpty()) {
            subTextPaint.setTextSize(Math.max(22f, sh * 0.115f));
            canvas.drawText(statusCaption, cx, screenRect.bottom - sh * 0.09f, subTextPaint);
        }
    }

    private void drawArcEye(Canvas canvas, float cx, float cy, float r, float startAngle, float sweepAngle) {
        tmpRect.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(tmpRect, startAngle, sweepAngle, false, eyePaint);
    }

    private void drawBatteryIcon(Canvas canvas, float cx, float cy, float bw, float bh) {
        eyePaint.setStyle(Paint.Style.STROKE);
        tmpRect.set(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f - 10f, cy + bh / 2f);
        canvas.drawRoundRect(tmpRect, 12f, 12f, eyePaint);
        eyePaint.setStyle(Paint.Style.FILL);
        canvas.drawRect(cx + bw / 2f - 8f, cy - bh * 0.22f, cx + bw / 2f + 6f, cy + bh * 0.22f, eyePaint);
        float fillW = (bw - 28f) * 0.82f;
        canvas.drawRoundRect(new RectF(cx - bw / 2f + 10f, cy - bh / 2f + 10f,
                cx - bw / 2f + 10f + fillW, cy + bh / 2f - 10f), 6f, 6f, eyePaint);
    }

    private void drawCornerLeds(Canvas canvas, RectF box) {
        int alpha = 0;
        if ("on".equals(ledMode)) {
            alpha = 235;
        } else if ("breathe_on".equals(ledMode)) {
            float wave = (float) (0.5 + 0.5 * Math.sin(animPhase * Math.PI * 2.0));
            alpha = (int) (60 + 185 * wave);
        }
        if (alpha <= 0) return;

        ledPaint.setColor(Color.argb(alpha, 52, 211, 153));
        float inset = Math.min(box.width(), box.height()) * 0.065f;
        float r = Math.max(6f, inset * 0.42f);
        canvas.drawCircle(box.left + inset, box.top + inset, r, ledPaint);
        canvas.drawCircle(box.right - inset, box.top + inset, r, ledPaint);
        canvas.drawCircle(box.left + inset, box.bottom - inset, r, ledPaint);
        canvas.drawCircle(box.right - inset, box.bottom - inset, r, ledPaint);
    }
}
