package org.telegram.pluma.music;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ShareAlert;

import java.util.ArrayList;
import java.util.Collections;

// What a chat does with the section's messages (ChatActivity, by the edits of ci/patch.py): the
// button of a card, the lines of the menu, forwarding one track with its timecode.
public final class PlumaMusicChat {
    // The kind of the card's button (ChatMessageCell.drawInstantViewType) and the lines of the menu,
    // of numbers upstream does not use.
    public static final int OPEN = 1100;
    public static final int LIBRARY = 1101, PLAYLIST = 1102, DOWNLOAD = 1103;

    private PlumaMusicChat() {
    }

    public static String openText() {
        return LocaleController.getString(R.string.PlumaMusicOpen).toUpperCase(LocaleController.getInstance().getCurrentLocale());
    }

    public static void open(BaseFragment fragment, MessageObject message) {
        final PlumaMusicItem item = message == null ? null : PlumaMusicMedia.item(message.messageOwner.media);
        if (item != null) {
            fragment.presentFragment(new PlumaMusicCollectionActivity(item));
        }
    }

    // The menu of a message: the file of a track is the section's, not one to save or to give to other
    // apps, and what the section does with a track comes before "Forward".
    public static void menu(int account, MessageObject message, ArrayList<CharSequence> items, ArrayList<Integer> options, ArrayList<Integer> icons,
                            int save, int share, int link, int forward) {
        if (!PlumaMusicMedia.isMusic(message)) {
            return;
        }
        for (int i = options.size() - 1; i >= 0; i--) {
            if (options.get(i) == save || options.get(i) == share) {
                options.remove(i);
                items.remove(i);
                icons.remove(i);
            }
        }
        if (!PlumaMusicMedia.isTrack(message) || message.isSending() || message.isSendError()) {
            return;
        }
        final TL_plumaMusic.TL_plumaMusicTrack track = track(message);
        final int before = options.indexOf(forward);
        int at = before < 0 ? Math.max(0, options.indexOf(link) + 1) : before;
        final boolean saved = PlumaMusicLibrary.getInstance(account).hasTrack(track.id);
        at = add(items, options, icons, at, LIBRARY, saved ? R.string.PlumaMusicRemoveFromLibrary : R.string.PlumaMusicAddToLibrary,
                saved ? R.drawable.media_like_active : R.drawable.msg_input_like);
        at = add(items, options, icons, at, PLAYLIST, R.string.PlumaMusicAddToPlaylist, R.drawable.msg_add);
        final PlumaMusicDownloads.State state = PlumaMusicDownloads.getInstance(account).stateOf(Collections.singletonList(track));
        final boolean done = state == PlumaMusicDownloads.State.DONE, loading = state == PlumaMusicDownloads.State.LOADING;
        add(items, options, icons, at, DOWNLOAD, done ? R.string.PlumaMusicRemoveDownload : loading ? R.string.AccActionCancelDownload : R.string.PlumaMusicDownload,
                done ? R.drawable.msg_delete : loading ? R.drawable.msg_cancel : R.drawable.msg_download);
    }

    private static int add(ArrayList<CharSequence> items, ArrayList<Integer> options, ArrayList<Integer> icons, int at, int option, int text, int icon) {
        items.add(at, LocaleController.getString(text));
        options.add(at, option);
        icons.add(at, icon);
        return at + 1;
    }

    private static TL_plumaMusic.TL_plumaMusicTrack track(MessageObject message) {
        return ((TL_plumaMusic.TL_messageMediaPlumaTrack) message.messageOwner.media).track;
    }

    public static void run(BaseFragment fragment, MessageObject message, int option) {
        if (!PlumaMusicMedia.isTrack(message)) {
            return;
        }
        final TL_plumaMusic.TL_plumaMusicTrack track = track(message);
        final PlumaMusicActions actions = new PlumaMusicActions(fragment);
        final int account = fragment.getCurrentAccount();
        switch (option) {
            case LIBRARY:
                actions.saveTrack(track, !PlumaMusicLibrary.getInstance(account).hasTrack(track.id));
                break;
            case PLAYLIST:
                actions.addToPlaylist(Collections.singletonList(track));
                break;
            case DOWNLOAD: {
                final PlumaMusicDownloads downloads = PlumaMusicDownloads.getInstance(account);
                final PlumaMusicDownloads.State state = downloads.stateOf(Collections.singletonList(track));
                if (state == PlumaMusicDownloads.State.DONE || state == PlumaMusicDownloads.State.LOADING) {
                    downloads.remove(Collections.singletonList(track));
                } else {
                    actions.download(Collections.singletonList(track), null);
                }
                break;
            }
            default:
        }
    }

    // One track is forwarded by the window of sharing, which has the line of its timecode. False:
    // the message is not a track.
    public static boolean forward(ChatActivity chat, MessageObject message, Theme.ResourcesProvider resourcesProvider) {
        if (!PlumaMusicMedia.isTrack(message)) {
            return false;
        }
        chat.showDialog(new ShareAlert(chat.getContext(), chat, new ArrayList<>(Collections.singletonList(message)), null, null, false, null, null,
                false, false, false, null, resourcesProvider) {
            @Override
            protected void onSend(androidx.collection.LongSparseArray<TLRPC.Dialog> dids, int count, TLRPC.TL_forumTopic topic, boolean showToast) {
                if (showToast) {
                    PlumaMusicShare.sent(org.telegram.ui.Components.BulletinFactory.of(chat), chat.getCurrentAccount(), dids);
                }
            }
        });
        return true;
    }
}
