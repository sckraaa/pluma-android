package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

import org.telegram.ui.Components.CubicBezierInterpolator;

// The signs of the player's screen the app has only small: play and pause that turn into each
// other, next, previous, and the endless queue; and those of the two pages of the section. side is the size of the sign, in dp.
final class PlumaMusicGlyph extends Drawable {
    enum Kind { PLAY, NEXT, PREVIOUS, ENDLESS, DOWNLOADED, HOME, LIBRARY }

    private static final long MORPH_MS = 180;

    private final Kind kind;
    private final int side;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    // 0 is play, 1 is pause.
    private float pause;
    private boolean paused = true;
    private long changedAt;

    PlumaMusicGlyph(Kind kind, int side, int color) {
        this.kind = kind;
        this.side = side;
        paint.setColor(color);
        if (kind == Kind.ENDLESS || kind == Kind.HOME || kind == Kind.LIBRARY) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dpf2(kind == Kind.ENDLESS ? 2 : 1.8f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        } else if (kind != Kind.DOWNLOADED) {
            paint.setPathEffect(new CornerPathEffect(dpf2(side / 12f)));
        }
    }

    void setColor(int color) {
        paint.setColor(color);
        invalidateSelf();
    }

    void setPlaying(boolean playing, boolean animated) {
        if (paused == !playing) {
            return;
        }
        paused = !playing;
        changedAt = animated ? android.os.SystemClock.uptimeMillis() : 0;
        if (!animated) {
            pause = playing ? 1 : 0;
        }
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        final float s = dp(side), x = getBounds().exactCenterX() - s / 2, y = getBounds().exactCenterY() - s / 2;
        path.rewind();
        switch (kind) {
            case PLAY:
                drawPlay(canvas, x, y, s);
                return;
            case NEXT:
                triangle(x + s * 0.08f, y + s * 0.16f, s * 0.42f, s * 0.68f, true);
                triangle(x + s * 0.5f, y + s * 0.16f, s * 0.42f, s * 0.68f, true);
                break;
            case DOWNLOADED: {
                // A disc with an arrow cut out of it.
                path.setFillType(Path.FillType.EVEN_ODD);
                path.addCircle(x + s / 2, y + s / 2, s * 0.42f, Path.Direction.CW);
                final float w = s * 0.045f, c = x + s / 2, tip = y + s * 0.68f, head = s * 0.14f;
                path.moveTo(c - w, y + s * 0.3f);
                path.lineTo(c + w, y + s * 0.3f);
                path.lineTo(c + w, tip - head * 1.1f);
                path.lineTo(c + head, tip - head * 1.1f);
                path.lineTo(c, tip + head * 0.2f);
                path.lineTo(c - head, tip - head * 1.1f);
                path.lineTo(c - w, tip - head * 1.1f);
                path.close();
                break;
            }
            case HOME:
                path.moveTo(x + s * 0.17f, y + s * 0.44f);
                path.lineTo(x + s * 0.5f, y + s * 0.15f);
                path.lineTo(x + s * 0.83f, y + s * 0.44f);
                path.lineTo(x + s * 0.83f, y + s * 0.83f);
                path.lineTo(x + s * 0.61f, y + s * 0.83f);
                path.lineTo(x + s * 0.61f, y + s * 0.58f);
                path.lineTo(x + s * 0.39f, y + s * 0.58f);
                path.lineTo(x + s * 0.39f, y + s * 0.83f);
                path.lineTo(x + s * 0.17f, y + s * 0.83f);
                path.close();
                break;
            case LIBRARY:
                // Records on a shelf, the last one leans on the others.
                path.moveTo(x + s * 0.2f, y + s * 0.17f);
                path.lineTo(x + s * 0.2f, y + s * 0.83f);
                path.moveTo(x + s * 0.41f, y + s * 0.17f);
                path.lineTo(x + s * 0.41f, y + s * 0.83f);
                path.moveTo(x + s * 0.61f, y + s * 0.2f);
                path.lineTo(x + s * 0.84f, y + s * 0.81f);
                break;
            case PREVIOUS:
                triangle(x + s * 0.08f, y + s * 0.16f, s * 0.42f, s * 0.68f, false);
                triangle(x + s * 0.5f, y + s * 0.16f, s * 0.42f, s * 0.68f, false);
                break;
            default: {
                final float r = s * 0.2f, middle = y + s / 2, left = x + s * 0.24f, right = x + s * 0.76f, center = x + s / 2;
                path.moveTo(center, middle);
                path.cubicTo(left + r, middle - r * 1.35f, left - r * 1.4f, middle - r * 1.6f, left - r * 1.1f, middle);
                path.cubicTo(left - r * 1.4f, middle + r * 1.6f, left + r, middle + r * 1.35f, center, middle);
                path.cubicTo(right - r, middle - r * 1.35f, right + r * 1.4f, middle - r * 1.6f, right + r * 1.1f, middle);
                path.cubicTo(right + r * 1.4f, middle + r * 1.6f, right - r, middle + r * 1.35f, center, middle);
            }
        }
        canvas.drawPath(path, paint);
    }

    private void triangle(float x, float y, float w, float h, boolean right) {
        path.moveTo(right ? x : x + w, y);
        path.lineTo(right ? x + w : x, y + h / 2);
        path.lineTo(right ? x : x + w, y + h);
        path.close();
    }

    // Two bars that lean into the two halves of a triangle.
    private void drawPlay(Canvas canvas, float x, float y, float s) {
        final float target = paused ? 0 : 1;
        if (pause != target) {
            final float t = Math.min(1, (android.os.SystemClock.uptimeMillis() - changedAt) / (float) MORPH_MS);
            final float eased = CubicBezierInterpolator.EASE_BOTH.getInterpolation(t);
            pause = paused ? 1 - eased : eased;
            if (t < 1) {
                invalidateSelf();
            } else {
                pause = target;
            }
        }
        final float top = y + s * 0.1f, bottom = y + s * 0.9f, height = bottom - top;
        if (pause == 0) {
            path.moveTo(x + s * 0.2f, top);
            path.lineTo(x + s * 0.92f, y + s / 2);
            path.lineTo(x + s * 0.2f, bottom);
            path.close();
            canvas.drawPath(path, paint);
            return;
        }
        final float play = 1 - pause;
        final float left = x + s * (0.16f + 0.04f * play), middle = x + s * 0.56f, right = x + s * (0.84f + 0.08f * play);
        final float barEnd = left + (middle - left) * (0.68f + 0.32f * play), secondStart = middle + (right - middle) * 0f;
        path.moveTo(left, top);
        path.lineTo(barEnd, top + height * 0.25f * play);
        path.lineTo(barEnd, bottom - height * 0.25f * play);
        path.lineTo(left, bottom);
        path.close();
        path.moveTo(secondStart, top + height * 0.25f * play);
        path.lineTo(right, top + height * 0.5f * play);
        path.lineTo(right, bottom - height * 0.5f * play);
        path.lineTo(secondStart, bottom - height * 0.25f * play);
        path.close();
        canvas.drawPath(path, paint);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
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
