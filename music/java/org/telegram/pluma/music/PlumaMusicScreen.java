package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.DialogsActivityTopPanelLayout;
import org.telegram.ui.Components.FragmentContextView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SizeNotifierFrameLayout;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;

import java.util.ArrayList;
import android.annotation.SuppressLint;
import android.view.MotionEvent;
import java.util.Collections;
import java.util.List;

// A screen of the section: a list on the theme's plain background under a glass header, with the
// bar of the player at the bottom (PlumaMusicMiniPlayer), over the tabs where there are any. The
// app's own strip at the top (FragmentContextView, as upstream's CallLogActivity has it) is there for
// calls and voice messages. The first screen draws its own header.
abstract class PlumaMusicScreen extends BaseFragment implements PlumaMusicLibrary.Listener {
    protected SizeNotifierFrameLayout contentView;
    protected UniversalRecyclerView listView;
    protected PlumaMusicActions actions;
    protected PlumaMusicSkeleton skeleton;
    private View headerFade;
    private DialogsActivityTopPanelLayout topPanel;
    private PlumaMusicMiniPlayer miniPlayer;
    private int bottomInset;

    // The height the app's tabs take over the list, 0 on a screen without them.
    protected int tabsHeight() {
        return 0;
    }

    // Whether this is the page of that album or artist: its menus do not offer to open it.
    boolean shows(PlumaMusicItem.Kind kind, long id) {
        return false;
    }

    protected abstract void fillItems(ArrayList<UItem> items, UniversalAdapter adapter);

    protected void onItemClick(UItem item, View view) {
    }

    protected boolean onItemLongClick(UItem item, View view) {
        if (item.object instanceof TL_plumaMusic.TL_plumaMusicTrack) {
            actions.trackMenu((TL_plumaMusic.TL_plumaMusicTrack) item.object, view, null);
            return true;
        }
        if (item.object instanceof PlumaMusicItem) {
            actions.itemMenu((PlumaMusicItem) item.object, view);
            return true;
        }
        return false;
    }

    // The list is near its end: a screen that reads by pages asks for the next one.
    protected void onListEnd() {
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        actions = new PlumaMusicActions(this);
        PlumaMusicLibrary.getInstance(currentAccount).addListener(this);
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        PlumaMusicLibrary.getInstance(currentAccount).removeListener(this);
        super.onFragmentDestroy();
    }

    @Override
    public void onMusicLibraryChanged() {
        update(true);
    }

    protected void update(boolean animated) {
        if (listView != null) {
            listView.adapter.update(animated);
        }
    }

    // The list has got what it waited for: its rows come up in the place of the skeleton.
    protected final void arrive() {
        if (listView != null) {
            listView.adapter.update(false);
            PlumaMusicUi.rise(listView, hasHead() ? head : null);
        }
    }

    // The lists of the screen, one but for the first screen of the section.
    protected List<UniversalRecyclerView> lists() {
        return Collections.singletonList(listView);
    }

    // What the screen does with a finger that moves over it, before its list; true takes the finger.
    protected boolean onSwipe(MotionEvent event) {
        return false;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    // The header of the screen is asked for its glass and its fade in this colour, which upstream
    // takes for the background of a screen: the section's is the plain one, where covers lie on
    // white and black.
    @Override
    public int getThemedColor(int key) {
        return super.getThemedColor(key == Theme.key_windowBackgroundGray ? Theme.key_windowBackgroundWhite : key);
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        titleShown = null;
        if (simpleActionBar != null) {
            simpleActionBar.setBackButtonDrawable(new BackDrawable(false));
            simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
                @Override
                public void onItemClick(int id) {
                    if (id == -1) {
                        finishFragment();
                    } else {
                        onHeaderItem(id);
                    }
                }
            });
        }

        contentView = new SizeNotifierFrameLayout(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                updatePadding();
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }

            @Override
            public boolean onInterceptTouchEvent(MotionEvent event) {
                return onSwipe(event) || super.onInterceptTouchEvent(event);
            }

            @SuppressLint("ClickableViewAccessibility")
            @Override
            public boolean onTouchEvent(MotionEvent event) {
                return onSwipe(event) || super.onTouchEvent(event);
            }

            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                canvas.drawColor(getThemedColor(Theme.key_windowBackgroundWhite));
                super.dispatchDraw(canvas);
            }
        };
        fragmentView = contentView;
        skeleton = new PlumaMusicSkeleton(context, resourceProvider);

        listView = new UniversalRecyclerView(this, this::fillItems, (item, view, position, x, y) -> onItemClick(item, view),
                (item, view, position, x, y) -> onItemLongClick(item, view));
        listView.adapter.setApplyBackground(false);
        listView.setClipToPadding(false);
        listView.setVerticalScrollBarEnabled(false);
        listView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int state) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) {
                    onListDragged();
                }
                onListMoves(state != RecyclerView.SCROLL_STATE_IDLE);
            }

            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                updateTitle(true);
                if (listView.layoutManager.findLastVisibleItemPosition() >= listView.adapter.getItemCount() - 10) {
                    onListEnd();
                }
            }
        });
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        headerFade = new View(context);
        headerFade.setBackground(getBaseSimpleGlass().createActionBarFadeDrawable(headerFade));
        contentView.addView(headerFade, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 0, Gravity.TOP));

        createPlayer(context);
        if (simpleActionBar != null) {
            contentView.addView(simpleActionBar);
        }

        Bulletin.addDelegate(this, new Bulletin.Delegate() {
            @Override
            public int getBottomOffset(int tag) {
                return bottomInset + tabsHeight() + (miniPlayer == null ? 0 : miniPlayer.takenHeight());
            }
        });
        return fragmentView;
    }

    // The header's buttons on the plain background in the glass of the strip of the player: upstream's
    // own is made for the grey one, and is lost on this one in a dark theme.
    @Override
    protected void onViewCreated(View view) {
        super.onViewCreated(view);
        if (simpleActionBar != null) {
            simpleActionBar.setButtonsGlassColorProvider(BlurredBackgroundProviderImpl.topPanel(resourceProvider));
        }
    }

    private void createPlayer(Context context) {
        topPanel = new DialogsActivityTopPanelLayout(context);
        topPanel.setPadding(dp(11), dp(21), dp(11), dp(21));
        topPanel.setOnAnimatedHeightChangedListener(this::updatePadding);
        topPanel.setBlurredBackground(getBaseSimpleGlass().factory.create(topPanel)
                .setColorProvider(BlurredBackgroundProviderImpl.topPanel(resourceProvider))
                .setRadius(dp(24))
                .setPadding(dp(7)));
        final FrameLayout holder = new FrameLayout(context);
        topPanel.addView(holder);
        topPanel.setViewVisible(holder, true, false);
        final FragmentContextView player = new FragmentContextView(context, this, contentView, false, resourceProvider) {
            @Override
            public void setVisibility(int visibility) {
                topPanel.setViewVisible(holder, visibility == VISIBLE);
            }

            @Override
            protected boolean isShownElsewhere(MessageObject playing) {
                return PlumaMusicMiniPlayer.isFor(playing);
            }
        };
        holder.addView(player);
        topPanel.setCallFragmentContextView(player);
        contentView.addView(topPanel, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, -5, -14, -5, 0));

        miniPlayer = new PlumaMusicMiniPlayer(context, resourceProvider, getBaseSimpleGlass().factory, this::updatePadding);
        final int side = PlumaMusicUi.MARGIN - PlumaMusicMiniPlayer.SHADOW;
        contentView.addView(miniPlayer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, side, 0, side, 0));
        updatePadding();
    }

    // The head of a page has its name under the picture; the header shows it once that has left.
    protected PlumaMusicCells.PageHead head;
    private CharSequence title = "";
    private CharSequence titleShown;

    protected final void setHeaderTitle(CharSequence title) {
        this.title = title;
        updateTitle(false);
    }

    private void updateTitle(boolean animated) {
        if (simpleActionBar == null) {
            return;
        }
        final boolean inList = head != null && listView != null && hasHead() && head.isNameSeen(listView, !listView.canScrollVertically(-1));
        final CharSequence now = inList ? "" : title;
        if (TextUtils.equals(now, titleShown)) {
            return;
        }
        titleShown = now;
        if (animated) {
            simpleActionBar.setTitleAnimated(now, !inList, 220);
        } else {
            simpleActionBar.setTitle(now);
        }
    }

    // Whether the list starts with the head now.
    protected boolean hasHead() {
        return head != null;
    }

    // A button of the header's menu.
    protected void onHeaderItem(int id) {
    }

    protected void onListMoves(boolean moves) {
    }

    // The user's finger moves the list.
    protected void onListDragged() {
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        bottomInset = bottom;
        updatePadding();
    }

    protected void updatePadding() {
        if (listView == null || topPanel == null || miniPlayer == null) {
            return;
        }
        final int header = ActionBar.getCurrentActionBarHeight() + (int) topPanel.getAnimatedHeightWithPadding(dp(7));
        // The strip of the player pushes the list down: one that stands at its beginning stays there.
        final int before = listView.getPaddingTop();
        final boolean atStart = !listView.canScrollVertically(-1);
        for (UniversalRecyclerView list : lists()) {
            BaseFragmentSimpleGlass.setListViewParams(list, mSystemInsets.top, mSystemInsets.bottom, header, tabsHeight() + miniPlayer.takenHeight() + dp(8));
        }
        if (atStart && listView.getPaddingTop() != before) {
            listView.layoutManager.scrollToPositionWithOffset(0, 0);
        }
        headerFade.getLayoutParams().height = mSystemInsets.top + header + dp(6);
        ((ViewGroup.MarginLayoutParams) topPanel.getLayoutParams()).topMargin = BaseFragmentSimpleGlass.getPillGlassTop(mSystemInsets.top) - dp(21);
        // The tabs have their own space above them; a screen without tabs leaves one here.
        ((ViewGroup.MarginLayoutParams) miniPlayer.getLayoutParams()).bottomMargin =
                mSystemInsets.bottom + (tabsHeight() > 0 ? tabsHeight() : dp(8)) - dp(PlumaMusicMiniPlayer.SHADOW);
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    protected boolean useFadeDrawableForActionBar() {
        return false;
    }

    @Override
    public boolean isLightStatusBar() {
        return AndroidUtilities.computePerceivedBrightness(getThemedColor(Theme.key_windowBackgroundWhite)) > 0.7f;
    }

    @Override
    public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        if (miniPlayer != null) {
            miniPlayer.updateColors();
        }
        // The rows take their colours when they are bound.
        if (listView != null) {
            for (UniversalRecyclerView list : lists()) {
                list.adapter.notifyDataSetChanged();
            }
        }
        if (contentView != null) {
            contentView.invalidate();
        }
    }

    protected static String string(int key) {
        return LocaleController.getString(key);
    }

    // The menu button of a page's header.
    protected static final int HEADER_MORE = 1;
}
