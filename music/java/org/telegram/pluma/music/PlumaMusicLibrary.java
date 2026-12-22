package org.telegram.pluma.music;

import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

// What an account has saved: the hearts of the section (plumaMusic.getLibraryIds), kept in memory
// and changed at once by a tap, before the server answers. The lists themselves are read by the
// screens that show them, again after every change.
final class PlumaMusicLibrary {
    interface Listener {
        // A heart, or what a track shows of itself: the screens draw again.
        void onMusicLibraryChanged();

        // The library or a playlist has other items: a screen that lists them reads them again.
        default void onMusicLibraryEdited() {
        }
    }

    private static final PlumaMusicLibrary[] instances = new PlumaMusicLibrary[UserConfig.MAX_ACCOUNT_COUNT];

    static PlumaMusicLibrary getInstance(int account) {
        if (instances[account] == null) {
            instances[account] = new PlumaMusicLibrary(account);
        }
        return instances[account];
    }

    private final int account;
    private final HashSet<Long> tracks = new HashSet<>();
    private final HashSet<Long> albums = new HashSet<>();
    private final HashSet<Long> artists = new HashSet<>();
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private long user;
    private long hash;
    private boolean loading, again;
    // Changes the server has not answered yet: its list may not have them.
    private int pending;

    private PlumaMusicLibrary(int account) {
        this.account = account;
    }

    void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    void edited() {
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onMusicLibraryEdited();
        }
    }

    void changed() {
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onMusicLibraryChanged();
        }
    }

    // The account's place may have another user by now.
    private void checkUser() {
        final long now = UserConfig.getInstance(account).getClientUserId();
        if (user != now) {
            user = now;
            hash = 0;
            tracks.clear();
            albums.clear();
            artists.clear();
        }
    }

    // Reads the hearts again; the server answers "the same" by the hash.
    void load() {
        checkUser();
        if (loading || pending > 0) {
            again = true;
            return;
        }
        loading = true;
        final long asked = user;
        final TL_plumaMusic.TL_getLibraryIds method = new TL_plumaMusic.TL_getLibraryIds();
        method.hash = hash;
        PlumaMusicApi.send(account, method, (result, error) -> {
            loading = false;
            checkUser();
            // Read by another user, or before a tap that came meanwhile.
            if (asked == user && pending == 0 && result instanceof TL_plumaMusic.TL_libraryIds) {
                final TL_plumaMusic.TL_libraryIds ids = (TL_plumaMusic.TL_libraryIds) result;
                hash = ids.hash;
                replace(tracks, ids.tracks);
                replace(albums, ids.albums);
                replace(artists, ids.artists);
                changed();
            }
            loadAgain();
        });
    }

    private void loadAgain() {
        if (again && !loading && pending == 0) {
            again = false;
            load();
        }
    }

    private static void replace(HashSet<Long> set, List<Long> ids) {
        set.clear();
        set.addAll(ids);
    }

    // updatePlumaMusicLibrary: another device of the user changed the library.
    void onUpdate() {
        load();
        edited();
    }

    boolean hasTrack(long id) {
        return tracks.contains(id);
    }

    boolean hasAlbum(long id) {
        return albums.contains(id);
    }

    boolean hasArtist(long id) {
        return artists.contains(id);
    }

    void saveTrack(long id, boolean save, Utilities.Callback<String> done) {
        final TL_plumaMusic.TL_inputPlumaMusicTrack item = new TL_plumaMusic.TL_inputPlumaMusicTrack();
        item.id = id;
        save(tracks, id, item, save, done);
    }

    void saveAlbum(long id, boolean save, Utilities.Callback<String> done) {
        final TL_plumaMusic.TL_inputPlumaMusicAlbum item = new TL_plumaMusic.TL_inputPlumaMusicAlbum();
        item.id = id;
        save(albums, id, item, save, done);
    }

    void saveArtist(long id, boolean save, Utilities.Callback<String> done) {
        final TL_plumaMusic.TL_inputPlumaMusicArtist item = new TL_plumaMusic.TL_inputPlumaMusicArtist();
        item.id = id;
        save(artists, id, item, save, done);
    }

    // done gets the error, null when it is saved.
    private void save(HashSet<Long> set, long id, TL_plumaMusic.InputPlumaMusicItem item, boolean save, Utilities.Callback<String> done) {
        checkUser();
        final long asked = user;
        final boolean had = save ? !set.add(id) : !set.remove(id);
        changed();
        pending++;
        final TL_plumaMusic.TL_saveToLibrary method = new TL_plumaMusic.TL_saveToLibrary();
        method.unsave = !save;
        method.item = item;
        PlumaMusicApi.send(account, method, (result, error) -> {
            pending--;
            checkUser();
            if (error != null && !had && asked == user) {
                if (save) {
                    set.remove(id);
                } else {
                    set.add(id);
                }
            }
            // The hash is of the list before the change.
            hash = 0;
            again = true;
            loadAgain();
            changed();
            if (error == null) {
                edited();
            }
            done.run(error);
        });
    }
}
