package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.TextPaint;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.Components.CubicBezierInterpolator;

// What a double tap on the picture of the player shows: a wave from the finger over that half, three
// arrows that light up one after another, and how far it has gone; more taps add to it.
@SuppressLint("ViewConstructor")
final class PlumaMusicSkip extends View {
    static final int SECONDS = 5;
    private static final long WAVE_MS = 520, SHOWN_MS = 780, GONE_MS = 240;

    private final Paint half = new Paint(Paint.ANTI_ALIAS_FLAG), wave = new Paint(Paint.ANTI_ALIAS_FLAG), arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path area = new Path(), triangle = new Path();
    private boolean forward;
    private int seconds;
    private String label = "";
    private float x, y, spread, shown, pulse = 1;
    private ValueAnimator waveAnimator, shownAnimator;
    private final Runnable leave = () -> fade(0);

    PlumaMusicSkip(Context context) {
        super(context);
        half.setColor(0xff000000);
        wave.setColor(0xffffffff);
        arrow.setColor(0xffffffff);
        arrow.setPathEffect(new CornerPathEffect(dpf2(2.5f)));
        text.setColor(0xffffffff);
        text.setTypeface(AndroidUtilities.bold());
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(dp(16));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void show(boolean forward, float x, float y) {
        seconds = shown > 0 && this.forward == forward ? seconds + SECONDS : SECONDS;
        this.forward = forward;
        this.x = x;
        this.y = y;
        label = (forward ? "+" : "\u2212") + seconds;
        if (waveAnimator != null) {
            waveAnimator.cancel();
        }
        waveAnimator = ValueAnimator.ofFloat(0, 1);
        waveAnimator.setDuration(WAVE_MS);
        waveAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        waveAnimator.addUpdateListener(animator -> {
            spread = (Float) animator.getAnimatedValue();
            pulse = animator.getAnimatedFraction();
            invalidate();
        });
        waveAnimator.start();
        fade(1);
        removeCallbacks(leave);
        postDelayed(leave, SHOWN_MS);
    }

    private void fade(float to) {
        if (shownAnimator != null) {
            shownAnimator.cancel();
        }
        shownAnimator = ValueAnimator.ofFloat(shown, to);
        shownAnimator.setDuration(to == 0 ? GONE_MS : 120);
        shownAnimator.addUpdateListener(animator -> {
            shown = (Float) animator.getAnimatedValue();
            invalidate();
        });
        shownAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (to == 0 && shown == 0) {
                    seconds = 0;
                }
            }
        });
        shownAnimator.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (shown <= 0) {
            return;
        }
        final float w = getWidth(), h = getHeight(), side = Math.max(w, h);
        // The half of the picture, with a round edge towards its middle.
        area.rewind();
        final float r = side * 1.1f, center = forward ? w * 0.6f + r : w * 0.4f - r;
        area.addCircle(center, h / 2, r, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(area);
        half.setAlpha((int) (0x52 * shown));
        canvas.drawRect(0, 0, w, h, half);
        wave.setAlpha((int) (0x46 * shown * (1 - spread * 0.55f)));
        canvas.drawCircle(x, y, dp(20) + side * 0.75f * spread, wave);
        canvas.restore();

        final float middle = forward ? w * 0.8f : w * 0.2f, a = dpf2(11), gap = dpf2(13.5f);
        final float top = h / 2 - dp(18);
        for (int i = 0; i < 3; i++) {
            // One after another, in the way of the jump.
            final float turn = Math.max(0, Math.min(1, pulse * 2.6f - i * 0.45f));
            final float light = 0.35f + 0.65f * (float) Math.sin(Math.PI * Math.min(1, turn)) + 0.3f * (turn >= 1 ? 1 : 0);
            arrow.setAlpha((int) (255 * shown * Math.min(1, light)));
            final float left = middle + (i - 1) * gap * (forward ? 1 : -1) + (forward ? 1 : -1) * dp(3) * (1 - turn);
            triangle.rewind();
            if (forward) {
                triangle.moveTo(left - a / 2, top - a * 0.62f);
                triangle.lineTo(left + a / 2, top);
                triangle.lineTo(left - a / 2, top + a * 0.62f);
            } else {
                triangle.moveTo(left + a / 2, top - a * 0.62f);
                triangle.lineTo(left - a / 2, top);
                triangle.lineTo(left + a / 2, top + a * 0.62f);
            }
            triangle.close();
            canvas.drawPath(triangle, arrow);
        }
        text.setAlpha((int) (255 * shown));
        final float bump = 1 + 0.12f * (float) Math.sin(Math.PI * Math.min(1, pulse * 2));
        canvas.save();
        canvas.scale(bump, bump, middle, h / 2 + dp(12));
        canvas.drawText(label, middle, h / 2 + dp(16), text);
        canvas.restore();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(leave);
        if (shownAnimator != null) {
            shownAnimator.cancel();
        }
        shown = 0;
        seconds = 0;
    }
}
