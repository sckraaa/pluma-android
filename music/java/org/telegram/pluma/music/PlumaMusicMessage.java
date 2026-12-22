package org.telegram.pluma.music;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

// Something of the section as a message that is in no chat, as upstream makes for the music of a
// profile (MessagesController.SavedMusicList.toMessageObject): a track of the queue the app's player
// takes, and whatever the window of sending is given (PlumaMusicShare).
final class PlumaMusicMessage extends MessageObject {
    private PlumaMusicMessage(int account, TLRPC.Message message) {
        super(account, message, false, false);
    }

    static PlumaMusicMessage of(int account, TL_plumaMusic.TL_plumaMusicTrack track) {
        return of(account, PlumaMusicMedia.of(track, 0));
    }

    static PlumaMusicMessage of(int account, TLRPC.MessageMedia media) {
        final TLRPC.TL_message message = new TLRPC.TL_message();
        final long me = UserConfig.getInstance(account).getClientUserId();
        message.id = SharedConfig.getLastLocalId();
        message.peer_id = MessagesController.getInstance(account).getPeer(me);
        message.from_id = MessagesController.getInstance(account).getPeer(me);
        // The file is the section's: the player does not offer to save it.
        message.noforwards = true;
        message.message = "";
        message.media = media;
        return new PlumaMusicMessage(account, message);
    }

    TL_plumaMusic.TL_plumaMusicTrack track() {
        return ((TL_plumaMusic.TL_messageMediaPlumaTrack) messageOwner.media).track;
    }
}
