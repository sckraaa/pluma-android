package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ScaleStateListAnimator;

// What lies over a clip on the whole screen: the names, pause, the line and the way back. It goes
// away by itself while the clip plays; a tap brings it.
@SuppressLint("ViewConstructor")
final class PlumaMusicClipControls extends FrameLayout {
    private static final long STAYS_MS = 2800;

    private final TextView title, performer, passed, left;
    private final PlumaMusicGlyph glyph;
    private final ImageView play;
    private final PlumaMusicLine line;
    private final Paint top = new Paint(), bottom = new Paint();
    private MessageObject message;
    private boolean shown;
    private final Runnable leave = () -> show(false);

    PlumaMusicClipControls(Context context, Runnable toggle, Runnable exit) {
        super(context);
        setWillNotDraw(false);
        final LinearLayout names = new LinearLayout(context);
        names.setOrientation(LinearLayout.VERTICAL);
        title = PlumaMusicUi.textView(context, 17, true, 1);
        title.setTextColor(0xffffffff);
        performer = PlumaMusicUi.textView(context, 14, false, 1);
        performer.setTextColor(0xb3ffffff);
        names.addView(title);
        names.addView(performer, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 3, 0, 0));
        addView(names, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 44, 24, 44, 0));

        glyph = new PlumaMusicGlyph(PlumaMusicGlyph.Kind.PLAY, 34, 0xffffffff);
        play = new ImageView(context);
        play.setScaleType(ImageView.ScaleType.CENTER);
        play.setImageDrawable(glyph);
        play.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(68), 0x59000000, 0x40ffffff));
        play.setOnClickListener(PlumaMusicUi.felt(v -> {
            toggle.run();
            stay();
        }));
        ScaleStateListAnimator.apply(play, 0.1f, 1.5f);
        addView(play, LayoutHelper.createFrame(68, 68, Gravity.CENTER));

        line = new PlumaMusicLine(context, 5, (value, last) -> {
            if (message == null) {
                return;
            }
            time((int) (value * message.getDuration()));
            if (last) {
                MediaController.getInstance().seekToProgress(message, value);
            }
            stay();
        });
        line.setColor(0xffffffff);
        passed = PlumaMusicUi.textView(context, 13, true, 1);
        passed.setTextColor(0xffffffff);
        left = PlumaMusicUi.textView(context, 13, true, 1);
        left.setTextColor(0xffffffff);
        final ImageView back = PlumaMusicUi.icon(context, R.drawable.ic_outfullscreen, R.string.Back);
        PlumaMusicUi.tint(back, 0xffffffff);
        back.setBackground(Theme.createSelectorDrawable(0x30ffffff, Theme.RIPPLE_MASK_CIRCLE_AUTO));
        back.setOnClickListener(PlumaMusicUi.felt(v -> exit.run()));
        final LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(passed, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        row.addView(line, LayoutHelper.createLinear(0, 40, 1f, Gravity.CENTER_VERTICAL, 12, 0, 12, 0));
        row.addView(left, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
        row.addView(back, LayoutHelper.createLinear(48, 48, Gravity.CENTER_VERTICAL, 8, 0, 0, 0));
        addView(row, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 56, Gravity.BOTTOM, 44, 0, 32, 14));
        setAlpha(0);
        setVisibility(GONE);
    }

    void set(MessageObject message, TL_plumaMusic.TL_plumaMusicTrack track) {
        this.message = message;
        title.setText(track.title);
        performer.setText(track.performer);
    }

    void setPlaying(boolean playing) {
        glyph.setPlaying(playing, isShown());
        play.setContentDescription(LocaleController.getString(playing ? R.string.AccActionPause : R.string.AccActionPlay));
        if (shown) {
            stay();
        }
    }

    void progress() {
        if (message != null && !line.isDragging()) {
            line.setValue(message.audioProgress);
            line.setBuffered(message.bufferedProgress);
            time(message.audioProgressSec);
        }
    }

    private void time(int second) {
        passed.setText(AndroidUtilities.formatShortDuration(second));
        left.setText("-" + AndroidUtilities.formatShortDuration(Math.max(0, (int) message.getDuration() - second)));
    }

    boolean isDragging() {
        return line.isDragging();
    }

    void toggle() {
        show(!shown);
    }

    void show(boolean show) {
        removeCallbacks(leave);
        if (show) {
            stay();
        }
        if (shown == show) {
            return;
        }
        shown = show;
        animate().cancel();
        if (show) {
            setVisibility(VISIBLE);
        }
        animate().alpha(show ? 1 : 0).setDuration(220).setInterpolator(CubicBezierInterpolator.DEFAULT)
                .withEndAction(show ? null : () -> setVisibility(GONE)).start();
    }

    private void stay() {
        removeCallbacks(leave);
        if (PlumaMusicPlayer.isPlaying()) {
            postDelayed(leave, STAYS_MS);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        super.onSizeChanged(w, h, oldWidth, oldHeight);
        top.setShader(new LinearGradient(0, 0, 0, dp(110), 0x99000000, 0, Shader.TileMode.CLAMP));
        bottom.setShader(new LinearGradient(0, h - dp(130), 0, h, 0, 0xb3000000, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawRect(0, 0, getWidth(), dp(110), top);
        canvas.drawRect(0, getHeight() - dp(130), getWidth(), getHeight(), bottom);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(leave);
    }
}
