package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;

import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.CubicBezierInterpolator;

// The player's line, and that of a timecode: thin at rest, thicker under a finger, and moved by as
// much as the finger moves, not to where it lands, so that a second is easy to hit.
@SuppressLint("ViewConstructor")
final class PlumaMusicLine extends View {
    interface Listener {
        // last: the finger has left the line.
        void onMove(float value, boolean last);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AnimatedFloat thickness = new AnimatedFloat(this, 0, 220, CubicBezierInterpolator.EASE_OUT_QUINT);
    private final float thin;
    private final Listener listener;
    private final int slop;
    private int color;
    private float value;
    private float buffered;
    private float startX, startValue;
    private boolean pressed, dragging;

    // thin is the line's height at rest, in dp.
    PlumaMusicLine(Context context, float thin, Listener listener) {
        super(context);
        this.thin = thin;
        this.listener = listener;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setFocusable(true);
    }

    void setColor(int color) {
        this.color = color;
        invalidate();
    }

    // Nothing moves the line while a finger holds it.
    void setValue(float value) {
        if (!pressed && this.value != value) {
            this.value = value;
            invalidate();
        }
    }

    void setBuffered(float buffered) {
        if (this.buffered != buffered) {
            this.buffered = buffered;
            invalidate();
        }
    }

    float getValue() {
        return value;
    }

    boolean isDragging() {
        return pressed;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float height = dpf2(thin) * (1 + thickness.set(pressed ? 1 : 0)), top = (getHeight() - height) / 2f, r = height / 2;
        paint.setColor(Theme.multAlpha(color, 0.22f));
        canvas.drawRoundRect(0, top, getWidth(), top + height, r, r, paint);
        final boolean rtl = LocaleController.isRTL;
        if (buffered > value) {
            paint.setColor(Theme.multAlpha(color, 0.14f));
            part(canvas, buffered, top, height, r, rtl);
        }
        paint.setColor(Theme.multAlpha(color, pressed ? 1 : 0.85f));
        part(canvas, value, top, height, r, rtl);
    }

    private void part(Canvas canvas, float part, float top, float height, float r, boolean rtl) {
        final float width = getWidth() * Math.max(0, Math.min(1, part));
        canvas.save();
        if (rtl) {
            canvas.clipRect(getWidth() - width, top, getWidth(), top + height);
        } else {
            canvas.clipRect(0, top, width, top + height);
        }
        canvas.drawRoundRect(0, top, getWidth(), top + height, r, r, paint);
        canvas.restore();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = true;
                dragging = false;
                startX = event.getX();
                startValue = value;
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.abs(event.getX() - startX) > slop / 2f) {
                    dragging = true;
                    startX += Math.signum(event.getX() - startX) * slop / 2f; // the first event may come from afar
                }
                if (dragging) {
                    move(dragged(event), false);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                if (dragging) {
                    // The finger leaves the line where it was last, which the last movement may not have told.
                    move(event.getActionMasked() == MotionEvent.ACTION_UP ? dragged(event) : value, true);
                } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    // A tap goes to its place.
                    final float place = event.getX() / Math.max(1, getWidth());
                    move(LocaleController.isRTL ? 1 - place : place, true);
                }
                invalidate();
                return true;
            default:
                return false;
        }
    }

    private float dragged(MotionEvent event) {
        return startValue + (LocaleController.isRTL ? startX - event.getX() : event.getX() - startX) / Math.max(1, getWidth());
    }

    private void move(float to, boolean last) {
        final float now = Math.max(0, Math.min(1, to));
        if (now != value || last) {
            value = now;
            invalidate();
            listener.onMove(value, last);
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.SeekBar");
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override
    public boolean performAccessibilityAction(int action, android.os.Bundle arguments) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
            move(value + (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 0.05f : -0.05f), true);
            return true;
        }
        return super.performAccessibilityAction(action, arguments);
    }
}
