package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AudioPlayerAlert;
import org.telegram.ui.Components.CircularProgressDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;

import java.util.Collections;

// The player of the section over the app's own engine (MediaController): the picture, the names, the
// line and the buttons over the colours of the picture, with the words of the song or the queue in
// the place of the picture. The app opens it where it opens its player when a track plays, of the
// section or of a chat; any other music has the app's own.
public final class PlumaMusicPlayerSheet extends BottomSheet implements NotificationCenter.NotificationCenterDelegate,
        PlumaMusicLibrary.Listener, PlumaMusicDownloads.Listener {
    private enum Pane { COVER, LYRICS, NEXT }

    // The player for what plays now (ci/patch.py puts it in the place of the app's).
    public static BottomSheet create(Context context, Theme.ResourcesProvider resourcesProvider) {
        return PlumaMusicPlayer.current() == null ? new AudioPlayerAlert(context, resourcesProvider) : new PlumaMusicPlayerSheet(context, resourcesProvider);
    }

    private static final int SIDE = 28;
    private static final int[] EVENTS = {NotificationCenter.messagePlayingDidStart, NotificationCenter.messagePlayingPlayStateChanged,
            NotificationCenter.messagePlayingDidReset, NotificationCenter.messagePlayingProgressDidChanged, NotificationCenter.messagePlayingDidSeek,
            NotificationCenter.moreMusicDidLoad, NotificationCenter.musicDidLoad};

    private final int ink, inverse;
    private final Root root;
    private final PlumaMusicCoverView cover;
    private final LinearLayout names;
    private final TextView title, performer;
    private final ImageView forward, like, more, play, lyricsButton, clipButton, downloadButton, nextButton;
    private final PlumaMusicGlyph playGlyph;
    private final CircularProgressDrawable waiting;
    private final CircularProgressDrawable downloading;
    private final PlumaMusicGlyph downloaded;
    private final PlumaMusicLine line;
    private final TextView passed, left, preparing;
    private final FrameLayout paneHolder;
    private final LinearLayout controls;
    private PlumaMusicLyrics lyrics;
    private PlumaMusicNext next;
    private Pane pane = Pane.COVER;
    // 0 is the large picture, 1 the small one over a pane.
    private float compact;
    private ValueAnimator compactAnimator;
    private float coverScale = 1;
    private ValueAnimator scaleAnimator;

    private MessageObject message;
    private TL_plumaMusic.TL_plumaMusicTrack track;
    private int account;

    private PlumaMusicPlayerSheet(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context, true, resourcesProvider);
        final boolean dark = AndroidUtilities.computePerceivedBrightness(PlumaMusicUi.background(resourcesProvider)) < 0.5f;
        ink = dark ? 0xffffffff : 0xff000000;
        inverse = dark ? 0xff000000 : 0xffffffff;
        occupyNavigationBar = true;
        fullWidth = !AndroidUtilities.isTablet();
        setApplyTopPadding(false);
        setApplyBottomPadding(false);
        useBackgroundTopPadding = false;
        shadowDrawable = new android.graphics.drawable.ColorDrawable(0);

        root = new Root(context, dark);
        cover = new PlumaMusicCoverView(context, resourcesProvider);
        cover.setOnClickListener(v -> show(Pane.COVER));
        paneHolder = new FrameLayout(context);

        names = new LinearLayout(context);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setGravity(Gravity.CENTER_VERTICAL);
        title = PlumaMusicUi.textView(context, 21, true, 1);
        title.setTextColor(ink);
        performer = PlumaMusicUi.textView(context, 18, false, 1);
        performer.setTextColor(Theme.multAlpha(ink, 0.7f));
        performer.setOnClickListener(v -> openArtist());
        performer.setFocusable(false);
        names.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        names.addView(performer, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, PlumaMusicUi.start(), 0, 3, 0, 0));

        like = round(context, R.drawable.msg_input_like, R.string.PlumaMusicAddToLibrary, v -> toggleLike());
        more = round(context, R.drawable.ic_ab_other, R.string.AccDescrMoreOptions, this::showMenu);
        forward = round(context, R.drawable.filled_forward, R.string.Forward, v -> share());
        PlumaMusicUi.tint(more, ink);
        PlumaMusicUi.tint(forward, ink);

        controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        line = new PlumaMusicLine(context, 6, (value, last) -> {
            showTime((int) (value * message.getDuration()));
            if (last) {
                seek(value);
            }
        });
        line.setColor(ink);
        controls.addView(line, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 34, SIDE, 0, SIDE, 0));
        final FrameLayout times = new FrameLayout(context);
        passed = PlumaMusicUi.textView(context, 12, true, 1);
        passed.setTextColor(Theme.multAlpha(ink, 0.55f));
        left = PlumaMusicUi.textView(context, 12, true, 1);
        left.setTextColor(Theme.multAlpha(ink, 0.55f));
        preparing = PlumaMusicUi.textView(context, 12, true, 1);
        preparing.setTextColor(Theme.multAlpha(ink, 0.7f));
        preparing.setGravity(Gravity.CENTER);
        preparing.setText(LocaleController.getString(R.string.PlumaMusicPreparing));
        times.addView(passed, PlumaMusicUi.at(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, false, Gravity.TOP, 0, 0, 0, 0));
        times.addView(left, PlumaMusicUi.at(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, true, Gravity.TOP, 0, 0, 0, 0));
        times.addView(preparing, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        controls.addView(times, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 18, SIDE, -4, SIDE, 0));

        playGlyph = new PlumaMusicGlyph(PlumaMusicGlyph.Kind.PLAY, 46, ink);
        waiting = new CircularProgressDrawable(dp(36), dp(3), ink);
        play = new ImageView(context);
        play.setScaleType(ImageView.ScaleType.CENTER);
        waiting.setCallback(play);
        play.setOnClickListener(v -> toggle());
        final ImageView back = transport(context, PlumaMusicGlyph.Kind.PREVIOUS, R.string.AccDescrPrevious, v -> MediaController.getInstance().playPreviousMessage());
        final ImageView ahead = transport(context, PlumaMusicGlyph.Kind.NEXT, R.string.Next, v -> MediaController.getInstance().playNextMessage());
        final FrameLayout transport = new FrameLayout(context);
        transport.addView(back, LayoutHelper.createFrame(72, 72, Gravity.CENTER, -104, 0, 0, 0));
        transport.addView(play, LayoutHelper.createFrame(80, 80, Gravity.CENTER));
        transport.addView(ahead, LayoutHelper.createFrame(72, 72, Gravity.CENTER, 104, 0, 0, 0));
        for (View button : new View[]{back, play, ahead}) {
            button.setBackground(Theme.createSelectorDrawable(Theme.multAlpha(ink, 0.14f), Theme.RIPPLE_MASK_CIRCLE_AUTO));
            org.telegram.ui.Components.ScaleStateListAnimator.apply(button, 0.1f, 1.5f);
        }
        controls.addView(transport, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 84, 0, 8, 0, 8));

        final LinearLayout bottom = new LinearLayout(context);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        lyricsButton = bottomButton(context, R.drawable.iv_quote, R.string.PlumaMusicLyrics, v -> show(pane == Pane.LYRICS ? Pane.COVER : Pane.LYRICS));
        clipButton = bottomButton(context, R.drawable.msg_video, R.string.PlumaMusicClip, v -> PlumaMusicClip.open(this, account, track));
        downloading = new CircularProgressDrawable(dp(19), dp(2), ink);
        downloadButton = bottomButton(context, R.drawable.msg_download, R.string.PlumaMusicDownload, v -> toggleDownload());
        downloading.setCallback(downloadButton);
        downloaded = new PlumaMusicGlyph(PlumaMusicGlyph.Kind.DOWNLOADED, 26, ink);
        nextButton = bottomButton(context, R.drawable.msg_list, R.string.PlumaMusicUpNext, v -> show(pane == Pane.NEXT ? Pane.COVER : Pane.NEXT));
        for (ImageView button : new ImageView[]{lyricsButton, clipButton, downloadButton, nextButton}) {
            final FrameLayout place = new FrameLayout(context);
            place.addView(button, LayoutHelper.createFrame(48, 40, Gravity.CENTER));
            bottom.addView(place, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f));
        }
        controls.addView(bottom, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 14, 0, 14, 0));

        for (View view : new View[]{cover, paneHolder, names, like, more, forward, controls}) {
            root.addView(view);
        }
        setCustomView(root);
        update(false);
    }

    @Override
    protected boolean canDismissWithSwipe() {
        // A finger that moves a row, or the words back, does not move the sheet.
        return !line.isDragging() && !(pane == Pane.NEXT && next.keepsTouch()) && !(pane == Pane.LYRICS && lyrics.keepsTouch());
    }

    private ImageView round(Context context, int icon, int description, View.OnClickListener onClick) {
        final ImageView view = PlumaMusicUi.icon(context, icon, description);
        view.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(36), Theme.multAlpha(ink, 0.13f), Theme.multAlpha(ink, 0.25f)));
        view.setPadding(dp(8), dp(8), dp(8), dp(8));
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setOnClickListener(onClick);
        return view;
    }

    private ImageView transport(Context context, PlumaMusicGlyph.Kind kind, int description, View.OnClickListener onClick) {
        final ImageView view = new ImageView(context);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setImageDrawable(new PlumaMusicGlyph(kind, 36, ink));
        view.setContentDescription(LocaleController.getString(description));
        view.setOnClickListener(onClick);
        return view;
    }

    private ImageView bottomButton(Context context, int icon, int description, View.OnClickListener onClick) {
        final ImageView view = PlumaMusicUi.icon(context, icon, description);
        view.setOnClickListener(onClick);
        paint(view, false);
        return view;
    }

    private void paint(ImageView view, boolean on) {
        PlumaMusicUi.tint(view, on ? inverse : Theme.multAlpha(ink, 0.7f));
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(12), on ? Theme.multAlpha(ink, 0.9f) : 0, Theme.multAlpha(ink, 0.18f)));
        view.setSelected(on);
    }

    // --- What plays ---

    @Override
    public void show() {
        super.show();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            for (int event : EVENTS) {
                NotificationCenter.getInstance(a).addObserver(this, event);
            }
        }
        PlumaMusicLibrary.getInstance(account).addListener(this);
        PlumaMusicLibrary.getInstance(account).load();
        PlumaMusicDownloads.getInstance(account).addListener(this);
    }

    @Override
    public void dismissInternal() {
        super.dismissInternal();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            for (int event : EVENTS) {
                NotificationCenter.getInstance(a).removeObserver(this, event);
            }
        }
        PlumaMusicLibrary.getInstance(account).removeListener(this);
        PlumaMusicDownloads.getInstance(account).removeListener(this);
        root.colours.onDetachedFromWindow();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.messagePlayingProgressDidChanged || id == NotificationCenter.messagePlayingDidSeek) {
            updateProgress();
        } else if (id == NotificationCenter.moreMusicDidLoad || id == NotificationCenter.musicDidLoad) {
            if (next != null) {
                AndroidUtilities.runOnUIThread(next::update); // the player takes the same news first or last
            }
        } else {
            final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
            if (playing == null || PlumaMusicPlayer.current() == null) {
                dismiss(); // closed, or the chat's next one is an ordinary file
                return;
            }
            update(true);
        }
    }

    private void update(boolean animated) {
        final PlumaMusicFile playing = PlumaMusicPlayer.current();
        if (playing == null) {
            return;
        }
        final boolean another = track == null || track.id != playing.track.id;
        message = playing.message;
        account = message.currentAccount;
        track = playing.track;
        if (another) {
            cover.set(track, 360, 12);
            root.setColours(track);
            title.setText(PlumaMusicUi.title(track, resourcesProvider));
            title.setTextColor(ink);
            performer.setText(track.performer);
            clipButton.setVisibility(track.has_clip ? View.VISIBLE : View.GONE);
            ((View) clipButton.getParent()).setVisibility(track.has_clip ? View.VISIBLE : View.GONE);
            if (lyrics != null && pane == Pane.LYRICS) {
                lyrics.set(account, track.id);
            }
            freshen();
        }
        final boolean waits = PlumaMusicPlayer.isWaiting(), plays = PlumaMusicPlayer.isPlaying();
        playGlyph.setPlaying(plays, animated);
        play.setImageDrawable(waits ? waiting : playGlyph);
        play.setContentDescription(LocaleController.getString(plays ? R.string.AccActionPause : R.string.AccActionPlay));
        preparing.setVisibility(waits ? View.VISIBLE : View.INVISIBLE);
        line.setEnabled(!waits);
        scaleCover(plays || waits ? 1 : 0.86f, animated);
        updateLike();
        updateDownload();
        if (next != null) {
            next.update();
        }
        updateProgress();
    }

    // The track of a queue or of a message is as it was then: whether it has a clip is known later.
    private void freshen() {
        final long id = track.id;
        final TL_plumaMusic.TL_getTracks method = new TL_plumaMusic.TL_getTracks();
        method.id.add(id);
        PlumaMusicApi.send(account, method, (answer, error) -> {
            if (answer == null || answer.objects.isEmpty() || track.id != id || isDismissed()) {
                return;
            }
            final TL_plumaMusic.TL_plumaMusicTrack now = (TL_plumaMusic.TL_plumaMusicTrack) answer.objects.get(0);
            track.has_clip = now.has_clip;
            clipButton.setVisibility(now.has_clip ? View.VISIBLE : View.GONE);
            ((View) clipButton.getParent()).setVisibility(now.has_clip ? View.VISIBLE : View.GONE);
        });
    }

    private void updateProgress() {
        if (message == null || line.isDragging()) {
            return;
        }
        final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
        if (playing != message) {
            return;
        }
        line.setValue(message.audioProgress);
        line.setBuffered(message.bufferedProgress);
        showTime(message.audioProgressSec);
        if (lyrics != null && pane == Pane.LYRICS) {
            lyrics.follow(MediaController.getInstance().getProgressMs(message), true);
        }
    }

    private void showTime(int second) {
        final String now = AndroidUtilities.formatShortDuration(second), rest = "-" + AndroidUtilities.formatShortDuration(Math.max(0, (int) message.getDuration() - second));
        if (!now.contentEquals(passed.getText())) {
            passed.setText(now);
            left.setText(rest);
            line.setContentDescription(now);
        } else if (!rest.contentEquals(left.getText())) {
            left.setText(rest);
        }
    }

    private void seek(float value) {
        MediaController.getInstance().seekToProgress(message, value);
    }

    private void toggle() {
        if (PlumaMusicPlayer.isWaiting()) {
            return;
        }
        PlumaMusicPlayer.getInstance().toggle();
    }

    // --- The buttons ---

    private void toggleLike() {
        actions().saveTrack(track, !PlumaMusicLibrary.getInstance(account).hasTrack(track.id));
    }

    private void updateLike() {
        final boolean saved = PlumaMusicLibrary.getInstance(account).hasTrack(track.id);
        like.setImageResource(saved ? R.drawable.media_like_active : R.drawable.msg_input_like);
        like.setContentDescription(LocaleController.getString(saved ? R.string.PlumaMusicRemoveFromLibrary : R.string.PlumaMusicAddToLibrary));
        PlumaMusicUi.tint(like, ink);
    }

    private void toggleDownload() {
        final PlumaMusicDownloads downloads = PlumaMusicDownloads.getInstance(account);
        final PlumaMusicDownloads.State state = downloads.stateOf(Collections.singletonList(track));
        if (state == PlumaMusicDownloads.State.NONE) {
            actions().download(Collections.singletonList(track), null);
        } else {
            downloads.remove(Collections.singletonList(track));
        }
    }

    private void updateDownload() {
        final PlumaMusicDownloads.State state = PlumaMusicDownloads.getInstance(account).stateOf(Collections.singletonList(track));
        final boolean loading = state == PlumaMusicDownloads.State.LOADING, done = state == PlumaMusicDownloads.State.DONE;
        if (loading) {
            downloading.setColor(Theme.multAlpha(ink, 0.8f));
            downloadButton.clearColorFilter();
            downloadButton.setImageDrawable(downloading);
        } else {
            if (done) {
                downloadButton.clearColorFilter();
                downloadButton.setImageDrawable(downloaded);
            } else {
                downloadButton.setImageResource(R.drawable.msg_download);
                PlumaMusicUi.tint(downloadButton, Theme.multAlpha(ink, 0.7f));
            }
        }
        downloadButton.setContentDescription(LocaleController.getString(done ? R.string.PlumaMusicRemoveDownload : loading ? R.string.AccActionCancelDownload : R.string.PlumaMusicDownload));
    }

    @Override
    public void onMusicLibraryChanged() {
        updateLike();
    }

    @Override
    public void onMusicDownloads() {
        updateDownload();
    }

    private PlumaMusicActions actions() {
        return new PlumaMusicActions(LaunchActivity.getSafeLastFragment(), container, this::dismiss);
    }

    private void showMenu(View anchor) {
        final BaseFragment under = LaunchActivity.getSafeLastFragment();
        if (under != null) {
            actions().trackMenu(track, anchor, null);
        }
    }

    private void openArtist() {
        if (track.artist_id != 0 && LaunchActivity.getSafeLastFragment() != null) {
            actions().openArtist(track.artist_id, track.performer);
        }
    }

    private void share() {
        PlumaMusicShare.open(getContext(), null, account, PlumaMusicItem.of(track), resourcesProvider);
    }

    // --- The panes ---

    private void show(Pane shown) {
        if (pane == shown) {
            return;
        }
        pane = shown;
        if (shown == Pane.LYRICS) {
            if (lyrics == null) {
                lyrics = new PlumaMusicLyrics(getContext(), ink);
                paneHolder.addView(lyrics, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            }
            lyrics.set(account, track.id);
        } else if (shown == Pane.NEXT && next == null) {
            next = new PlumaMusicNext(getContext(), ink, inverse);
            paneHolder.addView(next, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        }
        for (View view : new View[]{lyrics, next}) {
            if (view != null) {
                final boolean on = view == (shown == Pane.LYRICS ? lyrics : shown == Pane.NEXT ? next : null);
                view.animate().cancel();
                if (on) {
                    view.setVisibility(View.VISIBLE);
                    view.setAlpha(0);
                    view.animate().alpha(1).setDuration(220).setStartDelay(80).start();
                } else {
                    view.animate().alpha(0).setDuration(120).setStartDelay(0).withEndAction(() -> view.setVisibility(View.GONE)).start();
                }
            }
        }
        paint(lyricsButton, shown == Pane.LYRICS);
        paint(nextButton, shown == Pane.NEXT);
        updateProgress();
        if (compactAnimator != null) {
            compactAnimator.cancel();
        }
        compactAnimator = ValueAnimator.ofFloat(compact, shown == Pane.COVER ? 0 : 1);
        compactAnimator.setDuration(340);
        compactAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        compactAnimator.addUpdateListener(animator -> {
            compact = (Float) animator.getAnimatedValue();
            root.place();
        });
        compactAnimator.start();
    }

    private void scaleCover(float to, boolean animated) {
        if (scaleAnimator != null) {
            scaleAnimator.cancel();
        }
        if (!animated) {
            coverScale = to;
            root.place();
            return;
        }
        if (coverScale == to) {
            return;
        }
        scaleAnimator = ValueAnimator.ofFloat(coverScale, to);
        scaleAnimator.setDuration(380);
        scaleAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_BACK);
        scaleAnimator.addUpdateListener(animator -> {
            coverScale = (Float) animator.getAnimatedValue();
            root.place();
        });
        scaleAnimator.start();
    }

    // Everything the sheet shows, laid out by hand: the picture and the names move between their two
    // places as one.
    private final class Root extends ViewGroup {
        private final ImageReceiver colours = new ImageReceiver(this);
        private final Paint base = new Paint(), veil = new Paint(), grabber = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path clip = new Path();
        private final boolean dark;
        private int[] family = new int[3];

        Root(Context context, boolean dark) {
            super(context);
            this.dark = dark;
            setWillNotDraw(false);
            base.setColor(dark ? 0xff151515 : 0xffffffff);
            veil.setColor(dark ? 0x8a000000 : 0xb8ffffff);
            grabber.setColor(Theme.multAlpha(ink, 0.3f));
            colours.setCrossfadeWithOldImage(true);
            colours.setCrossfadeDuration(400);
        }

        void setColours(TL_plumaMusic.TL_plumaMusicTrack track) {
            family = PlumaMusicPalette.of(track.album_id == 0 ? track.id : track.album_id);
            if (track.cover == null) {
                colours.clearImage();
            } else {
                final ImageLocation small = ImageLocation.getForPhoto(FileLoader.getClosestPhotoSizeWithSize(track.cover.sizes, 160), track.cover);
                colours.setImage(small, "24_24_b2", null, null, null, 0, null, track, 0);
            }
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            colours.onAttachedToWindow();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int width = MeasureSpec.getSize(widthMeasureSpec);
            final int height = container.getMeasuredHeight() - AndroidUtilities.statusBarHeight - dp(6);
            setMeasuredDimension(width, height);
            controls.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            for (View button : new View[]{like, more}) {
                button.measure(MeasureSpec.makeMeasureSpec(dp(36), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(36), MeasureSpec.EXACTLY));
            }
            forward.measure(MeasureSpec.makeMeasureSpec(dp(40), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(40), MeasureSpec.EXACTLY));
            final int side = largeSide(width, height);
            cover.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY));
            names.measure(MeasureSpec.makeMeasureSpec(width - dp(SIDE * 2 + 92), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(60), MeasureSpec.EXACTLY));
            paneHolder.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(Math.max(0, controlsTop(height) - paneTop()), MeasureSpec.EXACTLY));
        }

        private int insets() {
            return Math.max(AndroidUtilities.navigationBarHeight, dp(8));
        }

        private int controlsTop(int height) {
            return height - insets() - dp(4) - controls.getMeasuredHeight();
        }

        private int coverTop() {
            return dp(64);
        }

        private int paneTop() {
            return dp(56 + 64 + 6);
        }

        private int largeSide(int width, int height) {
            return Math.max(dp(80), Math.min(width - dp(SIDE * 2), controlsTop(height) - coverTop() - dp(60 + 24)));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            final int width = getWidth(), height = getHeight();
            controls.layout(0, controlsTop(height), width, controlsTop(height) + controls.getMeasuredHeight());
            paneHolder.layout(0, paneTop(), width, paneTop() + paneHolder.getMeasuredHeight());
            final boolean rtl = LocaleController.isRTL;
            forward.layout(rtl ? dp(20) : width - dp(60), dp(14), rtl ? dp(60) : width - dp(20), dp(54));
            cover.layout(0, 0, cover.getMeasuredWidth(), cover.getMeasuredHeight());
            names.layout(0, 0, names.getMeasuredWidth(), names.getMeasuredHeight());
            like.layout(0, 0, dp(36), dp(36));
            more.layout(0, 0, dp(36), dp(36));
            if (changed) {
                clip.rewind();
                rect.set(0, 0, width, height + dp(24));
                clip.addRoundRect(rect, dp(22), dp(22), Path.Direction.CW);
                base.setShader(null);
            }
            place();
        }

        // The places of what moves, for compact and coverScale of now.
        void place() {
            final int width = getWidth(), height = getHeight(), side = cover.getMeasuredWidth();
            if (width == 0 || side == 0) {
                return;
            }
            final boolean rtl = LocaleController.isRTL;
            final int free = controlsTop(height) - dp(60) - coverTop();
            final float small = dp(56);
            final float largeX = (width - side) / 2f, largeY = coverTop() + Math.max(0, (free - side) / 2f);
            final float smallX = rtl ? width - dp(SIDE) - small : dp(SIDE), smallY = dp(60);
            final float shown = AndroidUtilities.lerp(side * coverScale, small, compact);
            cover.setPivotX(0);
            cover.setPivotY(0);
            cover.setScaleX(shown / side);
            cover.setScaleY(shown / side);
            cover.setTranslationX(AndroidUtilities.lerp(largeX + side * (1 - coverScale) / 2, smallX, compact));
            cover.setTranslationY(AndroidUtilities.lerp(largeY + side * (1 - coverScale) / 2, smallY, compact));
            cover.setClickable(compact > 0.5f);

            final float buttonsX = rtl ? dp(SIDE) : width - dp(SIDE) - dp(80);
            final float namesLargeY = controlsTop(height) - dp(62), namesSmallY = dp(58);
            final float y = AndroidUtilities.lerp(namesLargeY, namesSmallY, compact);
            final float inset = AndroidUtilities.lerp(0, dp(68), compact);
            names.setTranslationX(rtl ? width - dp(SIDE) - names.getMeasuredWidth() - inset : dp(SIDE) + inset);
            names.setTranslationY(y);
            // Beside the small picture there is less room for the names.
            names.setPadding(rtl ? (int) inset : 0, 0, rtl ? 0 : (int) inset, 0);
            final float scale = AndroidUtilities.lerp(1, 0.84f, compact);
            for (View name : new View[]{title, performer}) {
                name.setPivotX(rtl ? name.getWidth() : 0);
                name.setPivotY(name == title ? name.getHeight() : 0);
                name.setScaleX(scale);
                name.setScaleY(scale);
            }
            like.setTranslationX(rtl ? buttonsX + dp(44) : buttonsX);
            more.setTranslationX(rtl ? buttonsX : buttonsX + dp(44));
            like.setTranslationY(y + dp(12));
            more.setTranslationY(y + dp(12));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int width = getWidth(), height = getHeight();
            canvas.save();
            canvas.clipPath(clip);
            if (track != null && track.cover == null) {
                if (base.getShader() == null) {
                    base.setShader(new LinearGradient(0, 0, width, height, family[0], family[1], Shader.TileMode.CLAMP));
                }
            } else {
                base.setShader(null);
                base.setColor(dark ? 0xff151515 : 0xffffffff);
            }
            canvas.drawRect(0, 0, width, height, base);
            // The picture itself, a few dots of it, stretched over the sheet: its colours, no shapes.
            final float square = Math.max(width, height) * 1.3f;
            colours.setImageCoords((width - square) / 2, (height - square) / 2, square, square);
            colours.draw(canvas);
            canvas.drawRect(0, 0, width, height, veil);
            rect.set(width / 2f - dp(18), dp(8), width / 2f + dp(18), dp(12));
            canvas.drawRoundRect(rect, dp(2), dp(2), grabber);
            canvas.restore();
        }

        @Override
        protected boolean verifyDrawable(android.graphics.drawable.Drawable who) {
            return true;
        }
    }
}
