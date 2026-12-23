package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

// An album, a playlist, a mix or a station: a square picture with two lines under it. In a shelf it
// has the shelf's size, in a grid the size of its column.
final class PlumaMusicSquareCard extends LinearLayout {
    private final Theme.ResourcesProvider resourcesProvider;
    private final PlumaMusicCoverView cover;
    private final TextView title, subtitle;
    private final int side;

    // side is the size of the picture in dp, 0 for one as wide as the card.
    PlumaMusicSquareCard(Context context, Theme.ResourcesProvider resourcesProvider, int side) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.side = side;
        setOrientation(VERTICAL);
        setPadding(dp(5), 0, dp(5), 0);
        cover = new PlumaMusicCoverView(context, resourcesProvider) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, widthMeasureSpec);
            }
        };
        addView(cover, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        title = PlumaMusicUi.textView(context, 14, false, 1);
        addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 20, PlumaMusicUi.start(), 0, 6, 0, 0));
        subtitle = PlumaMusicUi.textView(context, 13, false, 1);
        org.telegram.ui.Components.ScaleStateListAnimator.apply(this, 0.04f, 1.4f);
        addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 18, PlumaMusicUi.start() | Gravity.TOP));
    }

    void set(PlumaMusicItem item) {
        cover.set(item, side == 0 ? 180 : side, 10);
        title.setText(item.title);
        title.setTextColor(PlumaMusicUi.text(resourcesProvider));
        subtitle.setText(item.subtitle);
        subtitle.setTextColor(PlumaMusicUi.gray(resourcesProvider));
        setContentDescription(TextUtils.isEmpty(item.subtitle) ? item.title : item.title + ", " + item.subtitle);
    }
}
