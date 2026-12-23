package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.animation.OvershootInterpolator;

import org.telegram.ui.Components.CubicBezierInterpolator;

// Whether a track is on the device, and how far it is on its way: an arrow over a tray; a ring that
// fills around a square that stops it; a full disc with a tick that is drawn as the last byte comes.
final class PlumaMusicDownloadSign extends Drawable {
    private static final long CHANGE_MS = 260, TICK_MS = 320;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), cut = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final OvershootInterpolator spring = new OvershootInterpolator(2.4f);
    private final int side;
    private int alpha = 255, color;
    private PlumaMusicDownloads.State state = PlumaMusicDownloads.State.NONE, before = PlumaMusicDownloads.State.NONE;
    private long changedAt;
    private float progress, drawn;

    PlumaMusicDownloadSign(int side, int color) {
        this.side = side;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        cut.setStyle(Paint.Style.STROKE);
        cut.setStrokeCap(Paint.Cap.ROUND);
        cut.setStrokeJoin(Paint.Join.ROUND);
        cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        setColor(color);
    }

    void setColor(int color) {
        this.color = color;
        invalidateSelf();
    }

    void set(PlumaMusicDownloads.State state, float progress, boolean animated) {
        final PlumaMusicDownloads.State to = state == PlumaMusicDownloads.State.WAITING ? PlumaMusicDownloads.State.LOADING
                : state == PlumaMusicDownloads.State.FAILED ? PlumaMusicDownloads.State.NONE : state;
        if (this.state != to) {
            before = this.state;
            this.state = to;
            changedAt = animated ? SystemClock.uptimeMillis() : 0;
            if (to == PlumaMusicDownloads.State.LOADING) {
                drawn = 0;
            }
        }
        this.progress = progress;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        final float x = getBounds().exactCenterX(), y = getBounds().exactCenterY(), s = dp(side);
        final long now = SystemClock.uptimeMillis();
        final float t = changedAt == 0 ? 1 : Math.min(1, (now - changedAt) / (float) CHANGE_MS);
        canvas.saveLayer(x - s, y - s, x + s, y + s, null);
        if (t < 1) {
            sign(canvas, before, x, y, s, 1 - CubicBezierInterpolator.EASE_OUT.getInterpolation(t), 1, now);
        }
        sign(canvas, state, x, y, s, Math.min(1, t * 1.6f), spring.getInterpolation(t), now);
        canvas.restore();
        if (t < 1 || state == PlumaMusicDownloads.State.LOADING || state == PlumaMusicDownloads.State.DONE && changedAt != 0 && now - changedAt < TICK_MS + 200) {
            invalidateSelf();
        }
    }

    private int with(float part) {
        return (int) (alpha * part) << 24 | color & 0xffffff;
    }

    private void sign(Canvas canvas, PlumaMusicDownloads.State state, float x, float y, float s, float shown, float scale, long now) {
        final float opaque = shown * (color >>> 24) / 255f, k = 0.6f + 0.4f * scale;
        canvas.save();
        canvas.scale(k, k, x, y);
        line.setStrokeWidth(dpf2(2));
        switch (state) {
            case LOADING: {
                drawn += (progress - drawn) * 0.14f;
                final float r = s * 0.42f;
                rect.set(x - r, y - r, x + r, y + r);
                line.setColor(with(opaque * 0.28f));
                canvas.drawCircle(x, y, r, line);
                line.setColor(with(opaque));
                // Until the first bytes come it only turns.
                final float turn = now % 1400 / 1400f * 360;
                canvas.drawArc(rect, turn - 90, Math.max(24, 360 * drawn), false, line);
                final float q = s * 0.115f;
                fill.setColor(with(opaque));
                canvas.drawRoundRect(x - q, y - q, x + q, y + q, dpf2(1.5f), dpf2(1.5f), fill);
                break;
            }
            case DONE: {
                fill.setColor(with(opaque));
                canvas.drawCircle(x, y, s * 0.45f, fill);
                final float t = changedAt == 0 ? 1 : Math.max(0, Math.min(1, (now - changedAt - 120) / (float) TICK_MS));
                final float drawnPart = CubicBezierInterpolator.EASE_OUT.getInterpolation(t);
                final float ax = x - s * 0.19f, ay = y + s * 0.02f, bx = x - s * 0.05f, by = y + s * 0.16f, cx = x + s * 0.2f, cy = y - s * 0.13f;
                path.rewind();
                path.moveTo(ax, ay);
                final float first = Math.min(1, drawnPart / 0.38f), second = Math.max(0, (drawnPart - 0.38f) / 0.62f);
                path.lineTo(ax + (bx - ax) * first, ay + (by - ay) * first);
                if (second > 0) {
                    path.lineTo(bx + (cx - bx) * second, by + (cy - by) * second);
                }
                cut.setStrokeWidth(dpf2(2.2f));
                if (drawnPart > 0) {
                    canvas.drawPath(path, cut);
                }
                break;
            }
            default: {
                line.setColor(with(opaque));
                final float top = y - s * 0.36f, tip = y + s * 0.14f, head = s * 0.17f, base = y + s * 0.36f;
                path.rewind();
                path.moveTo(x, top);
                path.lineTo(x, tip);
                path.moveTo(x - head, tip - head);
                path.lineTo(x, tip);
                path.lineTo(x + head, tip - head);
                path.moveTo(x - s * 0.32f, base - s * 0.14f);
                path.lineTo(x - s * 0.32f, base - s * 0.05f);
                path.quadTo(x - s * 0.32f, base, x - s * 0.27f, base);
                path.lineTo(x + s * 0.27f, base);
                path.quadTo(x + s * 0.32f, base, x + s * 0.32f, base - s * 0.05f);
                path.lineTo(x + s * 0.32f, base - s * 0.14f);
                canvas.drawPath(path, line);
            }
        }
        canvas.restore();
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public int getIntrinsicWidth() {
        return dp(side);
    }

    @Override
    public int getIntrinsicHeight() {
        return dp(side);
    }
}
