package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

import java.util.ArrayList;
import java.util.List;
import android.animation.ValueAnimator;
import android.view.Gravity;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.blur3.utils.Blur3Utils;
import java.util.Arrays;

// The first screen of the section, a page of the app's tabs: the home, the library and the search
// under one header.
public class PlumaMusicActivity extends PlumaMusicScreen implements MainTabsActivity.TabFragmentDelegate {
    enum Section { HOME, LIBRARY, SEARCH }

    private Section section = Section.HOME;
    private Section before = Section.HOME;
    private PlumaMusicHeader header;
    private PlumaMusicBar bar;
    // The library lies beside the home: a finger moves from one to the other.
    private UniversalRecyclerView libraryView;
    // 0 is the home (or the search, which has its list), 1 the library.
    private float progress;
    private ValueAnimator pageAnimator;
    private PlumaMusicCells.StateView state;
    private PlumaMusicCells.PillsView pills;

    // --- The home ---

    // The last answer for the account, shown at once when the tab is made again.
    private static final TL_plumaMusic.TL_home[] homes = new TL_plumaMusic.TL_home[UserConfig.MAX_ACCOUNT_COUNT];
    private static final long[] homeUsers = new long[UserConfig.MAX_ACCOUNT_COUNT];

    private PlumaMusicHome home;
    private String homeError;
    private boolean homeLoading;
    private long homeAskedAt;
    // What was listened to changes the home; it is asked again when it comes on the screen.
    private static final long HOME_FRESH_MS = 60 * 1000;

    private void loadHome() {
        if (homeLoading) {
            return;
        }
        homeLoading = true;
        homeError = null;
        homeAskedAt = android.os.SystemClock.elapsedRealtime();
        final TL_plumaMusic.TL_getHome method = new TL_plumaMusic.TL_getHome();
        method.hash = homes[currentAccount] == null ? 0 : homes[currentAccount].hash;
        PlumaMusicApi.send(currentAccount, method, (answer, error) -> {
            homeLoading = false;
            homeError = error;
            if (answer instanceof TL_plumaMusic.TL_home) {
                homes[currentAccount] = (TL_plumaMusic.TL_home) answer;
                homeUsers[currentAccount] = getUserConfig().getClientUserId();
                final boolean first = home == null;
                home = new PlumaMusicHome(homes[currentAccount].sections);
                completeHome();
                if (first && section != Section.SEARCH) {
                    arrive();
                    return;
                }
            }
            update(true);
        });
    }

    // The pictures of what the server has just met come after its answer.
    private int completed;

    private void completeHome() {
        if (!home.isBare() || completed >= PlumaMusicCovers.PAGE_AFTER_MS.length) {
            completed = 0;
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (!isFinishing()) {
                loadHome();
            }
        }, PlumaMusicCovers.PAGE_AFTER_MS[completed++]);
    }

    // --- The library ---

    private final PlumaMusicPages saved = PlumaMusicPages.library(new TL_plumaMusic.TL_plumaMusicFilterAll());
    private ArrayList<PlumaMusicItem[]> savedRows;
    private String savedError;
    private static final int MOST_SAVED = 12;

    private void loadSaved() {
        saved.restart();
        savedError = null;
        saved.load(currentAccount, (items, error) -> {
            savedError = error;
            final boolean first = savedRows == null;
            if (items != null) {
                savedRows = PlumaMusicArtistActivity.pairs(recentlySaved(items));
            }
            updateLibrary(!first);
        });
    }

    // The albums and the playlists saved last, in turn: the server gives each kind in its order.
    private static ArrayList<PlumaMusicItem> recentlySaved(TL_plumaMusic.TL_items items) {
        final ArrayList<PlumaMusicItem> recent = new ArrayList<>();
        int playlists = 0;
        for (int i = 0; i < Math.max(items.albums.size(), items.playlists.size()) && recent.size() < MOST_SAVED; i++) {
            if (i < items.albums.size()) {
                recent.add(PlumaMusicItem.of(items.albums.get(i)));
            }
            if (i < items.playlists.size()) {
                recent.add(PlumaMusicItem.of(items.playlists.get(i)).in(PlumaMusicPalette.ROW_PLAYLISTS, playlists++));
            }
        }
        return recent;
    }

    // --- The search ---

    private PlumaMusicSearch search;
    private static final int LINE_RECENT = 100, LINE_SUGGESTION = 101, LINE_TRANSFER = 102;
    // Of each kind on the tab of everything.
    private static final int FEW_ARTISTS = 3, FEW_TRACKS = 6;

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        search = new PlumaMusicSearch(currentAccount, answered -> {
            if (section != Section.SEARCH || listView == null) {
                return;
            }
            if (answered) {
                arrive();
            } else {
                listView.adapter.update(false);
            }
        });
        if (homes[currentAccount] != null && homeUsers[currentAccount] == getUserConfig().getClientUserId()) {
            home = new PlumaMusicHome(homes[currentAccount].sections);
        } else {
            homes[currentAccount] = null;
        }
        loadHome();
        PlumaMusicLibrary.getInstance(currentAccount).load();
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        search.stop();
        super.onFragmentDestroy();
    }

    @Override
    public void onMusicLibraryEdited() {
        if (savedRows != null) {
            loadSaved();
        }
    }

    // The header is the section's own.
    @Override
    protected boolean useSimpleActionBar() {
        return false;
    }

    @Override
    public ActionBar createActionBar(Context context) {
        return null;
    }

    @Override
    protected int tabsHeight() {
        return dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS);
    }

    @Override
    public View createView(Context context) {
        libraryView = null;
        savedSkeleton = null;
        savedState = null;
        super.createView(context);
        if (home != null) {
            home = new PlumaMusicHome(homes[currentAccount].sections); // the titles in the language of now
        }
        state = new PlumaMusicCells.StateView(context, resourceProvider);
        pills = new PlumaMusicCells.PillsView(context, resourceProvider, new CharSequence[]{
                string(R.string.PlumaMusicAll), string(R.string.PlumaMusicTracks), string(R.string.PlumaMusicAlbums),
                string(R.string.PlumaMusicArtists), string(R.string.PlumaMusicPlaylists)}, search::select);
        header = new PlumaMusicHeader(context, this, getBaseSimpleGlass(), new PlumaMusicHeader.Delegate() {
            @Override
            public void onProfile() {
                openProfile();
            }

            @Override
            public void onType(String text) {
                search.type(text);
            }

            @Override
            public void onSubmit(String text) {
                search.submit(text);
            }
        });
        contentView.addView(header, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        libraryView = new UniversalRecyclerView(this, (items, adapter) -> fillLibrary(items), (item, view, position, x, y) -> onItemClick(item, view),
                (item, view, position, x, y) -> onItemLongClick(item, view));
        libraryView.adapter.setApplyBackground(false);
        libraryView.setClipToPadding(false);
        libraryView.setVerticalScrollBarEnabled(false);
        libraryView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int state) {
                onListMoves(state != RecyclerView.SCROLL_STATE_IDLE);
            }
        });
        contentView.addView(libraryView, contentView.indexOfChild(listView) + 1, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        bar = new PlumaMusicBar(context, resourceProvider, getBaseSimpleGlass().factory, this::setSection);
        contentView.addView(bar, PlumaMusicUi.at(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, true, Gravity.CENTER_VERTICAL, 0, 0, 1, 0));
        bar.show(section != Section.SEARCH, false);
        bar.setTarget(section == Section.LIBRARY ? 1 : 0);
        header.setSection(section, false);
        ViewCompat.setOnApplyWindowInsetsListener(fragmentView, this::onWindowInsets);
        listView.adapter.update(false);
        libraryView.adapter.update(false);
        place(section == Section.LIBRARY ? 1 : 0);
        return fragmentView;
    }

    // The glass over the pages shows both of them as they move.
    @Override
    protected void onViewCreated(View view) {
        super.onViewCreated(view);
        glassEngine.addScrolledView(libraryView);
        getBaseSimpleGlass().setCapture((canvas, position) -> {
            for (UniversalRecyclerView list : lists()) {
                if (list.getVisibility() == View.VISIBLE) {
                    Blur3Utils.captureRelativeParent(list, canvas, position, list, contentView);
                }
            }
        });
    }

    @Override
    protected List<UniversalRecyclerView> lists() {
        return libraryView == null ? super.lists() : Arrays.asList(listView, libraryView);
    }

    @Override
    protected void update(boolean animated) {
        super.update(animated);
        updateLibrary(animated);
    }

    private void updateLibrary(boolean animated) {
        if (libraryView != null) {
            libraryView.adapter.update(animated);
        }
    }

    // --- The two pages ---

    private void place(float progress) {
        this.progress = progress;
        final float width = contentView.getWidth() == 0 ? AndroidUtilities.displaySize.x : contentView.getWidth();
        final float way = LocaleController.isRTL ? -width : width;
        listView.setTranslationX(-way * progress);
        libraryView.setTranslationX(way * (1 - progress));
        listView.setVisibility(progress < 1 ? View.VISIBLE : View.INVISIBLE);
        libraryView.setVisibility(progress > 0 ? View.VISIBLE : View.INVISIBLE);
        header.setProgress(progress);
        bar.setProgress(progress);
        glassEngine.invalidate();
    }

    private void turn(float to, float velocity) {
        bar.setTarget(to);
        if (pageAnimator != null) {
            pageAnimator.cancel();
        }
        if (progress == to) {
            place(to);
            return;
        }
        pageAnimator = ValueAnimator.ofFloat(progress, to);
        pageAnimator.setDuration((long) Math.max(220, 460 - Math.min(240, Math.abs(velocity) / 12)));
        pageAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        pageAnimator.addUpdateListener(animator -> place((Float) animator.getAnimatedValue()));
        pageAnimator.start();
    }

    private float downX, downY, startProgress;
    private boolean mayMove, moving;
    private VelocityTracker velocity;

    // From the home the finger goes on to the library and from there back; the other ways are those of
    // the app's tabs.
    private boolean leadsInside(boolean forward) {
        return section == Section.HOME && forward || section == Section.LIBRARY && !forward;
    }

    @Override
    protected boolean onSwipe(MotionEvent event) {
        if (libraryView == null) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mayMove = section != Section.SEARCH;
                moving = false;
                downX = event.getX();
                downY = event.getY();
                if (velocity != null) {
                    velocity.recycle();
                }
                velocity = VelocityTracker.obtain();
                velocity.addMovement(event);
                return false;
            case MotionEvent.ACTION_MOVE: {
                if (velocity == null) {
                    return false;
                }
                velocity.addMovement(event);
                final float dx = event.getX() - downX, dy = event.getY() - downY;
                if (!moving && mayMove) {
                    final int slop = ViewConfiguration.get(getContext()).getScaledPagingTouchSlop();
                    if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
                        mayMove = false;
                    } else if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        final boolean forward = dx < 0 != LocaleController.isRTL;
                        if (!leadsInside(forward) || isTakenInside(event, dx < 0)) {
                            mayMove = false;
                        } else {
                            moving = true;
                            downX = event.getX();
                            if (pageAnimator != null) {
                                pageAnimator.cancel();
                            }
                            startProgress = progress;
                            contentView.getParent().requestDisallowInterceptTouchEvent(true);
                            if (savedRows == null) {
                                loadSaved();
                            }
                        }
                    }
                }
                if (moving) {
                    final float moved = (event.getX() - downX) / Math.max(1, contentView.getWidth()) * (LocaleController.isRTL ? -1 : 1);
                    place(Math.max(0, Math.min(1, startProgress - moved)));
                }
                return moving;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                final boolean moved = moving;
                if (moved) {
                    velocity.computeCurrentVelocity(1000);
                    final float speed = velocity.getXVelocity() * (LocaleController.isRTL ? -1 : 1);
                    final boolean library = Math.abs(speed) > dp(300) ? speed < 0 : progress > 0.5f;
                    if (library != (section == Section.LIBRARY)) {
                        PlumaMusicUi.tick();
                        section = library ? Section.LIBRARY : Section.HOME;
                    }
                    turn(library ? 1 : 0, speed);
                }
                if (velocity != null) {
                    velocity.recycle();
                    velocity = null;
                }
                moving = mayMove = false;
                return moved;
            }
            default:
                return moving;
        }
    }

    // A shelf under the finger that has more cards that way.
    private boolean isTakenInside(MotionEvent event, boolean left) {
        if (PlumaMusicShelfCell.takesSwipe(pills, event, left)) {
            return true;
        }
        final UniversalRecyclerView list = section == Section.LIBRARY ? libraryView : listView;
        for (int i = 0; i < list.getChildCount(); i++) {
            final View child = list.getChildAt(i);
            if (child instanceof PlumaMusicShelfCell && ((PlumaMusicShelfCell) child).takesSwipe(event, left)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void onListMoves(boolean moves) {
        if (bar != null) {
            bar.setQuiet(moves);
        }
    }

    private WindowInsetsCompat onWindowInsets(View view, WindowInsetsCompat insets) {
        final Insets system = AndroidUtilities.getDefaultWindowInsets(insets, false);
        mSystemInsets = system;
        header.setPadding(0, system.top, 0, 0);
        onInsets(system.left, system.top, system.right, system.bottom);
        contentView.requestLayout();
        return WindowInsetsCompat.CONSUMED;
    }

    void setSection(Section chosen) {
        if (section == chosen) {
            onParentScrollToTop();
            return;
        }
        if (chosen == Section.SEARCH) {
            before = section;
        }
        final Section left = section;
        section = chosen;
        header.setSection(chosen, true);
        bar.show(chosen != Section.SEARCH, true);
        if (chosen == Section.LIBRARY && savedRows == null) {
            loadSaved();
        }
        if (chosen == Section.HOME) {
            refreshHome();
        }
        if (chosen == Section.SEARCH || left == Section.SEARCH) {
            // The search takes the place of the page it was opened from.
            if (pageAnimator != null) {
                pageAnimator.cancel();
            }
            place(chosen == Section.LIBRARY ? 1 : 0);
            listView.adapter.update(false);
            listView.scrollToPosition(0);
            PlumaMusicUi.rise(chosen == Section.LIBRARY ? libraryView : listView, null);
        } else {
            turn(chosen == Section.LIBRARY ? 1 : 0, 0);
        }
    }

    // The user's own profile is a page of the same tabs.
    private void openProfile() {
        if (getParentLayout() == null) {
            return;
        }
        for (BaseFragment fragment : getParentLayout().getFragmentStack()) {
            if (fragment instanceof MainTabsActivity) {
                ((MainTabsActivity) fragment).openProfileTab();
                return;
            }
        }
    }

    private void refreshHome() {
        if (android.os.SystemClock.elapsedRealtime() - homeAskedAt > HOME_FRESH_MS) {
            loadHome();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshHome();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (section == Section.SEARCH) {
            if (invoked) {
                setSection(before);
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    // --- The list ---

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (state == null) {
            return;
        }
        if (section == Section.SEARCH) {
            fillSearch(items);
        } else {
            fillHome(items);
        }
    }

    private void fillHome(ArrayList<UItem> items) {
        if (home == null) {
            if (homeError == null && getConnectionsManager().getConnectionState() == ConnectionsManager.ConnectionStateWaitingForNetwork) {
                items.add(UItem.asCustom(state.offline(() -> presentFragment(new PlumaMusicDownloadsActivity()))));
                return;
            }
            items.add(UItem.asCustom(homeError == null ? skeleton.of(PlumaMusicSkeleton.Look.HOME) : state.error(homeError, () -> {
                loadHome();
                update(true);
            })));
            return;
        }
        if (home.shelves.isEmpty()) {
            items.add(UItem.asCustom(state.empty(R.drawable.music_empty, string(R.string.PlumaMusicEmpty), string(R.string.PlumaMusicEmptyHistoryText))));
            return;
        }
        for (PlumaMusicHome.Shelf shelf : home.shelves) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(shelf.title, shelf.open == null ? null : v -> actions.onItemClick(shelf.open)));
            items.add(PlumaMusicShelfCell.Factory.of(shelf.content, actions));
        }
    }

    // The parts of the library, the three playlists the section keeps itself, and what was added last.
    private final PlumaMusicItem[] own = {PlumaMusicItem.own(PlumaMusicItem.Kind.LIKED), PlumaMusicItem.own(PlumaMusicItem.Kind.RECENT),
            PlumaMusicItem.own(PlumaMusicItem.Kind.DOWNLOADS)};
    private final Utilities.Callback<PlumaMusicListActivity.Part> openPart = part -> presentFragment(new PlumaMusicListActivity(part));
    private PlumaMusicSkeleton savedSkeleton;
    private PlumaMusicCells.StateView savedState;

    private void fillLibrary(ArrayList<UItem> items) {
        items.add(PlumaMusicCells.PartsRow.Factory.of(openPart, PlumaMusicListActivity.Part.PLAYLISTS, PlumaMusicListActivity.Part.ARTISTS));
        items.add(PlumaMusicCells.PartsRow.Factory.of(openPart, PlumaMusicListActivity.Part.ALBUMS, PlumaMusicListActivity.Part.TRACKS));
        items.add(PlumaMusicCells.TrioFactory.of(own, actions));
        items.add(PlumaMusicCells.LineCell.Factory.of(LINE_TRANSFER, R.drawable.msg_download, string(R.string.PlumaMusicTransferFrom), false, true, true));
        if (savedRows != null && !savedRows.isEmpty()) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicRecentlyAdded), null));
            for (PlumaMusicItem[] row : savedRows) {
                items.add(PlumaMusicCells.GridRow.Factory.of(row, actions));
            }
        } else if (savedError != null) {
            if (savedState == null) {
                savedState = new PlumaMusicCells.StateView(getContext(), resourceProvider);
            }
            items.add(UItem.asCustom(savedState.error(savedError, () -> {
                loadSaved();
                updateLibrary(true);
            })));
        } else if (savedRows == null) {
            if (savedSkeleton == null) {
                savedSkeleton = new PlumaMusicSkeleton(getContext(), resourceProvider);
            }
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicRecentlyAdded), null));
            items.add(UItem.asCustom(savedSkeleton.of(PlumaMusicSkeleton.Look.GRID)));
        }
    }

    private void fillSearch(ArrayList<UItem> items) {
        if (search.isIdle()) {
            final List<String> recent = search.getRecent();
            if (!recent.isEmpty()) {
                items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicRecentSearches), null, string(R.string.Clear), v -> search.forget()));
                for (int i = 0; i < recent.size(); i++) {
                    items.add(PlumaMusicCells.LineCell.Factory.of(LINE_RECENT, R.drawable.msg_recent, recent.get(i), false, false, i == recent.size() - 1));
                }
            }
            if (home != null && !home.tiles.isEmpty()) {
                items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicCategories), null));
                for (PlumaMusicItem[] row : PlumaMusicArtistActivity.pairs(home.tiles)) {
                    items.add(PlumaMusicCells.TilesRow.Factory.of(row, actions));
                }
            }
            return;
        }
        if (!search.isAnswered()) {
            if (search.isSearching()) {
                items.add(UItem.asCustom(pills));
            }
            fillHints(items);
            return;
        }
        items.add(UItem.asCustom(pills));
        final PlumaMusicSearch.Found found = search.getFound();
        if (found.isEmpty()) {
            items.add(UItem.asCustom(found.error != null
                    ? state.error(found.error, () -> {
                        search.load();
                        update(true);
                    })
                    : state.empty(R.drawable.msg_search, string(R.string.PlumaMusicNothingFound), string(R.string.PlumaMusicNothingFoundText))));
            return;
        }
        final boolean all = search.getTab() == PlumaMusicSearch.ALL;
        fillEntities(items, R.string.PlumaMusicArtists, found.artists, all, FEW_ARTISTS, PlumaMusicSearch.ARTISTS);
        fillEntities(items, R.string.PlumaMusicPlaylists, found.playlists, all, FEW_ARTISTS, PlumaMusicSearch.PLAYLISTS);
        if (!found.albums.isEmpty()) {
            if (all) {
                items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicAlbums), v -> selectTab(PlumaMusicSearch.ALBUMS)));
                if (albumShelf == null || albumShelf.items != found.albums) {
                    albumShelf = new PlumaMusicShelfCell.Content("albums " + search.getQuery(), PlumaMusicShelfCell.Look.SQUARES, found.albums);
                }
                items.add(PlumaMusicShelfCell.Factory.of(albumShelf, actions));
            } else {
                for (PlumaMusicItem[] row : PlumaMusicArtistActivity.pairs(found.albums)) {
                    items.add(PlumaMusicCells.GridRow.Factory.of(row, actions));
                }
            }
        }
        if (!found.tracks.isEmpty()) {
            final int shown = all ? Math.min(FEW_TRACKS, found.tracks.size()) : found.tracks.size();
            if (all) {
                items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicTracks), v -> selectTab(PlumaMusicSearch.TRACKS)));
            }
            for (int i = 0; i < shown; i++) {
                final TL_plumaMusic.TL_plumaMusicTrack track = found.tracks.get(i);
                items.add(PlumaMusicTrackCell.Factory.of(track, PlumaMusicTrackCell.Look.COVER, i + 1, null, i == shown - 1, anchor -> actions.trackMenu(track, anchor, null)));
            }
        }
        if (!all && found.pages.hasMore() && found.error == null) {
            items.add(UItem.asCustom(state.loading()));
        }
    }

    // While the user types: a few whole queries, then the artists and the songs known by such a name,
    // with their pictures.
    private static final int MOST_LINES = 4;

    private void fillHints(ArrayList<UItem> items) {
        final List<String> suggestions = search.getSuggestions();
        final List<PlumaMusicItem> hints = search.getHints();
        final int lines = Math.min(suggestions.size(), hints.isEmpty() ? suggestions.size() : MOST_LINES);
        for (int i = 0; i < lines; i++) {
            items.add(PlumaMusicCells.LineCell.Factory.of(LINE_SUGGESTION, R.drawable.msg_search,
                    PlumaMusicUi.marked(suggestions.get(i), search.getTyped(), resourceProvider), false, false, i == lines - 1));
        }
        for (int i = 0; i < hints.size(); i++) {
            final PlumaMusicItem hint = hints.get(i);
            final boolean artist = hint.kind == PlumaMusicItem.Kind.ARTIST;
            final UItem row = PlumaMusicCells.ItemCell.Factory.of(hint, artist ? string(R.string.PlumaMusicArtist)
                    : PlumaMusicUi.join(string(R.string.PlumaMusicSong), hint.subtitle), i == hints.size() - 1);
            row.text = PlumaMusicUi.marked(hint.title, search.getTyped(), resourceProvider);
            row.checked = !artist; // a song plays, it opens nothing
            items.add(row);
        }
        if (hints.isEmpty()) {
            items.add(UItem.asCustom(skeleton.of(lines == 0 ? PlumaMusicSkeleton.Look.SEARCH : PlumaMusicSkeleton.Look.ROWS)));
        }
    }

    // The albums of the tab of everything, the same object while they are the same.
    private PlumaMusicShelfCell.Content albumShelf;

    private void fillEntities(ArrayList<UItem> items, int title, ArrayList<PlumaMusicItem> found, boolean few, int most, int tab) {
        if (found.isEmpty()) {
            return;
        }
        if (few) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(title), v -> selectTab(tab)));
        }
        final int shown = few ? Math.min(most, found.size()) : found.size();
        for (int i = 0; i < shown; i++) {
            items.add(PlumaMusicCells.ItemCell.Factory.of(found.get(i), null, i == shown - 1));
        }
    }

    private void selectTab(int tab) {
        PlumaMusicUi.tick();
        pills.select(tab);
        search.select(tab);
        listView.scrollToPosition(0);
    }

    @Override
    protected void onItemClick(UItem row, View view) {
        if (section == Section.LIBRARY) {
            if (row.id == LINE_TRANSFER) {
                PlumaMusicUi.tick();
                presentFragment(new PlumaMusicTransferActivity());
            }
            return; // its cards take their own taps
        }
        if (row.object instanceof TL_plumaMusic.TL_plumaMusicTrack) {
            search.remember();
            final PlumaMusicSearch.Found found = search.getFound();
            actions.play(found.tracks, found.tracks.indexOf(row.object), search.getQuery(),
                    search.getTab() == PlumaMusicSearch.ALL ? null : found.pages.follow(currentAccount));
        } else if (row.object instanceof PlumaMusicItem) {
            search.remember();
            actions.onItemClick((PlumaMusicItem) row.object);
        } else if (row.id == LINE_RECENT || row.id == LINE_SUGGESTION) {
            PlumaMusicUi.tick();
            header.setText(row.text.toString());
            search.submit(row.text.toString());
        }
    }

    @Override
    protected void onListEnd() {
        if (section == Section.SEARCH && search.isAnswered() && search.getTab() != PlumaMusicSearch.ALL && search.getFound().error == null) {
            search.load();
        }
    }

    @Override
    protected void onListDragged() {
        header.hideKeyboard();
    }

    @Override
    public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        if (header != null) {
            header.updateColors();
            bar.updateColors();
            pills.select(search.getTab());
        }
    }

    // --- A page of the app's tabs ---

    @Override
    public boolean canParentTabsSlide(MotionEvent event, boolean forward) {
        if (listView == null) {
            return true;
        }
        if (section != Section.SEARCH && leadsInside(forward != LocaleController.isRTL)) {
            return false;
        }
        return !isTakenInside(event, forward);
    }

    @Override
    public void onParentScrollToTop() {
        (section == Section.LIBRARY ? libraryView : listView).smoothScrollToPosition(0);
    }

    @Override
    public void onParentTabAppear() {
        refreshHome();
    }

    @Override
    public GlassSourceRenderNode getGlassSource() {
        return getBaseSimpleGlass().getGlassSource();
    }

    @Override
    public GlassSourceRenderNode getFrostedGlassSource() {
        return getBaseSimpleGlass().getFrostedGlassSource();
    }
}
