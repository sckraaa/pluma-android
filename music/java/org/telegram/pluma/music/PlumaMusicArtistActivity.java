package org.telegram.pluma.music;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;

// The page of an artist: the picture and the name, the songs most listened to and the albums.
public class PlumaMusicArtistActivity extends PlumaMusicScreen {
    private static final int HEADER_SAVE = 2;
    private static final int FIRST_TRACKS = 5;

    private PlumaMusicItem item;
    private final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
    private final ArrayList<PlumaMusicItem> albums = new ArrayList<>();
    private ArrayList<PlumaMusicItem[]> rows = new ArrayList<>();
    private boolean loaded, allTracks;
    private String error;

    private PlumaMusicCells.StateView state;
    private ActionBarMenuItem saveButton, moreButton;

    PlumaMusicArtistActivity(TL_plumaMusic.TL_plumaMusicArtist artist) {
        item = PlumaMusicItem.of(artist);
    }

    @Override
    boolean shows(PlumaMusicItem.Kind kind, long id) {
        return item.kind == kind && item.id == id;
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        load();
        return true;
    }

    // The pictures of albums met just now are found after the answer: the page is read again for them.
    private int completed;

    private void complete() {
        boolean bare = item.cover == null;
        for (PlumaMusicItem album : albums) {
            bare |= album.cover == null;
        }
        if (bare && completed < PlumaMusicCovers.PAGE_AFTER_MS.length) {
            AndroidUtilities.runOnUIThread(() -> {
                if (!isFinishing()) {
                    load();
                }
            }, PlumaMusicCovers.PAGE_AFTER_MS[completed++]);
        }
    }

    private void load() {
        error = null;
        final TL_plumaMusic.TL_getArtist method = new TL_plumaMusic.TL_getArtist();
        method.id = item.id;
        PlumaMusicApi.send(currentAccount, method, (artist, failure) -> {
            error = failure;
            final boolean first = artist != null && !loaded;
            if (artist != null) {
                loaded = true;
                if (artist.artist != null) {
                    item = PlumaMusicItem.of(artist.artist);
                }
                tracks.clear();
                tracks.addAll(artist.top_tracks);
                albums.clear();
                for (TL_plumaMusic.TL_plumaMusicAlbum album : artist.albums) {
                    albums.add(PlumaMusicItem.of(album));
                }
                rows = pairs(albums);
                latest = latest(albums);
            }
            updateHeader();
            if (first) {
                arrive();
            } else {
                update(true);
            }
            if (artist != null) {
                complete();
            }
        });
    }

    // The album of the last year among several; null when their years are not known.
    private PlumaMusicItem latest;

    private static PlumaMusicItem latest(ArrayList<PlumaMusicItem> albums) {
        PlumaMusicItem latest = null;
        int year = 0;
        for (PlumaMusicItem album : albums) {
            final int of = ((TL_plumaMusic.TL_plumaMusicAlbum) album.source).year;
            if (of > year) {
                year = of;
                latest = album;
            }
        }
        return albums.size() > 1 ? latest : null;
    }

    // The items of a grid of two columns, row by row.
    static ArrayList<PlumaMusicItem[]> pairs(ArrayList<PlumaMusicItem> items) {
        final ArrayList<PlumaMusicItem[]> rows = new ArrayList<>();
        for (int i = 0; i < items.size(); i += 2) {
            rows.add(i + 1 < items.size() ? new PlumaMusicItem[]{items.get(i), items.get(i + 1)} : new PlumaMusicItem[]{items.get(i)});
        }
        return rows;
    }

    @Override
    public View createView(Context context) {
        final SimpleActionBarMenu menu = simpleActionBar.createMenu();
        saveButton = menu.addItem(HEADER_SAVE, R.drawable.msg_input_like);
        moreButton = menu.addItem(HEADER_MORE, R.drawable.ic_ab_other);
        moreButton.setContentDescription(string(R.string.AccDescrMoreOptions));
        super.createView(context);
        head = new PlumaMusicCells.PageHead(context, resourceProvider, shuffle ->
                PlumaMusicPlayer.getInstance().playAll(currentAccount, tracks, shuffle, item.title, null));
        state = new PlumaMusicCells.StateView(context, resourceProvider);
        updateHeader();
        listView.adapter.update(false);
        return fragmentView;
    }

    private void updateHeader() {
        if (simpleActionBar == null || saveButton == null) {
            return;
        }
        setHeaderTitle(item.title);
        final boolean saved = PlumaMusicLibrary.getInstance(currentAccount).hasArtist(item.id);
        saveButton.setIcon(saved ? R.drawable.media_like_active : R.drawable.msg_input_like);
        saveButton.setContentDescription(string(saved ? R.string.PlumaMusicRemoveFromLibrary : R.string.PlumaMusicAddToLibrary));
    }

    @Override
    public void onMusicLibraryChanged() {
        updateHeader();
        super.onMusicLibraryChanged();
    }

    @Override
    protected void onHeaderItem(int id) {
        if (id == HEADER_SAVE) {
            actions.saveArtist(item.id, !PlumaMusicLibrary.getInstance(currentAccount).hasArtist(item.id));
        } else if (id == HEADER_MORE) {
            actions.itemMenu(item, moreButton);
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (head == null) {
            return;
        }
        head.set(item, null, null, null, !tracks.isEmpty());
        items.add(UItem.asCustom(head));
        if (error != null && !loaded) {
            items.add(UItem.asCustom(state.error(error, () -> {
                load();
                update(true);
            })));
            return;
        }
        if (!loaded) {
            items.add(UItem.asCustom(skeleton.of(PlumaMusicSkeleton.Look.ROWS)));
            return;
        }
        if (tracks.isEmpty() && albums.isEmpty()) {
            items.add(UItem.asCustom(state.empty(R.drawable.music_empty, string(R.string.PlumaMusicEmpty), null)));
            return;
        }
        if (!tracks.isEmpty()) {
            final boolean more = !allTracks && tracks.size() > FIRST_TRACKS;
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicPopular), null, more ? string(R.string.PlumaMusicAll) : null, v -> {
                allTracks = true;
                update(true);
            }));
            final int shown = more ? FIRST_TRACKS : tracks.size();
            for (int i = 0; i < shown; i++) {
                final TL_plumaMusic.TL_plumaMusicTrack track = tracks.get(i);
                items.add(PlumaMusicTrackCell.Factory.of(track, PlumaMusicTrackCell.Look.COVER, i + 1, null, i == shown - 1,
                        anchor -> actions.trackMenu(track, anchor, null)));
            }
        }
        if (latest != null) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicLatestRelease), null));
            items.add(PlumaMusicCells.ItemCell.Factory.of(latest, String.valueOf(((TL_plumaMusic.TL_plumaMusicAlbum) latest.source).year), true));
        }
        if (!albums.isEmpty()) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicAlbums), null));
            for (PlumaMusicItem[] row : rows) {
                items.add(PlumaMusicCells.GridRow.Factory.of(row, actions));
            }
        }
    }

    @Override
    protected void onItemClick(UItem row, View view) {
        if (row.object instanceof TL_plumaMusic.TL_plumaMusicTrack) {
            actions.play(tracks, tracks.indexOf(row.object), item.title, null);
        } else if (row.object instanceof PlumaMusicItem) {
            actions.onItemClick((PlumaMusicItem) row.object);
        }
    }
}
