package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CircularProgressDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;

// The switch over the picture of the player: the song or its clip.
@SuppressLint("ViewConstructor")
final class PlumaMusicClipSwitch extends View {
    static final int WIDTH = 104, HEIGHT = 32;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable song, clip;
    private final CircularProgressDrawable waiting;
    private final int ink, inverse;
    private final Utilities.Callback<Boolean> onChange;
    private boolean on, busy;
    private float place;
    private ValueAnimator animator;

    PlumaMusicClipSwitch(Context context, int ink, int inverse, Utilities.Callback<Boolean> onChange) {
        super(context);
        this.ink = ink;
        this.inverse = inverse;
        this.onChange = onChange;
        song = context.getResources().getDrawable(R.drawable.msg_voice_headphones).mutate();
        clip = context.getResources().getDrawable(R.drawable.msg_video).mutate();
        waiting = new CircularProgressDrawable(dp(15), dp(2), Theme.multAlpha(ink, 0.8f));
        waiting.setCallback(this);
        describe();
    }

    private void describe() {
        setContentDescription(LocaleController.getString(on ? R.string.PlumaMusicClip : R.string.PlumaMusicSong));
    }

    // busy: the clip is being fetched, the song plays meanwhile.
    void set(boolean on, boolean busy, boolean animated) {
        if (this.busy != busy) {
            this.busy = busy;
            invalidate();
        }
        if (this.on == on) {
            return;
        }
        this.on = on;
        describe();
        if (animator != null) {
            animator.cancel();
        }
        if (!animated) {
            place = on ? 1 : 0;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(place, on ? 1 : 0);
        animator.setDuration(320);
        animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        animator.addUpdateListener(a -> {
            place = (Float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(dp(WIDTH), dp(HEIGHT));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float w = getWidth(), h = getHeight(), r = h / 2, half = w / 2, gap = dp(2);
        paint.setColor(Theme.multAlpha(ink, 0.13f));
        canvas.drawRoundRect(0, 0, w, h, r, r, paint);
        paint.setColor(Theme.multAlpha(ink, 0.92f));
        final float left = place * half;
        canvas.drawRoundRect(left + gap, gap, left + half - gap, h - gap, r - gap, r - gap, paint);
        icon(canvas, song, half / 2, 1 - place);
        if (busy && !on) {
            final int x = (int) (half * 1.5f), y = (int) (h / 2);
            waiting.setBounds(x - dp(9), y - dp(9), x + dp(9), y + dp(9));
            waiting.draw(canvas);
            invalidate();
        } else {
            icon(canvas, clip, half * 1.5f, place);
        }
    }

    private void icon(Canvas canvas, Drawable icon, float x, float chosen) {
        final int side = dp(20), top = (getHeight() - side) / 2, left = (int) (x - side / 2f);
        icon.setColorFilter(new PorterDuffColorFilter(ColorUtils.blendARGB(Theme.multAlpha(ink, 0.7f), inverse, chosen), PorterDuff.Mode.SRC_IN));
        icon.setBounds(left, top, left + side, top + side);
        icon.draw(canvas);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            final boolean wanted = event.getX() > getWidth() / 2f;
            if (wanted != on || busy) {
                onChange.run(wanted);
            }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        onChange.run(!on);
        return super.performClick();
    }
}
