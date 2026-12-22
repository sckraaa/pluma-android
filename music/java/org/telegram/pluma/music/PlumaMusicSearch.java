package org.telegram.pluma.music;

import org.json.JSONArray;
import org.json.JSONException;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;

import java.util.ArrayList;
import java.util.List;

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
        final ArrayList<PlumaMusicItem> albums = new ArrayList<>(), artists = new ArrayList<>(), playlists = new ArrayList<>();
        PlumaMusicPages pages;
        boolean loaded;
        String error;

        boolean isEmpty() {
            return tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty();
        }
    }

    private final int account;
    private final Runnable changed;
    private String typed = "";
    private String query = "";
    private int tab;
    private Found[] found = new Found[TABS];
    private List<String> suggestions = new ArrayList<>();
    private int suggestRequest;
    private final Runnable suggest = this::askSuggestions;
    private final Runnable search = this::start;

    PlumaMusicSearch(int account, Runnable changed) {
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
        suggestRequest = 0;
        if (now.isEmpty()) {
            suggestions = new ArrayList<>();
            query = "";
            found = new Found[TABS];
        } else {
            AndroidUtilities.runOnUIThread(suggest, SUGGEST_AFTER_MS);
            AndroidUtilities.runOnUIThread(search, SEARCH_AFTER_MS);
        }
        changed.run();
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
        suggestRequest = 0;
    }

    private void askSuggestions() {
        final TL_plumaMusic.TL_getSuggestions method = new TL_plumaMusic.TL_getSuggestions();
        method.q = typed;
        final String asked = typed;
        suggestRequest = PlumaMusicApi.send(account, method, (result, error) -> {
            suggestRequest = 0;
            // Without completions the search goes on: its own answer says whether the music is away.
            if (result != null && asked.equals(typed)) {
                suggestions = result.values;
                changed.run();
            }
        });
    }

    private void start() {
        query = typed;
        found = new Found[TABS];
        load();
        changed.run();
    }

    void select(int tab) {
        this.tab = tab;
        if (!query.isEmpty() && found[tab] == null) {
            load();
        }
        changed.run();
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
        of.pages.load(account, (items, error) -> {
            of.error = error;
            if (items != null) {
                of.loaded = true;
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
            changed.run();
        });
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
        changed.run();
    }
}
