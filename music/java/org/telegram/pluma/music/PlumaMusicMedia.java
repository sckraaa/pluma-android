package org.telegram.pluma.music;

import android.text.TextUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.List;

// The section's things in a message: how a track, an album and a playlist are put in one, sent and
// told in a line. A track is a music file to the app and an album or a playlist a card of a link
// (TL_plumaMusic), so that the lists, the search and the menus of a chat take them as they are; what
// they are not is asked here by the edits of ci/patch.py.
public final class PlumaMusicMedia {
    private PlumaMusicMedia() {
    }

    // --- Making ---

    // startAt is in seconds, 0 for a track sent whole.
    static TL_plumaMusic.TL_messageMediaPlumaTrack of(TL_plumaMusic.TL_plumaMusicTrack track, int startAt) {
        final TL_plumaMusic.TL_messageMediaPlumaTrack media = new TL_plumaMusic.TL_messageMediaPlumaTrack();
        media.track = track;
        if (PlumaMusicRules.isTimecode(startAt, track.duration)) {
            media.flags = TLObject.FLAG_0;
            media.start_ts = startAt;
        }
        media.standIn();
        return media;
    }

    // An album, a playlist or a track; null for what cannot be sent.
    static TLRPC.MessageMedia of(PlumaMusicItem item, int startAt) {
        switch (item.kind) {
            case TRACK:
                return of((TL_plumaMusic.TL_plumaMusicTrack) item.source, startAt);
            case ALBUM: {
                final TL_plumaMusic.TL_messageMediaPlumaAlbum media = new TL_plumaMusic.TL_messageMediaPlumaAlbum();
                media.album = (TL_plumaMusic.TL_plumaMusicAlbum) item.source;
                media.standIn();
                return media;
            }
            case PLAYLIST: {
                final TL_plumaMusic.TL_messageMediaPlumaPlaylist media = new TL_plumaMusic.TL_messageMediaPlumaPlaylist();
                media.playlist = (TL_plumaMusic.TL_plumaMusicPlaylist) item.source;
                media.standIn();
                return media;
            }
            default:
                return null;
        }
    }

    // What the server is sent for such a media; null for any other.
    public static TLRPC.InputMedia input(TLRPC.MessageMedia media) {
        if (media instanceof TL_plumaMusic.TL_messageMediaPlumaTrack) {
            final TL_plumaMusic.TL_messageMediaPlumaTrack track = (TL_plumaMusic.TL_messageMediaPlumaTrack) media;
            final TL_plumaMusic.TL_inputMediaPlumaTrack input = new TL_plumaMusic.TL_inputMediaPlumaTrack();
            input.id = track.track.id;
            if (track.start_ts > 0) {
                input.flags = TLObject.FLAG_0;
                input.start_ts = track.start_ts;
            }
            return input;
        }
        if (media instanceof TL_plumaMusic.TL_messageMediaPlumaAlbum) {
            final TL_plumaMusic.TL_inputMediaPlumaAlbum input = new TL_plumaMusic.TL_inputMediaPlumaAlbum();
            input.id = ((TL_plumaMusic.TL_messageMediaPlumaAlbum) media).album.id;
            return input;
        }
        if (media instanceof TL_plumaMusic.TL_messageMediaPlumaPlaylist) {
            final TL_plumaMusic.TL_inputMediaPlumaPlaylist input = new TL_plumaMusic.TL_inputMediaPlumaPlaylist();
            input.playlist = PlumaMusicActions.input(((TL_plumaMusic.TL_messageMediaPlumaPlaylist) media).playlist);
            return input;
        }
        return null;
    }

    // The media of a forwarded message as it is shown before the server answers: a track with the
    // timecode it is forwarded with (messages.forwardMessages.video_timestamp, -1 for the message's own).
    public static TLRPC.MessageMedia forwarded(TLRPC.MessageMedia media, int timecode) {
        if (!(media instanceof TL_plumaMusic.TL_messageMediaPlumaTrack)) {
            return media;
        }
        final TL_plumaMusic.TL_messageMediaPlumaTrack track = (TL_plumaMusic.TL_messageMediaPlumaTrack) media;
        return of(track.track, timecode < 0 ? track.start_ts : timecode);
    }

    // --- Asking ---

    public static boolean isMusic(TLRPC.MessageMedia media) {
        return media instanceof TL_plumaMusic.MessageMediaPlumaMusic;
    }

    public static boolean isMusic(MessageObject message) {
        return message != null && message.messageOwner != null && isMusic(message.messageOwner.media);
    }

    public static boolean isMusic(TLRPC.Message message) {
        return message != null && isMusic(message.media);
    }

    public static boolean isTrack(MessageObject message) {
        return message != null && message.messageOwner != null && message.messageOwner.media instanceof TL_plumaMusic.TL_messageMediaPlumaTrack;
    }

    public static boolean isAnyMusic(List<MessageObject> messages) {
        if (messages != null) {
            for (MessageObject message : messages) {
                if (isMusic(message)) {
                    return true;
                }
            }
        }
        return false;
    }

    // An album or a playlist with no words of its own: its line is told in lists, the bubble has the
    // card alone.
    public static boolean isBareCard(MessageObject message) {
        return isMusic(message) && !isTrack(message) && TextUtils.isEmpty(message.messageOwner.message);
    }

    // The timecode a track was sent with, in seconds, 0 for none.
    static int startOf(MessageObject message) {
        return isTrack(message) ? ((TL_plumaMusic.TL_messageMediaPlumaTrack) message.messageOwner.media).start_ts : 0;
    }

    // What an album or a playlist opens; null for a track.
    static PlumaMusicItem item(TLRPC.MessageMedia media) {
        if (media instanceof TL_plumaMusic.TL_messageMediaPlumaAlbum) {
            return PlumaMusicItem.of(((TL_plumaMusic.TL_messageMediaPlumaAlbum) media).album);
        }
        if (media instanceof TL_plumaMusic.TL_messageMediaPlumaPlaylist) {
            return PlumaMusicItem.of(((TL_plumaMusic.TL_messageMediaPlumaPlaylist) media).playlist);
        }
        return null;
    }

    // --- Telling ---

    // The message in a line, as the server's notification has it: in the list of chats, a reply, a
    // pinned message, a notification of the app itself. "" for a message that is not music.
    public static String line(MessageObject message) {
        return isMusic(message) ? line(message.messageOwner.media) : "";
    }

    private static String line(TLRPC.MessageMedia media) {
        if (media instanceof TL_plumaMusic.TL_messageMediaPlumaAlbum) {
            return "\uD83D\uDCBF " + LocaleController.getString(R.string.PlumaMusicAlbum) + ": " + ((TL_plumaMusic.TL_messageMediaPlumaAlbum) media).album.title;
        }
        if (media instanceof TL_plumaMusic.TL_messageMediaPlumaPlaylist) {
            return "\uD83C\uDFB6 " + LocaleController.getString(R.string.PlumaMusicPlaylist) + ": " + ((TL_plumaMusic.TL_messageMediaPlumaPlaylist) media).playlist.title;
        }
        final TL_plumaMusic.TL_plumaMusicTrack track = ((TL_plumaMusic.TL_messageMediaPlumaTrack) media).track;
        return "\uD83C\uDFB5 " + track.performer + " — " + track.title;
    }

    // The words of the card, in the language of now: the kind over the name, and the line under it.
    public static void fillCard(MessageObject message) {
        final TLRPC.MessageMedia media = message.messageOwner.media;
        if (media instanceof TL_plumaMusic.TL_messageMediaPlumaAlbum) {
            final TL_plumaMusic.TL_plumaMusicAlbum album = ((TL_plumaMusic.TL_messageMediaPlumaAlbum) media).album;
            media.webpage.site_name = LocaleController.getString(R.string.PlumaMusicAlbum);
            media.webpage.description = PlumaMusicUi.join(album.performer, album.year > 0 ? String.valueOf(album.year) : null);
        } else if (media instanceof TL_plumaMusic.TL_messageMediaPlumaPlaylist) {
            media.webpage.site_name = LocaleController.getString(R.string.PlumaMusicPlaylist);
            media.webpage.description = PlumaMusicUi.tracks(((TL_plumaMusic.TL_messageMediaPlumaPlaylist) media).playlist.tracks_count);
        }
    }
}
