package org.telegram.pluma.music;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;

// A track of the section as the app's player takes it: a message that is in no chat, as upstream
// makes for the music of a profile (MessagesController.SavedMusicList.toMessageObject). Its document
// stands for the track with the names and the length of the catalog until the server gives the file
// (plumaMusic.getTrackFile): PlumaMusicPlayer asks for it when the track's turn comes.
final class PlumaMusicMessage extends MessageObject {
    final TL_plumaMusic.TL_plumaMusicTrack track;

    // The document is the server's: the track can be read.
    boolean ready;
    // Where to start, in seconds, the first time it plays.
    int startAt;

    // The request for the file (PlumaMusicPlayer), while it is out.
    interface Waiter {
        void run(TLRPC.Document document, String error);
    }
    final ArrayList<Waiter> waiters = new ArrayList<>();
    int attempts;
    long askedAt;
    boolean playWhenReady;
    boolean renewing;

    private PlumaMusicMessage(int account, TLRPC.Message message, TL_plumaMusic.TL_plumaMusicTrack track) {
        super(account, message, false, false);
        this.track = track;
    }

    static PlumaMusicMessage of(int account, TL_plumaMusic.TL_plumaMusicTrack track) {
        final TLRPC.TL_message message = new TLRPC.TL_message();
        final long me = UserConfig.getInstance(account).getClientUserId();
        message.id = SharedConfig.getLastLocalId();
        message.peer_id = MessagesController.getInstance(account).getPeer(me);
        message.from_id = MessagesController.getInstance(account).getPeer(me);
        // The file is the section's: the player offers neither to forward nor to save it.
        message.noforwards = true;
        message.media = new TLRPC.TL_messageMediaDocument();
        message.media.document = placeholder(track);
        return new PlumaMusicMessage(account, message, track);
    }

    private static TLRPC.Document placeholder(TL_plumaMusic.TL_plumaMusicTrack track) {
        final TLRPC.TL_document document = new TLRPC.TL_document();
        document.id = -track.id; // no document of the server has it; it is never asked for
        document.file_reference = new byte[0];
        document.mime_type = "audio/mp4";
        final TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
        audio.title = track.title;
        audio.performer = track.performer;
        audio.duration = track.duration;
        document.attributes.add(audio);
        return document;
    }

    // The server's file takes the place of the stand-in, or of the file before it.
    void setDocument(TLRPC.Document document) {
        messageOwner.media.document = document;
        attributeDuration = 0;
        ready = true;
        checkMediaExistance();
    }
}
