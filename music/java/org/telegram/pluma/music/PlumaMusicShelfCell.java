package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.List;

// A row of cards that scrolls sideways: the shelves of the home screen and of an artist's page.
final class PlumaMusicShelfCell extends FrameLayout {
    // The cards of a shelf: wide coloured ones, pictures with two lines, round pictures of artists,
    // or columns of a chart's tracks.
    enum Look { PICKS, SQUARES, CIRCLES, CHART }

    interface Delegate {
        void onItemClick(PlumaMusicItem item);

        void onItemPlay(PlumaMusicItem item, boolean shuffle);

        void onItemMenu(PlumaMusicItem item, View anchor);

        void onTrackClick(PlumaMusicItem list, int index);

        void onTrackMenu(TL_plumaMusic.TL_plumaMusicTrack track, View anchor);
    }

    // What a shelf shows; the same object until its content changes.
    static final class Content {
        final String key;
        final Look look;
        final List<PlumaMusicItem> items;

        Content(String key, Look look, List<PlumaMusicItem> items) {
            this.key = key;
            this.look = look;
            this.items = items;
        }
    }

    private static final int SQUARE = 150;
    private static final int CIRCLE = 116;
    private static final int PICK_WIDTH = 308, PICK_HEIGHT = 188;
    static final int CHART_ROWS = 4;

    private final Theme.ResourcesProvider resourcesProvider;
    private final RecyclerListView list;
    private final LinearLayoutManager manager;
    private final Adapter adapter = new Adapter();
    private Content content;
    private Delegate delegate;

    PlumaMusicShelfCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        list = new RecyclerListView(context, resourcesProvider);
        list.setClipToPadding(false);
        list.setClipChildren(false);
        list.setPadding(dp(PlumaMusicUi.MARGIN - 5), 0, dp(PlumaMusicUi.MARGIN - 5), 0);
        manager = new LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, LocaleController.isRTL);
        list.setLayoutManager(manager);
        list.setSelectorDrawableColor(0);
        list.setHorizontalScrollBarEnabled(false);
        list.setItemAnimator(null);
        new StartSnapHelper().attachToRecyclerView(list);
        list.setAdapter(adapter);
        addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    // A card stops at the margin, not in the middle.
    private static final class StartSnapHelper extends LinearSnapHelper {
        @Override
        public int[] calculateDistanceToFinalSnap(RecyclerView.LayoutManager manager, View target) {
            final int margin = dp(PlumaMusicUi.MARGIN - 5);
            final int distance = LocaleController.isRTL
                    ? manager.getDecoratedRight(target) - (manager.getWidth() - margin)
                    : manager.getDecoratedLeft(target) - margin;
            return new int[]{distance, 0};
        }

        @Override
        public View findSnapView(RecyclerView.LayoutManager manager) {
            final LinearLayoutManager linear = (LinearLayoutManager) manager;
            if (linear.findLastCompletelyVisibleItemPosition() == linear.getItemCount() - 1) {
                return null; // at the end the last card stands at the other margin
            }
            View nearest = null;
            int distance = Integer.MAX_VALUE;
            for (int i = 0; i < manager.getChildCount(); i++) {
                final View child = manager.getChildAt(i);
                final int d = Math.abs(calculateDistanceToFinalSnap(manager, child)[0]);
                if (d < distance) {
                    distance = d;
                    nearest = child;
                }
            }
            return nearest;
        }
    }

    // The colour its cards were drawn with: another theme draws them anew.
    private int ink;

    void set(Content content, Delegate delegate) {
        this.delegate = delegate;
        final boolean another = this.content == null || !this.content.key.equals(content.key);
        final int ink = PlumaMusicUi.text(resourcesProvider);
        if (this.content != content || this.ink != ink) {
            this.content = content;
            this.ink = ink;
            adapter.notifyDataSetChanged();
            requestLayout();
        }
        if (another) {
            manager.scrollToPosition(0);
        }
    }

    private int heightDp() {
        switch (content == null ? Look.SQUARES : content.look) {
            case PICKS:
                return PICK_HEIGHT;
            case CIRCLES:
                return CIRCLE + 30;
            case CHART:
                return Math.min(CHART_ROWS, content.items.get(0).tracks.size()) * PlumaMusicTrackCell.HEIGHT;
            default:
                return SQUARE + 48;
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        if (adapter.width != width) {
            adapter.width = width;
        }
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(heightDp()), MeasureSpec.EXACTLY));
    }

    // What a finger at this point of the screen moves sideways instead of the app's tabs.
    boolean takesSwipe(MotionEvent event, boolean forward) {
        return takesSwipe(list, event, forward);
    }

    static boolean takesSwipe(View scrolled, MotionEvent event, boolean forward) {
        final Rect rect = new Rect();
        return scrolled.isAttachedToWindow() && scrolled.getGlobalVisibleRect(rect)
                && rect.contains((int) event.getRawX(), (int) event.getRawY()) && scrolled.canScrollHorizontally(forward ? 1 : -1);
    }

    private final class Adapter extends RecyclerListView.SelectionAdapter {
        int width;

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true; // the list disables the others, and the cards take their own touches
        }

        @Override
        public int getItemCount() {
            if (content == null) {
                return 0;
            }
            return content.look == Look.CHART ? (content.items.get(0).tracks.size() + CHART_ROWS - 1) / CHART_ROWS : content.items.size();
        }

        @Override
        public int getItemViewType(int position) {
            return content.look.ordinal();
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            final Context context = parent.getContext();
            switch (Look.values()[viewType]) {
                case PICKS:
                    return new RecyclerListView.Holder(new PickCard(context));
                case CIRCLES:
                    return new RecyclerListView.Holder(new CircleCard(context));
                case CHART:
                    return new RecyclerListView.Holder(new ChartColumn(context));
                default:
                    final PlumaMusicSquareCard card = new PlumaMusicSquareCard(context, resourcesProvider, SQUARE);
                    card.setLayoutParams(new RecyclerView.LayoutParams(dp(SQUARE + 10), LayoutHelper.MATCH_PARENT));
                    return new RecyclerListView.Holder(card);
            }
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            final View view = holder.itemView;
            if (view instanceof ChartColumn) {
                view.setLayoutParams(new RecyclerView.LayoutParams(Math.max(dp(260), Math.min(width - dp(48), dp(420))), LayoutHelper.MATCH_PARENT));
                ((ChartColumn) view).set(content.items.get(0), position);
                return;
            }
            final PlumaMusicItem item = content.items.get(position);
            if (view instanceof PickCard) {
                ((PickCard) view).set(item);
            } else if (view instanceof CircleCard) {
                ((CircleCard) view).set(item);
            } else {
                ((PlumaMusicSquareCard) view).set(item);
            }
            view.setOnClickListener(v -> delegate.onItemClick(item));
            view.setOnLongClickListener(v -> {
                delegate.onItemMenu(item, v);
                return true;
            });
        }
    }

    // An artist: a round picture with the name under it.
    private final class CircleCard extends LinearLayout {
        private final PlumaMusicCoverView cover;
        private final TextView title;

        CircleCard(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setLayoutParams(new RecyclerView.LayoutParams(dp(CIRCLE + 12), LayoutHelper.MATCH_PARENT));
            cover = new PlumaMusicCoverView(context, resourcesProvider);
            addView(cover, LayoutHelper.createLinear(CIRCLE, CIRCLE, Gravity.CENTER_HORIZONTAL));
            title = PlumaMusicUi.textView(context, 14, false, 1);
            title.setGravity(Gravity.CENTER);
            addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 20, 4, 7, 4, 0));
            org.telegram.ui.Components.ScaleStateListAnimator.apply(this, 0.05f, 1.4f);
        }

        void set(PlumaMusicItem item) {
            cover.set(item, CIRCLE, 0);
            title.setText(item.title);
            title.setTextColor(PlumaMusicUi.text(resourcesProvider));
            setContentDescription(item.title);
        }
    }

    // Four places of a chart, one under another.
    private final class ChartColumn extends LinearLayout {
        ChartColumn(Context context) {
            super(context);
            setOrientation(VERTICAL);
            for (int i = 0; i < CHART_ROWS; i++) {
                final PlumaMusicTrackCell cell = new PlumaMusicTrackCell(context, resourcesProvider);
                cell.setBackground(Theme.createSelectorDrawable(PlumaMusicUi.press(resourcesProvider), Theme.RIPPLE_MASK_ALL));
                addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, PlumaMusicTrackCell.HEIGHT, -11, 0, 0, 0));
            }
        }

        void set(PlumaMusicItem chart, int column) {
            for (int row = 0; row < CHART_ROWS; row++) {
                final PlumaMusicTrackCell cell = (PlumaMusicTrackCell) getChildAt(row);
                final int index = column * CHART_ROWS + row;
                cell.setVisibility(index < chart.tracks.size() ? VISIBLE : GONE);
                if (index < chart.tracks.size()) {
                    final TL_plumaMusic.TL_plumaMusicTrack track = chart.tracks.get(index);
                    cell.set(track, PlumaMusicTrackCell.Look.CHART, index + 1, null, row < CHART_ROWS - 1 && index + 1 < chart.tracks.size(),
                            v -> delegate.onTrackMenu(track, cell));
                    cell.setOnClickListener(v -> delegate.onTrackClick(chart, index));
                    cell.setOnLongClickListener(v -> {
                        delegate.onTrackMenu(track, cell);
                        return true;
                    });
                }
            }
        }
    }

    // A wide card in the colours of its place, with the pictures of what is in it.
    private final class PickCard extends FrameLayout {
        private final View background;
        private final TextView caption, title, subtitle;
        private final PlumaMusicCoverView[] fan = new PlumaMusicCoverView[3];
        private final ImageView play, shuffle, menu;
        private static final int INK = 0xd9000000;
        // The words end before the fan begins: its left cover leans to 157 dp from the card's edge.
        private static final int TEXT_WIDTH = 126;

        PickCard(Context context) {
            super(context);
            setLayoutParams(new RecyclerView.LayoutParams(dp(PICK_WIDTH + 10), LayoutHelper.MATCH_PARENT));
            setPadding(dp(5), 0, dp(5), 0);
            final FrameLayout card = new FrameLayout(context);
            card.setClipToOutline(true);
            card.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(24));
                }
            });
            addView(card, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            background = new View(context);
            card.addView(background, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            for (int i : new int[]{0, 2, 1}) { // the middle one over the others
                fan[i] = new PlumaMusicCoverView(context, resourcesProvider);
                fan[i].setElevation(dp(i == 1 ? 6 : 3));
                fan[i].setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
                    }
                });
                card.addView(fan[i], PlumaMusicUi.at(82, 82, true, Gravity.TOP, 0, i == 1 ? 26 : 34, 38 - (i - 1) * 20, 0));
            }
            caption = PlumaMusicUi.textView(context, 11, true, 1);
            caption.setTextColor(0x8c000000);
            caption.setLetterSpacing(0.03f);
            card.addView(caption, PlumaMusicUi.at(TEXT_WIDTH, 16, false, Gravity.TOP, 18, 18, 0, 0));
            title = PlumaMusicUi.textView(context, 22, true, 2);
            title.setTextColor(INK);
            title.setGravity(PlumaMusicUi.start() | Gravity.TOP);
            subtitle = PlumaMusicUi.textView(context, 13, false, 2);
            subtitle.setTextColor(0x9e000000);
            subtitle.setGravity(PlumaMusicUi.start() | Gravity.TOP);
            final LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            texts.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
            card.addView(texts, PlumaMusicUi.at(TEXT_WIDTH, LayoutHelper.WRAP_CONTENT, false, Gravity.TOP, 18, 36, 0, 0));

            play = PlumaMusicUi.icon(context, R.drawable.msg_round_play_m, R.string.AccActionPlay);
            play.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(50), INK, 0xff404040));
            card.addView(play, PlumaMusicUi.at(50, 50, false, Gravity.BOTTOM, 16, 0, 0, 14));
            shuffle = PlumaMusicUi.icon(context, R.drawable.player_new_shuffle, R.string.PlumaMusicShuffle);
            shuffle.setBackground(Theme.createSelectorDrawable(0x26000000, Theme.RIPPLE_MASK_CIRCLE_20DP));
            PlumaMusicUi.tint(shuffle, INK);
            card.addView(shuffle, PlumaMusicUi.at(44, 44, false, Gravity.BOTTOM, 74, 0, 0, 17));
            menu = PlumaMusicUi.icon(context, R.drawable.ic_ab_other, R.string.AccDescrMoreOptions);
            menu.setBackground(Theme.createSelectorDrawable(0x26000000, Theme.RIPPLE_MASK_CIRCLE_20DP));
            PlumaMusicUi.tint(menu, INK);
            card.addView(menu, PlumaMusicUi.at(44, 44, false, Gravity.BOTTOM, 118, 0, 0, 17));
            for (ImageView button : new ImageView[]{play, shuffle, menu}) {
                org.telegram.ui.Components.ScaleStateListAnimator.apply(button, 0.12f, 1.8f);
            }
            org.telegram.ui.Components.ScaleStateListAnimator.apply(this, 0.03f, 1.3f);
        }

        void set(PlumaMusicItem item) {
            background.setBackground(new PlumaMusicCoverView.Drawn(item.colors, "", 0));
            caption.setText(LocaleController.getString(R.string.PlumaMusicHomeMadeForYou).toUpperCase(LocaleController.getInstance().getCurrentLocale()));
            title.setText(item.title);
            subtitle.setText(item.subtitle);
            final List<TLRPC.Photo> covers = item.covers(3);
            for (int i = 0; i < 3; i++) {
                // One picture stands in the middle, two at the sides of it.
                final int n = covers.size() == 1 ? (i == 1 ? 0 : -1) : i < covers.size() ? i : -1;
                fan[i].setVisibility(n < 0 ? GONE : VISIBLE);
                fan[i].setRotation((i - 1) * 11 + 4);
                fan[i].setPivotY(dp(82));
                if (n >= 0) {
                    fan[i].set(covers.get(n), covers.get(n), 82, 12, false, null);
                }
            }
            play.setOnClickListener(v -> delegate.onItemPlay(item, false));
            shuffle.setOnClickListener(v -> delegate.onItemPlay(item, true));
            menu.setOnClickListener(v -> delegate.onItemMenu(item, menu));
            setContentDescription(item.title + ", " + item.subtitle);
        }
    }

    static final class Factory extends UItem.UItemFactory<PlumaMusicShelfCell> {
        static {
            setup(new Factory());
        }

        @Override
        public PlumaMusicShelfCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return PlumaMusicUi.row(new PlumaMusicShelfCell(context, resourcesProvider));
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((PlumaMusicShelfCell) view).set((Content) item.object, (Delegate) item.object2);
        }

        @Override
        public boolean isClickable() {
            return false;
        }

        static UItem of(Content content, Delegate delegate) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.id = content.key.hashCode();
            item.object = content;
            item.object2 = delegate;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return ((Content) a.object).key.equals(((Content) b.object).key);
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.object == b.object;
        }
    }
}
