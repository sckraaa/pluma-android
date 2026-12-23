package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ShareAlert;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// Sending the section's things to chats: the app's own window of sharing, with the line of the
// timecode for a track, and what the app's sender does with them.
public final class PlumaMusicShare {
    private PlumaMusicShare() {
    }

    // Opens the window for a track, an album or a playlist of the section. shown is the fragment
    // under it, null over the player; notices is where the user is told that it is sent, over what
    // is on the screen. It sends for the selected account, whoever the player plays for.
    static void open(Context context, BaseFragment shown, Utilities.Callback0Return<BulletinFactory> notices, PlumaMusicItem item, Theme.ResourcesProvider resourcesProvider) {
        final TLRPC.MessageMedia media = PlumaMusicMedia.of(item, 0);
        if (media == null) {
            return;
        }
        final int account = UserConfig.selectedAccount;
        final ShareAlert alert = new ShareAlert(context, null, new ArrayList<>(Collections.singletonList(PlumaMusicMessage.of(account, media))),
                null, null, false, null, null, false, false, false, null, resourcesProvider) {
            @Override
            protected void onSend(androidx.collection.LongSparseArray<TLRPC.Dialog> dids, int count, TLRPC.TL_forumTopic topic, boolean showToast) {
                if (showToast) {
                    sent(notices.run(), account, dids);
                }
            }
        };
        if (shown != null) {
            shown.showDialog(alert);
        } else {
            alert.show();
        }
    }

    static void sent(BulletinFactory notices, int account, androidx.collection.LongSparseArray<TLRPC.Dialog> chats) {
        final ArrayList<String> names = new ArrayList<>();
        for (int i = 0; i < chats.size(); i++) {
            names.add(DialogObject.getName(account, chats.valueAt(i).id));
        }
        final long first = chats.valueAt(0).id;
        final String text = chats.size() == 1 && first == UserConfig.getInstance(account).getClientUserId() ? LocaleController.getString(R.string.FwdMessageToSavedMessages)
                : LocaleController.formatString(first > 0 ? R.string.FwdMessageToUser : R.string.FwdMessageToGroup, String.join(", ", names));
        PlumaMusicUi.done();
        final Bulletin notice = notices.createSimpleBulletin(R.raw.forward, AndroidUtilities.replaceTags(text));
        // The window of sharing is still there and hides what is told when it goes.
        notice.hideAfterBottomSheet = false;
        notice.show();
    }

    // --- What the app asks (ci/patch.py) ---

    // The line of the timecode for what the window shares: one track, of the section or of a chat.
    // It starts at the message's own timecode, or where the track is now if it plays.
    public static PlumaMusicTimecode timecode(Context context, List<MessageObject> messages, Theme.ResourcesProvider resourcesProvider) {
        if (messages == null || messages.size() != 1 || !PlumaMusicMedia.isTrack(messages.get(0))) {
            return null;
        }
        final MessageObject message = messages.get(0);
        final TL_plumaMusic.TL_plumaMusicTrack track = ((TL_plumaMusic.TL_messageMediaPlumaTrack) message.messageOwner.media).track;
        if (track.duration <= 1) {
            return null; // the catalog does not know its length: there is no line to choose on
        }
        final int own = PlumaMusicMedia.startOf(message);
        final PlumaMusicTimecode view = new PlumaMusicTimecode(context, resourcesProvider, track, own > 0 ? own : now(track), own > 0,
                new PlumaMusicPreview(message.currentAccount), () -> {
        });
        view.setPadding(dp(16), dp(2), dp(16), 0);
        return view;
    }

    // Where a track is in the player, 0 for one that is not in it.
    static int now(TL_plumaMusic.TL_plumaMusicTrack track) {
        final PlumaMusicFile playing = PlumaMusicPlayer.current();
        return playing != null && playing.track.id == track.id && !PlumaMusicPlayer.isWaiting()
                ? Math.min(playing.message.audioProgressSec, Math.max(0, track.duration - 1)) : 0;
    }

    // Messages of the section, which are in no chat to be forwarded from, are sent anew. Null: the
    // messages are of a chat. Otherwise the answer of SendMessagesHelper.sendMessage: 0 is sent, 19
    // and 20 that music is not allowed there.
    public static Integer send(int account, List<MessageObject> messages, long peer, boolean notify, MessageObject topic, int timecode, long payStars,
                               long monoForumPeer) {
        if (messages.isEmpty() || !(messages.get(0) instanceof PlumaMusicMessage)) {
            return null;
        }
        final int refused = refusal(account, peer);
        if (refused != 0) {
            return refused;
        }
        for (MessageObject message : messages) {
            final TLRPC.MessageMedia media = PlumaMusicMedia.forwarded(message.messageOwner.media, timecode);
            final SendMessagesHelper.SendMessageParams params = params(media, peer, topic, topic, notify, 0, 0);
            params.payStars = payStars;
            params.monoForumPeer = monoForumPeer;
            SendMessagesHelper.getInstance(account).sendMessage(params);
        }
        return 0;
    }

    static SendMessagesHelper.SendMessageParams params(TLRPC.MessageMedia media, long peer, MessageObject reply, MessageObject topic, boolean notify, int scheduleDate, int repeat) {
        return SendMessagesHelper.SendMessageParams.of(media, peer, reply, topic, null, null, notify, scheduleDate, repeat);
    }

    // Music goes by the right to send music files, and to no secret chat.
    private static int refusal(int account, long peer) {
        if (DialogObject.isEncryptedDialog(peer)) {
            return 20;
        }
        if (!DialogObject.isChatDialog(peer)) {
            return 0;
        }
        final TLRPC.Chat chat = MessagesController.getInstance(account).getChat(-peer);
        return ChatObject.canSendMusic(chat) ? 0 : ChatObject.isActionBannedByDefault(chat, ChatObject.ACTION_SEND_MUSIC) ? 19 : 20;
    }
}
