package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BotWebViewVibrationEffect;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;

// The section's colours, texts and measures, from the app's theme: the accent is the theme's, the
// rest is what the lists of the app are drawn with.
final class PlumaMusicUi {
    // The margin of a screen, in dp.
    static final int MARGIN = 16;

    private PlumaMusicUi() {
    }

    // --- What a finger feels ---

    // A tap that does something.
    static void tick() {
        feel(BotWebViewVibrationEffect.IMPACT_LIGHT);
    }

    // Something large changes: a pane, a track, the clip.
    static void thud() {
        feel(BotWebViewVibrationEffect.IMPACT_MEDIUM);
    }

    static void done() {
        feel(BotWebViewVibrationEffect.NOTIFICATION_SUCCESS);
    }

    static void wrong() {
        feel(BotWebViewVibrationEffect.NOTIFICATION_ERROR);
    }

    private static void feel(BotWebViewVibrationEffect effect) {
        try {
            if (Settings.System.getInt(ApplicationLoader.applicationContext.getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0) {
                effect.vibrate();
            }
        } catch (Exception e) {
            FileLog.e(e); // a device without a motor
        }
    }

    // The rows of a list that has just got its content come up one after another. except is a row that
    // was there before.
    static void rise(androidx.recyclerview.widget.RecyclerView list, View except) {
        list.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                list.getViewTreeObserver().removeOnPreDrawListener(this);
                int order = 0;
                for (int i = 0; i < list.getChildCount(); i++) {
                    final View child = list.getChildAt(i);
                    if (except != null && (child == except || child == except.getParent())) {
                        continue;
                    }
                    child.animate().cancel();
                    child.setAlpha(0);
                    child.setTranslationY(dp(22));
                    child.animate().alpha(1).translationY(0).setStartDelay(Math.min(order++, 12) * 26L).setDuration(420)
                            .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).withEndAction(() -> child.animate().setStartDelay(0)).start();
                }
                return true;
            }
        });
    }

    // The part of a name that is typed already stands out.
    static CharSequence marked(CharSequence name, String typed, Theme.ResourcesProvider resourcesProvider) {
        final int at = typed.isEmpty() ? -1 : name.toString().toLowerCase().indexOf(typed.toLowerCase());
        if (at < 0 || at + typed.length() > name.length()) {
            return name;
        }
        final android.text.SpannableString text = new android.text.SpannableString(name);
        text.setSpan(new android.text.style.ForegroundColorSpan(accent(resourcesProvider)), at, at + typed.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    static View.OnClickListener felt(View.OnClickListener listener) {
        return v -> {
            tick();
            listener.onClick(v);
        };
    }

    // --- What an eye sees ---

    // A text that gives way to another: the old one goes up, the new one comes from below.
    static void change(TextView view, CharSequence text, boolean animated) {
        if (TextUtils.equals(view.getText(), text) && view.getAlpha() == 1) {
            if (view.getEllipsize() != TextUtils.TruncateAt.MARQUEE) { // it would begin its way anew
                view.setText(text); // the marks of a title are spans
            }
            return;
        }
        view.animate().cancel();
        if (!animated || view.getWidth() == 0 || !view.isShown()) {
            view.setText(text);
            view.setAlpha(1);
            view.setTranslationY(0);
            return;
        }
        view.animate().alpha(0).translationY(-dp(6)).setDuration(110).setInterpolator(CubicBezierInterpolator.EASE_IN).withEndAction(() -> {
            view.setText(text);
            view.setTranslationY(dp(8));
            view.animate().alpha(1).translationY(0).setDuration(220).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
        }).start();
    }

    // An icon that becomes another one: it dips and springs back with the new sign.
    static void change(ImageView view, int icon, int color, boolean animated) {
        final Object now = view.getTag(R.id.object_tag);
        if (now instanceof Integer && (Integer) now == icon) {
            tint(view, color);
            return;
        }
        view.setTag(R.id.object_tag, icon);
        if (!animated || !view.isShown()) {
            view.setImageResource(icon);
            tint(view, color);
            return;
        }
        view.animate().cancel();
        view.animate().scaleX(0.6f).scaleY(0.6f).setDuration(90).setInterpolator(CubicBezierInterpolator.EASE_IN).withEndAction(() -> {
            view.setImageResource(icon);
            tint(view, color);
            view.animate().scaleX(1).scaleY(1).setDuration(320).setInterpolator(new OvershootInterpolator(3.2f)).start();
        }).start();
    }

    static int color(int key, Theme.ResourcesProvider resourcesProvider) {
        return Theme.getColor(key, resourcesProvider);
    }

    static int text(Theme.ResourcesProvider resourcesProvider) {
        return color(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
    }

    static int gray(Theme.ResourcesProvider resourcesProvider) {
        return color(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
    }

    static int accent(Theme.ResourcesProvider resourcesProvider) {
        return color(Theme.key_featuredStickers_addButton, resourcesProvider);
    }

    static int onAccent(Theme.ResourcesProvider resourcesProvider) {
        return color(Theme.key_featuredStickers_buttonText, resourcesProvider);
    }

    static int background(Theme.ResourcesProvider resourcesProvider) {
        return color(Theme.key_windowBackgroundWhite, resourcesProvider);
    }

    // The grey of buttons, pills and places of pictures, over the background.
    static int fill(Theme.ResourcesProvider resourcesProvider) {
        return Theme.multAlpha(text(resourcesProvider), Theme.isCurrentThemeDark() ? 0.12f : 0.07f);
    }

    static int press(Theme.ResourcesProvider resourcesProvider) {
        return color(Theme.key_listSelector, resourcesProvider);
    }

    static TextView textView(Context context, float size, boolean bold, int lines) {
        final TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        if (bold) {
            view.setTypeface(AndroidUtilities.bold());
        }
        view.setIncludeFontPadding(false);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(start() | Gravity.CENTER_VERTICAL);
        if (lines == 1) {
            view.setSingleLine(true);
        } else {
            view.setMaxLines(lines);
        }
        return view;
    }

    // A name longer than its line goes by, from its beginning to its end and on, for as long as on.
    static void glide(TextView view, boolean on) {
        if (view.isSelected() == on && on == (view.getEllipsize() == TextUtils.TruncateAt.MARQUEE)) {
            return;
        }
        view.setHorizontalFadingEdgeEnabled(on);
        view.setFadingEdgeLength(dp(16));
        view.setMarqueeRepeatLimit(-1);
        view.setEllipsize(on ? TextUtils.TruncateAt.MARQUEE : TextUtils.TruncateAt.END);
        view.setSelected(on); // a TextView moves its text while it is selected
    }

    // A row of a list is as wide as the list.
    static <V extends View> V row(V view) {
        view.setLayoutParams(new androidx.recyclerview.widget.RecyclerView.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        return view;
    }

    static int start() {
        return LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT;
    }

    // A child of a frame at the start or at the end of a line, in the direction of the language.
    static FrameLayout.LayoutParams at(float width, float height, boolean end, int vertical, float start, float top, float endMargin, float bottom) {
        final boolean right = end != LocaleController.isRTL;
        return LayoutHelper.createFrame(width, height, (right ? Gravity.RIGHT : Gravity.LEFT) | vertical,
                LocaleController.isRTL ? endMargin : start, top, LocaleController.isRTL ? start : endMargin, bottom);
    }

    static ImageView icon(Context context, int resource, int description) {
        final ImageView view = new ImageView(context);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setImageResource(resource);
        view.setContentDescription(LocaleController.getString(description));
        return view;
    }

    static void tint(ImageView view, int color) {
        view.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
    }

    static void round(View view, int background, Theme.ResourcesProvider resourcesProvider, float radius) {
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(radius), background, press(resourcesProvider)));
    }

    // The mark of a track with explicit words, after its title.
    static CharSequence title(TL_plumaMusic.TL_plumaMusicTrack track, Theme.ResourcesProvider resourcesProvider) {
        if (!track.explicit) {
            return track.title;
        }
        final SpannableStringBuilder title = new SpannableStringBuilder(track.title).append(" \u00a0E");
        final int end = title.length();
        title.setSpan(new ExplicitSpan(gray(resourcesProvider), background(resourcesProvider)), end - 1, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return title;
    }

    private static final class ExplicitSpan extends android.text.style.ReplacementSpan {
        private final int fill, letter;

        ExplicitSpan(int fill, int letter) {
            this.fill = fill;
            this.letter = letter;
        }

        @Override
        public int getSize(android.graphics.Paint paint, CharSequence text, int start, int end, android.graphics.Paint.FontMetricsInt metrics) {
            return dp(14);
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, android.graphics.Paint paint) {
            final android.graphics.Paint own = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            final float middle = (top + bottom) / 2f;
            own.setColor(fill);
            canvas.drawRoundRect(x, middle - dp(7), x + dp(14), middle + dp(7), dp(3), dp(3), own);
            own.setColor(letter);
            own.setTypeface(AndroidUtilities.bold());
            own.setTextSize(dp(10));
            own.setTextAlign(android.graphics.Paint.Align.CENTER);
            canvas.drawText(text, start, end, x + dp(7), middle - (own.ascent() + own.descent()) / 2f, own);
        }
    }

    // Names and numbers of one line, the empty ones left out.
    static String join(CharSequence... parts) {
        final StringBuilder line = new StringBuilder();
        for (CharSequence part : parts) {
            if (!TextUtils.isEmpty(part)) {
                line.append(line.length() == 0 ? "" : " · ").append(part);
            }
        }
        return line.toString();
    }

    // The table of the section's strings has no parameters (ci/music.py), so a number stands after a name.
    static String tracks(int count) {
        return LocaleController.getString(R.string.PlumaMusicTracks) + ": " + LocaleController.formatNumber(count, ' ');
    }

    // The length of an album or a playlist, nothing for one that is not known.
    static String duration(int seconds) {
        return seconds <= 0 ? "" : AndroidUtilities.formatShortDuration(seconds);
    }

    // The top and the bottom of a scrolling pane melt into what is under it.
    static final class EdgeFade {
        private final android.graphics.Paint paint = new android.graphics.Paint();

        EdgeFade() {
            paint.setXfermode(new android.graphics.PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        }

        void draw(View view, Canvas canvas, int top, int bottom, Runnable content) {
            final int width = view.getWidth(), height = view.getHeight();
            canvas.saveLayer(0, 0, width, height, null);
            content.run();
            if (top > 0) {
                paint.setShader(new android.graphics.LinearGradient(0, 0, 0, top, 0xff000000, 0, android.graphics.Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, width, top, paint);
            }
            paint.setShader(new android.graphics.LinearGradient(0, height - bottom, 0, height, 0, 0xff000000, android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRect(0, height - bottom, width, height, paint);
            canvas.restore();
        }
    }

    // The bars over the picture of the track that plays; they stand still while it is paused.
    static final class Bars extends Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private boolean moving;

        void setColor(int color) {
            paint.setColor(color);
            invalidateSelf();
        }

        void setMoving(boolean moving) {
            if (this.moving != moving) {
                this.moving = moving;
                invalidateSelf();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            final float left = getBounds().exactCenterX() - dp(9), bottom = getBounds().exactCenterY() + dp(8);
            final double time = moving ? android.os.SystemClock.uptimeMillis() / 1000.0 : 0;
            for (int i = 0; i < 4; i++) {
                final float part = moving ? (float) (0.55 + 0.45 * Math.sin(time * (5 + i * 1.3) + i * 1.7)) : 0.3f;
                final float x = left + i * dp(5);
                canvas.drawRoundRect(x, bottom - Math.max(dp(3), dp(16) * part), x + dp(3), bottom, dp(1.5f), dp(1.5f), paint);
            }
            if (moving) {
                invalidateSelf();
            }
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }
}
