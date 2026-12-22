package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CircularProgressDrawable;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

// A track in a list: its picture or its number, its names, its menu. It follows the player: the
// track that plays has moving bars, one that waits for its file a turning circle. One the source
// has no recording of any more is grey and says so.
final class PlumaMusicTrackCell extends FrameLayout implements NotificationCenter.NotificationCenterDelegate, PlumaMusicDownloads.Listener {
    static final int HEIGHT = 60;

    // How a list shows its tracks.
    enum Look { COVER, NUMBER, CHART }

    private final Theme.ResourcesProvider resourcesProvider;
    private final PlumaMusicCoverView cover;
    private final ImageView state;
    private final TextView number;
    private final TextView title, subtitle;
    final ImageView menu;
    private final PlumaMusicUi.Bars bars = new PlumaMusicUi.Bars();
    private final CircularProgressDrawable waiting = new CircularProgressDrawable(dp(18), dp(2), Color.WHITE);
    private final GradientDrawable shade = new GradientDrawable();

    private TL_plumaMusic.TL_plumaMusicTrack track;
    private Look look = Look.COVER;
    private int place;
    private CharSequence second;
    private boolean divider;
    private float textStart;

    PlumaMusicTrackCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setWillNotDraw(false);

        cover = new PlumaMusicCoverView(context, resourcesProvider);
        addView(cover, PlumaMusicUi.at(48, 48, false, Gravity.CENTER_VERTICAL, PlumaMusicUi.MARGIN, 0, 0, 0));

        number = PlumaMusicUi.textView(context, 16, true, 1);
        number.setGravity(Gravity.CENTER);
        addView(number);

        state = new ImageView(context);
        state.setScaleType(ImageView.ScaleType.CENTER);
        shade.setCornerRadius(dp(6));
        shade.setColor(0x8c000000);
        waiting.setCallback(state);
        addView(state);

        title = PlumaMusicUi.textView(context, 16, false, 1);
        addView(title);
        subtitle = PlumaMusicUi.textView(context, 14, false, 1);
        addView(subtitle);

        menu = PlumaMusicUi.icon(context, R.drawable.ic_ab_other, R.string.AccDescrMoreOptions);
        addView(menu, PlumaMusicUi.at(44, 48, true, Gravity.CENTER_VERTICAL, 0, 0, 4, 0));
    }

    void set(TL_plumaMusic.TL_plumaMusicTrack track, Look look, int place, CharSequence second, boolean divider, View.OnClickListener onMenu) {
        this.track = track;
        this.place = place;
        this.divider = divider;
        if (this.look != look || textStart == 0) {
            this.look = look;
            layoutTexts();
        }
        cover.setVisibility(look == Look.NUMBER ? GONE : VISIBLE);
        number.setVisibility(look == Look.COVER ? GONE : VISIBLE);
        if (look != Look.NUMBER) {
            cover.set(track, 48, 6);
        }
        number.setText(LocaleController.formatNumber(place, ' '));
        title.setText(PlumaMusicUi.title(track, resourcesProvider));
        this.second = second != null ? second : track.performer;
        menu.setVisibility(onMenu == null ? GONE : VISIBLE);
        menu.setOnClickListener(onMenu);
        final float alpha = isGone() ? 0.45f : 1f;
        cover.setAlpha(alpha);
        title.setAlpha(alpha);
        number.setAlpha(alpha);
        update();
        invalidate();
    }

    // While the order of a playlist is changed the menu gives way to a handle; drag starts moving the row.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    void setHandle(Runnable drag) {
        menu.setImageResource(drag == null ? R.drawable.ic_ab_other : R.drawable.list_reorder);
        menu.setOnTouchListener(drag == null ? null : (view, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                drag.run();
            }
            return false;
        });
        if (drag != null) {
            menu.setVisibility(VISIBLE);
            menu.setContentDescription(LocaleController.getString(R.string.PlumaMusicChangeOrder));
        } else {
            menu.setContentDescription(LocaleController.getString(R.string.AccDescrMoreOptions));
        }
    }

    private void layoutTexts() {
        textStart = look == Look.NUMBER ? PlumaMusicUi.MARGIN + 36 : PlumaMusicUi.MARGIN + 60 + (look == Look.CHART ? 34 : 0);
        title.setLayoutParams(PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 22, false, Gravity.TOP, textStart, 9, 50, 0));
        subtitle.setLayoutParams(PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 20, false, Gravity.TOP, textStart, 31, 50, 0));
        number.setLayoutParams(PlumaMusicUi.at(look == Look.NUMBER ? 28 : 30, 24, false, Gravity.CENTER_VERTICAL, look == Look.NUMBER ? PlumaMusicUi.MARGIN : PlumaMusicUi.MARGIN + 54, 0, 0, 0));
        number.setTextSize(TypedValue.COMPLEX_UNIT_DIP, look == Look.NUMBER ? 15 : 16);
        state.setLayoutParams(look == Look.NUMBER
                ? PlumaMusicUi.at(28, 28, false, Gravity.CENTER_VERTICAL, PlumaMusicUi.MARGIN, 0, 0, 0)
                : PlumaMusicUi.at(48, 48, false, Gravity.CENTER_VERTICAL, PlumaMusicUi.MARGIN, 0, 0, 0));
    }

    // The source has no recording of it any more, and the device has none either.
    private boolean isGone() {
        return !PlumaMusicPlayer.isPlayable(UserConfig.selectedAccount, track);
    }

    private static CharSequence downloaded(CharSequence line) {
        final android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder("d ").append(line);
        final org.telegram.ui.Components.ColoredImageSpan icon = new org.telegram.ui.Components.ColoredImageSpan(R.drawable.msg_mini_download);
        icon.setScale(0.9f, 0.9f);
        text.setSpan(icon, 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    @Override
    public void onMusicDownloads() {
        update();
    }

    // What the player does with this track now.
    void update() {
        if (track == null) {
            return;
        }
        final boolean current = PlumaMusicPlayer.isCurrent(track.id);
        final boolean waits = current && PlumaMusicPlayer.isWaiting();
        final CharSequence line = isGone() ? LocaleController.getString(R.string.PlumaMusicTrackUnavailable)
                : waits ? LocaleController.getString(R.string.PlumaMusicPreparing) : second;
        // A small arrow says that the track is on the device.
        subtitle.setText(PlumaMusicDownloads.getInstance(UserConfig.selectedAccount).stateOf(track.id) == PlumaMusicDownloads.State.DONE && !waits ? downloaded(line) : line);
        subtitle.setVisibility(line.length() == 0 ? GONE : VISIBLE);
        title.setTranslationY(line.length() == 0 ? dp(10) : 0);
        final int accent = PlumaMusicUi.accent(resourcesProvider);
        title.setTextColor(current ? accent : PlumaMusicUi.text(resourcesProvider));
        subtitle.setTextColor(PlumaMusicUi.gray(resourcesProvider));
        number.setTextColor(look == Look.CHART ? PlumaMusicUi.text(resourcesProvider) : PlumaMusicUi.gray(resourcesProvider));
        PlumaMusicUi.tint(menu, PlumaMusicUi.gray(resourcesProvider));
        menu.setBackground(Theme.createSelectorDrawable(PlumaMusicUi.press(resourcesProvider), Theme.RIPPLE_MASK_CIRCLE_20DP));
        state.setVisibility(current ? VISIBLE : GONE);
        if (look == Look.NUMBER) {
            number.setVisibility(current ? GONE : VISIBLE);
        }
        if (current) {
            state.setBackground(look == Look.NUMBER ? null : shade);
            final int color = look == Look.NUMBER ? accent : Color.WHITE;
            bars.setColor(color);
            waiting.setColor(color);
            bars.setMoving(!waits && PlumaMusicPlayer.isPlaying());
            final Drawable shown = waits ? waiting : bars;
            if (state.getDrawable() != shown) {
                state.setImageDrawable(shown);
            }
        } else {
            state.setImageDrawable(null);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(HEIGHT), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (divider) {
            final float start = dp(textStart);
            canvas.drawLine(LocaleController.isRTL ? 0 : start, getHeight() - 1, LocaleController.isRTL ? getWidth() - start : getWidth(), getHeight() - 1,
                    Theme.getThemePaint(Theme.key_paint_divider, resourcesProvider));
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        observe(true);
        PlumaMusicDownloads.getInstance(UserConfig.selectedAccount).addListener(this);
        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        observe(false);
        PlumaMusicDownloads.getInstance(UserConfig.selectedAccount).removeListener(this);
    }

    private void observe(boolean on) {
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            for (int id : new int[]{NotificationCenter.messagePlayingDidStart, NotificationCenter.messagePlayingPlayStateChanged, NotificationCenter.messagePlayingDidReset}) {
                if (on) {
                    NotificationCenter.getInstance(account).addObserver(this, id);
                } else {
                    NotificationCenter.getInstance(account).removeObserver(this, id);
                }
            }
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        update();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (track == null) {
            return;
        }
        info.setClassName("android.widget.Button");
        final String action = isGone() ? null
                : LocaleController.getString(PlumaMusicPlayer.isCurrent(track.id) && PlumaMusicPlayer.isPlaying() ? R.string.AccActionPause : R.string.AccActionPlay);
        info.setText(android.text.TextUtils.join(", ", new Object[]{
                look == Look.COVER ? track.title : place + ", " + track.title, subtitle.getText(),
                AndroidUtilities.formatShortDuration(track.duration)}) + (action == null ? "" : ", " + action));
    }

    // One of these for each track of a list: shows a track with its list's look.
    static final class Factory extends UItem.UItemFactory<PlumaMusicTrackCell> {
        static {
            setup(new Factory());
        }

        @Override
        public PlumaMusicTrackCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return PlumaMusicUi.row(new PlumaMusicTrackCell(context, resourcesProvider));
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            final PlumaMusicTrackCell cell = (PlumaMusicTrackCell) view;
            cell.set((TL_plumaMusic.TL_plumaMusicTrack) item.object, (Look) item.object2, item.intValue, item.subtext, !item.hideDivider, item.clickCallback);
            cell.setHandle(!item.locked ? null : () -> listView.itemTouchHelper.startDrag(listView.getChildViewHolder(cell)));
        }

        static UItem of(TL_plumaMusic.TL_plumaMusicTrack track, Look look, int place, CharSequence second, boolean last, View.OnClickListener onMenu) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.id = Long.hashCode(track.id);
            item.object = track;
            item.object2 = look;
            item.intValue = place;
            item.subtext = second;
            item.hideDivider = last;
            item.clickCallback = onMenu;
            item.checked = track.unavailable;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return ((TL_plumaMusic.TL_plumaMusicTrack) a.object).id == ((TL_plumaMusic.TL_plumaMusicTrack) b.object).id;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.object == b.object && a.checked == b.checked && a.object2 == b.object2 && a.intValue == b.intValue && a.hideDivider == b.hideDivider
                    && a.locked == b.locked && android.text.TextUtils.equals(a.subtext, b.subtext);
        }
    }
}
