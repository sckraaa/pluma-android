package org.telegram.pluma.music;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// What a card, a row or a page of the section stands for: an album, an artist, a playlist, or a
// list of tracks that is none of them, a mix or a chart. One view shows them all by this.
final class PlumaMusicItem {
    enum Kind { ALBUM, ARTIST, PLAYLIST, MIX, CHART, STATION, TRACK, LIKED, RECENT, DOWNLOADS }

    final Kind kind;
    final long id;
    final CharSequence title;
    final CharSequence subtitle;
    final TLRPC.Photo cover;
    // The colours of a drawn picture (PlumaMusicPalette), by the item's place in its row.
    int[] colors;
    // The object of the server, by the kind: a TL_plumaMusicAlbum, a TL_plumaMusicArtist (a station
    // too), a TL_plumaMusicPlaylist, a TL_plumaMusicTrack or, for a chart, the chart.
    final Object source;
    // The tracks of a mix and the first ones of a chart; null where a page asks for them.
    final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks;

    private PlumaMusicItem(Kind kind, long id, CharSequence title, CharSequence subtitle, TLRPC.Photo cover, Object source,
                           ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        this.kind = kind;
        this.id = id;
        this.title = title;
        this.subtitle = subtitle;
        this.cover = cover;
        this.source = source;
        this.tracks = tracks;
        this.colors = PlumaMusicPalette.of(id);
    }

    static PlumaMusicItem of(TL_plumaMusic.TL_plumaMusicAlbum album) {
        return new PlumaMusicItem(Kind.ALBUM, album.id, album.title, album.performer, album.cover, album, null);
    }

    static PlumaMusicItem of(TL_plumaMusic.TL_plumaMusicArtist artist) {
        return new PlumaMusicItem(Kind.ARTIST, artist.id, artist.name, null, artist.photo, artist, null);
    }

    static PlumaMusicItem of(TL_plumaMusic.TL_plumaMusicPlaylist playlist) {
        return new PlumaMusicItem(Kind.PLAYLIST, playlist.id, playlist.title, PlumaMusicUi.tracks(playlist.tracks_count), playlist.cover, playlist, null);
    }

    static PlumaMusicItem of(TL_plumaMusic.TL_plumaMusicTrack track) {
        return new PlumaMusicItem(Kind.TRACK, track.id, track.title, track.performer, track.cover, track, null);
    }

    // The three playlists the section keeps itself: what the user likes, has listened to, and has on
    // the device.
    static PlumaMusicItem own(Kind kind) {
        final int title = kind == Kind.LIKED ? R.string.PlumaMusicLiked : kind == Kind.RECENT ? R.string.PlumaMusicHomeRecent : R.string.PlumaMusicDownloaded;
        final PlumaMusicItem item = new PlumaMusicItem(kind, kind.ordinal(), LocaleController.getString(title), null, null, null, null);
        return item.in(kind == Kind.LIKED ? 5 : kind == Kind.RECENT ? 2 : 4, 0);
    }

    // An artist played as a radio.
    static PlumaMusicItem station(TL_plumaMusic.TL_plumaMusicArtist artist) {
        return new PlumaMusicItem(Kind.STATION, artist.id, artist.name, LocaleController.getString(R.string.PlumaMusicStation), artist.photo, artist, null);
    }

    // A mix of the home screen. Its subtitle names whose music is in it.
    static PlumaMusicItem mix(CharSequence title, ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        return new PlumaMusicItem(Kind.MIX, title.toString().hashCode(), title, performers(tracks), null, null, tracks);
    }

    static PlumaMusicItem chart(CharSequence title, TL_plumaMusic.PlumaMusicChart chart, ArrayList<TL_plumaMusic.TL_plumaMusicTrack> head) {
        return new PlumaMusicItem(Kind.CHART, title.toString().hashCode(), title, null, null, chart, head);
    }

    private static String performers(List<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        final ArrayList<String> names = new ArrayList<>();
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            if (!names.contains(track.performer)) {
                names.add(track.performer);
                if (names.size() == 3) {
                    break;
                }
            }
        }
        return String.join(", ", names);
    }

    PlumaMusicItem in(int row, int place) {
        colors = PlumaMusicPalette.at(row, place);
        return this;
    }

    boolean round() {
        return kind == Kind.ARTIST;
    }

    // The tracks' pictures, each album once, for a mix that has none of its own.
    List<TLRPC.Photo> covers(int most) {
        final ArrayList<TLRPC.Photo> covers = new ArrayList<>();
        final ArrayList<Long> albums = new ArrayList<>();
        if (tracks != null) {
            for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
                if (track.cover != null && !albums.contains(track.album_id)) {
                    albums.add(track.album_id);
                    covers.add(track.cover);
                    if (covers.size() == most) {
                        break;
                    }
                }
            }
        }
        return covers;
    }

    // The same thing for the list that shows it: a new answer of the server keeps its views.
    boolean same(PlumaMusicItem other) {
        return other != null && kind == other.kind && id == other.id && Objects.equals(String.valueOf(title), String.valueOf(other.title));
    }
}
