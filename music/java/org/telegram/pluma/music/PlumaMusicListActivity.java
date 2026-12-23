package org.telegram.pluma.music;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// A part of the user's library: the saved tracks, albums or artists, the playlists, or what was
// listened to. The last saved or played is the first.
public class PlumaMusicListActivity extends PlumaMusicScreen implements PlumaMusicDownloads.Listener {
    enum Part { PLAYLISTS, ARTISTS, ALBUMS, TRACKS, HISTORY }

    private static final int NEW_PLAYLIST = 1;
    private static final int HEADER_DOWNLOAD = 2;

    private final Part part;
    private final PlumaMusicPages pages;
    private final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
    private final ArrayList<PlumaMusicItem> shown = new ArrayList<>();
    private ArrayList<PlumaMusicItem[]> rows = new ArrayList<>();
    private boolean loaded;
    private String error;

    // What the page is a playlist of, null for a plain list.
    private PlumaMusicItem playlist;
    private PlumaMusicCells.StateView state;
    private PlumaMusicCells.PlayButtons buttons;
    private View clearButton;

    // The liked tracks are downloaded as a whole, like any playlist.
    private ActionBarMenuItem downloadButton;
    private PlumaMusicDownloadSign downloadSign;
    private PlumaMusicDownloads.State downloadState;
    private boolean asking; // the whole list is on its way from the server

    PlumaMusicListActivity(Part part) {
        this.part = part;
        switch (part) {
            case PLAYLISTS:
                pages = PlumaMusicPages.library(new TL_plumaMusic.TL_plumaMusicFilterPlaylists());
                break;
            case ARTISTS:
                pages = PlumaMusicPages.library(new TL_plumaMusic.TL_plumaMusicFilterArtists());
                break;
            case ALBUMS:
                pages = PlumaMusicPages.library(new TL_plumaMusic.TL_plumaMusicFilterAlbums());
                break;
            case TRACKS:
                pages = PlumaMusicPages.library(new TL_plumaMusic.TL_plumaMusicFilterTracks());
                break;
            default:
                pages = PlumaMusicPages.history();
                playlist = PlumaMusicItem.own(PlumaMusicItem.Kind.RECENT);
        }
    }

    // The saved tracks as the playlist they are.
    static PlumaMusicListActivity liked() {
        final PlumaMusicListActivity page = new PlumaMusicListActivity(Part.TRACKS);
        page.playlist = PlumaMusicItem.own(PlumaMusicItem.Kind.LIKED);
        return page;
    }

    boolean isLiked() {
        return part == Part.TRACKS;
    }

    static int icon(Part part) {
        switch (part) {
            case PLAYLISTS:
                return R.drawable.msg_list;
            case ARTISTS:
                return R.drawable.msg_openprofile;
            case ALBUMS:
                return R.drawable.msg_media;
            case TRACKS:
                return R.drawable.files_music;
            default:
                return R.drawable.msg_recent;
        }
    }

    static int title(Part part) {
        switch (part) {
            case PLAYLISTS:
                return R.string.PlumaMusicPlaylists;
            case ARTISTS:
                return R.string.PlumaMusicArtists;
            case ALBUMS:
                return R.string.PlumaMusicAlbums;
            case TRACKS:
                return R.string.PlumaMusicTracks;
            default:
                return R.string.PlumaMusicHomeRecent;
        }
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        if (isLiked()) {
            downloads().addListener(this);
            // What was downloaded is shown at once, and without a network.
            final PlumaMusicDownloads.Collection kept = kept();
            if (kept != null) {
                tracks.addAll(downloads().tracksOf(kept));
                loaded = !tracks.isEmpty();
            }
        }
        load(true);
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        if (isLiked()) {
            downloads().removeListener(this);
        }
        super.onFragmentDestroy();
    }

    private void load(boolean first) {
        if (first) {
            pages.restart();
        }
        error = null;
        pages.load(currentAccount, (items, failure) -> {
            error = failure;
            final boolean arrived = items != null && !loaded;
            if (items != null) {
                loaded = true;
                if (first) {
                    tracks.clear();
                    shown.clear();
                }
                tracks.addAll(items.tracks);
                for (TL_plumaMusic.TL_plumaMusicPlaylist playlist : items.playlists) {
                    shown.add(PlumaMusicItem.of(playlist).in(PlumaMusicPalette.ROW_PLAYLISTS, shown.size()));
                }
                for (TL_plumaMusic.TL_plumaMusicArtist artist : items.artists) {
                    shown.add(PlumaMusicItem.of(artist));
                }
                for (TL_plumaMusic.TL_plumaMusicAlbum album : items.albums) {
                    shown.add(PlumaMusicItem.of(album));
                }
                rows = PlumaMusicArtistActivity.pairs(shown);
            }
            updateHeader();
            if (first && items != null) {
                downloadNew(items.tracks);
            }
            if (arrived) {
                arrive();
            } else {
                update(true);
            }
        });
    }

    @Override
    public void onMusicLibraryEdited() {
        if (part != Part.HISTORY) {
            load(true);
        }
    }

    @Override
    public View createView(Context context) {
        if (part == Part.HISTORY) {
            clearButton = simpleActionBar.createMenu().addItem(HEADER_MORE, R.drawable.ic_ab_other);
            clearButton.setContentDescription(string(R.string.AccDescrMoreOptions));
        } else if (isLiked()) {
            downloadState = null;
            downloadSign = new PlumaMusicDownloadSign(20, PlumaMusicUi.text(resourceProvider));
            downloadButton = simpleActionBar.createMenu().addItem(HEADER_DOWNLOAD, R.drawable.msg_download);
            downloadButton.setIcon(downloadSign);
        }
        super.createView(context);
        if (playlist != null) {
            head = new PlumaMusicCells.PageHead(context, resourceProvider, this::play);
        }
        setHeaderTitle(name());
        state = new PlumaMusicCells.StateView(context, resourceProvider);
        buttons = new PlumaMusicCells.PlayButtons(context, resourceProvider, this::play);
        updateHeader();
        listView.adapter.update(false);
        return fragmentView;
    }

    private CharSequence name() {
        return playlist == null ? string(title(part)) : playlist.title;
    }

    private void play(boolean shuffle) {
        PlumaMusicPlayer.getInstance().playAll(currentAccount, tracks, shuffle, name(), pages.follow(currentAccount));
    }

    private void updateHeader() {
        if (clearButton != null) {
            clearButton.setVisibility(tracks.isEmpty() ? View.GONE : View.VISIBLE);
        }
        updateDownload();
    }

    // --- Downloading the liked tracks ---

    private PlumaMusicDownloads downloads() {
        return PlumaMusicDownloads.getInstance(currentAccount);
    }

    private PlumaMusicDownloads.Collection kept() {
        return isLiked() ? downloads().collection(PlumaMusicItem.own(PlumaMusicItem.Kind.LIKED)) : null;
    }

    private PlumaMusicDownloads.State keptState(PlumaMusicDownloads.Collection kept) {
        return asking ? PlumaMusicDownloads.State.LOADING : kept == null ? PlumaMusicDownloads.State.NONE : downloads().stateOf(kept);
    }

    @Override
    public void onMusicDownloads() {
        updateDownload();
        if (head != null && downloadState == PlumaMusicDownloads.State.LOADING) {
            updateHead();
        }
    }

    private void updateDownload() {
        if (downloadButton == null) {
            return;
        }
        final PlumaMusicDownloads.Collection kept = kept();
        final PlumaMusicDownloads.State state = keptState(kept), before = downloadState;
        final boolean done = state == PlumaMusicDownloads.State.DONE, loading = state == PlumaMusicDownloads.State.LOADING;
        downloadState = state;
        downloadButton.setVisibility(tracks.isEmpty() ? View.GONE : View.VISIBLE);
        downloadSign.setColor(PlumaMusicUi.text(resourceProvider));
        downloadSign.set(state, asking || kept == null ? 0 : downloads().progressOf(kept), before != null);
        downloadButton.setContentDescription(string(done ? R.string.PlumaMusicRemoveDownload : loading ? R.string.AccActionCancelDownload : R.string.PlumaMusicDownload));
        if (before != null && before != state) {
            if (done && !asking) {
                PlumaMusicUi.done();
                actions.downloaded();
            }
            updateHead();
        }
    }

    // Of a kept list what was liked since it was downloaded comes too: it is at the beginning.
    private void downloadNew(List<TL_plumaMusic.TL_plumaMusicTrack> page) {
        if (kept() == null || asking) {
            return;
        }
        for (TL_plumaMusic.TL_plumaMusicTrack track : page) {
            if (!track.unavailable && !kept().tracks.contains(track.id)) {
                PlumaMusicPages.all(currentAccount, playlist, (all, failure) -> {
                    if (failure == null && kept() != null) {
                        downloads().download(all, playlist);
                    }
                });
                return;
            }
        }
    }

    private void toggleDownload() {
        PlumaMusicUi.tick();
        final PlumaMusicDownloads.Collection kept = kept();
        switch (keptState(kept)) {
            case LOADING:
                if (!asking) {
                    downloads().stop(kept);
                }
                break;
            case DONE:
                askRemove(kept);
                break;
            default:
                asking = true;
                updateDownload();
                PlumaMusicPages.all(currentAccount, playlist, (all, failure) -> {
                    asking = false;
                    updateDownload();
                    if (isFinishing() || getContext() == null) {
                        return;
                    }
                    if (failure != null) {
                        BulletinFactory.of(this).createErrorBulletin(PlumaMusicApi.message(failure, R.string.PlumaMusicLoadFailed)).show();
                    } else {
                        askDownload(all);
                    }
                });
        }
    }

    // Thousands of tracks are gigabytes and hours: how many of them is said before.
    private void askDownload(List<TL_plumaMusic.TL_plumaMusicTrack> all) {
        int count = 0;
        long seconds = 0;
        for (TL_plumaMusic.TL_plumaMusicTrack track : all) {
            if (!track.unavailable && downloads().stateOf(track.id) != PlumaMusicDownloads.State.DONE) {
                count++;
                seconds += track.duration;
            }
        }
        if (count == 0) {
            downloads().download(all, playlist); // each of them is here already
            return;
        }
        final String size = PlumaMusicUi.join(PlumaMusicUi.tracks(count), "≈ " + PlumaMusicRules.size(PlumaMusicRules.estimate(seconds)));
        final String message = size + "\n\n" + string(R.string.PlumaMusicDownloadAllText);
        showDialog(new AlertDialog.Builder(getContext(), resourceProvider)
                .setTitle(string(R.string.PlumaMusicDownloadAll))
                .setMessage(message)
                .setNegativeButton(string(R.string.Cancel), null)
                .setPositiveButton(string(R.string.PlumaMusicDownload), (d, which) -> actions.download(all, playlist))
                .create());
    }

    private void askRemove(PlumaMusicDownloads.Collection kept) {
        final int here = downloads().tracksOf(kept).size();
        final AlertDialog dialog = new AlertDialog.Builder(getContext(), resourceProvider)
                .setTitle(string(R.string.PlumaMusicRemoveDownload))
                .setMessage(PlumaMusicUi.join(PlumaMusicUi.tracks(here), PlumaMusicRules.size(downloads().size(kept))))
                .setNegativeButton(string(R.string.Cancel), null)
                .setPositiveButton(string(R.string.Delete), (d, which) -> actions.removeDownload(kept))
                .create();
        showDialog(dialog);
        dialog.redPositive();
    }

    private void updateHead() {
        if (head == null) {
            return;
        }
        CharSequence line = tracks.isEmpty() ? null : pages.getCount() > 0 ? PlumaMusicUi.tracks(pages.getCount())
                : PlumaMusicUi.tracks(tracks.size());
        final PlumaMusicDownloads.Collection kept = kept();
        if (kept != null && downloadState == PlumaMusicDownloads.State.LOADING && !asking) {
            line = PlumaMusicUi.join(line, string(R.string.PlumaMusicDownloading) + " " + (int) (downloads().progressOf(kept) * 100) + " %");
        }
        head.set(playlist, null, null, line, !tracks.isEmpty());
    }

    @Override
    protected void onHeaderItem(int id) {
        if (id == HEADER_DOWNLOAD) {
            toggleDownload();
            return;
        }
        PlumaMusicUi.tick();
        org.telegram.ui.Components.ItemOptions.makeOptions(this, clearButton)
                .add(R.drawable.msg_delete, string(R.string.PlumaMusicClearHistory), true, this::clearHistory).show();
    }

    private void clearHistory() {
        final AlertDialog dialog = new AlertDialog.Builder(getContext(), resourceProvider)
                .setTitle(string(R.string.PlumaMusicClearHistory))
                .setMessage(string(R.string.PlumaMusicClearHistoryText))
                .setNegativeButton(string(R.string.Cancel), null)
                .setPositiveButton(string(R.string.Clear), (d, which) ->
                        PlumaMusicApi.send(currentAccount, new TL_plumaMusic.TL_clearHistory(), (result, failure) -> {
                            if (failure != null) {
                                BulletinFactory.of(this).createErrorBulletin(PlumaMusicApi.message(failure, R.string.PlumaMusicActionFailed)).show();
                            }
                            load(true);
                        }))
                .create();
        showDialog(dialog);
        dialog.redPositive();
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (state == null) {
            return;
        }
        if (head != null) {
            updateHead();
            items.add(UItem.asCustom(head));
        }
        if (part == Part.PLAYLISTS) {
            items.add(PlumaMusicCells.LineCell.Factory.of(NEW_PLAYLIST, R.drawable.msg_add, string(R.string.PlumaMusicNewPlaylist), true, false, shown.isEmpty()));
        }
        if (tracks.isEmpty() && shown.isEmpty()) {
            if (error != null) {
                items.add(UItem.asCustom(state.error(error, () -> {
                    load(true);
                    update(true);
                })));
            } else if (!loaded) {
                items.add(UItem.asCustom(skeleton.of(part == Part.ALBUMS ? PlumaMusicSkeleton.Look.GRID : PlumaMusicSkeleton.Look.ROWS)));
            } else {
                items.add(UItem.asCustom(empty()));
            }
            return;
        }
        if (part == Part.TRACKS && head == null) {
            items.add(UItem.asCustom(buttons));
        }
        for (int i = 0; i < tracks.size(); i++) {
            final TL_plumaMusic.TL_plumaMusicTrack track = tracks.get(i);
            items.add(PlumaMusicTrackCell.Factory.of(track, PlumaMusicTrackCell.Look.COVER, i + 1, null, i == tracks.size() - 1,
                    anchor -> actions.trackMenu(track, anchor, null)));
        }
        if (part == Part.ALBUMS) {
            for (PlumaMusicItem[] row : rows) {
                items.add(PlumaMusicCells.GridRow.Factory.of(row, actions));
            }
        } else {
            for (int i = 0; i < shown.size(); i++) {
                items.add(PlumaMusicCells.ItemCell.Factory.of(shown.get(i), null, i == shown.size() - 1));
            }
        }
        if (pages.hasMore()) {
            items.add(UItem.asCustom(state.loading()));
        }
    }

    private PlumaMusicCells.StateView empty() {
        switch (part) {
            case PLAYLISTS:
                return state.empty(R.drawable.music_empty, string(R.string.PlumaMusicEmpty), string(R.string.PlumaMusicEmptyPlaylistText));
            case HISTORY:
                return state.empty(R.drawable.msg_recent, string(R.string.PlumaMusicEmpty), string(R.string.PlumaMusicEmptyHistoryText));
            default:
                return state.empty(R.drawable.msg_input_like, string(R.string.PlumaMusicEmpty), string(R.string.PlumaMusicEmptyLibraryText));
        }
    }

    @Override
    protected void onItemClick(UItem row, View view) {
        if (row.object instanceof TL_plumaMusic.TL_plumaMusicTrack) {
            actions.play(tracks, tracks.indexOf(row.object), name(), pages.follow(currentAccount));
        } else if (row.object instanceof PlumaMusicItem) {
            actions.onItemClick((PlumaMusicItem) row.object);
        } else if (row.id == NEW_PLAYLIST) {
            actions.createPlaylist(Collections.emptyList(), true);
        }
    }

    @Override
    protected void onListEnd() {
        if (loaded && error == null) {
            load(false);
        }
    }
}
