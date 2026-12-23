package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;

// The way around the section, at the middle of the screen's edge, where the thumb is: the home and
// the library in one capsule, whose mark follows the finger that moves the pages, and under it the
// search in a circle. A finger that goes along the bar changes the pages as it passes them; the
// search, with its keyboard, opens where the finger leaves the screen.
@SuppressLint("ViewConstructor")
final class PlumaMusicBar extends LinearLayout {
    interface Delegate {
        void onSection(PlumaMusicActivity.Section section);
    }

    private static final int SIDE = 48, INSIDE = 4, GAP = 10;
    // The glass draws its shadow inside the view.
    private static final int GLASS = 7;

    private final Theme.ResourcesProvider resourcesProvider;
    private final Delegate delegate;
    private final FrameLayout capsule;
    private final ImageView search, home, library;
    private final View mark;
    private float progress;
    private boolean shown = true;

    PlumaMusicBar(Context context, Theme.ResourcesProvider resourcesProvider, BlurredBackgroundDrawableViewFactory glass, Delegate delegate) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.delegate = delegate;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setOrientation(VERTICAL);
        setClipChildren(false);
        capsule = new FrameLayout(context);
        onGlass(capsule, glass);
        mark = new View(context);
        capsule.addView(mark, LayoutHelper.createFrame(SIDE - INSIDE * 2, SIDE - INSIDE * 2, Gravity.TOP | Gravity.LEFT, GLASS + INSIDE, GLASS + INSIDE, 0, 0));
        home = icon(context, 0, R.string.PlumaMusicMain, delegate, PlumaMusicActivity.Section.HOME);
        library = icon(context, 0, R.string.PlumaMusicLibrary, delegate, PlumaMusicActivity.Section.LIBRARY);
        home.setImageDrawable(new PlumaMusicGlyph(PlumaMusicGlyph.Kind.HOME, 24, 0xff000000));
        library.setImageDrawable(new PlumaMusicGlyph(PlumaMusicGlyph.Kind.LIBRARY, 24, 0xff000000));
        capsule.addView(home, LayoutHelper.createFrame(SIDE, SIDE, Gravity.TOP | Gravity.LEFT, GLASS, GLASS, 0, 0));
        capsule.addView(library, LayoutHelper.createFrame(SIDE, SIDE, Gravity.TOP | Gravity.LEFT, GLASS, GLASS + SIDE - INSIDE, 0, 0));
        addView(capsule, LayoutHelper.createLinear(SIDE + GLASS * 2, SIDE * 2 - INSIDE + GLASS * 2));

        search = icon(context, R.drawable.outline_header_search, R.string.Search, delegate, PlumaMusicActivity.Section.SEARCH);
        onGlass(search, glass);
        addView(search, LayoutHelper.createLinear(SIDE + GLASS * 2, SIDE + GLASS * 2, 0, GAP - GLASS * 2, 0, 0));
        updateColors();
    }

    private static ImageView icon(Context context, int icon, int description, Delegate delegate, PlumaMusicActivity.Section section) {
        final ImageView view = PlumaMusicUi.icon(context, icon, description);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setBackground(null);
        view.setOnClickListener(PlumaMusicUi.felt(v -> delegate.onSection(section)));
        ScaleStateListAnimator.apply(view, 0.12f, 1.8f);
        return view;
    }

    private void onGlass(View view, BlurredBackgroundDrawableViewFactory glass) {
        view.setBackground(glass.create(view)
                .setColorProvider(BlurredBackgroundProviderImpl.topPanel(resourcesProvider))
                .setRadius(dp(SIDE / 2f))
                .setPadding(dp(GLASS)));
    }

    // --- The finger along the bar ---

    private final int slop;
    private float downY;
    private boolean moving;
    private PlumaMusicActivity.Section under;

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downY = event.getY();
            moving = false;
            // Neither the list nor the pages under the bar take this finger.
            getParent().requestDisallowInterceptTouchEvent(true);
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && !moving && Math.abs(event.getY() - downY) > slop) {
            moving = true;
            under = progress < 0.5f ? PlumaMusicActivity.Section.HOME : PlumaMusicActivity.Section.LIBRARY;
            grow(true);
            follow(event.getY());
        }
        return moving;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!moving) {
            return super.onTouchEvent(event);
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            follow(event.getY());
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            moving = false;
            grow(false);
            if (under == PlumaMusicActivity.Section.SEARCH) {
                light(false);
                if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    delegate.onSection(under);
                }
            }
        }
        return true;
    }

    private void follow(float y) {
        final float first = capsule.getTop() + dp(GLASS + SIDE / 2f), second = first + dp(SIDE - INSIDE), third = search.getTop() + search.getHeight() / 2f;
        final PlumaMusicActivity.Section now = y < (first + second) / 2 ? PlumaMusicActivity.Section.HOME
                : y < (second + third) / 2 ? PlumaMusicActivity.Section.LIBRARY : PlumaMusicActivity.Section.SEARCH;
        if (now == under) {
            return;
        }
        PlumaMusicUi.tick();
        light(now == PlumaMusicActivity.Section.SEARCH);
        under = now;
        if (now != PlumaMusicActivity.Section.SEARCH && now != (progressTo < 0.5f ? PlumaMusicActivity.Section.HOME : PlumaMusicActivity.Section.LIBRARY)) {
            delegate.onSection(now);
        }
    }

    private void grow(boolean grown) {
        final float scale = grown ? 1.08f : 1;
        animate().scaleX(scale).scaleY(scale).alpha(1).translationX(0).setDuration(grown ? 180 : 320).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).withEndAction(null).start();
    }

    // The search under the finger: it opens when the finger leaves.
    private void light(boolean on) {
        PlumaMusicUi.tint(search, on ? PlumaMusicUi.accent(resourcesProvider) : PlumaMusicUi.text(resourcesProvider));
        search.animate().scaleX(on ? 1.12f : 1).scaleY(on ? 1.12f : 1).setDuration(200).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
    }

    // Where the pages go: 0 is the home, 1 the library.
    private float progressTo;

    void setTarget(float to) {
        progressTo = to;
    }

    // 0 is the home, 1 the library, between them a finger moves the pages.
    void setProgress(float progress) {
        this.progress = progress;
        mark.setTranslationY(dp(SIDE - INSIDE) * progress);
        final float middle = 1 - Math.abs(progress - 0.5f) * 2;
        mark.setScaleY(1 + 0.22f * middle);
        mark.setScaleX(1 - 0.1f * middle);
        final int accent = PlumaMusicUi.accent(resourcesProvider), ink = PlumaMusicUi.text(resourcesProvider);
        PlumaMusicUi.tint(home, ColorUtils.blendARGB(accent, ink, progress));
        PlumaMusicUi.tint(library, ColorUtils.blendARGB(ink, accent, progress));
        home.setSelected(progress < 0.5f);
        library.setSelected(progress >= 0.5f);
    }

    // It leaves over the edge while the user searches: the rows of the results have their menus there.
    void show(boolean show, boolean animated) {
        if (shown == show) {
            return;
        }
        shown = show;
        animate().cancel();
        final float away = dp(SIDE + 28) * (LocaleController.isRTL ? -1 : 1);
        if (!animated) {
            setTranslationX(show ? 0 : away);
            setVisibility(show ? VISIBLE : GONE);
            return;
        }
        setVisibility(VISIBLE);
        animate().translationX(show ? 0 : away).alpha(show ? 1 : 0).setDuration(show ? 420 : 240)
                .setInterpolator(show ? CubicBezierInterpolator.EASE_OUT_QUINT : CubicBezierInterpolator.EASE_IN)
                .withEndAction(show ? null : () -> setVisibility(GONE)).start();
    }

    // While the list moves the bar lets it be seen.
    void setQuiet(boolean quiet) {
        if (shown && !moving) {
            animate().alpha(quiet ? 0.55f : 1).translationX(quiet ? dp(6) * (LocaleController.isRTL ? -1 : 1) : 0).setDuration(quiet ? 180 : 320)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).withEndAction(null).start();
        }
    }

    void updateColors() {
        PlumaMusicUi.tint(search, PlumaMusicUi.text(resourcesProvider));
        mark.setBackground(Theme.createRoundRectDrawable(dp(SIDE / 2f - INSIDE), Theme.multAlpha(PlumaMusicUi.accent(resourcesProvider), 0.16f)));
        setProgress(progress);
    }
}
