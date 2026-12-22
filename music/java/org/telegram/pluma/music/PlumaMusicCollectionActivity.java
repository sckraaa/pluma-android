package org.telegram.pluma.music;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.List;

// The page of an album, a playlist, a mix or a chart: its picture and names, two buttons and its
// tracks. A playlist of the user's is edited here; its tracks are moved by a handle after
// "Change the order".
public class PlumaMusicCollectionActivity extends PlumaMusicScreen implements PlumaMusicDownloads.Listener {
    private static final int HEADER_SAVE = 2;
    private static final int HEADER_ORDERED = 3;
    private static final int HEADER_DOWNLOAD = 4;

    private PlumaMusicItem item;
    private final PlumaMusicPages pages;
    private final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
    private boolean loading, loaded;
    private String error;

    private PlumaMusicCells.StateView state;
    private View saveButton, moreButton, orderedButton;
    private org.telegram.ui.ActionBar.ActionBarMenuItem downloadButton;
    private boolean ordering, orderChanged, deleted;

    PlumaMusicCollectionActivity(PlumaMusicItem item) {
        this.item = item;
        switch (item.kind) {
            case PLAYLIST:
                pages = PlumaMusicPages.playlist(PlumaMusicActions.input((TL_plumaMusic.TL_plumaMusicPlaylist) item.source));
                break;
            case CHART:
                pages = PlumaMusicPages.chart((TL_plumaMusic.PlumaMusicChart) item.source);
                break;
            default:
                pages = null;
        }
    }

    @Override
    boolean shows(PlumaMusicItem.Kind kind, long id) {
        return item.kind == kind && item.id == id;
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        downloads().addListener(this);
        // What was downloaded as a whole is shown at once, and without a network.
        final PlumaMusicDownloads.Collection kept = isWhole() ? downloads().collection(item) : null;
        if (kept != null) {
            tracks.addAll(downloads().tracksOf(kept));
            loaded = !tracks.isEmpty();
        }
        load();
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        downloads().removeListener(this);
        super.onFragmentDestroy();
    }

    private PlumaMusicDownloads downloads() {
        return PlumaMusicDownloads.getInstance(currentAccount);
    }

    // An album or a playlist, not a mix or a chart, which are others tomorrow.
    private boolean isWhole() {
        return item.kind == PlumaMusicItem.Kind.ALBUM || item.kind == PlumaMusicItem.Kind.PLAYLIST;
    }

    @Override
    public void onMusicDownloads() {
        updateHeader();
    }

    private void updateDownload() {
        final PlumaMusicDownloads.State state = downloads().stateOf(tracks);
        final boolean done = state == PlumaMusicDownloads.State.DONE, loading = state == PlumaMusicDownloads.State.LOADING;
        downloadButton.setVisibility(ordering || tracks.isEmpty() ? View.GONE : View.VISIBLE);
        final int color = PlumaMusicUi.text(resourceProvider);
        downloadButton.setIcon(done ? new PlumaMusicGlyph(PlumaMusicGlyph.Kind.DOWNLOADED, 24, color)
                : loading ? new org.telegram.ui.Components.CircularProgressDrawable(AndroidUtilities.dp(18), AndroidUtilities.dp(2), color)
                : getContext().getResources().getDrawable(R.drawable.msg_download).mutate());
        downloadButton.setContentDescription(string(done ? R.string.PlumaMusicRemoveDownload : loading ? R.string.AccActionCancelDownload : R.string.PlumaMusicDownload));
        downloadState = state;
    }

    private PlumaMusicDownloads.State downloadState;

    private void toggleDownload() {
        final PlumaMusicDownloads.State state = downloads().stateOf(tracks);
        if (state == PlumaMusicDownloads.State.DONE || state == PlumaMusicDownloads.State.LOADING) {
            downloads().remove(tracks);
        } else {
            withAll(all -> actions.download(all, item));
        }
    }

    private void load() {
        error = null;
        if (item.kind == PlumaMusicItem.Kind.MIX) {
            tracks.addAll(item.tracks);
            loaded = true;
        } else if (item.kind == PlumaMusicItem.Kind.ALBUM) {
            loading = true;
            final TL_plumaMusic.TL_getAlbum method = new TL_plumaMusic.TL_getAlbum();
            method.id = item.id;
            PlumaMusicApi.send(currentAccount, method, (album, failure) -> {
                loading = false;
                error = failure;
                if (album != null) {
                    loaded = true;
                    if (album.album != null) {
                        item = like(PlumaMusicItem.of(album.album));
                    }
                    tracks.clear();
                    tracks.addAll(album.tracks);
                    loadMore();
                }
                shown();
            });
        } else {
            loadPage(true);
        }
    }

    // Under an album stand the others of its artist.
    private PlumaMusicShelfCell.Content others;

    private void loadMore() {
        final TL_plumaMusic.TL_plumaMusicAlbum album = (TL_plumaMusic.TL_plumaMusicAlbum) item.source;
        if (album.artist_id == 0 || others != null) {
            return;
        }
        final TL_plumaMusic.TL_getArtist method = new TL_plumaMusic.TL_getArtist();
        method.id = album.artist_id;
        PlumaMusicApi.send(currentAccount, method, (artist, failure) -> {
            if (artist == null) {
                return; // the page is whole without them
            }
            final ArrayList<PlumaMusicItem> more = new ArrayList<>();
            for (TL_plumaMusic.TL_plumaMusicAlbum other : artist.albums) {
                if (other.id != album.id) {
                    more.add(PlumaMusicItem.of(other));
                }
            }
            if (!more.isEmpty()) {
                others = new PlumaMusicShelfCell.Content("others " + album.id, PlumaMusicShelfCell.Look.SQUARES, more);
                update(true);
            }
        });
    }

    // The server's answer in the colours the page was opened with.
    private PlumaMusicItem like(PlumaMusicItem answer) {
        answer.colors = item.colors;
        return answer;
    }

    // first: the list is read from the start, in place of what is shown.
    private void loadPage(boolean first) {
        if (first) {
            pages.restart();
        }
        if (pages.isLoading() || !pages.hasMore()) {
            return;
        }
        loading = true;
        pages.load(currentAccount, (items, failure) -> {
            loading = false;
            error = failure;
            if (items != null) {
                loaded = true;
                if (first) {
                    tracks.clear();
                }
                tracks.addAll(items.tracks);
                if (pages.getPlaylist() != null) {
                    item = like(PlumaMusicItem.of(pages.getPlaylist()));
                }
                if (orderAfterLoad) {
                    if (pages.hasMore()) {
                        loadPage(false);
                    } else {
                        orderAfterLoad = false;
                        setOrdering(true);
                    }
                }
            } else {
                orderAfterLoad = false;
            }
            shown();
        });
    }

    private void shown() {
        updateHeader();
        update(true);
    }

    @Override
    public void onMusicLibraryEdited() {
        if (item.kind == PlumaMusicItem.Kind.PLAYLIST && !ordering && !deleted) {
            loadPage(true);
        }
    }

    @Override
    public void onMusicLibraryChanged() {
        updateHeader();
        super.onMusicLibraryChanged();
    }

    @Override
    public View createView(Context context) {
        final SimpleActionBarMenu menu = simpleActionBar.createMenu();
        if (item.kind == PlumaMusicItem.Kind.ALBUM) {
            saveButton = menu.addItem(HEADER_SAVE, R.drawable.msg_input_like);
        }
        downloadButton = menu.addItem(HEADER_DOWNLOAD, R.drawable.msg_download);
        orderedButton = menu.addItem(HEADER_ORDERED, R.drawable.ic_ab_done);
        orderedButton.setContentDescription(string(R.string.Done));
        moreButton = menu.addItem(HEADER_MORE, R.drawable.ic_ab_other);
        moreButton.setContentDescription(string(R.string.AccDescrMoreOptions));
        super.createView(context);
        head = new PlumaMusicCells.PageHead(context, resourceProvider, shuffle ->
                PlumaMusicPlayer.getInstance().playAll(currentAccount, tracks, shuffle, item.title, follow()));
        state = new PlumaMusicCells.StateView(context, resourceProvider);
        listView.listenReorder((section, items) -> onOrder(items));
        updateHeader();
        listView.adapter.update(false);
        return fragmentView;
    }

    private PlumaMusicQueue.Loader follow() {
        return pages == null ? null : pages.follow(currentAccount);
    }

    private void updateHeader() {
        if (simpleActionBar == null) {
            return;
        }
        setHeaderTitle(ordering ? string(R.string.PlumaMusicChangeOrder) : item.title);
        if (saveButton != null) {
            final boolean saved = PlumaMusicLibrary.getInstance(currentAccount).hasAlbum(item.id);
            ((org.telegram.ui.ActionBar.ActionBarMenuItem) saveButton).setIcon(saved ? R.drawable.media_like_active : R.drawable.msg_input_like);
            saveButton.setContentDescription(string(saved ? R.string.PlumaMusicRemoveFromLibrary : R.string.PlumaMusicAddToLibrary));
        }
        if (downloads().stateOf(tracks) != downloadState || (downloadButton.getVisibility() == View.VISIBLE) == (ordering || tracks.isEmpty())) {
            updateDownload();
        }
        orderedButton.setVisibility(ordering ? View.VISIBLE : View.GONE);
        moreButton.setVisibility(ordering ? View.GONE : View.VISIBLE);
    }

    @Override
    protected void onHeaderItem(int id) {
        if (id == HEADER_SAVE) {
            actions.saveAlbum(item.id, !PlumaMusicLibrary.getInstance(currentAccount).hasAlbum(item.id));
        } else if (id == HEADER_DOWNLOAD) {
            toggleDownload();
        } else if (id == HEADER_ORDERED) {
            setOrdering(false);
        } else if (id == HEADER_MORE) {
            showMenu();
        }
    }

    @Override
    protected boolean hasHead() {
        return !ordering;
    }

    private boolean isOwn() {
        return item.kind == PlumaMusicItem.Kind.PLAYLIST && ((TL_plumaMusic.TL_plumaMusicPlaylist) item.source).creator;
    }

    private void showMenu() {
        final org.telegram.ui.Components.ItemOptions options = org.telegram.ui.Components.ItemOptions.makeOptions(this, moreButton);
        final PlumaMusicPlayer player = PlumaMusicPlayer.getInstance();
        options.add(PlumaMusicActions.next(), string(R.string.PlumaMusicPlayNext), () -> withAll(all -> player.enqueue(currentAccount, all, false)));
        options.add(R.drawable.msg_list, string(R.string.PlumaMusicAddToQueue), () -> withAll(all -> player.enqueue(currentAccount, all, true)));
        options.add(R.drawable.msg_add, string(R.string.PlumaMusicAddToPlaylist), () -> withAll(actions::addToPlaylist));
        if (isWhole()) {
            options.add(R.drawable.msg_forward, string(R.string.PlumaMusicSendToChat), () -> actions.share(item));
        }
        if (isOwn()) {
            final TL_plumaMusic.TL_plumaMusicPlaylist playlist = (TL_plumaMusic.TL_plumaMusicPlaylist) item.source;
            options.addGap();
            options.add(R.drawable.msg_edit, string(R.string.PlumaMusicEditPlaylist), () -> actions.editPlaylist(playlist));
            options.addIf(tracks.size() > 1, R.drawable.list_reorder, string(R.string.PlumaMusicChangeOrder), this::startOrdering);
            options.add(R.drawable.msg_delete, string(R.string.PlumaMusicDeletePlaylist), true, () -> actions.deletePlaylist(playlist, () -> {
                deleted = true;
                finishFragment();
            }));
        } else if (item.kind == PlumaMusicItem.Kind.MIX) {
            options.addGap();
            options.add(R.drawable.msg_add, string(R.string.PlumaMusicNewPlaylist), () -> actions.createPlaylist(tracks, true));
        }
        options.show();
    }

    private void withAll(org.telegram.messenger.Utilities.Callback<List<TL_plumaMusic.TL_plumaMusicTrack>> done) {
        if (pages == null || !pages.hasMore()) {
            if (!tracks.isEmpty()) {
                done.run(new ArrayList<>(tracks));
            }
            return;
        }
        PlumaMusicPages.all(currentAccount, item, (all, failure) -> {
            if (failure != null) {
                org.telegram.ui.Components.BulletinFactory.of(this).createErrorBulletin(PlumaMusicApi.message(failure, R.string.PlumaMusicLoadFailed)).show();
            } else {
                done.run(all);
            }
        });
    }

    // --- The order of a playlist ---

    // The whole playlist is read before its tracks can be moved: a track put after one that is not
    // on the screen yet would land elsewhere.
    private boolean orderAfterLoad;

    private void startOrdering() {
        if (pages.hasMore()) {
            orderAfterLoad = true;
            loadPage(false);
        } else {
            setOrdering(true);
        }
    }

    private void setOrdering(boolean on) {
        if (ordering == on) {
            return;
        }
        ordering = on;
        if (listView != null) {
            listView.allowReorder(on);
        }
        if (!on && orderChanged) {
            orderChanged = false;
            actions.orderPlaylist((TL_plumaMusic.TL_plumaMusicPlaylist) item.source, tracks);
        }
        shown();
    }

    private void onOrder(ArrayList<UItem> items) {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> moved = new ArrayList<>();
        for (UItem row : items) {
            if (row.object instanceof TL_plumaMusic.TL_plumaMusicTrack) {
                moved.add((TL_plumaMusic.TL_plumaMusicTrack) row.object);
            }
        }
        if (moved.size() == tracks.size()) {
            tracks.clear();
            tracks.addAll(moved);
            orderChanged = true;
        }
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (ordering) {
            if (invoked) {
                setOrdering(false);
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    // --- The list ---

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (head == null) {
            return;
        }
        if (!ordering) {
            setHead();
            items.add(UItem.asCustom(head));
        }
        if (tracks.isEmpty()) {
            if (error != null) {
                items.add(UItem.asCustom(state.error(error, () -> {
                    load();
                    update(true);
                })));
            } else if (!loaded) {
                items.add(UItem.asCustom(state.loading()));
            } else {
                items.add(UItem.asCustom(state.empty(R.drawable.music_empty, string(R.string.PlumaMusicEmpty),
                        isOwn() ? string(R.string.PlumaMusicEmptyPlaylistText) : null)));
            }
            return;
        }
        final PlumaMusicTrackCell.Look look = item.kind == PlumaMusicItem.Kind.ALBUM ? PlumaMusicTrackCell.Look.NUMBER
                : item.kind == PlumaMusicItem.Kind.CHART ? PlumaMusicTrackCell.Look.CHART : PlumaMusicTrackCell.Look.COVER;
        if (ordering) {
            adapter.reorderSectionStart();
        }
        for (int i = 0; i < tracks.size(); i++) {
            final TL_plumaMusic.TL_plumaMusicTrack track = tracks.get(i);
            // On an album's page its artist is above; a track of another one names them.
            final CharSequence second = look == PlumaMusicTrackCell.Look.NUMBER && track.performer.equalsIgnoreCase(String.valueOf(item.subtitle)) ? "" : null;
            final UItem row = PlumaMusicTrackCell.Factory.of(track, look, i + 1, second, i == tracks.size() - 1,
                    ordering ? null : anchor -> actions.trackMenu(track, anchor, isOwn() ? (TL_plumaMusic.TL_plumaMusicPlaylist) item.source : null));
            row.locked = ordering;
            items.add(row);
        }
        if (ordering) {
            adapter.reorderSectionEnd();
        }
        if (pages != null && pages.hasMore() && error == null) {
            items.add(UItem.asCustom(state.loading()));
        }
        if (others != null) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicMoreByArtist), null));
            items.add(PlumaMusicShelfCell.Factory.of(others, actions));
        }
    }

    private void setHead() {
        CharSequence second = null, line = null;
        View.OnClickListener open = null;
        if (item.kind == PlumaMusicItem.Kind.ALBUM) {
            final TL_plumaMusic.TL_plumaMusicAlbum album = (TL_plumaMusic.TL_plumaMusicAlbum) item.source;
            second = album.performer;
            if (album.artist_id != 0) {
                open = v -> actions.openArtist(album.artist_id, album.performer);
            }
            line = PlumaMusicUi.join(album.year > 0 ? String.valueOf(album.year) : null,
                    album.tracks_count > 0 ? PlumaMusicUi.tracks(album.tracks_count) : null, PlumaMusicUi.duration(album.duration));
        } else if (item.kind == PlumaMusicItem.Kind.PLAYLIST) {
            final TL_plumaMusic.TL_plumaMusicPlaylist playlist = (TL_plumaMusic.TL_plumaMusicPlaylist) item.source;
            line = PlumaMusicUi.join(PlumaMusicUi.tracks(playlist.tracks_count), PlumaMusicUi.duration(playlist.duration));
            if (playlist.about != null && !playlist.about.isEmpty()) {
                line = playlist.about + "\n" + line;
            }
        } else if (item.kind == PlumaMusicItem.Kind.MIX) {
            second = string(R.string.PlumaMusicHomeMadeForYou);
            line = PlumaMusicUi.join(PlumaMusicUi.tracks(tracks.size()));
        }
        boolean playable = false;
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            playable |= PlumaMusicPlayer.isPlayable(currentAccount, track);
        }
        head.set(item, second, open, line, playable);
    }

    @Override
    protected void onItemClick(UItem row, View view) {
        if (!ordering && row.object instanceof TL_plumaMusic.TL_plumaMusicTrack) {
            actions.play(tracks, tracks.indexOf(row.object), item.title, follow());
        }
    }

    @Override
    protected boolean onItemLongClick(UItem row, View view) {
        if (ordering) {
            return false; // the list moves the row
        }
        if (isOwn() && row.object instanceof TL_plumaMusic.TL_plumaMusicTrack) {
            actions.trackMenu((TL_plumaMusic.TL_plumaMusicTrack) row.object, view, (TL_plumaMusic.TL_plumaMusicPlaylist) item.source);
            return true;
        }
        return super.onItemLongClick(row, view);
    }

    @Override
    protected void onListEnd() {
        if (pages != null && !loading && error == null && loaded) {
            loadPage(false);
        }
    }
}
