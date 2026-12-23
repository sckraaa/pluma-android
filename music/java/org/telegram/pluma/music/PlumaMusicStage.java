package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Outline;
import android.graphics.SurfaceTexture;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MediaController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.VideoPlayer;

// The picture of the player's sheet: the cover of the track, or its clip in the same place, which
// the square turns into. A double tap on its sides moves the music.
@SuppressLint("ViewConstructor")
final class PlumaMusicStage extends FrameLayout {
    interface Delegate {
        void onStageTap();
    }

    private static final int RADIUS = 12;
    private static final long SERIES_MS = 650, DOUBLE_MS = 260;

    private final Delegate delegate;
    private final PlumaMusicSkip skip;
    private final int slop;
    private PlumaMusicCoverView cover, old;
    private final Theme.ResourcesProvider resourcesProvider;

    private TextureView picture;
    private Surface surface;
    private boolean clip, drawn;
    private float aspect = 16 / 9f;
    // 0 is the square of a cover, 1 the rectangle of a clip.
    private float wide;
    private ValueAnimator wideAnimator;
    private float cornerScale = 1;
    // The finger cannot jump in a small picture.
    private boolean skips = true;

    PlumaMusicStage(Context context, Theme.ResourcesProvider resourcesProvider, Delegate delegate) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.delegate = delegate;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        cover = new PlumaMusicCoverView(context, resourcesProvider);
        addView(cover, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        skip = new PlumaMusicSkip(context);
        addView(skip, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                final int cut = cut();
                outline.setRoundRect(0, cut, getWidth(), getHeight() - cut, dp(RADIUS) * cornerScale);
            }
        });
        setClipToOutline(true);
    }

    // So much of the square is above the rectangle of the clip, and below it.
    private int cut() {
        return (int) (Math.max(0, getHeight() - getWidth() / aspect) / 2 * wide);
    }

    float aspect() {
        return aspect;
    }

    // The corners when the picture is drawn larger or smaller than it is, up to none.
    void setCornerScale(float scale) {
        if (cornerScale != scale) {
            cornerScale = scale;
            invalidateOutline();
        }
    }

    void setSkips(boolean skips) {
        this.skips = skips;
    }

    // Another track: its cover comes from the side the music goes to, 0 is with no animation.
    void set(TL_plumaMusic.TL_plumaMusicTrack track, int direction) {
        if (direction == 0 || getWidth() == 0 || !isShown() || clip) {
            cover.set(track, 360, RADIUS);
            return;
        }
        if (old != null) {
            old.animate().cancel();
            removeView(old);
        }
        final PlumaMusicCoverView leaving = old = cover;
        cover = new PlumaMusicCoverView(getContext(), resourcesProvider);
        cover.set(track, 360, RADIUS);
        addView(cover, 0, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        final float side = getWidth();
        cover.setTranslationX(side * direction);
        cover.animate().translationX(0).setDuration(420).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
        leaving.animate().translationX(-side * 0.35f * direction).alpha(0).setDuration(420).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).withEndAction(() -> {
            removeView(leaving);
            if (old == leaving) {
                old = null;
            }
        }).start();
        cover.bringToFront();
        skip.bringToFront();
    }

    // --- The clip ---

    void setClip(boolean on, float aspect, boolean animated) {
        if (on) {
            this.aspect = aspect;
        }
        if (clip == on) {
            if (on) {
                attach();
            }
            return;
        }
        clip = on;
        setKeepScreenOn(on);
        if (on) {
            drawn = false;
            picture = new TextureView(getContext());
            picture.setOpaque(false);
            picture.setAlpha(0);
            picture.setSurfaceTextureListener(new Listener());
            addView(picture, 0);
            picture.bringToFront();
            skip.bringToFront();
            requestLayout();
            // The square waits for the first picture of the clip, then turns into it.
        } else {
            final TextureView leaving = picture;
            picture = null;
            detach();
            leaving.animate().cancel();
            leaving.animate().alpha(0).setDuration(animated ? 260 : 0).withEndAction(() -> removeView(leaving)).start();
            widen(0, animated);
        }
    }

    private void widen(float to, boolean animated) {
        if (wideAnimator != null) {
            wideAnimator.cancel();
        }
        if (!animated) {
            wide = to;
            invalidateOutline();
            return;
        }
        wideAnimator = ValueAnimator.ofFloat(wide, to);
        wideAnimator.setDuration(460);
        wideAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        wideAnimator.addUpdateListener(animator -> {
            wide = (Float) animator.getAnimatedValue();
            invalidateOutline();
        });
        wideAnimator.start();
    }

    // The player is made anew for each recording: the picture is given to the one of now.
    void attach() {
        final VideoPlayer player = MediaController.getInstance().getPlumaPlayer();
        if (player != null && surface != null && clip) {
            player.setSurface(surface);
        }
    }

    private void detach() {
        final VideoPlayer player = MediaController.getInstance().getPlumaPlayer();
        if (player != null) {
            player.setSurface(null);
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }

    // The sheet is closed: the clip goes on without its picture.
    void close() {
        if (clip) {
            detach();
        }
    }

    private final class Listener implements TextureView.SurfaceTextureListener {
        @Override
        public void onSurfaceTextureAvailable(@NonNull SurfaceTexture texture, int width, int height) {
            surface = new Surface(texture);
            attach();
        }

        @Override
        public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture texture, int width, int height) {
        }

        @Override
        public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture texture) {
            if (clip) {
                detach();
            }
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(@NonNull SurfaceTexture texture) {
            if (!drawn && picture != null) {
                drawn = true;
                picture.animate().alpha(1).setDuration(320).start();
                widen(1, true);
            }
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (picture != null) {
            picture.measure(MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.round(getMeasuredWidth() / aspect), MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (picture != null) {
            final int top = (getHeight() - picture.getMeasuredHeight()) / 2;
            picture.layout(0, top, picture.getMeasuredWidth(), top + picture.getMeasuredHeight());
        }
        if (changed) {
            invalidateOutline();
        }
    }

    // --- The finger ---

    private float downX, downY;
    private boolean moved;
    private long tappedAt, skippedAt;
    private boolean tappedForward;
    private final Runnable single = this::tap;

    private void tap() {
        tappedAt = 0;
        delegate.onStageTap();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                moved = false;
                break;
            case MotionEvent.ACTION_MOVE:
                moved |= Math.abs(event.getX() - downX) > slop || Math.abs(event.getY() - downY) > slop;
                break;
            case MotionEvent.ACTION_CANCEL:
                moved = true;
                break;
            case MotionEvent.ACTION_UP:
                if (!moved) {
                    up(event.getX(), event.getY());
                }
                break;
        }
        return true;
    }

    private void up(float x, float y) {
        final long now = SystemClock.uptimeMillis();
        removeCallbacks(single);
        final boolean forward = x > getWidth() / 2f;
        final boolean side = x < getWidth() * 0.4f || x > getWidth() * 0.6f;
        final boolean series = now - skippedAt < SERIES_MS, second = now - tappedAt < DOUBLE_MS && tappedForward == forward;
        if (skips && side && (series || second)) {
            tappedAt = 0;
            if (jump(forward, x, y)) {
                skippedAt = now;
            }
            return;
        }
        if (!skips) {
            tap();
            return;
        }
        tappedAt = now;
        tappedForward = forward;
        postDelayed(single, DOUBLE_MS);
    }

    boolean jump(boolean forward, float x, float y) {
        if (!PlumaMusicPlayer.skip(forward ? PlumaMusicSkip.SECONDS : -PlumaMusicSkip.SECONDS)) {
            return false;
        }
        PlumaMusicUi.tick();
        skip.show(forward, x, y);
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(single);
        close();
        AndroidUtilities.runOnUIThread(() -> {
            if (wideAnimator != null) {
                wideAnimator.cancel();
            }
        });
    }
}
