package org.telegram.pluma.music;

import org.json.JSONArray;
import org.json.JSONException;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;

import java.util.ArrayList;
import java.util.List;
import android.os.SystemClock;
import org.telegram.messenger.Utilities;
import java.util.LinkedHashMap;
import java.util.Map;

// What is being searched for: the query as it is typed, its completions, what each tab of the
// results has found, and the queries of before. The screen draws it.
final class PlumaMusicSearch {
    // The tabs of the results.
    static final int ALL = 0, TRACKS = 1, ALBUMS = 2, ARTISTS = 3, PLAYLISTS = 4;
    private static final int TABS = 5;
    // Of everything a few, of one kind a page.
    private static final int FEW = 20;

    private static final long SUGGEST_AFTER_MS = 150;
    private static final long SEARCH_AFTER_MS = 500;
    private static final int MOST_RECENT = 10;
    private static final String RECENT = "plumaMusicRecentQueries";

    // What a tab has: null fields until it is asked for.
    static final class Found {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
        ArrayList<PlumaMusicItem> albums = new ArrayList<>();
        final ArrayList<PlumaMusicItem> artists = new ArrayList<>(), playlists = new ArrayList<>();
        PlumaMusicPages pages;
        boolean loaded;
        String error;
        long askedAt;

        boolean isEmpty() {
            return tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty();
        }
    }

    private final int account;
    // true when an answer the user waited for has come.
    private final Utilities.Callback<Boolean> changed;
    private String typed = "";
    private String query = "";
    private int tab;
    private Found[] found = new Found[TABS];
    private List<String> suggestions = new ArrayList<>();
    private int suggestRequest, hintRequest;
    private List<PlumaMusicItem> hints = new ArrayList<>();

    // What was found not long ago, by the account, the query and the tab: it is shown at once again.
    private static final long FRESH_MS = 15 * 60 * 1000;
    private static final int MOST_KEPT = 60;

    private static <V> LinkedHashMap<String, V> kept() {
        return new LinkedHashMap<String, V>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > MOST_KEPT;
            }
        };
    }

    private static final LinkedHashMap<String, Found> keptFound = kept();
    private static final LinkedHashMap<String, List<PlumaMusicItem>> keptHints = kept();
    private static final LinkedHashMap<String, List<String>> keptSuggestions = kept();

    private String key(String text) {
        return UserConfig.getInstance(account).getClientUserId() + " " + tab + " " + text.toLowerCase();
    }
    private final Runnable suggest = this::askSuggestions;
    private final Runnable search = this::start;

    PlumaMusicSearch(int account, Utilities.Callback<Boolean> changed) {
        this.account = account;
        this.changed = changed;
    }

    // The text of the field changed: completions come first, then the search itself, when the
    // finger rests.
    void type(String text) {
        final String now = text.trim();
        if (now.equals(typed)) {
            return;
        }
        typed = now;
        AndroidUtilities.cancelRunOnUIThread(suggest);
        AndroidUtilities.cancelRunOnUIThread(search);
        PlumaMusicApi.cancel(account, suggestRequest);
        PlumaMusicApi.cancel(account, hintRequest);
        suggestRequest = hintRequest = 0;
        if (now.isEmpty()) {
            suggestions = new ArrayList<>();
            hints = new ArrayList<>();
            query = "";
            found = new Found[TABS];
        } else {
            final List<PlumaMusicItem> known = keptHints.get(now.toLowerCase());
            final List<String> knownLines = keptSuggestions.get(now.toLowerCase());
            if (known != null && knownLines != null) {
                hints = known;
                suggestions = knownLines;
            } else {
                AndroidUtilities.runOnUIThread(suggest, SUGGEST_AFTER_MS);
            }
            AndroidUtilities.runOnUIThread(search, SEARCH_AFTER_MS);
        }
        changed.run(false);
    }

    // The user asks for it now: with the key of the keyboard, or by a line under the field.
    void submit(String text) {
        type(text);
        AndroidUtilities.cancelRunOnUIThread(suggest);
        AndroidUtilities.cancelRunOnUIThread(search);
        if (!typed.isEmpty()) {
            remember();
            if (!typed.equals(query)) {
                start();
            }
        }
    }

    void stop() {
        AndroidUtilities.cancelRunOnUIThread(suggest);
        AndroidUtilities.cancelRunOnUIThread(search);
        PlumaMusicApi.cancel(account, suggestRequest);
        PlumaMusicApi.cancel(account, hintRequest);
        suggestRequest = hintRequest = 0;
        stopped = true;
    }

    private boolean stopped;

    private void askSuggestions() {
        final TL_plumaMusic.TL_getSuggestions method = new TL_plumaMusic.TL_getSuggestions();
        method.q = typed;
        final String asked = typed;
        suggestRequest = PlumaMusicApi.send(account, method, (result, error) -> {
            suggestRequest = 0;
            // Without completions the search goes on: its own answer says whether the music is away.
            if (result != null) {
                keptSuggestions.put(asked.toLowerCase(), result.values);
            }
            if (result != null && asked.equals(typed)) {
                suggestions = result.values;
                changed.run(false);
            }
        });
        final TL_plumaMusic.TL_getHints known = new TL_plumaMusic.TL_getHints();
        known.q = typed;
        hintRequest = PlumaMusicApi.send(account, known, (result, error) -> {
            hintRequest = 0;
            if (!(result instanceof TL_plumaMusic.TL_items)) {
                return;
            }
            final TL_plumaMusic.TL_items items = (TL_plumaMusic.TL_items) result;
            final ArrayList<PlumaMusicItem> found = new ArrayList<>();
            for (TL_plumaMusic.TL_plumaMusicArtist artist : items.artists) {
                found.add(PlumaMusicItem.of(artist));
            }
            for (TL_plumaMusic.TL_plumaMusicTrack track : items.tracks) {
                found.add(PlumaMusicItem.of(track));
            }
            keptHints.put(asked.toLowerCase(), found);
            if (asked.equals(typed)) {
                hints = found;
                changed.run(false);
            }
        });
    }

    private void start() {
        query = typed;
        found = new Found[TABS];
        open();
    }

    void select(int tab) {
        this.tab = tab;
        if (!query.isEmpty() && found[tab] == null) {
            open();
        } else {
            changed.run(isAnswered());
        }
    }

    // The tab for the first time: from what was found before, or from the server.
    private void open() {
        final Found known = keptFound.get(key(query));
        if (known != null && known.loaded && SystemClock.elapsedRealtime() - known.askedAt < FRESH_MS) {
            found[tab] = known;
            changed.run(true);
        } else {
            load();
            changed.run(false);
        }
    }

    // The first page of the tab, or the next one.
    void load() {
        final int asked = tab;
        if (found[asked] == null) {
            found[asked] = new Found();
            found[asked].pages = PlumaMusicPages.search(query, filter(asked), asked == ALL ? FEW : PlumaMusicApi.PAGE);
        }
        final Found of = found[asked];
        if (of.loaded && asked == ALL) {
            return; // the other tabs have the rest
        }
        of.error = null;
        final boolean first = !of.loaded;
        final String key = key(query), asking = query;
        of.pages.load(account, (items, error) -> {
            of.error = error;
            if (items != null) {
                of.loaded = true;
                if (first) {
                    of.askedAt = SystemClock.elapsedRealtime();
                    keptFound.put(key, of);
                }
                of.tracks.addAll(items.tracks);
                for (TL_plumaMusic.TL_plumaMusicAlbum album : items.albums) {
                    of.albums.add(PlumaMusicItem.of(album));
                }
                for (TL_plumaMusic.TL_plumaMusicArtist artist : items.artists) {
                    of.artists.add(PlumaMusicItem.of(artist));
                }
                for (TL_plumaMusic.TL_plumaMusicPlaylist playlist : items.playlists) {
                    of.playlists.add(PlumaMusicItem.of(playlist).in(PlumaMusicPalette.ROW_PLAYLISTS, of.playlists.size()));
                }
            }
            if (first && items != null) {
                complete(of, asking, asked, 0);
            }
            changed.run(first && found[asked] == of && tab == asked);
        });
    }

    // The server finds the pictures of what it has just met after it has answered: the answer is read
    // again until those of the artists and the albums are there (for tracks see PlumaMusicCovers).
    private static final long[] COMPLETE_AFTER_MS = {1500, 3000, 6000, 12000};

    private void complete(Found of, String asked, int kind, int attempt) {
        if (attempt >= COMPLETE_AFTER_MS.length || isComplete(of)) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (stopped || !asked.equals(query)) {
                return;
            }
            PlumaMusicPages.search(asked, filter(kind), kind == ALL ? FEW : PlumaMusicApi.PAGE).load(account, (items, error) -> {
                if (items != null && fill(of, items) && !stopped) {
                    changed.run(false);
                }
                complete(of, asked, kind, attempt + 1);
            });
        }, COMPLETE_AFTER_MS[attempt]);
    }

    private static boolean isComplete(Found of) {
        for (PlumaMusicItem artist : of.artists) {
            if (artist.cover == null) {
                return false;
            }
        }
        for (PlumaMusicItem album : of.albums) {
            if (album.cover == null) {
                return false;
            }
        }
        return true;
    }

    // Takes the pictures of a later answer for what had none.
    private static boolean fill(Found of, TL_plumaMusic.TL_items items) {
        boolean filled = false;
        for (TL_plumaMusic.TL_plumaMusicArtist artist : items.artists) {
            filled |= fill(of.artists, PlumaMusicItem.of(artist));
        }
        final ArrayList<PlumaMusicItem> albums = new ArrayList<>(of.albums);
        boolean covers = false;
        for (TL_plumaMusic.TL_plumaMusicAlbum album : items.albums) {
            covers |= fill(albums, PlumaMusicItem.of(album));
        }
        if (covers) {
            of.albums = albums; // the shelf of albums is another one then
        }
        return filled || covers;
    }

    private static boolean fill(ArrayList<PlumaMusicItem> shown, PlumaMusicItem better) {
        boolean filled = false;
        for (int i = 0; i < shown.size() && better.cover != null; i++) {
            if (shown.get(i).id == better.id && shown.get(i).cover == null) {
                shown.set(i, better);
                filled = true;
            }
        }
        return filled;
    }

    private static TL_plumaMusic.PlumaMusicFilter filter(int tab) {
        switch (tab) {
            case TRACKS:
                return new TL_plumaMusic.TL_plumaMusicFilterTracks();
            case ALBUMS:
                return new TL_plumaMusic.TL_plumaMusicFilterAlbums();
            case ARTISTS:
                return new TL_plumaMusic.TL_plumaMusicFilterArtists();
            case PLAYLISTS:
                return new TL_plumaMusic.TL_plumaMusicFilterPlaylists();
            default:
                return new TL_plumaMusic.TL_plumaMusicFilterAll();
        }
    }

    boolean isIdle() {
        return typed.isEmpty();
    }

    // The results shown are of what is typed; until they are there, its completions are.
    boolean isAnswered() {
        return !query.isEmpty() && query.equals(typed) && found[tab] != null && (found[tab].loaded || found[tab].error != null);
    }

    boolean isSearching() {
        return !query.isEmpty() && query.equals(typed);
    }

    String getQuery() {
        return query;
    }

    int getTab() {
        return tab;
    }

    Found getFound() {
        return found[tab];
    }

    String getTyped() {
        return typed;
    }

    List<PlumaMusicItem> getHints() {
        return hints;
    }

    List<String> getSuggestions() {
        return suggestions;
    }

    // --- The queries of before, on this device, until the account leaves it ---

    List<String> getRecent() {
        final ArrayList<String> recent = new ArrayList<>();
        final String kept = UserConfig.getInstance(account).getPreferences().getString(RECENT, null);
        if (kept != null) {
            try {
                final JSONArray array = new JSONArray(kept);
                for (int i = 0; i < array.length(); i++) {
                    recent.add(array.getString(i));
                }
            } catch (JSONException e) {
                FileLog.e(e);
            }
        }
        return recent;
    }

    void remember() {
        if (typed.isEmpty()) {
            return;
        }
        final List<String> recent = getRecent();
        recent.remove(typed);
        recent.add(0, typed);
        final JSONArray array = new JSONArray();
        for (int i = 0; i < Math.min(recent.size(), MOST_RECENT); i++) {
            array.put(recent.get(i));
        }
        UserConfig.getInstance(account).getPreferences().edit().putString(RECENT, array.toString()).apply();
    }

    void forget() {
        UserConfig.getInstance(account).getPreferences().edit().remove(RECENT).apply();
        changed.run(false);
    }
}
