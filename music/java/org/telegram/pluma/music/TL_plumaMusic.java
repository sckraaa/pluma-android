package org.telegram.pluma.music;

import org.telegram.tgnet.InputSerializedData;
import org.telegram.tgnet.OutputSerializedData;
import org.telegram.tgnet.TLMethod;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;

import java.util.ArrayList;

// The constructors and methods Pluma adds to Telegram's schema for the Music section (ADR 0077 of
// the server repository, section 6), one class for each line of music/pluma_own.tl, which is the
// server's file: ci/patch_test.py checks the ids and reads and writes every line through these
// classes. The names drop the "plumaMusic." of the schema.
//
// An optional field that is an object, a string or a list is null when it is absent, and writing sets
// its flag; an optional number is there when its flag is set, which the one who fills the object does.
public final class TL_plumaMusic {
    private TL_plumaMusic() {
    }

    public static class TL_plumaMusicTrack extends TLObject {
        public static final int constructor = 0xc19f9336;

        public int flags;
        public boolean explicit;
        public boolean has_clip;
        public boolean has_lyrics;
        public boolean unavailable;
        public long id;
        public String title;
        public String performer;
        public int duration;
        public long album_id;
        public String album;
        public long artist_id;
        public TLRPC.Photo cover;

        public static TL_plumaMusicTrack TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_plumaMusicTrack result = constructor != TL_plumaMusicTrack.constructor ? null : new TL_plumaMusicTrack();
            return TLdeserialize(TL_plumaMusicTrack.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            explicit = hasFlag(flags, FLAG_0);
            has_clip = hasFlag(flags, FLAG_1);
            has_lyrics = hasFlag(flags, FLAG_2);
            unavailable = hasFlag(flags, FLAG_6);
            id = stream.readInt64(exception);
            title = stream.readString(exception);
            performer = stream.readString(exception);
            duration = stream.readInt32(exception);
            if (hasFlag(flags, FLAG_3)) {
                album_id = stream.readInt64(exception);
            }
            if (hasFlag(flags, FLAG_3)) {
                album = stream.readString(exception);
            }
            if (hasFlag(flags, FLAG_4)) {
                artist_id = stream.readInt64(exception);
            }
            if (hasFlag(flags, FLAG_5)) {
                cover = TLRPC.Photo.TLdeserialize(stream, stream.readInt32(exception), exception);
            }
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, explicit);
            flags = setFlag(flags, FLAG_1, has_clip);
            flags = setFlag(flags, FLAG_2, has_lyrics);
            flags = setFlag(flags, FLAG_6, unavailable);
            flags = setFlag(flags, FLAG_3, album != null);
            flags = setFlag(flags, FLAG_5, cover != null);
            stream.writeInt32(flags);
            stream.writeInt64(id);
            stream.writeString(title);
            stream.writeString(performer);
            stream.writeInt32(duration);
            if (hasFlag(flags, FLAG_3)) {
                stream.writeInt64(album_id);
            }
            if (hasFlag(flags, FLAG_3)) {
                stream.writeString(album);
            }
            if (hasFlag(flags, FLAG_4)) {
                stream.writeInt64(artist_id);
            }
            if (hasFlag(flags, FLAG_5)) {
                cover.serializeToStream(stream);
            }
        }
    }

    public static class TL_plumaMusicAlbum extends TLObject {
        public static final int constructor = 0x6d885834;

        public int flags;
        public long id;
        public String title;
        public String performer;
        public long artist_id;
        public int year;
        public TLRPC.Photo cover;
        public int tracks_count;
        public int duration;

        public static TL_plumaMusicAlbum TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_plumaMusicAlbum result = constructor != TL_plumaMusicAlbum.constructor ? null : new TL_plumaMusicAlbum();
            return TLdeserialize(TL_plumaMusicAlbum.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            id = stream.readInt64(exception);
            title = stream.readString(exception);
            performer = stream.readString(exception);
            if (hasFlag(flags, FLAG_0)) {
                artist_id = stream.readInt64(exception);
            }
            if (hasFlag(flags, FLAG_1)) {
                year = stream.readInt32(exception);
            }
            if (hasFlag(flags, FLAG_2)) {
                cover = TLRPC.Photo.TLdeserialize(stream, stream.readInt32(exception), exception);
            }
            tracks_count = stream.readInt32(exception);
            duration = stream.readInt32(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_2, cover != null);
            stream.writeInt32(flags);
            stream.writeInt64(id);
            stream.writeString(title);
            stream.writeString(performer);
            if (hasFlag(flags, FLAG_0)) {
                stream.writeInt64(artist_id);
            }
            if (hasFlag(flags, FLAG_1)) {
                stream.writeInt32(year);
            }
            if (hasFlag(flags, FLAG_2)) {
                cover.serializeToStream(stream);
            }
            stream.writeInt32(tracks_count);
            stream.writeInt32(duration);
        }
    }

    public static class TL_plumaMusicArtist extends TLObject {
        public static final int constructor = 0xd468d5e6;

        public int flags;
        public long id;
        public String name;
        public TLRPC.Photo photo;

        public static TL_plumaMusicArtist TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_plumaMusicArtist result = constructor != TL_plumaMusicArtist.constructor ? null : new TL_plumaMusicArtist();
            return TLdeserialize(TL_plumaMusicArtist.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            id = stream.readInt64(exception);
            name = stream.readString(exception);
            if (hasFlag(flags, FLAG_0)) {
                photo = TLRPC.Photo.TLdeserialize(stream, stream.readInt32(exception), exception);
            }
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, photo != null);
            stream.writeInt32(flags);
            stream.writeInt64(id);
            stream.writeString(name);
            if (hasFlag(flags, FLAG_0)) {
                photo.serializeToStream(stream);
            }
        }
    }

    public static class TL_plumaMusicPlaylist extends TLObject {
        public static final int constructor = 0xf1db9fcd;

        public int flags;
        public boolean creator;
        public boolean own_cover;
        public long id;
        public long access_hash;
        public long owner_id;
        public String title;
        public String about;
        public TLRPC.Photo cover;
        public int tracks_count;
        public int duration;
        public int date;

        public static TL_plumaMusicPlaylist TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_plumaMusicPlaylist result = constructor != TL_plumaMusicPlaylist.constructor ? null : new TL_plumaMusicPlaylist();
            return TLdeserialize(TL_plumaMusicPlaylist.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            creator = hasFlag(flags, FLAG_0);
            own_cover = hasFlag(flags, FLAG_3);
            id = stream.readInt64(exception);
            access_hash = stream.readInt64(exception);
            owner_id = stream.readInt64(exception);
            title = stream.readString(exception);
            if (hasFlag(flags, FLAG_1)) {
                about = stream.readString(exception);
            }
            if (hasFlag(flags, FLAG_2)) {
                cover = TLRPC.Photo.TLdeserialize(stream, stream.readInt32(exception), exception);
            }
            tracks_count = stream.readInt32(exception);
            duration = stream.readInt32(exception);
            date = stream.readInt32(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, creator);
            flags = setFlag(flags, FLAG_3, own_cover);
            flags = setFlag(flags, FLAG_1, about != null);
            flags = setFlag(flags, FLAG_2, cover != null);
            stream.writeInt32(flags);
            stream.writeInt64(id);
            stream.writeInt64(access_hash);
            stream.writeInt64(owner_id);
            stream.writeString(title);
            if (hasFlag(flags, FLAG_1)) {
                stream.writeString(about);
            }
            if (hasFlag(flags, FLAG_2)) {
                cover.serializeToStream(stream);
            }
            stream.writeInt32(tracks_count);
            stream.writeInt32(duration);
            stream.writeInt32(date);
        }
    }

    public static class TL_inputPlumaMusicPlaylist extends TLObject {
        public static final int constructor = 0x88b8c5df;

        public long id;
        public long access_hash;

        public static TL_inputPlumaMusicPlaylist TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_inputPlumaMusicPlaylist result = constructor != TL_inputPlumaMusicPlaylist.constructor ? null : new TL_inputPlumaMusicPlaylist();
            return TLdeserialize(TL_inputPlumaMusicPlaylist.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            id = stream.readInt64(exception);
            access_hash = stream.readInt64(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
            stream.writeInt64(access_hash);
        }
    }

    public static abstract class InputPlumaMusicItem extends TLObject {
        public static InputPlumaMusicItem TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            InputPlumaMusicItem result = null;
            switch (constructor) {
                case TL_inputPlumaMusicTrack.constructor:
                    result = new TL_inputPlumaMusicTrack();
                    break;
                case TL_inputPlumaMusicAlbum.constructor:
                    result = new TL_inputPlumaMusicAlbum();
                    break;
                case TL_inputPlumaMusicArtist.constructor:
                    result = new TL_inputPlumaMusicArtist();
                    break;
                case TL_inputPlumaMusicItemPlaylist.constructor:
                    result = new TL_inputPlumaMusicItemPlaylist();
                    break;
            }
            return TLdeserialize(InputPlumaMusicItem.class, result, stream, constructor, exception);
        }
    }

    public static class TL_inputPlumaMusicTrack extends InputPlumaMusicItem {
        public static final int constructor = 0x7443deaa;

        public long id;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            id = stream.readInt64(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
        }
    }

    public static class TL_inputPlumaMusicAlbum extends InputPlumaMusicItem {
        public static final int constructor = 0x54341448;

        public long id;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            id = stream.readInt64(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
        }
    }

    public static class TL_inputPlumaMusicArtist extends InputPlumaMusicItem {
        public static final int constructor = 0x045dcbe4;

        public long id;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            id = stream.readInt64(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
        }
    }

    public static class TL_inputPlumaMusicItemPlaylist extends InputPlumaMusicItem {
        public static final int constructor = 0xc4684725;

        public TL_inputPlumaMusicPlaylist playlist;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            playlist = TL_inputPlumaMusicPlaylist.TLdeserialize(stream, stream.readInt32(exception), exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            playlist.serializeToStream(stream);
        }
    }

    public static abstract class PlumaMusicFilter extends TLObject {
        public static PlumaMusicFilter TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            PlumaMusicFilter result = null;
            switch (constructor) {
                case TL_plumaMusicFilterAll.constructor:
                    result = new TL_plumaMusicFilterAll();
                    break;
                case TL_plumaMusicFilterTracks.constructor:
                    result = new TL_plumaMusicFilterTracks();
                    break;
                case TL_plumaMusicFilterAlbums.constructor:
                    result = new TL_plumaMusicFilterAlbums();
                    break;
                case TL_plumaMusicFilterArtists.constructor:
                    result = new TL_plumaMusicFilterArtists();
                    break;
                case TL_plumaMusicFilterPlaylists.constructor:
                    result = new TL_plumaMusicFilterPlaylists();
                    break;
            }
            return TLdeserialize(PlumaMusicFilter.class, result, stream, constructor, exception);
        }
    }

    public static class TL_plumaMusicFilterAll extends PlumaMusicFilter {
        public static final int constructor = 0xa6e84136;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicFilterTracks extends PlumaMusicFilter {
        public static final int constructor = 0xb078fca5;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicFilterAlbums extends PlumaMusicFilter {
        public static final int constructor = 0xf0dc3cd7;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicFilterArtists extends PlumaMusicFilter {
        public static final int constructor = 0xe624f40b;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicFilterPlaylists extends PlumaMusicFilter {
        public static final int constructor = 0xdfe4ed1d;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static abstract class PlumaMusicChart extends TLObject {
        public static PlumaMusicChart TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            PlumaMusicChart result = null;
            switch (constructor) {
                case TL_plumaMusicChartCis.constructor:
                    result = new TL_plumaMusicChartCis();
                    break;
                case TL_plumaMusicChartWorld.constructor:
                    result = new TL_plumaMusicChartWorld();
                    break;
                case TL_plumaMusicChartPluma.constructor:
                    result = new TL_plumaMusicChartPluma();
                    break;
            }
            return TLdeserialize(PlumaMusicChart.class, result, stream, constructor, exception);
        }
    }

    public static class TL_plumaMusicChartCis extends PlumaMusicChart {
        public static final int constructor = 0xff692cca;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicChartWorld extends PlumaMusicChart {
        public static final int constructor = 0xe16a2743;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicChartPluma extends PlumaMusicChart {
        public static final int constructor = 0x9ca12209;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static abstract class PlumaMusicQuality extends TLObject {
        public static PlumaMusicQuality TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            PlumaMusicQuality result = null;
            switch (constructor) {
                case TL_plumaMusicQualityLow.constructor:
                    result = new TL_plumaMusicQualityLow();
                    break;
                case TL_plumaMusicQualityHigh.constructor:
                    result = new TL_plumaMusicQualityHigh();
                    break;
                case TL_plumaMusicQualityLossless.constructor:
                    result = new TL_plumaMusicQualityLossless();
                    break;
            }
            return TLdeserialize(PlumaMusicQuality.class, result, stream, constructor, exception);
        }
    }

    public static class TL_plumaMusicQualityLow extends PlumaMusicQuality {
        public static final int constructor = 0x1dc29f8f;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicQualityHigh extends PlumaMusicQuality {
        public static final int constructor = 0x8b62abb9;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicQualityLossless extends PlumaMusicQuality {
        public static final int constructor = 0x0a3d40f3;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static abstract class PlumaMusicPlaybackState extends TLObject {
        public static PlumaMusicPlaybackState TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            PlumaMusicPlaybackState result = null;
            switch (constructor) {
                case TL_plumaMusicPlaybackPlaying.constructor:
                    result = new TL_plumaMusicPlaybackPlaying();
                    break;
                case TL_plumaMusicPlaybackPaused.constructor:
                    result = new TL_plumaMusicPlaybackPaused();
                    break;
                case TL_plumaMusicPlaybackStopped.constructor:
                    result = new TL_plumaMusicPlaybackStopped();
                    break;
            }
            return TLdeserialize(PlumaMusicPlaybackState.class, result, stream, constructor, exception);
        }
    }

    public static class TL_plumaMusicPlaybackPlaying extends PlumaMusicPlaybackState {
        public static final int constructor = 0xdc3fc2f7;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicPlaybackPaused extends PlumaMusicPlaybackState {
        public static final int constructor = 0xdc6436a0;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicPlaybackStopped extends PlumaMusicPlaybackState {
        public static final int constructor = 0xdbeab3b7;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_plumaMusicSection extends TLObject {
        public static final int constructor = 0xbbb25b9d;

        public int flags;
        public String kind;
        public String title;
        public ArrayList<TL_plumaMusicTrack> tracks;
        public ArrayList<TL_plumaMusicAlbum> albums;
        public ArrayList<TL_plumaMusicArtist> artists;
        public ArrayList<TL_plumaMusicPlaylist> playlists;

        public static TL_plumaMusicSection TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_plumaMusicSection result = constructor != TL_plumaMusicSection.constructor ? null : new TL_plumaMusicSection();
            return TLdeserialize(TL_plumaMusicSection.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            kind = stream.readString(exception);
            if (hasFlag(flags, FLAG_0)) {
                title = stream.readString(exception);
            }
            if (hasFlag(flags, FLAG_1)) {
                tracks = Vector.deserialize(stream, TL_plumaMusicTrack::TLdeserialize, exception);
            }
            if (hasFlag(flags, FLAG_2)) {
                albums = Vector.deserialize(stream, TL_plumaMusicAlbum::TLdeserialize, exception);
            }
            if (hasFlag(flags, FLAG_3)) {
                artists = Vector.deserialize(stream, TL_plumaMusicArtist::TLdeserialize, exception);
            }
            if (hasFlag(flags, FLAG_4)) {
                playlists = Vector.deserialize(stream, TL_plumaMusicPlaylist::TLdeserialize, exception);
            }
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, title != null);
            flags = setFlag(flags, FLAG_1, tracks != null);
            flags = setFlag(flags, FLAG_2, albums != null);
            flags = setFlag(flags, FLAG_3, artists != null);
            flags = setFlag(flags, FLAG_4, playlists != null);
            stream.writeInt32(flags);
            stream.writeString(kind);
            if (hasFlag(flags, FLAG_0)) {
                stream.writeString(title);
            }
            if (hasFlag(flags, FLAG_1)) {
                Vector.serialize(stream, tracks);
            }
            if (hasFlag(flags, FLAG_2)) {
                Vector.serialize(stream, albums);
            }
            if (hasFlag(flags, FLAG_3)) {
                Vector.serialize(stream, artists);
            }
            if (hasFlag(flags, FLAG_4)) {
                Vector.serialize(stream, playlists);
            }
        }
    }

    public static class TL_plumaMusicLyricsLine extends TLObject {
        public static final int constructor = 0x188e083f;

        public int flags;
        public int time_ms;
        public String text;

        public static TL_plumaMusicLyricsLine TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_plumaMusicLyricsLine result = constructor != TL_plumaMusicLyricsLine.constructor ? null : new TL_plumaMusicLyricsLine();
            return TLdeserialize(TL_plumaMusicLyricsLine.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            if (hasFlag(flags, FLAG_0)) {
                time_ms = stream.readInt32(exception);
            }
            text = stream.readString(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt32(flags);
            if (hasFlag(flags, FLAG_0)) {
                stream.writeInt32(time_ms);
            }
            stream.writeString(text);
        }
    }

    public static class TL_plumaUserListening extends TLObject {
        public static final int constructor = 0xec975ab8;

        public int flags;
        public long user_id;
        public TL_plumaMusicTrack track;
        public int expires;

        public static TL_plumaUserListening TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_plumaUserListening result = constructor != TL_plumaUserListening.constructor ? null : new TL_plumaUserListening();
            return TLdeserialize(TL_plumaUserListening.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            user_id = stream.readInt64(exception);
            if (hasFlag(flags, FLAG_0)) {
                track = TL_plumaMusicTrack.TLdeserialize(stream, stream.readInt32(exception), exception);
            }
            expires = stream.readInt32(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, track != null);
            stream.writeInt32(flags);
            stream.writeInt64(user_id);
            if (hasFlag(flags, FLAG_0)) {
                track.serializeToStream(stream);
            }
            stream.writeInt32(expires);
        }
    }

    public static abstract class Home extends TLObject {
        public static Home TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            Home result = null;
            switch (constructor) {
                case TL_home.constructor:
                    result = new TL_home();
                    break;
                case TL_homeNotModified.constructor:
                    result = new TL_homeNotModified();
                    break;
            }
            return TLdeserialize(Home.class, result, stream, constructor, exception);
        }
    }

    public static class TL_home extends Home {
        public static final int constructor = 0xe5ebf61f;

        public long hash;
        public ArrayList<TL_plumaMusicSection> sections = new ArrayList<>();

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            hash = stream.readInt64(exception);
            sections = Vector.deserialize(stream, TL_plumaMusicSection::TLdeserialize, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(hash);
            Vector.serialize(stream, sections);
        }
    }

    public static class TL_homeNotModified extends Home {
        public static final int constructor = 0x75e14c8f;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static abstract class Items extends TLObject {
        public static Items TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            Items result = null;
            switch (constructor) {
                case TL_items.constructor:
                    result = new TL_items();
                    break;
                case TL_itemsNotModified.constructor:
                    result = new TL_itemsNotModified();
                    break;
            }
            return TLdeserialize(Items.class, result, stream, constructor, exception);
        }
    }

    public static class TL_items extends Items {
        public static final int constructor = 0xe6ca56d4;

        public int flags;
        public int count;
        public ArrayList<TL_plumaMusicTrack> tracks = new ArrayList<>();
        public ArrayList<TL_plumaMusicAlbum> albums = new ArrayList<>();
        public ArrayList<TL_plumaMusicArtist> artists = new ArrayList<>();
        public ArrayList<TL_plumaMusicPlaylist> playlists = new ArrayList<>();
        public String next_offset;
        public long hash;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            count = stream.readInt32(exception);
            tracks = Vector.deserialize(stream, TL_plumaMusicTrack::TLdeserialize, exception);
            albums = Vector.deserialize(stream, TL_plumaMusicAlbum::TLdeserialize, exception);
            artists = Vector.deserialize(stream, TL_plumaMusicArtist::TLdeserialize, exception);
            playlists = Vector.deserialize(stream, TL_plumaMusicPlaylist::TLdeserialize, exception);
            if (hasFlag(flags, FLAG_0)) {
                next_offset = stream.readString(exception);
            }
            hash = stream.readInt64(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, next_offset != null);
            stream.writeInt32(flags);
            stream.writeInt32(count);
            Vector.serialize(stream, tracks);
            Vector.serialize(stream, albums);
            Vector.serialize(stream, artists);
            Vector.serialize(stream, playlists);
            if (hasFlag(flags, FLAG_0)) {
                stream.writeString(next_offset);
            }
            stream.writeInt64(hash);
        }
    }

    public static class TL_itemsNotModified extends Items {
        public static final int constructor = 0x2bdb8307;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_albumFull extends TLObject {
        public static final int constructor = 0x79b370f4;

        public TL_plumaMusicAlbum album;
        public ArrayList<TL_plumaMusicTrack> tracks = new ArrayList<>();

        public static TL_albumFull TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_albumFull result = constructor != TL_albumFull.constructor ? null : new TL_albumFull();
            return TLdeserialize(TL_albumFull.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            album = TL_plumaMusicAlbum.TLdeserialize(stream, stream.readInt32(exception), exception);
            tracks = Vector.deserialize(stream, TL_plumaMusicTrack::TLdeserialize, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            album.serializeToStream(stream);
            Vector.serialize(stream, tracks);
        }
    }

    public static class TL_artistFull extends TLObject {
        public static final int constructor = 0x7285b92f;

        public TL_plumaMusicArtist artist;
        public ArrayList<TL_plumaMusicTrack> top_tracks = new ArrayList<>();
        public ArrayList<TL_plumaMusicAlbum> albums = new ArrayList<>();

        public static TL_artistFull TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_artistFull result = constructor != TL_artistFull.constructor ? null : new TL_artistFull();
            return TLdeserialize(TL_artistFull.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            artist = TL_plumaMusicArtist.TLdeserialize(stream, stream.readInt32(exception), exception);
            top_tracks = Vector.deserialize(stream, TL_plumaMusicTrack::TLdeserialize, exception);
            albums = Vector.deserialize(stream, TL_plumaMusicAlbum::TLdeserialize, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            artist.serializeToStream(stream);
            Vector.serialize(stream, top_tracks);
            Vector.serialize(stream, albums);
        }
    }

    public static abstract class PlaylistFull extends TLObject {
        public static PlaylistFull TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            PlaylistFull result = null;
            switch (constructor) {
                case TL_playlistFull.constructor:
                    result = new TL_playlistFull();
                    break;
                case TL_playlistFullNotModified.constructor:
                    result = new TL_playlistFullNotModified();
                    break;
            }
            return TLdeserialize(PlaylistFull.class, result, stream, constructor, exception);
        }
    }

    public static class TL_playlistFull extends PlaylistFull {
        public static final int constructor = 0x64b417f1;

        public TL_plumaMusicPlaylist playlist;
        public int count;
        public ArrayList<TL_plumaMusicTrack> tracks = new ArrayList<>();
        public ArrayList<TLRPC.User> users = new ArrayList<>();
        public long hash;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            playlist = TL_plumaMusicPlaylist.TLdeserialize(stream, stream.readInt32(exception), exception);
            count = stream.readInt32(exception);
            tracks = Vector.deserialize(stream, TL_plumaMusicTrack::TLdeserialize, exception);
            users = Vector.deserialize(stream, TLRPC.User::TLdeserialize, exception);
            hash = stream.readInt64(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            playlist.serializeToStream(stream);
            stream.writeInt32(count);
            Vector.serialize(stream, tracks);
            Vector.serialize(stream, users);
            stream.writeInt64(hash);
        }
    }

    public static class TL_playlistFullNotModified extends PlaylistFull {
        public static final int constructor = 0x9c80d295;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static abstract class LibraryIds extends TLObject {
        public static LibraryIds TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            LibraryIds result = null;
            switch (constructor) {
                case TL_libraryIds.constructor:
                    result = new TL_libraryIds();
                    break;
                case TL_libraryIdsNotModified.constructor:
                    result = new TL_libraryIdsNotModified();
                    break;
            }
            return TLdeserialize(LibraryIds.class, result, stream, constructor, exception);
        }
    }

    public static class TL_libraryIds extends LibraryIds {
        public static final int constructor = 0x30667791;

        public long hash;
        public ArrayList<Long> tracks = new ArrayList<>();
        public ArrayList<Long> albums = new ArrayList<>();
        public ArrayList<Long> artists = new ArrayList<>();

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            hash = stream.readInt64(exception);
            tracks = Vector.deserializeLong(stream, exception);
            albums = Vector.deserializeLong(stream, exception);
            artists = Vector.deserializeLong(stream, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(hash);
            Vector.serializeLong(stream, tracks);
            Vector.serializeLong(stream, albums);
            Vector.serializeLong(stream, artists);
        }
    }

    public static class TL_libraryIdsNotModified extends LibraryIds {
        public static final int constructor = 0x738c5767;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_lyrics extends TLObject {
        public static final int constructor = 0xdd881f75;

        public int flags;
        public boolean synced;
        public ArrayList<TL_plumaMusicLyricsLine> lines = new ArrayList<>();

        public static TL_lyrics TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_lyrics result = constructor != TL_lyrics.constructor ? null : new TL_lyrics();
            return TLdeserialize(TL_lyrics.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            synced = hasFlag(flags, FLAG_0);
            lines = Vector.deserialize(stream, TL_plumaMusicLyricsLine::TLdeserialize, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, synced);
            stream.writeInt32(flags);
            Vector.serialize(stream, lines);
        }
    }

    public static class TL_trackFile extends TLObject {
        public static final int constructor = 0x6d8470ca;

        public int flags;
        public boolean better_pending;
        public TL_plumaMusicTrack track;
        public TLRPC.Document document;
        public PlumaMusicQuality quality;

        public static TL_trackFile TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_trackFile result = constructor != TL_trackFile.constructor ? null : new TL_trackFile();
            return TLdeserialize(TL_trackFile.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            better_pending = hasFlag(flags, FLAG_0);
            track = TL_plumaMusicTrack.TLdeserialize(stream, stream.readInt32(exception), exception);
            document = TLRPC.Document.TLdeserialize(stream, stream.readInt32(exception), exception);
            quality = PlumaMusicQuality.TLdeserialize(stream, stream.readInt32(exception), exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, better_pending);
            stream.writeInt32(flags);
            track.serializeToStream(stream);
            document.serializeToStream(stream);
            quality.serializeToStream(stream);
        }
    }

    // The constructors that join Telegram's types. TLRPC asks for them where it knows no constructor of
    // the id (ci/patch.py, music_schema): null is an id of neither.
    public static TLRPC.InputMedia inputMediaFromConstructor(int constructor) {
        switch (constructor) {
            case TL_inputMediaPlumaTrack.constructor:
                return new TL_inputMediaPlumaTrack();
            case TL_inputMediaPlumaAlbum.constructor:
                return new TL_inputMediaPlumaAlbum();
            case TL_inputMediaPlumaPlaylist.constructor:
                return new TL_inputMediaPlumaPlaylist();
            default:
                return null;
        }
    }

    public static TLRPC.MessageMedia messageMediaFromConstructor(int constructor) {
        switch (constructor) {
            case TL_messageMediaPlumaTrack.constructor:
                return new TL_messageMediaPlumaTrack();
            case TL_messageMediaPlumaAlbum.constructor:
                return new TL_messageMediaPlumaAlbum();
            case TL_messageMediaPlumaPlaylist.constructor:
                return new TL_messageMediaPlumaPlaylist();
            default:
                return null;
        }
    }

    public static TLRPC.InputPrivacyKey inputPrivacyKeyFromConstructor(int constructor) {
        switch (constructor) {
            case TL_inputPrivacyKeyPlumaListening.constructor:
                return new TL_inputPrivacyKeyPlumaListening();
            default:
                return null;
        }
    }

    public static TLRPC.PrivacyKey privacyKeyFromConstructor(int constructor) {
        switch (constructor) {
            case TL_privacyKeyPlumaListening.constructor:
                return new TL_privacyKeyPlumaListening();
            default:
                return null;
        }
    }

    public static TLRPC.Update updateFromConstructor(int constructor) {
        switch (constructor) {
            case TL_updatePlumaMusicTrack.constructor:
                return new TL_updatePlumaMusicTrack();
            case TL_updatePlumaMusicLibrary.constructor:
                return new TL_updatePlumaMusicLibrary();
            case TL_updatePlumaUserListening.constructor:
                return new TL_updatePlumaUserListening();
            default:
                return null;
        }
    }

    public static class TL_inputMediaPlumaTrack extends TLRPC.InputMedia {
        public static final int constructor = 0x0da39538;

        public long id;
        public int start_ts;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            id = stream.readInt64(exception);
            if (hasFlag(flags, FLAG_0)) {
                start_ts = stream.readInt32(exception);
            }
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt32(flags);
            stream.writeInt64(id);
            if (hasFlag(flags, FLAG_0)) {
                stream.writeInt32(start_ts);
            }
        }
    }

    public static class TL_inputMediaPlumaAlbum extends TLRPC.InputMedia {
        public static final int constructor = 0x5cddb8d5;

        public long id;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            id = stream.readInt64(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
        }
    }

    public static class TL_inputMediaPlumaPlaylist extends TLRPC.InputMedia {
        public static final int constructor = 0x91bcb4ab;

        public TL_inputPlumaMusicPlaylist playlist;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            playlist = TL_inputPlumaMusicPlaylist.TLdeserialize(stream, stream.readInt32(exception), exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            playlist.serializeToStream(stream);
        }
    }

    // A track, an album or a playlist in a message: the catalog's snapshot of the moment it was sent.
    // The app shows each as what it is closest to, so each is also one of the app's own kinds, by the
    // fields it does not send: a track is a music file, a document that stands in for the server's
    // until plumaMusic.getTrackFile gives one; an album or a playlist is a card of a link.
    public interface MessageMediaPlumaMusic {
    }

    public static class TL_messageMediaPlumaTrack extends TLRPC.TL_messageMediaDocument implements MessageMediaPlumaMusic {
        public static final int constructor = 0x4febfc20;

        public TL_plumaMusicTrack track;
        public int start_ts;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            track = TL_plumaMusicTrack.TLdeserialize(stream, stream.readInt32(exception), exception);
            if (hasFlag(flags, FLAG_0)) {
                start_ts = stream.readInt32(exception);
            }
            standIn();
        }

        // No document of the server has this id, and it is never asked for.
        public void standIn() {
            final TLRPC.TL_document file = new TLRPC.TL_document();
            file.id = -track.id;
            file.file_reference = new byte[0];
            file.mime_type = "audio/mp4";
            final TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
            audio.title = track.title;
            audio.performer = track.performer;
            audio.duration = track.duration;
            file.attributes.add(audio);
            document = file;
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt32(flags);
            track.serializeToStream(stream);
            if (hasFlag(flags, FLAG_0)) {
                stream.writeInt32(start_ts);
            }
        }
    }

    public static class TL_messageMediaPlumaAlbum extends TLRPC.TL_messageMediaWebPage implements MessageMediaPlumaMusic {
        public static final int constructor = 0x91b95484;

        public TL_plumaMusicAlbum album;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            album = TL_plumaMusicAlbum.TLdeserialize(stream, stream.readInt32(exception), exception);
            standIn();
        }

        public void standIn() {
            webpage = card(album.id, album.title, album.cover);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            album.serializeToStream(stream);
        }
    }

    public static class TL_messageMediaPlumaPlaylist extends TLRPC.TL_messageMediaWebPage implements MessageMediaPlumaMusic {
        public static final int constructor = 0xc7ebede0;

        public TL_plumaMusicPlaylist playlist;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            playlist = TL_plumaMusicPlaylist.TLdeserialize(stream, stream.readInt32(exception), exception);
            standIn();
        }

        public void standIn() {
            webpage = card(playlist.id, playlist.title, playlist.cover);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            playlist.serializeToStream(stream);
        }
    }

    // The type of the card of an album or a playlist, by which the app's cells know it. What kind it
    // is and the line under its name are the app's texts (PlumaMusicMedia).
    public static final String CARD = "pluma_music";

    private static TLRPC.WebPage card(long id, String title, TLRPC.Photo cover) {
        final TLRPC.TL_webPage card = new TLRPC.TL_webPage();
        card.id = id;
        card.url = card.display_url = "";
        card.type = CARD;
        card.title = title;
        card.photo = cover;
        return card;
    }

    public static class TL_inputPrivacyKeyPlumaListening extends TLRPC.InputPrivacyKey {
        public static final int constructor = 0x33822c54;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_privacyKeyPlumaListening extends TLRPC.PrivacyKey {
        public static final int constructor = 0x6d82e8ad;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_updatePlumaMusicTrack extends TLRPC.Update {
        public static final int constructor = 0xa053f40f;

        public long track_id;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            track_id = stream.readInt64(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(track_id);
        }
    }

    public static class TL_updatePlumaMusicLibrary extends TLRPC.Update {
        public static final int constructor = 0xb174693f;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_updatePlumaUserListening extends TLRPC.Update {
        public static final int constructor = 0x61786add;

        public TL_plumaUserListening listening;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            listening = TL_plumaUserListening.TLdeserialize(stream, stream.readInt32(exception), exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            listening.serializeToStream(stream);
        }
    }

    public static class TL_getHome extends TLMethod<Home> {
        public static final int constructor = 0x524ff1e7;

        public long hash;

        @Override
        public Home deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Home.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(hash);
        }
    }

    public static class TL_search extends TLMethod<Items> {
        public static final int constructor = 0xc19c361a;

        public String q;
        public PlumaMusicFilter filter;
        public String offset;
        public int limit;

        @Override
        public Items deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Items.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(q);
            filter.serializeToStream(stream);
            stream.writeString(offset);
            stream.writeInt32(limit);
        }
    }

    public static class TL_getSuggestions extends TLMethod<Vector.Strings> {
        public static final int constructor = 0xb34672d8;

        public String q;

        @Override
        public Vector.Strings deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Vector.TLDeserializeString(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(q);
        }
    }

    public static class TL_getTracks extends TLMethod<Vector<TL_plumaMusicTrack>> {
        public static final int constructor = 0xc1d910cb;

        public ArrayList<Long> id = new ArrayList<>();

        @Override
        public Vector<TL_plumaMusicTrack> deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Vector.TLDeserialize(stream, constructor, exception, TL_plumaMusicTrack::TLdeserialize);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            Vector.serializeLong(stream, id);
        }
    }

    public static class TL_getAlbum extends TLMethod<TL_albumFull> {
        public static final int constructor = 0x5efbd56a;

        public long id;

        @Override
        public TL_albumFull deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_albumFull.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
        }
    }

    public static class TL_getArtist extends TLMethod<TL_artistFull> {
        public static final int constructor = 0xd3ed2b2b;

        public long id;

        @Override
        public TL_artistFull deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_artistFull.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
        }
    }

    public static class TL_getChart extends TLMethod<Items> {
        public static final int constructor = 0x582d0b0b;

        public PlumaMusicChart chart;
        public String offset;
        public int limit;
        public long hash;

        @Override
        public Items deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Items.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            chart.serializeToStream(stream);
            stream.writeString(offset);
            stream.writeInt32(limit);
            stream.writeInt64(hash);
        }
    }

    public static class TL_getRadio extends TLMethod<Items> {
        public static final int constructor = 0xf42dc919;

        public long track_id;
        public int limit;

        @Override
        public Items deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Items.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(track_id);
            stream.writeInt32(limit);
        }
    }

    public static class TL_getLyrics extends TLMethod<TL_lyrics> {
        public static final int constructor = 0xe2a43401;

        public long track_id;

        @Override
        public TL_lyrics deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_lyrics.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(track_id);
        }
    }

    public static class TL_getLibrary extends TLMethod<Items> {
        public static final int constructor = 0x93cf294a;

        public PlumaMusicFilter filter;
        public String offset;
        public int limit;
        public long hash;

        @Override
        public Items deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Items.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            filter.serializeToStream(stream);
            stream.writeString(offset);
            stream.writeInt32(limit);
            stream.writeInt64(hash);
        }
    }

    public static class TL_getLibraryIds extends TLMethod<LibraryIds> {
        public static final int constructor = 0x5f763c68;

        public long hash;

        @Override
        public LibraryIds deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return LibraryIds.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(hash);
        }
    }

    public static class TL_saveToLibrary extends TLMethod<TLRPC.Bool> {
        public static final int constructor = 0x729afafa;

        public int flags;
        public boolean unsave;
        public InputPlumaMusicItem item;

        @Override
        public TLRPC.Bool deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TLRPC.Bool.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, unsave);
            stream.writeInt32(flags);
            item.serializeToStream(stream);
        }
    }

    public static class TL_createPlaylist extends TLMethod<TL_plumaMusicPlaylist> {
        public static final int constructor = 0x340c72fc;

        public int flags;
        public String title;
        public String about;
        public ArrayList<Long> tracks = new ArrayList<>();

        @Override
        public TL_plumaMusicPlaylist deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_plumaMusicPlaylist.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, about != null);
            stream.writeInt32(flags);
            stream.writeString(title);
            if (hasFlag(flags, FLAG_0)) {
                stream.writeString(about);
            }
            Vector.serializeLong(stream, tracks);
        }
    }

    public static class TL_editPlaylist extends TLMethod<TL_plumaMusicPlaylist> {
        public static final int constructor = 0xd7ff20bd;

        public int flags;
        public TL_inputPlumaMusicPlaylist playlist;
        public String title;
        public String about;
        public ArrayList<Long> add;
        public ArrayList<Long> remove;
        public ArrayList<Long> order;

        @Override
        public TL_plumaMusicPlaylist deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_plumaMusicPlaylist.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, title != null);
            flags = setFlag(flags, FLAG_1, about != null);
            flags = setFlag(flags, FLAG_2, add != null);
            flags = setFlag(flags, FLAG_3, remove != null);
            flags = setFlag(flags, FLAG_4, order != null);
            stream.writeInt32(flags);
            playlist.serializeToStream(stream);
            if (hasFlag(flags, FLAG_0)) {
                stream.writeString(title);
            }
            if (hasFlag(flags, FLAG_1)) {
                stream.writeString(about);
            }
            if (hasFlag(flags, FLAG_2)) {
                Vector.serializeLong(stream, add);
            }
            if (hasFlag(flags, FLAG_3)) {
                Vector.serializeLong(stream, remove);
            }
            if (hasFlag(flags, FLAG_4)) {
                Vector.serializeLong(stream, order);
            }
        }
    }

    public static class TL_deletePlaylist extends TLMethod<TLRPC.Bool> {
        public static final int constructor = 0x6a4f965b;

        public TL_inputPlumaMusicPlaylist playlist;

        @Override
        public TLRPC.Bool deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TLRPC.Bool.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            playlist.serializeToStream(stream);
        }
    }

    public static class TL_getPlaylist extends TLMethod<PlaylistFull> {
        public static final int constructor = 0x97bb6bb7;

        public TL_inputPlumaMusicPlaylist playlist;
        public int offset;
        public int limit;
        public long hash;

        @Override
        public PlaylistFull deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return PlaylistFull.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            playlist.serializeToStream(stream);
            stream.writeInt32(offset);
            stream.writeInt32(limit);
            stream.writeInt64(hash);
        }
    }

    public static class TL_getHistory extends TLMethod<Items> {
        public static final int constructor = 0x44ad18a9;

        public String offset;
        public int limit;

        @Override
        public Items deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Items.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(offset);
            stream.writeInt32(limit);
        }
    }

    public static class TL_clearHistory extends TLMethod<TLRPC.Bool> {
        public static final int constructor = 0xadabb5de;

        @Override
        public TLRPC.Bool deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TLRPC.Bool.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_getTrackFile extends TLMethod<TL_trackFile> {
        public static final int constructor = 0x031d388a;

        public long id;
        public PlumaMusicQuality quality;

        @Override
        public TL_trackFile deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_trackFile.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
            quality.serializeToStream(stream);
        }
    }

    public static class TL_getTrackClip extends TLMethod<TLRPC.Document> {
        public static final int constructor = 0x3410ede3;

        public long id;

        @Override
        public TLRPC.Document deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TLRPC.Document.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
        }
    }

    public static class TL_reportPlayback extends TLMethod<TLRPC.Bool> {
        public static final int constructor = 0x1a4a75fa;

        public long id;
        public int position;
        public PlumaMusicPlaybackState state;

        @Override
        public TLRPC.Bool deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TLRPC.Bool.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
            stream.writeInt32(position);
            state.serializeToStream(stream);
        }
    }

    public static class TL_getListening extends TLMethod<Vector<TL_plumaUserListening>> {
        public static final int constructor = 0x4d99a125;

        public ArrayList<TLRPC.InputUser> id = new ArrayList<>();

        @Override
        public Vector<TL_plumaUserListening> deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Vector.TLDeserialize(stream, constructor, exception, TL_plumaUserListening::TLdeserialize);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            Vector.serialize(stream, id);
        }
    }

    // capability: music 2

    public static class TL_player extends TLObject {
        public static final int constructor = 0x6c209120;

        public int flags;
        public int index;
        public int position;
        public int date;
        public ArrayList<TL_plumaMusicTrack> queue = new ArrayList<>();

        public static TL_player TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_player result = constructor != TL_player.constructor ? null : new TL_player();
            return TLdeserialize(TL_player.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            index = stream.readInt32(exception);
            position = stream.readInt32(exception);
            date = stream.readInt32(exception);
            queue = Vector.deserialize(stream, TL_plumaMusicTrack::TLdeserialize, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt32(flags);
            stream.writeInt32(index);
            stream.writeInt32(position);
            stream.writeInt32(date);
            Vector.serialize(stream, queue);
        }
    }

    public static class TL_getHints extends TLMethod<Items> {
        public static final int constructor = 0xc9bd6ff3;

        public String q;

        @Override
        public Items deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Items.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(q);
        }
    }

    public static class TL_getPlayer extends TLMethod<TL_player> {
        public static final int constructor = 0xbef151a8;

        @Override
        public TL_player deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_player.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_savePlayer extends TLMethod<TLRPC.Bool> {
        public static final int constructor = 0x9df3f002;

        public ArrayList<Long> queue = new ArrayList<>();
        public int index;
        public int position;

        @Override
        public TLRPC.Bool deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TLRPC.Bool.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            Vector.serializeLong(stream, queue);
            stream.writeInt32(index);
            stream.writeInt32(position);
        }
    }

    public static class TL_setPlaylistCover extends TLMethod<TL_plumaMusicPlaylist> {
        public static final int constructor = 0xcb0ae2fc;

        public int flags;
        public TL_inputPlumaMusicPlaylist playlist;
        public TLRPC.InputFile file;

        @Override
        public TL_plumaMusicPlaylist deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_plumaMusicPlaylist.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, file != null);
            stream.writeInt32(flags);
            playlist.serializeToStream(stream);
            if (hasFlag(flags, FLAG_0)) {
                file.serializeToStream(stream);
            }
        }
    }

    // --- The lists of other services (music 3) ---

    // A list on its way from another service: its tracks go into playlist, or among the liked ones.
    public static class TL_plumaMusicTransfer extends TLObject {
        public static final int constructor = 0x01ca62e2;

        public int flags;
        public boolean done;
        public boolean favorites;
        public long id;
        public String title;
        public int listed;
        public int total;
        public int moved;
        public int missing;
        public TL_plumaMusicPlaylist playlist;

        public static TL_plumaMusicTransfer TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_plumaMusicTransfer result = constructor != TL_plumaMusicTransfer.constructor ? null : new TL_plumaMusicTransfer();
            return TLdeserialize(TL_plumaMusicTransfer.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            done = hasFlag(flags, FLAG_0);
            favorites = hasFlag(flags, FLAG_1);
            id = stream.readInt64(exception);
            title = stream.readString(exception);
            listed = stream.readInt32(exception);
            total = stream.readInt32(exception);
            moved = stream.readInt32(exception);
            missing = stream.readInt32(exception);
            if (hasFlag(flags, FLAG_2)) {
                playlist = TL_plumaMusicPlaylist.TLdeserialize(stream, stream.readInt32(exception), exception);
            }
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, done);
            flags = setFlag(flags, FLAG_1, favorites);
            flags = setFlag(flags, FLAG_2, playlist != null);
            stream.writeInt32(flags);
            stream.writeInt64(id);
            stream.writeString(title);
            stream.writeInt32(listed);
            stream.writeInt32(total);
            stream.writeInt32(moved);
            stream.writeInt32(missing);
            if (hasFlag(flags, FLAG_2)) {
                playlist.serializeToStream(stream);
            }
        }
    }

    public static class TL_startTransfer extends TLMethod<Vector<TL_plumaMusicTransfer>> {
        public static final int constructor = 0xa4d125d9;

        public int flags;
        public String link;
        public TLRPC.InputFile file;

        @Override
        public Vector<TL_plumaMusicTransfer> deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Vector.TLDeserialize(stream, constructor, exception, TL_plumaMusicTransfer::TLdeserialize);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, link != null);
            flags = setFlag(flags, FLAG_1, file != null);
            stream.writeInt32(flags);
            if (hasFlag(flags, FLAG_0)) {
                stream.writeString(link);
            }
            if (hasFlag(flags, FLAG_1)) {
                file.serializeToStream(stream);
            }
        }
    }

    public static class TL_getTransfers extends TLMethod<Vector<TL_plumaMusicTransfer>> {
        public static final int constructor = 0x7f4a4f52;

        @Override
        public Vector<TL_plumaMusicTransfer> deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Vector.TLDeserialize(stream, constructor, exception, TL_plumaMusicTransfer::TLdeserialize);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_getTransferMissing extends TLMethod<Vector.Strings> {
        public static final int constructor = 0x6a75482f;

        public long id;

        @Override
        public Vector.Strings deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Vector.TLDeserializeString(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
        }
    }

    public static class TL_deleteTransfer extends TLMethod<TLRPC.Bool> {
        public static final int constructor = 0x41b518bf;

        public long id;

        @Override
        public TLRPC.Bool deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TLRPC.Bool.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(id);
        }
    }

    // --- capability music 4 ---

    // A sign-in to another service: begun, then its library is read, then its lists are transfers.
    public static class TL_plumaMusicSignIn extends TLObject {
        public static final int constructor = 0xd0e36a2c;

        public int flags;
        public boolean reading;
        public boolean done;
        public String error;
        public String id;
        public String service;

        public static TL_plumaMusicSignIn TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            final TL_plumaMusicSignIn result = constructor != TL_plumaMusicSignIn.constructor ? null : new TL_plumaMusicSignIn();
            return TLdeserialize(TL_plumaMusicSignIn.class, result, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            flags = stream.readInt32(exception);
            reading = hasFlag(flags, FLAG_0);
            done = hasFlag(flags, FLAG_1);
            if (hasFlag(flags, FLAG_2)) {
                error = stream.readString(exception);
            }
            id = stream.readString(exception);
            service = stream.readString(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            flags = setFlag(flags, FLAG_0, reading);
            flags = setFlag(flags, FLAG_1, done);
            flags = setFlag(flags, FLAG_2, error != null);
            stream.writeInt32(flags);
            if (hasFlag(flags, FLAG_2)) {
                stream.writeString(error);
            }
            stream.writeString(id);
            stream.writeString(service);
        }
    }

    public static class TL_getSignInServices extends TLMethod<Vector.Strings> {
        public static final int constructor = 0x21ebe488;

        @Override
        public Vector.Strings deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Vector.TLDeserializeString(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }
    }

    public static class TL_startSignIn extends TLMethod<TL_plumaMusicSignIn> {
        public static final int constructor = 0x8ab540c5;

        public String service;

        @Override
        public TL_plumaMusicSignIn deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_plumaMusicSignIn.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(service);
        }
    }

    public static class TL_finishSignIn extends TLMethod<TL_plumaMusicSignIn> {
        public static final int constructor = 0xdfe0c178;

        public String id;
        public String ticket;

        @Override
        public TL_plumaMusicSignIn deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_plumaMusicSignIn.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(id);
            stream.writeString(ticket);
        }
    }

    public static class TL_getSignIn extends TLMethod<TL_plumaMusicSignIn> {
        public static final int constructor = 0x4b48c823;

        public String id;

        @Override
        public TL_plumaMusicSignIn deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return TL_plumaMusicSignIn.TLdeserialize(stream, constructor, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(id);
        }
    }
}
