package org.telegram.pluma.music;

import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;

// The entry of the Music section (ADR 0077 of the Pluma server): what the app asks to know whether
// there is one, and what it opens. The section takes the place of News among the app's tabs, and
// that of Contacts with it (MainTabsActivity, by the edits of ci/patch.py).
public final class PlumaMusic {
    private PlumaMusic() {
    }

    // The section is shown when this build speaks its schema and the server says so in its app
    // config: without the first the server answers none of its methods.
    public static boolean isAvailable(int account) {
        return PlumaMusicSchema.CAPABILITY > 0 && MessagesController.getInstance(account).config.plumaMusic.get();
    }

    // The section's first screen, a page of the app's tabs.
    public static PlumaMusicActivity createScreen() {
        return new PlumaMusicActivity();
    }

    // An update of the section, on the UI thread. What others listen to (updatePlumaUserListening)
    // is shown by a later task (154); a better file of a track (updatePlumaMusicTrack) comes with
    // the copies kept on the server, which this version of the server does not make.
    public static void onUpdate(int account, TLRPC.Update update) {
        if (update instanceof TL_plumaMusic.TL_updatePlumaMusicLibrary) {
            PlumaMusicLibrary.getInstance(account).onUpdate();
        }
    }
}
