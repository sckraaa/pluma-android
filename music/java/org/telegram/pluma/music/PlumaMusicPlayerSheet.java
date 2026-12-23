package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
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

import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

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
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CircularProgressDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;

import java.lang.ref.WeakReference;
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

    // The one on the screen. A notification asks for the player also when it is there already.
    private static WeakReference<PlumaMusicPlayerSheet> shownSheet;

    public static void open(BaseFragment fragment) {
        final PlumaMusicPlayerSheet now = shownSheet == null ? null : shownSheet.get();
        if (now != null && now.isShowing() && !now.isDismissed() && AndroidUtilities.findActivity(now.getContext()) == fragment.getParentActivity()) {
            return;
        }
        fragment.showDialog(create(fragment.getParentActivity(), null));
    }

    private static final int SIDE = 28;
    private static final int[] EVENTS = {NotificationCenter.messagePlayingDidStart, NotificationCenter.messagePlayingPlayStateChanged,
            NotificationCenter.messagePlayingDidReset, NotificationCenter.messagePlayingProgressDidChanged, NotificationCenter.messagePlayingDidSeek,
            NotificationCenter.moreMusicDidLoad, NotificationCenter.musicDidLoad};

    private final int ink, inverse;
    private final Root root;
    private final PlumaMusicStage stage;
    private final PlumaMusicClipSwitch clipSwitch;
    private final LinearLayout names;
    private final TextView title, performer;
    private final ImageView forward, like, more, play, lyricsButton, downloadButton, nextButton;
    private final PlumaMusicGlyph playGlyph;
    private final CircularProgressDrawable waiting;
    private final PlumaMusicDownloadSign downloadSign;
    private final PlumaMusicLine line;
    private final TextView passed, left;
    private final FrameLayout paneHolder;
    private final LinearLayout controls;
    private PlumaMusicLyrics lyrics;
    private PlumaMusicNext next;
    private Pane pane = Pane.COVER;
    // 0 is the large picture, 1 the small one over a pane.
    private float compact;
    private ValueAnimator compactAnimator;
    private float coverScale = 1;
    private final android.widget.FrameLayout notices;
    private ValueAnimator scaleAnimator;
    // The clip on the whole screen: 0 is its place in the player, 1 the whole of the window.
    private float full;
    private boolean fullShown;
    private ValueAnimator fullAnimator;
    private View black;
    private PlumaMusicClipControls clipControls;
    private PlumaMusicClip.Asking asking;

    private MessageObject message;
    private TL_plumaMusic.TL_plumaMusicTrack track;
    private int account;
    private int place = -1;
    private PlumaMusicDownloads.State downloadState;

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
        stage = new PlumaMusicStage(context, resourcesProvider, this::tapStage);
        clipSwitch = new PlumaMusicClipSwitch(context, ink, inverse, this::chooseClip);
        paneHolder = new FrameLayout(context);

        names = new LinearLayout(context);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setGravity(Gravity.CENTER_VERTICAL);
        title = PlumaMusicUi.textView(context, 21, true, 1);
        title.setTextColor(ink);
        performer = PlumaMusicUi.textView(context, 18, false, 1);
        PlumaMusicUi.glide(title, true);
        PlumaMusicUi.glide(performer, true);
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
        times.addView(passed, PlumaMusicUi.at(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, false, Gravity.TOP, 0, 0, 0, 0));
        times.addView(left, PlumaMusicUi.at(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, true, Gravity.TOP, 0, 0, 0, 0));
        controls.addView(times, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 18, SIDE, -4, SIDE, 0));

        playGlyph = new PlumaMusicGlyph(PlumaMusicGlyph.Kind.PLAY, 46, ink);
        waiting = new CircularProgressDrawable(dp(36), dp(3), ink);
        play = new ImageView(context);
        play.setScaleType(ImageView.ScaleType.CENTER);
        waiting.setCallback(play);
        play.setOnClickListener(PlumaMusicUi.felt(v -> toggle()));
        final ImageView back = transport(context, PlumaMusicGlyph.Kind.PREVIOUS, R.string.AccDescrPrevious, v -> turn(false));
        final ImageView ahead = transport(context, PlumaMusicGlyph.Kind.NEXT, R.string.Next, v -> turn(true));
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
        downloadButton = bottomButton(context, R.drawable.msg_download, R.string.PlumaMusicDownload, v -> toggleDownload());
        downloadButton.clearColorFilter();
        downloadSign = new PlumaMusicDownloadSign(22, Theme.multAlpha(ink, 0.8f));
        downloadButton.setImageDrawable(downloadSign);
        nextButton = bottomButton(context, R.drawable.msg_list, R.string.PlumaMusicUpNext, v -> show(pane == Pane.NEXT ? Pane.COVER : Pane.NEXT));
        for (ImageView button : new ImageView[]{lyricsButton, downloadButton, nextButton}) {
            final FrameLayout place = new FrameLayout(context);
            place.addView(button, LayoutHelper.createFrame(48, 40, Gravity.CENTER));
            org.telegram.ui.Components.ScaleStateListAnimator.apply(button, 0.12f, 1.8f);
            bottom.addView(place, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f));
        }
        controls.addView(bottom, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 14, 0, 14, 0));

        for (View view : new View[]{stage, paneHolder, names, like, more, forward, clipSwitch, controls}) {
            root.addView(view);
        }
        setCustomView(root);
        // What was done is told over the sheet, between the picture and the names.
        notices = new android.widget.FrameLayout(context);
        container.addView(notices, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));
        update(false);
    }

    @Override
    protected boolean canDismissWithSwipe() {
        // A finger that moves a row, or the words back, does not move the sheet.
        return !fullShown && !line.isDragging() && !(pane == Pane.NEXT && next.keepsTouch()) && !(pane == Pane.LYRICS && lyrics.keepsTouch());
    }

    // Back takes away what lies over the player before the player itself.
    @Override
    public void onBackPressed() {
        if (fullShown) {
            setFull(false);
        } else if (pane != Pane.COVER) {
            show(Pane.COVER);
        } else {
            super.onBackPressed();
        }
    }

    private void turn(boolean next) {
        if (next) {
            MediaController.getInstance().playNextMessage();
        } else {
            MediaController.getInstance().playPreviousMessage();
        }
    }

    private ImageView round(Context context, int icon, int description, View.OnClickListener onClick) {
        final ImageView view = PlumaMusicUi.icon(context, icon, description);
        view.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(36), Theme.multAlpha(ink, 0.13f), Theme.multAlpha(ink, 0.25f)));
        view.setPadding(dp(8), dp(8), dp(8), dp(8));
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setOnClickListener(PlumaMusicUi.felt(onClick));
        return view;
    }

    private ImageView transport(Context context, PlumaMusicGlyph.Kind kind, int description, View.OnClickListener onClick) {
        final ImageView view = new ImageView(context);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setImageDrawable(new PlumaMusicGlyph(kind, 36, ink));
        view.setContentDescription(LocaleController.getString(description));
        view.setOnClickListener(PlumaMusicUi.felt(onClick));
        return view;
    }

    private ImageView bottomButton(Context context, int icon, int description, View.OnClickListener onClick) {
        final ImageView view = PlumaMusicUi.icon(context, icon, description);
        view.setOnClickListener(PlumaMusicUi.felt(onClick));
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
        shownSheet = new WeakReference<>(this);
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
        forgetClip();
        turnScreen(false);
        stage.close();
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
        final int now = MediaController.getInstance().getPlumaPlace();
        if (another) {
            forgetClip();
            stage.set(track, !animated || place < 0 ? 0 : now > place == MediaController.getInstance().isPlumaOrderForward() ? 1 : -1);
            root.setColours(track);
            PlumaMusicUi.change(title, PlumaMusicUi.title(track, resourcesProvider), animated);
            title.setTextColor(ink);
            PlumaMusicUi.change(performer, track.performer, animated);
            downloadState = null;
            if (lyrics != null && pane == Pane.LYRICS) {
                lyrics.set(account, track);
            }
            freshen();
        }
        place = now;
        if (!playing.watched && fullShown) {
            setFull(false);
        }
        stage.setClip(playing.watched, playing.watched ? clipAspect : 1, animated);
        clipSwitch.set(playing.watched, asking != null, animated);
        showSwitch(track.has_clip || playing.watched, animated);
        if (lyrics != null) {
            lyrics.setFollows(!playing.watched);
        }
        final boolean waits = PlumaMusicPlayer.isWaiting(), plays = PlumaMusicPlayer.isPlaying();
        playGlyph.setPlaying(plays, animated);
        wait(waits);
        play.setContentDescription(LocaleController.getString(plays ? R.string.AccActionPause : R.string.AccActionPlay));
        line.setEnabled(!waits);
        scaleCover(plays || waits || playing.watched ? 1 : 0.86f, animated);
        if (clipControls != null) {
            clipControls.set(message, track);
            clipControls.setPlaying(plays);
        }
        updateLike(animated && !another);
        updateDownload();
        if (next != null) {
            next.update();
        }
        updateProgress();
    }

    // The circle in the place of the button comes when the wait is one to notice.
    private final Runnable showWaiting = () -> play().setImageDrawable(waiting());

    private ImageView play() {
        return play;
    }

    private CircularProgressDrawable waiting() {
        return waiting;
    }

    private void wait(boolean waits) {
        AndroidUtilities.cancelRunOnUIThread(showWaiting);
        if (!waits) {
            play.setImageDrawable(playGlyph);
        } else if (play.getDrawable() != waiting) {
            AndroidUtilities.runOnUIThread(showWaiting, 350);
        }
    }

    // --- The clip ---

    private float clipAspect = 16 / 9f;

    private void showSwitch(boolean shown, boolean animated) {
        if (shown == (clipSwitch.getTag() != null)) {
            return;
        }
        clipSwitch.setTag(shown ? this : null);
        clipSwitch.animate().cancel();
        if (shown) {
            clipSwitch.setVisibility(View.VISIBLE);
        }
        if (!animated) {
            clipSwitch.setAlpha(shown ? 1 : 0);
            clipSwitch.setVisibility(shown ? View.VISIBLE : View.GONE);
            return;
        }
        clipSwitch.setScaleX(shown ? 0.8f : 1);
        clipSwitch.setScaleY(shown ? 0.8f : 1);
        clipSwitch.animate().alpha(shown ? 1 : 0).scaleX(shown ? 1 : 0.8f).scaleY(shown ? 1 : 0.8f).setDuration(260)
                .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).withEndAction(shown ? null : () -> clipSwitch.setVisibility(View.GONE)).start();
    }

    private void forgetClip() {
        if (asking != null) {
            asking.cancel();
            asking = null;
        }
    }

    // The song plays on until its clip is here.
    private void chooseClip(boolean wanted) {
        final PlumaMusicFile playing = PlumaMusicPlayer.current();
        if (playing == null) {
            return;
        }
        PlumaMusicUi.thud();
        final boolean asked = asking != null;
        forgetClip();
        if (!wanted || asked) {
            clipSwitch.set(playing.watched && wanted, false, true);
            if (!wanted) {
                PlumaMusicClip.take(playing, null);
            }
            return;
        }
        asking = PlumaMusicClip.ask(account, track.id, (clip, error) -> {
            asking = null;
            final PlumaMusicFile now = PlumaMusicPlayer.current();
            if (now != playing || isDismissed()) {
                return;
            }
            if (clip == null) {
                clipSwitch.set(false, false, true);
                PlumaMusicUi.wrong();
                if (PlumaMusicRules.TRACK_UNAVAILABLE.equals(error)) { // there is none after all
                    track.has_clip = false;
                    showSwitch(false, true);
                    BulletinFactory.of(notices, null).createErrorBulletin(LocaleController.getString(R.string.PlumaMusicNoClip)).show();
                    return;
                }
                BulletinFactory.of(notices, null).createErrorBulletin(PlumaMusicRules.PREPARING.equals(error) || PlumaMusicRules.floodWait(error) > 0
                        ? PlumaMusicApi.message(error, R.string.PlumaMusicClipUnavailable) : LocaleController.getString(R.string.PlumaMusicClipUnavailable)).show();
                return;
            }
            clipAspect = PlumaMusicClip.aspectOf(clip);
            PlumaMusicClip.take(playing, clip);
        });
        clipSwitch.set(false, asking != null, true);
    }

    private void tapStage() {
        if (fullShown) {
            clipControls.toggle();
        } else if (pane != Pane.COVER) {
            PlumaMusicUi.tick();
            show(Pane.COVER);
        } else if (PlumaMusicPlayer.current() != null && PlumaMusicPlayer.current().watched) {
            PlumaMusicUi.thud();
            setFull(true);
        }
    }

    // The clip grows out of its place to the whole screen, and back.
    private void setFull(boolean shown) {
        if (fullShown == shown) {
            return;
        }
        fullShown = shown;
        if (shown && black == null) {
            black = new View(getContext());
            black.setBackgroundColor(0xff000000);
            black.setClickable(true);
            clipControls = new PlumaMusicClipControls(getContext(), this::toggle, () -> setFull(false));
            root.addView(black);
            root.addView(clipControls);
            clipControls.set(message, track);
            clipControls.setPlaying(PlumaMusicPlayer.isPlaying());
        }
        if (shown) {
            for (ViewGroup up = root; up != null && up != container.getParent(); up = up.getParent() instanceof ViewGroup ? (ViewGroup) up.getParent() : null) {
                up.setClipChildren(false);
                up.setClipToPadding(false);
            }
            black.bringToFront();
            stage.bringToFront();
            clipControls.bringToFront();
            black.setVisibility(View.VISIBLE);
            clipControls.progress();
        } else {
            clipControls.show(false);
        }
        bars(!shown);
        turnScreen(shown);
        if (fullAnimator != null) {
            fullAnimator.cancel();
        }
        fullAnimator = ValueAnimator.ofFloat(full, shown ? 1 : 0);
        fullAnimator.setDuration(480);
        fullAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        fullAnimator.addUpdateListener(animator -> {
            full = (Float) animator.getAnimatedValue();
            root.place();
        });
        fullAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled) {
                    return;
                }
                if (fullShown) {
                    clipControls.show(true);
                } else {
                    black.setVisibility(View.GONE);
                    for (View view : new View[]{paneHolder, names, like, more, forward, clipSwitch, controls}) {
                        view.bringToFront();
                    }
                }
            }
        });
        fullAnimator.start();
    }

    // A wide clip lies across the screen as the system itself does: with its bars, its gestures and
    // its volume. What the app had asked for comes back with the player.
    private Integer orientation;

    private void turnScreen(boolean across) {
        final Activity activity = AndroidUtilities.findActivity(getContext());
        if (activity == null) {
            return;
        }
        if (across && orientation == null && stage.aspect() > 1 && !AndroidUtilities.isTablet()) {
            orientation = activity.getRequestedOrientation();
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        } else if (!across && orientation != null) {
            activity.setRequestedOrientation(orientation);
            orientation = null;
        }
    }

    private void bars(boolean shown) {
        if (getWindow() == null) {
            return;
        }
        final WindowInsetsControllerCompat bars = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (shown) {
            bars.show(WindowInsetsCompat.Type.systemBars());
        } else {
            bars.hide(WindowInsetsCompat.Type.systemBars());
        }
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
            final PlumaMusicFile playing = PlumaMusicPlayer.current();
            showSwitch(now.has_clip || playing != null && playing.watched, true);
            if (!track.performer.equals(now.performer)) {
                track.performer = now.performer; // everybody it is by may have become known since
                PlumaMusicUi.change(performer, track.performer, true);
            }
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
        if (fullShown) {
            clipControls.progress();
        }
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

    private void updateLike(boolean animated) {
        final boolean saved = PlumaMusicLibrary.getInstance(account).hasTrack(track.id);
        PlumaMusicUi.change(like, saved ? R.drawable.media_like_active : R.drawable.msg_input_like, ink, animated);
        like.setContentDescription(LocaleController.getString(saved ? R.string.PlumaMusicRemoveFromLibrary : R.string.PlumaMusicAddToLibrary));
    }

    private void toggleDownload() {
        final PlumaMusicDownloads downloads = PlumaMusicDownloads.getInstance(account);
        final PlumaMusicDownloads.State state = downloads.stateOf(Collections.singletonList(track));
        if (state == PlumaMusicDownloads.State.NONE) {
            actions().download(Collections.singletonList(track), null);
        } else {
            actions().removeDownload(Collections.singletonList(track), state == PlumaMusicDownloads.State.DONE);
        }
    }

    private void updateDownload() {
        final PlumaMusicDownloads downloads = PlumaMusicDownloads.getInstance(account);
        final PlumaMusicDownloads.State state = downloads.stateOf(Collections.singletonList(track));
        final boolean loading = state == PlumaMusicDownloads.State.LOADING, done = state == PlumaMusicDownloads.State.DONE;
        final boolean known = downloadState != null;
        downloadSign.set(state, downloads.progressOf(track.id), known);
        if (known && done && downloadState == PlumaMusicDownloads.State.LOADING) {
            PlumaMusicUi.done();
            actions().downloaded();
        }
        downloadState = state;
        downloadButton.setContentDescription(LocaleController.getString(done ? R.string.PlumaMusicRemoveDownload : loading ? R.string.AccActionCancelDownload : R.string.PlumaMusicDownload));
    }

    @Override
    public void onMusicLibraryChanged() {
        updateLike(true);
    }

    @Override
    public void onMusicDownloads() {
        updateDownload();
    }

    private PlumaMusicActions actions() {
        return new PlumaMusicActions(LaunchActivity.getSafeLastFragment(), account, container, this::dismiss).noticesIn(notices);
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
        PlumaMusicShare.open(getContext(), null, () -> BulletinFactory.of(notices, null), PlumaMusicItem.of(track), resourcesProvider);
    }

    // --- The panes ---

    private void show(Pane shown) {
        if (pane == shown) {
            return;
        }
        if (PlumaMusicPlayer.current() == null) {
            return;
        }
        pane = shown;
        stage.setSkips(shown == Pane.COVER);
        if (shown == Pane.LYRICS) {
            if (lyrics == null) {
                lyrics = new PlumaMusicLyrics(getContext(), ink);
                paneHolder.addView(lyrics, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            }
            lyrics.setFollows(!PlumaMusicPlayer.current().watched);
            lyrics.set(account, track);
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
                    view.setTranslationY(dp(36));
                    view.animate().alpha(1).translationY(0).setDuration(380).setStartDelay(60).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
                } else {
                    view.animate().alpha(0).translationY(dp(24)).setDuration(160).setStartDelay(0).setInterpolator(CubicBezierInterpolator.EASE_IN).withEndAction(() -> view.setVisibility(View.GONE)).start();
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
        private final int[] origin = new int[2];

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

        // The colours of the sheet come from the cover, also from one that is found later.
        private TL_plumaMusic.TL_plumaMusicTrack coloured;
        private final PlumaMusicCovers.Waiter waiter = () -> setColours(coloured);

        void setColours(TL_plumaMusic.TL_plumaMusicTrack track) {
            coloured = track;
            PlumaMusicCovers.getInstance(currentAccount).want(track, waiter);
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
            stage.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY));
            clipSwitch.measure(0, 0);
            if (black != null) {
                final int w = container.getMeasuredWidth(), h = container.getMeasuredHeight();
                black.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
                clipControls.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            }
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
            stage.layout(0, 0, stage.getMeasuredWidth(), stage.getMeasuredHeight());
            clipSwitch.layout((width - clipSwitch.getMeasuredWidth()) / 2, dp(20), (width + clipSwitch.getMeasuredWidth()) / 2, dp(20) + clipSwitch.getMeasuredHeight());
            if (black != null) {
                getLocationInWindow(origin);
                black.layout(-origin[0], -origin[1], black.getMeasuredWidth() - origin[0], black.getMeasuredHeight() - origin[1]);
                clipControls.layout(0, 0, clipControls.getMeasuredWidth(), clipControls.getMeasuredHeight());
            }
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
            final int width = getWidth(), height = getHeight(), side = stage.getMeasuredWidth();
            if (width == 0 || side == 0) {
                return;
            }
            final boolean rtl = LocaleController.isRTL;
            final int free = controlsTop(height) - dp(60) - coverTop();
            final float small = dp(56);
            final float largeX = (width - side) / 2f, largeY = coverTop() + Math.max(0, (free - side) / 2f);
            final float smallX = rtl ? width - dp(SIDE) - small : dp(SIDE), smallY = dp(60);
            final float shown = AndroidUtilities.lerp(side * coverScale, small, compact);
            float scale0 = shown / side;
            float x0 = AndroidUtilities.lerp(largeX + side / 2f, smallX + small / 2, compact);
            float y0 = AndroidUtilities.lerp(largeY + side / 2f, smallY + small / 2, compact);
            float corners = AndroidUtilities.lerp(1, side / small * 8 / 12, compact);
            if (full > 0 && black != null) {
                final int w = black.getWidth(), h = black.getHeight();
                final float middleX = black.getLeft() + w / 2f, middleY = black.getTop() + h / 2f;
                x0 = AndroidUtilities.lerp(x0, middleX, full);
                y0 = AndroidUtilities.lerp(y0, middleY, full);
                scale0 = AndroidUtilities.lerp(scale0, Math.min(w / (float) side, h / (side / stage.aspect())), full);
                corners *= 1 - full;
                black.setAlpha(Math.min(1, full * 1.4f));
                clipControls.setTranslationX(middleX - clipControls.getMeasuredWidth() / 2f);
                clipControls.setTranslationY(middleY - clipControls.getMeasuredHeight() / 2f);
            }
            stage.setPivotX(side / 2f);
            stage.setPivotY(side / 2f);
            stage.setScaleX(scale0);
            stage.setScaleY(scale0);
            stage.setTranslationX(x0 - side / 2f);
            stage.setTranslationY(y0 - side / 2f);
            stage.setCornerScale(corners);

            final float buttonsX = rtl ? dp(SIDE) : width - dp(SIDE) - dp(80);
            final float namesLargeY = controlsTop(height) - dp(62), namesSmallY = dp(58);
            final float y = AndroidUtilities.lerp(namesLargeY, namesSmallY, compact);
            final float inset = AndroidUtilities.lerp(0, dp(68), compact);
            names.setTranslationX(rtl ? width - dp(SIDE) - names.getMeasuredWidth() - inset : dp(SIDE) + inset);
            names.setTranslationY(y);
            if (notices != null) {
                notices.setTranslationY(AndroidUtilities.lerp(namesLargeY, controlsTop(height), compact) - height);
            }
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
