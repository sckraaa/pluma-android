package org.telegram.pluma.music;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;

// The file of a track in a message the app's player can take: one of the section's queue
// (PlumaMusicMessage) or one of a chat. The message's document stands in for it until the server
// gives the file (plumaMusic.getTrackFile), which PlumaMusicPlayer asks for when its turn comes.
final class PlumaMusicFile {
    final MessageObject message;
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

    // The clip of the track plays in the place of its sound (PlumaMusicClip): the message has the
    // clip's document then, and sound keeps the other.
    boolean watched;
    private TLRPC.Document sound;

    private PlumaMusicFile(MessageObject message, TL_plumaMusic.TL_plumaMusicTrack track) {
        this.message = message;
        this.track = track;
    }

    // The files the server has given since the app started, by account and track: the same track of
    // another message does not ask again. One whose reference has expired is renewed as any.
    @SuppressWarnings("unchecked")
    private static final HashMap<Long, TLRPC.Document>[] given = new HashMap[UserConfig.MAX_ACCOUNT_COUNT];

    // Null for a message that is no track.
    static PlumaMusicFile of(MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return null;
        }
        if (message.plumaMusic instanceof PlumaMusicFile) {
            return (PlumaMusicFile) message.plumaMusic;
        }
        if (!(message.messageOwner.media instanceof TL_plumaMusic.TL_messageMediaPlumaTrack)) {
            return null;
        }
        final PlumaMusicFile file = new PlumaMusicFile(message, ((TL_plumaMusic.TL_messageMediaPlumaTrack) message.messageOwner.media).track);
        message.plumaMusic = file;
        final TLRPC.Document document = given[message.currentAccount] == null ? null : given[message.currentAccount].get(file.track.id);
        if (document != null) {
            file.setDocument(document);
        }
        return file;
    }

    TLRPC.Document getDocument() {
        return message.getDocument();
    }

    // The server's file takes the place of the stand-in, or of the file before it.
    void setDocument(TLRPC.Document document) {
        if (given[message.currentAccount] == null) {
            given[message.currentAccount] = new HashMap<>();
        }
        given[message.currentAccount].put(track.id, document);
        ready = true;
        if (watched) {
            sound = document;
        } else {
            put(document);
        }
    }

    private void put(TLRPC.Document document) {
        message.messageOwner.media.document = document;
        message.attributeDuration = 0;
        message.checkMediaExistance();
    }

    // The clip takes the place of the sound; null brings the sound back.
    void watch(TLRPC.Document clip) {
        if (clip != null) {
            if (!watched) {
                sound = message.messageOwner.media.document;
            }
            watched = true;
            put(clip);
        } else if (watched) {
            watched = false;
            put(sound);
            sound = null;
        }
    }

    // Another user may sign in at the account's place: the files were given to this one.
    static void forget(int account) {
        given[account] = null;
    }
}
