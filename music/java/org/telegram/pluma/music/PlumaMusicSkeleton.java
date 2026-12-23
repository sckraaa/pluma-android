package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

// What is coming, in the shape it will have, with a light that runs over it: in the place of a list
// that is on its way.
@SuppressLint("ViewConstructor")
final class PlumaMusicSkeleton extends View {
    enum Look { HOME, SEARCH, ROWS, GRID }

    private static final long RUN_MS = 1300;

    private final Theme.ResourcesProvider resourcesProvider;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private Look look = Look.ROWS;
    private LinearGradient light;
    private int base, lightWidth;

    PlumaMusicSkeleton(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setContentDescription(LocaleController.getString(R.string.Loading));
    }

    PlumaMusicSkeleton of(Look look) {
        if (this.look != look) {
            this.look = look;
            requestLayout();
        }
        return this;
    }

    private int heightDp() {
        switch (look) {
            case HOME:
                return 780;
            case SEARCH:
                return 58 + 3 * 64 + 58 + 6 * PlumaMusicTrackCell.HEIGHT;
            case GRID:
                return 660;
            default:
                return 9 * PlumaMusicTrackCell.HEIGHT;
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(heightDp()));
    }

    private void colours() {
        final int fill = PlumaMusicUi.fill(resourcesProvider);
        if (light == null || base != fill || lightWidth != getWidth()) {
            base = fill;
            lightWidth = getWidth();
            final int bright = ColorUtils.blendARGB(fill, PlumaMusicUi.text(resourcesProvider), 0.09f);
            light = new LinearGradient(0, 0, lightWidth * 0.7f, 0, new int[]{fill, bright, fill}, null, Shader.TileMode.CLAMP);
            paint.setShader(light);
        }
        final float run = SystemClock.uptimeMillis() % RUN_MS / (float) RUN_MS;
        matrix.setTranslate(-lightWidth * 0.7f + run * lightWidth * 1.9f, 0);
        light.setLocalMatrix(matrix);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (getWidth() == 0) {
            return;
        }
        colours();
        if (LocaleController.isRTL) {
            canvas.scale(-1, 1, getWidth() / 2f, 0);
        }
        float y = 0;
        switch (look) {
            case HOME:
                header(canvas, y, 150);
                for (float x = PlumaMusicUi.MARGIN; dp(x) < getWidth(); x += 318) {
                    box(canvas, x, 58, 308, 188, 24);
                }
                header(canvas, 262, 120);
                cards(canvas, 320, 150);
                header(canvas, 524, 180);
                cards(canvas, 582, 150);
                break;
            case SEARCH:
                header(canvas, y, 130);
                y = 58;
                for (int i = 0; i < 3; i++, y += 64) {
                    row(canvas, y, 64, i, true);
                }
                header(canvas, y, 90);
                y += 58;
                for (int i = 0; i < 6; i++, y += PlumaMusicTrackCell.HEIGHT) {
                    row(canvas, y, PlumaMusicTrackCell.HEIGHT, i, false);
                }
                break;
            case GRID: {
                final float width = getWidth() / (float) dp(1), side = (width - PlumaMusicUi.MARGIN * 2 - 10) / 2;
                for (int i = 0; i < 3; i++, y += side + 60) {
                    for (int j = 0; j < 2; j++) {
                        final float x = PlumaMusicUi.MARGIN + j * (side + 10);
                        box(canvas, x, y + 4, side, side, 10);
                        box(canvas, x, y + side + 14, side * 0.7f, 11, 5.5f);
                        box(canvas, x, y + side + 32, side * 0.45f, 9, 4.5f);
                    }
                }
                break;
            }
            default:
                for (int i = 0; i < 9; i++, y += PlumaMusicTrackCell.HEIGHT) {
                    row(canvas, y, PlumaMusicTrackCell.HEIGHT, i, false);
                }
        }
        postInvalidateOnAnimation();
    }

    private void header(Canvas canvas, float y, float width) {
        box(canvas, PlumaMusicUi.MARGIN, y + 26, width, 18, 9);
    }

    private void cards(Canvas canvas, float y, float side) {
        for (float x = PlumaMusicUi.MARGIN; dp(x) < getWidth(); x += side + 10) {
            box(canvas, x, y, side, side, 10);
            box(canvas, x, y + side + 11, side * 0.75f, 11, 5.5f);
            box(canvas, x, y + side + 29, side * 0.5f, 9, 4.5f);
        }
    }

    // The lines differ in length, as names do.
    private void row(Canvas canvas, float y, float height, int index, boolean round) {
        final float top = y + (height - 48) / 2, start = PlumaMusicUi.MARGIN + 60;
        box(canvas, PlumaMusicUi.MARGIN, top, 48, 48, round ? 24 : 6);
        box(canvas, start, top + 9, 120 + index * 53 % 90, 12, 6);
        box(canvas, start, top + 29, 80 + index * 37 % 70, 10, 5);
    }

    private void box(Canvas canvas, float x, float y, float width, float height, float radius) {
        canvas.drawRoundRect(dp(x), dp(y), dp(x + width), dp(y + height), dp(radius), dp(radius), paint);
    }
}
