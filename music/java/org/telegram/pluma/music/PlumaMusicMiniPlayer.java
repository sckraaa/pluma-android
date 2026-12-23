package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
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
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CircularProgressDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;

// The bar of the player at the bottom of the section's screens, over the tabs: the picture, the
// names, pause and next. It shows any music the app plays, as the strip at the top of the other
// screens does; that strip stays in the section for calls and voice messages
// (PlumaMusicScreen.createPlayer).
@SuppressLint("ViewConstructor")
final class PlumaMusicMiniPlayer extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {
    // In dp: the bar itself, the glass's room for its shadow around it, and the widest it gets.
    static final int HEIGHT = 56;
    static final int SHADOW = 7;
    static final int MOST_WIDTH = 500;
    private static final int COVER = 36;
    private static final long APPEAR_MS = 200;
    private static final int[] EVENTS = {NotificationCenter.messagePlayingDidStart, NotificationCenter.messagePlayingPlayStateChanged,
            NotificationCenter.messagePlayingDidReset};

    private final Theme.ResourcesProvider resourcesProvider;
    private final Runnable onShown;
    private final FrameLayout bar;
    private final PlumaMusicCoverView cover;
    private final TextView title, performer;
    private final ImageView play, next;
    private final PlumaMusicGlyph playGlyph, nextGlyph;
    private CircularProgressDrawable waiting;
    private MessageObject message;
    private boolean shown;

    // onShown is told when the bar comes and goes: the list makes room for it.
    PlumaMusicMiniPlayer(Context context, Theme.ResourcesProvider resourcesProvider, BlurredBackgroundDrawableViewFactory glass, Runnable onShown) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.onShown = onShown;
        setPadding(dp(SHADOW), dp(SHADOW), dp(SHADOW), dp(SHADOW));
        setBackground(glass.create(this)
                .setColorProvider(BlurredBackgroundProviderImpl.topPanel(resourcesProvider))
                .setRadius(dp(HEIGHT / 2f))
                .setPadding(dp(SHADOW)));

        bar = new FrameLayout(context);
        bar.setOnClickListener(PlumaMusicUi.felt(v -> {
            if (message == null) {
                resume();
            } else {
                PlumaMusicPlayerSheet.create(context, resourcesProvider).show();
            }
        }));
        addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, HEIGHT));

        cover = new PlumaMusicCoverView(context, resourcesProvider);
        cover.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.addView(cover, PlumaMusicUi.at(COVER, COVER, false, Gravity.CENTER_VERTICAL, 14, 0, 0, 0));

        final LinearLayout names = new LinearLayout(context);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        title = PlumaMusicUi.textView(context, 15, true, 1);
        performer = PlumaMusicUi.textView(context, 13, false, 1);
        names.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        names.addView(performer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        bar.addView(names, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, false, Gravity.CENTER_VERTICAL, 60, 0, 108, 0));

        playGlyph = new PlumaMusicGlyph(PlumaMusicGlyph.Kind.PLAY, 24, 0);
        nextGlyph = new PlumaMusicGlyph(PlumaMusicGlyph.Kind.NEXT, 28, 0);
        play = button(context, playGlyph, v -> toggle());
        next = button(context, nextGlyph, v -> {
            if (message != null) {
                MediaController.getInstance().playNextMessage();
            }
        });
        next.setContentDescription(LocaleController.getString(R.string.Next));
        bar.addView(play, PlumaMusicUi.at(48, 48, true, Gravity.CENTER_VERTICAL, 0, 0, 56, 0));
        bar.addView(next, PlumaMusicUi.at(48, 48, true, Gravity.CENTER_VERTICAL, 0, 0, 8, 0));

        updateColors();
        setVisibility(GONE);
        update(false);
    }

    private static ImageView button(Context context, PlumaMusicGlyph glyph, OnClickListener listener) {
        final ImageView button = new ImageView(context);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setImageDrawable(glyph);
        button.setOnClickListener(PlumaMusicUi.felt(listener));
        ScaleStateListAnimator.apply(button, 0.1f, 1.5f);
        return button;
    }

    // The room the bar takes of the list, in pixels, with the space between it and what is under it.
    int takenHeight() {
        return shown ? dp(HEIGHT + 8) : 0;
    }

    void updateColors() {
        final int ink = PlumaMusicUi.text(resourcesProvider);
        title.setTextColor(ink);
        performer.setTextColor(PlumaMusicUi.gray(resourcesProvider));
        playGlyph.setColor(ink);
        nextGlyph.setColor(ink);
        final CircularProgressDrawable old = waiting;
        waiting = new CircularProgressDrawable(dp(20), dp(2), ink);
        waiting.setCallback(play);
        if (old != null && play.getDrawable() == old) {
            play.setImageDrawable(waiting);
        }
        final int press = Theme.multAlpha(ink, 0.1f);
        bar.setBackground(Theme.createRadSelectorDrawable(press, HEIGHT / 2, HEIGHT / 2));
        play.setBackground(Theme.createSelectorDrawable(press, Theme.RIPPLE_MASK_CIRCLE_AUTO));
        next.setBackground(Theme.createSelectorDrawable(press, Theme.RIPPLE_MASK_CIRCLE_AUTO));
    }

    // Whether the bar is for what plays: music, not a voice or a video message.
    static boolean isFor(MessageObject playing) {
        return playing != null && playing.getId() != 0 && playing.isMusic();
    }

    private void toggle() {
        final MediaController controller = MediaController.getInstance();
        if (message == null) {
            resume();
            return;
        }
        if ( controller.isDownloadingCurrentMessage()) {
            return;
        }
        if (controller.isMessagePaused()) {
            controller.playMessage(message);
        } else {
            controller.pauseMessage(message);
        }
    }

    // Where the listening stopped, on this device or on another one of the user's.
    private PlumaMusicPlace place() {
        return PlumaMusicPlace.getInstance(UserConfig.selectedAccount);
    }

    private void resume() {
        place().resume(LocaleController.getString(R.string.PlumaMusicHomeRecent));
    }

    private final Runnable placed = () -> update(true);
    private PlumaMusicPlace observed;
    private long shownTrack;

    private void update(boolean animated) {
        final MediaController controller = MediaController.getInstance();
        final MessageObject playing = controller.getPlayingMessageObject();
        if (!isFor(playing)) {
            message = null;
            final TL_plumaMusic.TL_plumaMusicTrack kept = playing == null ? place().track() : null;
            if (kept == null) {
                show(false, animated);
                return;
            }
            setTrack(kept, animated);
            play.setImageDrawable(playGlyph);
            playGlyph.setPlaying(false, animated);
            next.setVisibility(GONE);
            play.setTranslationX(LocaleController.isRTL ? -dp(48) : dp(48));
            show(true, animated);
            return;
        }
        next.setVisibility(VISIBLE);
        play.setTranslationX(0);
        final PlumaMusicFile file = PlumaMusicFile.of(playing);
        if (file != null) {
            setTrack(file.track, animated);
        } else {
            shownTrack = 0;
            cover.set(playing, COVER, 6); // the picture inside of a file is known once it plays
            PlumaMusicUi.change(title, playing.getMusicTitle(), animated && message != playing);
            PlumaMusicUi.change(performer, playing.getMusicAuthor(), animated && message != playing);
            bar.setContentDescription(playing.getMusicTitle() + ", " + playing.getMusicAuthor());
        }
        message = playing;

        final boolean plays = !controller.isMessagePaused();
        final boolean waits = controller.isDownloadingCurrentMessage();
        final boolean waited = play.getDrawable() == waiting;
        if (waits != waited) {
            play.setImageDrawable(waits ? waiting : playGlyph);
        }
        playGlyph.setPlaying(plays, animated && shown && !waited);
        play.setContentDescription(LocaleController.getString(plays ? R.string.AccActionPause : R.string.AccActionPlay));
        show(true, animated);
    }

    private void setTrack(TL_plumaMusic.TL_plumaMusicTrack track, boolean animated) {
        if (shownTrack != track.id) {
            cover.set(track, COVER, 6);
        }
        PlumaMusicUi.change(title, PlumaMusicUi.title(track, resourcesProvider), animated && shown && shownTrack != track.id);
        PlumaMusicUi.change(performer, track.performer, animated && shown && shownTrack != track.id);
        bar.setContentDescription(track.title + ", " + track.performer);
        shownTrack = track.id;
    }

    private void show(boolean show, boolean animated) {
        if (shown == show) {
            return;
        }
        shown = show;
        animate().cancel();
        final float hidden = dp(16);
        if (!animated) {
            setAlpha(1);
            setTranslationY(0);
            setVisibility(show ? VISIBLE : GONE);
        } else {
            if (show && getVisibility() != VISIBLE) {
                setAlpha(0);
                setTranslationY(hidden);
                setVisibility(VISIBLE);
            }
            animate().alpha(show ? 1 : 0).translationY(show ? 0 : hidden).setDuration(APPEAR_MS)
                    .setInterpolator(CubicBezierInterpolator.DEFAULT)
                    .withEndAction(show ? null : () -> setVisibility(GONE)).start();
        }
        onShown.run();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int width = Math.min(MeasureSpec.getSize(widthMeasureSpec), dp(MOST_WIDTH + 2 * SHADOW));
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(HEIGHT + 2 * SHADOW), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            for (int event : EVENTS) {
                NotificationCenter.getInstance(account).addObserver(this, event);
            }
        }
        observed = place();
        observed.addListener(placed);
        update(false);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (observed != null) {
            observed.removeListener(placed);
        }
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            for (int event : EVENTS) {
                NotificationCenter.getInstance(account).removeObserver(this, event);
            }
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        update(true);
    }
}
