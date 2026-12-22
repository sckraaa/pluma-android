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

// The first screen of the section, a page of the app's tabs: the home, the library and the search
// under one header.
public class PlumaMusicActivity extends PlumaMusicScreen implements MainTabsActivity.TabFragmentDelegate {
    enum Section { HOME, LIBRARY, SEARCH }

    private Section section = Section.HOME;
    private Section before = Section.HOME;
    private PlumaMusicHeader header;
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
                home = new PlumaMusicHome(homes[currentAccount].sections);
            }
            update(true);
        });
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
            if (items != null) {
                savedRows = PlumaMusicArtistActivity.pairs(recentlySaved(items));
            }
            update(true);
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
    private static final int LINE_RECENT = 100, LINE_SUGGESTION = 101, LINE_DOWNLOADED = 102;
    // Of each kind on the tab of everything.
    private static final int FEW_ARTISTS = 3, FEW_TRACKS = 6;

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        search = new PlumaMusicSearch(currentAccount, () -> {
            if (section == Section.SEARCH) {
                update(false);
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
            public void onSection(Section chosen) {
                setSection(chosen);
            }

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
        header.setSection(section, false);
        ViewCompat.setOnApplyWindowInsetsListener(fragmentView, this::onWindowInsets);
        listView.adapter.update(false);
        return fragmentView;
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
        section = chosen;
        header.setSection(chosen, true);
        if (chosen == Section.LIBRARY && savedRows == null) {
            loadSaved();
        }
        if (chosen == Section.HOME) {
            refreshHome();
        }
        listView.adapter.update(false);
        listView.scrollToPosition(0);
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
        switch (section) {
            case HOME:
                fillHome(items);
                break;
            case LIBRARY:
                fillLibrary(items);
                break;
            default:
                fillSearch(items);
        }
    }

    private void fillHome(ArrayList<UItem> items) {
        if (home == null) {
            if (homeError == null && getConnectionsManager().getConnectionState() == ConnectionsManager.ConnectionStateWaitingForNetwork) {
                items.add(UItem.asCustom(state.offline(() -> presentFragment(new PlumaMusicDownloadsActivity()))));
                return;
            }
            items.add(UItem.asCustom(homeError == null ? state.loading() : state.error(homeError, () -> {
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

    private void fillLibrary(ArrayList<UItem> items) {
        final PlumaMusicListActivity.Part[] parts = PlumaMusicListActivity.Part.values();
        final int[] icons = {R.drawable.msg_list, R.drawable.msg_openprofile, R.drawable.msg_media, R.drawable.files_music, R.drawable.msg_recent};
        for (int i = 0; i < parts.length; i++) {
            items.add(PlumaMusicCells.LineCell.Factory.of(1 + i, icons[i], string(PlumaMusicListActivity.title(parts[i])), false, true, false));
        }
        items.add(PlumaMusicCells.LineCell.Factory.of(LINE_DOWNLOADED, R.drawable.msg_download, string(R.string.PlumaMusicDownloaded), false, true, true));
        if (savedError != null) {
            items.add(UItem.asCustom(state.error(savedError, () -> {
                loadSaved();
                update(true);
            })));
        } else if (savedRows != null && !savedRows.isEmpty()) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicRecentlyAdded), null));
            for (PlumaMusicItem[] row : savedRows) {
                items.add(PlumaMusicCells.GridRow.Factory.of(row, actions));
            }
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
            final List<String> suggestions = search.getSuggestions();
            for (int i = 0; i < suggestions.size(); i++) {
                items.add(PlumaMusicCells.LineCell.Factory.of(LINE_SUGGESTION, R.drawable.msg_search, suggestions.get(i), false, false, i == suggestions.size() - 1));
            }
            items.add(UItem.asCustom(state.loading()));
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
        pills.select(tab);
        search.select(tab);
        listView.scrollToPosition(0);
    }

    @Override
    protected void onItemClick(UItem row, View view) {
        if (row.object instanceof TL_plumaMusic.TL_plumaMusicTrack) {
            search.remember();
            final PlumaMusicSearch.Found found = search.getFound();
            actions.play(found.tracks, found.tracks.indexOf(row.object), search.getQuery(),
                    search.getTab() == PlumaMusicSearch.ALL ? null : found.pages.follow(currentAccount));
        } else if (row.object instanceof PlumaMusicItem) {
            search.remember();
            actions.onItemClick((PlumaMusicItem) row.object);
        } else if (row.id == LINE_RECENT || row.id == LINE_SUGGESTION) {
            header.setText(row.text.toString());
            search.submit(row.text.toString());
        } else if (row.id == LINE_DOWNLOADED) {
            presentFragment(new PlumaMusicDownloadsActivity());
        } else if (section == Section.LIBRARY && row.id >= 1 && row.id <= PlumaMusicListActivity.Part.values().length) {
            presentFragment(new PlumaMusicListActivity(PlumaMusicListActivity.Part.values()[row.id - 1]));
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
            pills.select(search.getTab());
        }
    }

    // --- A page of the app's tabs ---

    @Override
    public boolean canParentTabsSlide(MotionEvent event, boolean forward) {
        if (listView == null) {
            return true;
        }
        if (PlumaMusicShelfCell.takesSwipe(pills, event, forward)) {
            return false;
        }
        for (int i = 0; i < listView.getChildCount(); i++) {
            final View child = listView.getChildAt(i);
            if (child instanceof PlumaMusicShelfCell && ((PlumaMusicShelfCell) child).takesSwipe(event, forward)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onParentScrollToTop() {
        listView.smoothScrollToPosition(0);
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
