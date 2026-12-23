package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

// The rows of the section's lists that are neither a track nor a shelf.
final class PlumaMusicCells {
    private PlumaMusicCells() {
    }

    private static void drawDivider(View view, Canvas canvas, int start, Theme.ResourcesProvider resourcesProvider) {
        canvas.drawLine(LocaleController.isRTL ? 0 : dp(start), view.getHeight() - 1,
                LocaleController.isRTL ? view.getWidth() - dp(start) : view.getWidth(), view.getHeight() - 1,
                Theme.getThemePaint(Theme.key_paint_divider, resourcesProvider));
    }

    private static ImageView chevron(Context context) {
        final ImageView view = new ImageView(context);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setImageResource(R.drawable.msg_arrowright);
        view.setScaleX(LocaleController.isRTL ? -1 : 1);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    // --- The title of a shelf or of a part of a list ---

    static final class HeaderCell extends FrameLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final LinearLayout line;
        private final TextView title, action;
        private final ImageView chevron;

        HeaderCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            line = new LinearLayout(context);
            line.setGravity(PlumaMusicUi.start() | Gravity.CENTER_VERTICAL);
            title = PlumaMusicUi.textView(context, 20, true, 1);
            chevron = chevron(context);
            if (LocaleController.isRTL) {
                line.addView(chevron, LayoutHelper.createLinear(24, 24));
                line.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
            } else {
                line.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
                line.addView(chevron, LayoutHelper.createLinear(24, 24));
            }
            addView(line, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 28, false, Gravity.BOTTOM, PlumaMusicUi.MARGIN, 0, 90, 10));
            action = PlumaMusicUi.textView(context, 15, false, 1);
            action.setGravity(Gravity.CENTER);
            action.setPadding(dp(8), 0, dp(8), 0);
            addView(action, PlumaMusicUi.at(LayoutHelper.WRAP_CONTENT, 32, true, Gravity.BOTTOM, 0, 0, PlumaMusicUi.MARGIN - 8, 8));
        }

        // The whole title opens what it names when open is not null; action is a button at the end.
        void set(CharSequence text, OnClickListener open, CharSequence actionText, OnClickListener onAction) {
            title.setText(text);
            title.setTextColor(PlumaMusicUi.text(resourcesProvider));
            PlumaMusicUi.tint(chevron, PlumaMusicUi.gray(resourcesProvider));
            chevron.setVisibility(open == null ? GONE : VISIBLE);
            line.setOnClickListener(open); // the list disables a row that is no item of its own
            line.setClickable(open != null);
            line.setContentDescription(text);
            action.setVisibility(actionText == null ? GONE : VISIBLE);
            action.setText(actionText);
            action.setTextColor(PlumaMusicUi.accent(resourcesProvider));
            PlumaMusicUi.round(action, 0, resourcesProvider, 16);
            action.setOnClickListener(onAction);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(58), MeasureSpec.EXACTLY));
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setHeading(true);
        }

        static final class Factory extends UItem.UItemFactory<HeaderCell> {
            static {
                setup(new Factory());
            }

            @Override
            public HeaderCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return PlumaMusicUi.row(new HeaderCell(context, resourcesProvider));
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((HeaderCell) view).set(item.text, item.clickCallback, item.textValue, item.clickCallback2);
            }

            @Override
            public boolean isClickable() {
                return false;
            }

            static UItem of(CharSequence text, OnClickListener open) {
                return of(text, open, null, null);
            }

            static UItem of(CharSequence text, OnClickListener open, CharSequence action, OnClickListener onAction) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.text = text;
                item.clickCallback = open;
                item.textValue = action;
                item.clickCallback2 = onAction;
                return item;
            }

            @Override
            public boolean equals(UItem a, UItem b) {
                return TextUtils.equals(a.text, b.text);
            }

            @Override
            public boolean contentsEquals(UItem a, UItem b) {
                return TextUtils.equals(a.textValue, b.textValue) && (a.clickCallback == null) == (b.clickCallback == null);
            }
        }
    }

    // --- An album, an artist or a playlist in a list ---

    static final class ItemCell extends FrameLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final PlumaMusicCoverView cover;
        private final TextView title, subtitle;
        private final ImageView chevron;
        private boolean divider;

        ItemCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setWillNotDraw(false);
            cover = new PlumaMusicCoverView(context, resourcesProvider);
            addView(cover, PlumaMusicUi.at(48, 48, false, Gravity.CENTER_VERTICAL, PlumaMusicUi.MARGIN, 0, 0, 0));
            title = PlumaMusicUi.textView(context, 16, false, 1);
            addView(title, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 22, false, Gravity.TOP, PlumaMusicUi.MARGIN + 60, 11, 44, 0));
            subtitle = PlumaMusicUi.textView(context, 14, false, 1);
            addView(subtitle, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 20, false, Gravity.TOP, PlumaMusicUi.MARGIN + 60, 33, 44, 0));
            chevron = chevron(context);
            addView(chevron, PlumaMusicUi.at(24, 24, true, Gravity.CENTER_VERTICAL, 0, 0, 12, 0));
        }

        // name is the name with marks of its own, null for a plain one.
        void set(PlumaMusicItem item, CharSequence name, CharSequence second, boolean opens, boolean divider) {
            this.divider = divider;
            chevron.setVisibility(opens ? VISIBLE : GONE);
            cover.set(item, 48, 6);
            title.setText(name == null ? item.title : name);
            title.setTextColor(PlumaMusicUi.text(resourcesProvider));
            title.setTranslationY(TextUtils.isEmpty(second) ? dp(11) : 0);
            subtitle.setText(second);
            subtitle.setTextColor(PlumaMusicUi.gray(resourcesProvider));
            PlumaMusicUi.tint(chevron, Theme.multAlpha(PlumaMusicUi.gray(resourcesProvider), 0.6f));
            setContentDescription(TextUtils.isEmpty(second) ? item.title : item.title + ", " + second);
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(64), MeasureSpec.EXACTLY));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (divider) {
                drawDivider(this, canvas, PlumaMusicUi.MARGIN + 60, resourcesProvider);
            }
        }

        static final class Factory extends UItem.UItemFactory<ItemCell> {
            static {
                setup(new Factory());
            }

            @Override
            public ItemCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return PlumaMusicUi.row(new ItemCell(context, resourcesProvider));
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((ItemCell) view).set((PlumaMusicItem) item.object, item.text, item.subtext, !item.checked, !item.hideDivider);
            }

            // second is the line under the name; null for the item's own.
            static UItem of(PlumaMusicItem shown, CharSequence second, boolean last) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.object = shown;
                item.subtext = second == null ? shown.subtitle : second;
                item.hideDivider = last;
                return item;
            }

            @Override
            public boolean equals(UItem a, UItem b) {
                final PlumaMusicItem x = (PlumaMusicItem) a.object, y = (PlumaMusicItem) b.object;
                return x.kind == y.kind && x.id == y.id;
            }

            @Override
            public boolean contentsEquals(UItem a, UItem b) {
                return a.object == b.object && a.hideDivider == b.hideDivider && a.text == b.text;
            }
        }
    }

    // --- A line with an icon: a part of the library, a recent query, a suggestion, an action ---

    static final class LineCell extends FrameLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final ImageView icon, end;
        private final TextView title;
        private boolean divider;

        LineCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setWillNotDraw(false);
            icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.CENTER);
            addView(icon, PlumaMusicUi.at(32, 32, false, Gravity.CENTER_VERTICAL, PlumaMusicUi.MARGIN - 4, 0, 0, 0));
            title = PlumaMusicUi.textView(context, 17, false, 1);
            addView(title, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, false, Gravity.CENTER_VERTICAL, PlumaMusicUi.MARGIN + 42, 0, 48, 0));
            end = chevron(context);
            addView(end, PlumaMusicUi.at(24, 24, true, Gravity.CENTER_VERTICAL, 0, 0, 12, 0));
        }

        void set(int iconRes, CharSequence text, boolean accent, boolean red, boolean chevron, boolean divider) {
            this.divider = divider;
            icon.setImageResource(iconRes);
            final int warning = Theme.getColor(Theme.key_text_RedRegular, resourcesProvider);
            PlumaMusicUi.tint(icon, red ? warning : accent || chevron ? PlumaMusicUi.accent(resourcesProvider) : PlumaMusicUi.gray(resourcesProvider));
            title.setText(text);
            title.setTextColor(red ? warning : accent ? PlumaMusicUi.accent(resourcesProvider) : PlumaMusicUi.text(resourcesProvider));
            end.setVisibility(chevron ? VISIBLE : GONE);
            PlumaMusicUi.tint(end, Theme.multAlpha(PlumaMusicUi.gray(resourcesProvider), 0.6f));
            setContentDescription(text);
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(50), MeasureSpec.EXACTLY));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (divider) {
                drawDivider(this, canvas, PlumaMusicUi.MARGIN + 42, resourcesProvider);
            }
        }

        static final class Factory extends UItem.UItemFactory<LineCell> {
            static {
                setup(new Factory());
            }

            @Override
            public LineCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return PlumaMusicUi.row(new LineCell(context, resourcesProvider));
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((LineCell) view).set(item.iconResId, item.text, item.accent, item.red, item.checked, !item.hideDivider);
            }

            static UItem of(int id, int icon, CharSequence text, boolean accent, boolean chevron, boolean last) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.id = id;
                item.iconResId = icon;
                item.text = text;
                item.accent = accent;
                item.checked = chevron;
                item.hideDivider = last;
                return item;
            }

            @Override
            public boolean equals(UItem a, UItem b) {
                return a.id == b.id && TextUtils.equals(a.text, b.text);
            }

            @Override
            public boolean contentsEquals(UItem a, UItem b) {
                return a.iconResId == b.iconResId && a.hideDivider == b.hideDivider;
            }
        }
    }

    // --- A few words under a group of rows ---

    static final class NoteFactory extends UItem.UItemFactory<TextView> {
        static {
            setup(new NoteFactory());
        }

        @Override
        public TextView createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            final TextView view = PlumaMusicUi.textView(context, 14, false, 8);
            view.setTextColor(PlumaMusicUi.gray(resourcesProvider));
            view.setLineSpacing(dp(2), 1);
            view.setPadding(dp(PlumaMusicUi.MARGIN), dp(6), dp(PlumaMusicUi.MARGIN), dp(10));
            return PlumaMusicUi.row(view);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((TextView) view).setText(item.text);
        }

        @Override
        public boolean isClickable() {
            return false;
        }

        static UItem of(int id, CharSequence text) {
            final UItem item = UItem.ofFactory(NoteFactory.class);
            item.id = id;
            item.text = text;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.id == b.id;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return TextUtils.equals(a.text, b.text);
        }
    }

    // --- Two cards of a grid, or three smaller ones ---

    static final class GridRow extends LinearLayout {
        private final PlumaMusicSquareCard[] cards;

        GridRow(Context context, Theme.ResourcesProvider resourcesProvider, int columns) {
            super(context);
            cards = new PlumaMusicSquareCard[columns];
            setPadding(dp(PlumaMusicUi.MARGIN - 5), dp(4), dp(PlumaMusicUi.MARGIN - 5), dp(12));
            for (int i = 0; i < columns; i++) {
                cards[i] = new PlumaMusicSquareCard(context, resourcesProvider, 0);
            }
            for (int i = 0; i < columns; i++) {
                addView(cards[LocaleController.isRTL ? columns - 1 - i : i], LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
            }
        }

        void set(PlumaMusicItem[] items, PlumaMusicShelfCell.Delegate delegate) {
            for (int i = 0; i < cards.length; i++) {
                final PlumaMusicItem item = i < items.length ? items[i] : null;
                cards[i].setVisibility(item == null ? INVISIBLE : VISIBLE);
                if (item != null) {
                    cards[i].set(item);
                    cards[i].setOnClickListener(v -> delegate.onItemClick(item));
                    cards[i].setOnLongClickListener(v -> {
                        delegate.onItemMenu(item, v);
                        return true;
                    });
                }
            }
        }

        static final class Factory extends UItem.UItemFactory<GridRow> {
            static {
                setup(new Factory());
            }

            @Override
            public GridRow createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return PlumaMusicUi.row(new GridRow(context, resourcesProvider, 2));
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((GridRow) view).set((PlumaMusicItem[]) item.object, (PlumaMusicShelfCell.Delegate) item.object2);
            }

            @Override
            public boolean isClickable() {
                return false;
            }

            static UItem of(PlumaMusicItem[] pair, PlumaMusicShelfCell.Delegate delegate) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.object = pair;
                item.object2 = delegate;
                return item;
            }

            @Override
            public boolean equals(UItem a, UItem b) {
                final PlumaMusicItem[] x = (PlumaMusicItem[]) a.object, y = (PlumaMusicItem[]) b.object;
                return x.length == y.length && x[0].same(y[0]) && (x.length == 1 || x[1].same(y[1]));
            }

            @Override
            public boolean contentsEquals(UItem a, UItem b) {
                return a.object == b.object;
            }
        }
    }

    // The same row of three.
    static final class TrioFactory extends UItem.UItemFactory<GridRow> {
        static {
            setup(new TrioFactory());
        }

        @Override
        public GridRow createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return PlumaMusicUi.row(new GridRow(context, resourcesProvider, 3));
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((GridRow) view).set((PlumaMusicItem[]) item.object, (PlumaMusicShelfCell.Delegate) item.object2);
        }

        @Override
        public boolean isClickable() {
            return false;
        }

        static UItem of(PlumaMusicItem[] trio, PlumaMusicShelfCell.Delegate delegate) {
            final UItem item = UItem.ofFactory(TrioFactory.class);
            item.object = trio;
            item.object2 = delegate;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return true; // there is one
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.object == b.object;
        }
    }

    // --- Two parts of the library ---

    static final class PartsRow extends LinearLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final Part[] parts = new Part[2];

        PartsRow(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setPadding(dp(PlumaMusicUi.MARGIN - 5), 0, dp(PlumaMusicUi.MARGIN - 5), dp(10));
            for (int i = 0; i < 2; i++) {
                parts[i] = new Part(context);
            }
            for (int i = 0; i < 2; i++) {
                addView(parts[LocaleController.isRTL ? 1 - i : i], LayoutHelper.createLinear(0, 58, 1f, 5, 0, 5, 0));
            }
        }

        private static final class Part extends FrameLayout {
            final ImageView icon;
            final TextView title;

            Part(Context context) {
                super(context);
                icon = new ImageView(context);
                icon.setScaleType(ImageView.ScaleType.CENTER);
                addView(icon, PlumaMusicUi.at(34, 34, false, Gravity.CENTER_VERTICAL, 12, 0, 0, 0));
                title = PlumaMusicUi.textView(context, 15, true, 1);
                addView(title, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, false, Gravity.CENTER_VERTICAL, 56, 0, 8, 0));
                org.telegram.ui.Components.ScaleStateListAnimator.apply(this, 0.04f, 1.4f);
            }
        }

        void set(PlumaMusicListActivity.Part[] pair, Utilities.Callback<PlumaMusicListActivity.Part> open) {
            for (int i = 0; i < 2; i++) {
                final PlumaMusicListActivity.Part part = pair[i];
                final int accent = PlumaMusicUi.accent(resourcesProvider);
                parts[i].icon.setImageResource(PlumaMusicListActivity.icon(part));
                parts[i].icon.setBackground(Theme.createRoundRectDrawable(dp(10), Theme.multAlpha(accent, 0.14f)));
                PlumaMusicUi.tint(parts[i].icon, accent);
                parts[i].title.setText(LocaleController.getString(PlumaMusicListActivity.title(part)));
                parts[i].title.setTextColor(PlumaMusicUi.text(resourcesProvider));
                PlumaMusicUi.round(parts[i], PlumaMusicUi.fill(resourcesProvider), resourcesProvider, 16);
                parts[i].setContentDescription(parts[i].title.getText());
                parts[i].setOnClickListener(PlumaMusicUi.felt(v -> open.run(part)));
            }
        }

        static final class Factory extends UItem.UItemFactory<PartsRow> {
            static {
                setup(new Factory());
            }

            @Override
            public PartsRow createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return PlumaMusicUi.row(new PartsRow(context, resourcesProvider));
            }

            @SuppressWarnings("unchecked")
            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((PartsRow) view).set((PlumaMusicListActivity.Part[]) item.object, (Utilities.Callback<PlumaMusicListActivity.Part>) item.object2);
            }

            @Override
            public boolean isClickable() {
                return false;
            }

            static UItem of(Utilities.Callback<PlumaMusicListActivity.Part> open, PlumaMusicListActivity.Part... pair) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.object = pair;
                item.object2 = open;
                return item;
            }

            @Override
            public boolean equals(UItem a, UItem b) {
                return ((PlumaMusicListActivity.Part[]) a.object)[0] == ((PlumaMusicListActivity.Part[]) b.object)[0];
            }

            @Override
            public boolean contentsEquals(UItem a, UItem b) {
                return true;
            }
        }
    }

    // --- Two coloured tiles of the search screen ---

    static final class TilesRow extends LinearLayout {
        private final Tile[] tiles = new Tile[2];

        TilesRow(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            setPadding(dp(PlumaMusicUi.MARGIN - 6), dp(0), dp(PlumaMusicUi.MARGIN - 6), dp(12));
            for (int i = 0; i < 2; i++) {
                tiles[i] = new Tile(context);
            }
            for (int i = 0; i < 2; i++) {
                addView(tiles[LocaleController.isRTL ? 1 - i : i], LayoutHelper.createLinear(0, 100, 1f, 6, 0, 6, 0));
            }
        }

        private static final class Tile extends FrameLayout {
            private final TextView title;
            private final ImageView icon;

            Tile(Context context) {
                super(context);
                setClipToOutline(true);
                org.telegram.ui.Components.ScaleStateListAnimator.apply(this, 0.04f, 1.4f);
                icon = new ImageView(context);
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                icon.setRotation(-14);
                icon.setAlpha(0.9f);
                PlumaMusicUi.tint(icon, 0xffffffff);
                addView(icon, PlumaMusicUi.at(56, 56, true, Gravity.TOP, 0, 10, 8, 0));
                title = PlumaMusicUi.textView(context, 16, true, 2);
                title.setTextColor(0xffffffff);
                title.setGravity(PlumaMusicUi.start() | Gravity.BOTTOM);
                title.setShadowLayer(dp(3), 0, dp(1), 0x40000000);
                addView(title, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL, 12, 12, 12, 12));
            }

            void set(PlumaMusicItem item) {
                final PlumaMusicCoverView.Drawn drawn = new PlumaMusicCoverView.Drawn(item.colors, "", 0);
                drawn.setRadius(dp(12));
                setBackground(drawn);
                setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, android.graphics.Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
                    }
                });
                setForeground(Theme.createSelectorDrawable(0x26000000, Theme.RIPPLE_MASK_ALL));
                icon.setImageResource(item.kind == PlumaMusicItem.Kind.CHART ? R.drawable.msg_stats : R.drawable.files_music);
                title.setText(item.title);
                setContentDescription(item.title);
            }
        }

        void set(PlumaMusicItem[] items, PlumaMusicShelfCell.Delegate delegate) {
            for (int i = 0; i < 2; i++) {
                final PlumaMusicItem item = i < items.length ? items[i] : null;
                tiles[i].setVisibility(item == null ? INVISIBLE : VISIBLE);
                if (item != null) {
                    tiles[i].set(item);
                    tiles[i].setOnClickListener(v -> delegate.onItemClick(item));
                }
            }
        }

        static final class Factory extends UItem.UItemFactory<TilesRow> {
            static {
                setup(new Factory());
            }

            @Override
            public TilesRow createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return PlumaMusicUi.row(new TilesRow(context, resourcesProvider));
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((TilesRow) view).set((PlumaMusicItem[]) item.object, (PlumaMusicShelfCell.Delegate) item.object2);
            }

            @Override
            public boolean isClickable() {
                return false;
            }

            static UItem of(PlumaMusicItem[] pair, PlumaMusicShelfCell.Delegate delegate) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.object = pair;
                item.object2 = delegate;
                return item;
            }

            @Override
            public boolean equals(UItem a, UItem b) {
                return ((PlumaMusicItem[]) a.object)[0].same(((PlumaMusicItem[]) b.object)[0]);
            }

            @Override
            public boolean contentsEquals(UItem a, UItem b) {
                return a.object == b.object;
            }
        }
    }

    // --- The tabs of the search results ---

    static final class PillsView extends HorizontalScrollView {
        private final Theme.ResourcesProvider resourcesProvider;
        private final LinearLayout line;
        private int selected;

        PillsView(Context context, Theme.ResourcesProvider resourcesProvider, CharSequence[] titles, Utilities.Callback<Integer> onSelect) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setHorizontalScrollBarEnabled(false);
            line = new LinearLayout(context);
            line.setPadding(dp(PlumaMusicUi.MARGIN - 4), dp(6), dp(PlumaMusicUi.MARGIN - 4), dp(6));
            addView(line, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            for (int i = 0; i < titles.length; i++) {
                final int index = i;
                final TextView pill = PlumaMusicUi.textView(context, 14, true, 1);
                pill.setGravity(Gravity.CENTER);
                pill.setPadding(dp(14), 0, dp(14), 0);
                pill.setText(titles[i]);
                pill.setOnClickListener(v -> {
                    if (selected != index) {
                        PlumaMusicUi.tick();
                        select(index);
                        onSelect.run(index);
                    }
                });
                org.telegram.ui.Components.ScaleStateListAnimator.apply(pill, 0.06f, 1.5f);
                line.addView(pill, LocaleController.isRTL ? 0 : -1, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, 4, 0, 4, 0));
            }
            select(0);
        }

        void select(int index) {
            selected = index;
            for (int i = 0; i < line.getChildCount(); i++) {
                final TextView pill = (TextView) line.getChildAt(LocaleController.isRTL ? line.getChildCount() - 1 - i : i);
                final boolean on = i == index;
                pill.setSelected(on);
                pill.setTextColor(on ? PlumaMusicUi.onAccent(resourcesProvider) : PlumaMusicUi.text(resourcesProvider));
                PlumaMusicUi.round(pill, on ? PlumaMusicUi.accent(resourcesProvider) : PlumaMusicUi.fill(resourcesProvider), resourcesProvider, 16);
            }
        }
    }

    // --- What a screen says instead of its list ---

    static final class StateView extends LinearLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final RadialProgressView progress;
        private final ImageView icon;
        private final TextView title, text, button;

        StateView(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            setPadding(dp(32), dp(96), dp(32), dp(32));
            progress = new RadialProgressView(context, resourcesProvider);
            progress.setSize(dp(36));
            addView(progress, LayoutHelper.createLinear(48, 48));
            icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(icon, LayoutHelper.createLinear(56, 56));
            title = PlumaMusicUi.textView(context, 18, true, 3);
            title.setGravity(Gravity.CENTER);
            addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 14, 0, 0));
            text = PlumaMusicUi.textView(context, 15, false, 5);
            text.setGravity(Gravity.CENTER);
            text.setLineSpacing(dp(2), 1);
            addView(text, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));
            button = PlumaMusicUi.textView(context, 15, true, 1);
            button.setGravity(Gravity.CENTER);
            button.setPadding(dp(24), 0, dp(24), 0);
            addView(button, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 44, 0, 20, 0, 0));
        }

        private void show(boolean loading, int iconRes, CharSequence titleText, CharSequence line, CharSequence action, OnClickListener onAction) {
            progress.setVisibility(loading ? VISIBLE : GONE);
            progress.setProgressColor(PlumaMusicUi.accent(resourcesProvider));
            icon.setVisibility(loading ? GONE : VISIBLE);
            if (!loading) {
                icon.setImageResource(iconRes);
                PlumaMusicUi.tint(icon, PlumaMusicUi.gray(resourcesProvider));
            }
            title.setVisibility(titleText == null ? GONE : VISIBLE);
            title.setText(titleText);
            title.setTextColor(PlumaMusicUi.text(resourcesProvider));
            text.setVisibility(line == null ? GONE : VISIBLE);
            text.setText(line);
            text.setTextColor(PlumaMusicUi.gray(resourcesProvider));
            button.setVisibility(action == null ? GONE : VISIBLE);
            button.setText(action);
            button.setTextColor(PlumaMusicUi.onAccent(resourcesProvider));
            PlumaMusicUi.round(button, PlumaMusicUi.accent(resourcesProvider), resourcesProvider, 22);
            button.setOnClickListener(onAction);
            setContentDescription(loading ? LocaleController.getString(R.string.Loading) : null);
        }

        StateView loading() {
            show(true, 0, null, null, null, null);
            return this;
        }

        StateView empty(int iconRes, CharSequence titleText, CharSequence line) {
            show(false, iconRes, titleText, line, null, null);
            return this;
        }

        // There is no network: what is on the device plays without it.
        StateView offline(Runnable open) {
            show(false, R.drawable.msg_download, LocaleController.getString(R.string.PlumaMusicOfflineTitle), LocaleController.getString(R.string.PlumaMusicOfflineText),
                    LocaleController.getString(R.string.PlumaMusicDownloaded), v -> open.run());
            return this;
        }

        // The music does not answer, or an answer is an error: with a button to ask again.
        StateView error(String error, Runnable retry) {
            show(false, R.drawable.music_empty, null, PlumaMusicApi.message(error, R.string.PlumaMusicLoadFailed),
                    LocaleController.getString(R.string.PlumaMusicRetry), v -> retry.run());
            return this;
        }
    }

    // --- The two buttons of a page ---

    static final class PlayButtons extends LinearLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final TextView play, shuffle;

        PlayButtons(Context context, Theme.ResourcesProvider resourcesProvider, Utilities.Callback<Boolean> onPlay) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setPadding(dp(PlumaMusicUi.MARGIN), dp(8), dp(PlumaMusicUi.MARGIN), dp(10));
            play = button(context, R.drawable.msg_round_play_m, R.string.PlumaMusicListen);
            shuffle = button(context, R.drawable.player_new_shuffle, R.string.PlumaMusicShuffle);
            for (TextView view : new TextView[]{play, shuffle}) {
                org.telegram.ui.Components.ScaleStateListAnimator.apply(view, 0.04f, 1.5f);
                view.setOnClickListener(v -> {
                    PlumaMusicUi.thud();
                    onPlay.run(view == shuffle);
                });
            }
            addView(LocaleController.isRTL ? shuffle : play, LayoutHelper.createLinear(0, 48, 1f, 0, 0, 6, 0));
            addView(LocaleController.isRTL ? play : shuffle, LayoutHelper.createLinear(0, 48, 1f, 6, 0, 0, 0));
            updateColors();
        }

        private TextView button(Context context, int icon, int text) {
            final TextView view = PlumaMusicUi.textView(context, 16, true, 1);
            view.setGravity(Gravity.CENTER);
            final CharSequence label = LocaleController.getString(text);
            final Drawable drawable = context.getResources().getDrawable(icon).mutate();
            drawable.setBounds(0, 0, dp(20), dp(20));
            final android.text.SpannableStringBuilder line = new android.text.SpannableStringBuilder("  ").append(label);
            line.setSpan(new org.telegram.ui.Components.ColoredImageSpan(drawable), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            view.setText(line);
            view.setContentDescription(label);
            return view;
        }

        void updateColors() {
            for (TextView view : new TextView[]{play, shuffle}) {
                view.setTextColor(PlumaMusicUi.accent(resourcesProvider));
                PlumaMusicUi.round(view, PlumaMusicUi.fill(resourcesProvider), resourcesProvider, 12);
            }
        }
    }

    // --- The head of a page: a picture, the names, the buttons ---

    static final class PageHead extends LinearLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final PlumaMusicCoverView cover;
        private final TextView title, subtitle, detail;
        private final PlayButtons buttons;

        PageHead(Context context, Theme.ResourcesProvider resourcesProvider, Utilities.Callback<Boolean> onPlay) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            cover = new PlumaMusicCoverView(context, resourcesProvider);
            addView(cover, LayoutHelper.createLinear(228, 228, 0, 12, 0, 0));
            title = PlumaMusicUi.textView(context, 20, true, 3);
            title.setGravity(Gravity.CENTER);
            addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 28, 18, 28, 0));
            subtitle = PlumaMusicUi.textView(context, 18, false, 1);
            subtitle.setGravity(Gravity.CENTER);
            subtitle.setPadding(dp(8), dp(4), dp(8), dp(4));
            addView(subtitle, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 0));
            detail = PlumaMusicUi.textView(context, 13, false, 4);
            detail.setGravity(Gravity.CENTER);
            addView(detail, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 28, 3, 28, 0));
            buttons = new PlayButtons(context, resourcesProvider, onPlay);
            addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 10, 0, 0));
        }

        // The page opens: the picture grows to its size, and the rest comes up under it.
        private boolean entered;

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (entered) {
                return;
            }
            entered = true;
            for (int i = 0; i < getChildCount(); i++) {
                final View child = getChildAt(i);
                child.setAlpha(i == 0 ? 0.4f : 0);
                child.setTranslationY(i == 0 ? 0 : dp(26));
                child.setScaleX(i == 0 ? 0.82f : 1);
                child.setScaleY(i == 0 ? 0.82f : 1);
                child.animate().alpha(1).translationY(0).scaleX(1).scaleY(1).setStartDelay(60 + i * 45L).setDuration(520)
                        .setInterpolator(org.telegram.ui.Components.CubicBezierInterpolator.EASE_OUT_QUINT).start();
            }
        }

        // Whether the name is still in sight in a list, under what lies over its top; loose when the
        // list has not laid it out. The list holds the head in a row of its own.
        boolean isNameSeen(RecyclerListView list, boolean loose) {
            final View row = getParent() == list ? this : getParent() instanceof View ? (View) getParent() : null;
            if (row == null || row.getParent() != list) {
                return loose;
            }
            return row.getTop() + (row == this ? 0 : getTop()) + title.getBottom() >= list.getPaddingTop();
        }

        void set(PlumaMusicItem item, CharSequence second, OnClickListener onSecond, CharSequence line, boolean playable) {
            cover.set(item, 228, item.round() ? 114 : 12);
            title.setText(item.title);
            title.setTextColor(PlumaMusicUi.text(resourcesProvider));
            subtitle.setVisibility(TextUtils.isEmpty(second) ? GONE : VISIBLE);
            subtitle.setText(second);
            subtitle.setTextColor(onSecond == null ? PlumaMusicUi.gray(resourcesProvider) : PlumaMusicUi.accent(resourcesProvider));
            subtitle.setBackground(onSecond == null ? null : Theme.createSimpleSelectorRoundRectDrawable(dp(8), 0, PlumaMusicUi.press(resourcesProvider)));
            subtitle.setOnClickListener(onSecond);
            subtitle.setClickable(onSecond != null);
            detail.setVisibility(TextUtils.isEmpty(line) ? GONE : VISIBLE);
            detail.setText(line);
            detail.setTextColor(PlumaMusicUi.gray(resourcesProvider));
            buttons.setVisibility(playable ? VISIBLE : GONE);
            buttons.updateColors();
        }
    }
}
