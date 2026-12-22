package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

// A track, an album or a playlist in the sheet of the paperclip: the picture, round for a track as in
// the app's lists of audio, the names and, for a track, its time, which opens the line of a timecode
// under the row; while several are selected, the number of its order.
@SuppressLint("ViewConstructor")
final class PlumaMusicAttachCell extends FrameLayout {
    private static final int HEIGHT = 58, LINE = 40;

    private final Theme.ResourcesProvider resourcesProvider;
    private final PlumaMusicCoverView cover;
    private final TextView title, subtitle, time;
    private final CheckBox2 check;
    private final FrameLayout timing;
    private final PlumaMusicLine line;
    private final TextView lineTime;
    private final ImageView clear;
    private PlumaMusicItem item;
    private PlumaMusicAttach sheet;
    private boolean plain;

    PlumaMusicAttachCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        cover = new PlumaMusicCoverView(context, resourcesProvider);
        addView(cover, PlumaMusicUi.at(42, 42, false, Gravity.TOP, 14, 8, 0, 0));
        title = PlumaMusicUi.textView(context, 16, true, 1);
        addView(title, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 22, false, Gravity.TOP, 68, 8, 70, 0));
        subtitle = PlumaMusicUi.textView(context, 14, false, 1);
        addView(subtitle, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 20, false, Gravity.TOP, 68, 30, 70, 0));
        time = PlumaMusicUi.textView(context, 14, false, 1);
        time.setGravity(Gravity.CENTER);
        time.setPadding(dp(8), 0, dp(8), 0);
        addView(time, PlumaMusicUi.at(LayoutHelper.WRAP_CONTENT, 36, true, Gravity.TOP, 0, 11, 8, 0));
        check = new CheckBox2(context, 21, resourcesProvider);
        check.setColor(-1, Theme.key_windowBackgroundWhite, Theme.key_checkboxCheck);
        check.setDrawUnchecked(false);
        check.setDrawBackgroundAsArc(3);
        addView(check, PlumaMusicUi.at(24, 24, false, Gravity.TOP, 38, 32, 0, 0));

        timing = new FrameLayout(context);
        line = new PlumaMusicLine(context, 5, (value, last) -> {
            final TL_plumaMusic.TL_plumaMusicTrack track = (TL_plumaMusic.TL_plumaMusicTrack) item.source;
            sheet.setTime(track, PlumaMusicRules.secondAt(value, track.duration), last);
            update(false);
        });
        timing.addView(line, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 36, false, Gravity.TOP, 0, 0, 86, 0));
        lineTime = PlumaMusicUi.textView(context, 13, true, 1);
        lineTime.setGravity(Gravity.CENTER);
        timing.addView(lineTime, PlumaMusicUi.at(46, 36, true, Gravity.TOP, 0, 0, 34, 0));
        clear = PlumaMusicUi.icon(context, R.drawable.ic_close_white, R.string.PlumaMusicRemoveMoment);
        clear.setScaleType(ImageView.ScaleType.FIT_CENTER);
        clear.setPadding(dp(8), dp(8), dp(8), dp(8));
        clear.setOnClickListener(v -> sheet.clearTime(item.id));
        timing.addView(clear, PlumaMusicUi.at(34, 34, true, Gravity.TOP, 0, 1, 0, 0));
        addView(timing, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 36, false, Gravity.TOP, 68, HEIGHT - 4, 8, 0));
    }

    // plain: the row of what plays now, whose timecode has a line of its own under it.
    void set(PlumaMusicItem item, PlumaMusicAttach sheet, boolean plain) {
        final boolean another = this.item == null || this.item.kind != item.kind || this.item.id != item.id;
        this.item = item;
        this.sheet = sheet;
        this.plain = plain;
        final boolean track = item.kind == PlumaMusicItem.Kind.TRACK;
        cover.set(item, 42, track ? 21 : 6);
        title.setText(item.title);
        subtitle.setText(track ? PlumaMusicUi.join(item.subtitle, ((TL_plumaMusic.TL_plumaMusicTrack) item.source).album) : item.subtitle);
        update(!another);
    }

    void update(boolean animated) {
        if (item == null) {
            return;
        }
        title.setTextColor(PlumaMusicUi.text(resourcesProvider));
        subtitle.setTextColor(PlumaMusicUi.gray(resourcesProvider));
        final int number = sheet.numberOf(item);
        check.setChecked(number - 1, number > 0, animated);
        final boolean track = item.kind == PlumaMusicItem.Kind.TRACK;
        final int duration = track ? ((TL_plumaMusic.TL_plumaMusicTrack) item.source).duration : 0;
        time.setVisibility(duration > 0 ? VISIBLE : GONE);
        final boolean opens = duration > 1 && !plain, open = opens && sheet.isTiming(item.id);
        final int at = track && !plain ? sheet.timeOf(item.id) : 0;
        if (duration > 0) {
            time.setText(AndroidUtilities.formatShortDuration(at > 0 && !open ? at : duration));
            time.setTextColor(at > 0 && !open ? PlumaMusicUi.accent(resourcesProvider) : PlumaMusicUi.gray(resourcesProvider));
            time.setBackground(opens ? Theme.createSimpleSelectorRoundRectDrawable(dp(12), at > 0 && !open ? Theme.multAlpha(PlumaMusicUi.accent(resourcesProvider), 0.12f) : 0,
                    PlumaMusicUi.press(resourcesProvider)) : null);
            time.setOnClickListener(opens ? v -> sheet.openTime(item.id) : null);
            time.setClickable(opens);
            time.setContentDescription(opens ? LocaleController.getString(R.string.PlumaMusicSendFromMoment) + ", " + time.getText() : time.getText());
        }
        final boolean was = timing.getVisibility() == VISIBLE;
        timing.setVisibility(open ? VISIBLE : GONE);
        if (open) {
            line.setColor(PlumaMusicUi.accent(resourcesProvider));
            line.setValue(PlumaMusicRules.placeOf(at, duration));
            lineTime.setText(AndroidUtilities.formatShortDuration(at));
            lineTime.setTextColor(PlumaMusicUi.accent(resourcesProvider));
            line.setContentDescription(lineTime.getText());
            PlumaMusicUi.tint(clear, PlumaMusicUi.gray(resourcesProvider));
            clear.setBackground(Theme.createSelectorDrawable(PlumaMusicUi.press(resourcesProvider), Theme.RIPPLE_MASK_CIRCLE_20DP));
        }
        if (was != open) {
            requestLayout();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(HEIGHT + (timing.getVisibility() == VISIBLE ? LINE - 4 : 0)), MeasureSpec.EXACTLY));
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (item != null) {
            info.setClassName("android.widget.Button");
            info.setText(item.title + ", " + subtitle.getText());
            info.setChecked(sheet.numberOf(item) > 0);
            info.setCheckable(sheet.isSelecting());
        }
    }

    static final class Factory extends UItem.UItemFactory<PlumaMusicAttachCell> {
        static {
            setup(new Factory());
        }

        @Override
        public PlumaMusicAttachCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return PlumaMusicUi.row(new PlumaMusicAttachCell(context, resourcesProvider));
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((PlumaMusicAttachCell) view).set((PlumaMusicItem) item.object, (PlumaMusicAttach) item.object2, item.checked);
        }

        static UItem of(PlumaMusicItem shown, PlumaMusicAttach sheet, boolean plain) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.object = shown;
            item.object2 = sheet;
            item.checked = plain;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.checked == b.checked && ((PlumaMusicItem) a.object).same((PlumaMusicItem) b.object);
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.object == b.object;
        }
    }
}
