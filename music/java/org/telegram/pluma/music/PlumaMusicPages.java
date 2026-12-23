package org.telegram.pluma.music;

import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLMethod;

import java.util.ArrayList;
import java.util.List;

// A list of the section the server gives in pages: the library, the history, a chart, a playlist or
// what a search found. It remembers where the next page starts; every kind of list answers with the
// same plumaMusic.items.
final class PlumaMusicPages {
    private interface Source {
        void ask(int account, String offset, Utilities.Callback2<TL_plumaMusic.TL_items, String> done);
    }

    private final Source source;
    private String next = "";
    private boolean more = true;
    private boolean loading;
    // Raised when the list is read from the start again: the answers still on their way are not its.
    private int turn;
    private int count;
    // The playlist itself, which comes with its tracks.
    private TL_plumaMusic.TL_plumaMusicPlaylist playlist;

    private PlumaMusicPages(Source source) {
        this.source = source;
    }

    private static void items(int account, TLMethod<TL_plumaMusic.Items> method, Utilities.Callback2<TL_plumaMusic.TL_items, String> done) {
        PlumaMusicApi.send(account, method, (items, error) -> {
            if (items instanceof TL_plumaMusic.TL_items) {
                done.run((TL_plumaMusic.TL_items) items, null);
            } else {
                done.run(null, error == null ? PlumaMusicApi.NO_ANSWER : error);
            }
        });
    }

    static PlumaMusicPages library(TL_plumaMusic.PlumaMusicFilter filter) {
        return new PlumaMusicPages((account, offset, done) -> {
            final TL_plumaMusic.TL_getLibrary method = new TL_plumaMusic.TL_getLibrary();
            method.filter = filter;
            method.offset = offset;
            method.limit = PlumaMusicApi.PAGE;
            items(account, method, done);
        });
    }

    static PlumaMusicPages history() {
        return new PlumaMusicPages((account, offset, done) -> {
            final TL_plumaMusic.TL_getHistory method = new TL_plumaMusic.TL_getHistory();
            method.offset = offset;
            method.limit = PlumaMusicApi.PAGE;
            items(account, method, done);
        });
    }

    static PlumaMusicPages chart(TL_plumaMusic.PlumaMusicChart chart) {
        return new PlumaMusicPages((account, offset, done) -> {
            final TL_plumaMusic.TL_getChart method = new TL_plumaMusic.TL_getChart();
            method.chart = chart;
            method.offset = offset;
            method.limit = PlumaMusicApi.PAGE;
            items(account, method, done);
        });
    }

    static PlumaMusicPages search(String query, TL_plumaMusic.PlumaMusicFilter filter, int limit) {
        return new PlumaMusicPages((account, offset, done) -> {
            final TL_plumaMusic.TL_search method = new TL_plumaMusic.TL_search();
            method.q = query;
            method.filter = filter;
            method.offset = offset;
            method.limit = limit;
            items(account, method, done);
        });
    }

    static PlumaMusicPages playlist(TL_plumaMusic.TL_inputPlumaMusicPlaylist input) {
        final PlumaMusicPages[] pages = {null};
        pages[0] = new PlumaMusicPages((account, offset, done) -> {
            final int from = offset.isEmpty() ? 0 : Integer.parseInt(offset);
            final TL_plumaMusic.TL_getPlaylist method = new TL_plumaMusic.TL_getPlaylist();
            method.playlist = input;
            method.offset = from;
            method.limit = PlumaMusicApi.PAGE;
            PlumaMusicApi.send(account, method, (result, error) -> {
                if (!(result instanceof TL_plumaMusic.TL_playlistFull)) {
                    done.run(null, error == null ? PlumaMusicApi.NO_ANSWER : error);
                    return;
                }
                final TL_plumaMusic.TL_playlistFull full = (TL_plumaMusic.TL_playlistFull) result;
                pages[0].playlist = full.playlist;
                final TL_plumaMusic.TL_items items = new TL_plumaMusic.TL_items();
                items.count = full.count;
                items.tracks = full.tracks;
                if (from + PlumaMusicApi.PAGE < full.count) {
                    items.next_offset = String.valueOf(from + PlumaMusicApi.PAGE);
                }
                done.run(items, null);
            });
        });
        return pages[0];
    }

    boolean hasMore() {
        return more;
    }

    boolean isLoading() {
        return loading;
    }

    // How many items the whole list has.
    int getCount() {
        return count;
    }

    TL_plumaMusic.TL_plumaMusicPlaylist getPlaylist() {
        return playlist;
    }

    void restart() {
        next = "";
        more = true;
        loading = false;
        turn++;
    }

    // Asks for the next page: done gets it or the error. Nothing happens while one is on its way or
    // when there is none.
    void load(int account, Utilities.Callback2<TL_plumaMusic.TL_items, String> done) {
        if (loading || !more) {
            return;
        }
        loading = true;
        final int asked = turn;
        source.ask(account, next, (items, error) -> {
            if (asked != turn) {
                return;
            }
            loading = false;
            if (items != null) {
                next = items.next_offset == null ? "" : items.next_offset;
                more = !next.isEmpty();
                count = items.count;
            }
            done.run(items, error);
        });
    }

    // The same list from the place it is at, for a queue that goes on after what is shown; null when
    // all of it is.
    PlumaMusicQueue.Loader follow(int account) {
        return more ? queue(account, this, next) : null;
    }

    static PlumaMusicQueue.Loader queue(int account, PlumaMusicPages list, int from) {
        return queue(account, list, from == 0 ? "" : String.valueOf(from));
    }

    private static PlumaMusicQueue.Loader queue(int account, PlumaMusicPages list, String from) {
        final PlumaMusicPages pages = new PlumaMusicPages(list.source);
        pages.next = from;
        return (last, done) -> {
            if (!pages.more) {
                done.run(new ArrayList<>());
                return;
            }
            pages.load(account, (items, error) -> done.run(items == null ? null : items.tracks));
        };
    }

    // Every track of an album, a playlist, a chart or the liked ones.
    static void all(int account, PlumaMusicItem item, Utilities.Callback2<List<TL_plumaMusic.TL_plumaMusicTrack>, String> done) {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
        final PlumaMusicPages pages;
        switch (item.kind) {
            case ALBUM: {
                final TL_plumaMusic.TL_getAlbum method = new TL_plumaMusic.TL_getAlbum();
                method.id = item.id;
                PlumaMusicApi.send(account, method, (album, error) -> done.run(album == null ? tracks : album.tracks, error));
                return;
            }
            case PLAYLIST:
                pages = playlist(PlumaMusicActions.input((TL_plumaMusic.TL_plumaMusicPlaylist) item.source));
                break;
            case CHART:
                pages = chart((TL_plumaMusic.PlumaMusicChart) item.source);
                break;
            case LIKED:
                pages = library(new TL_plumaMusic.TL_plumaMusicFilterTracks());
                break;
            default:
                done.run(item.tracks == null ? tracks : item.tracks, null);
                return;
        }
        rest(account, pages, tracks, done);
    }

    private static void rest(int account, PlumaMusicPages pages, List<TL_plumaMusic.TL_plumaMusicTrack> tracks,
                             Utilities.Callback2<List<TL_plumaMusic.TL_plumaMusicTrack>, String> done) {
        pages.load(account, (items, error) -> {
            if (error != null) {
                done.run(tracks, error);
                return;
            }
            tracks.addAll(items.tracks);
            if (pages.hasMore()) {
                rest(account, pages, tracks, done);
            } else {
                done.run(tracks, null);
            }
        });
    }
}
