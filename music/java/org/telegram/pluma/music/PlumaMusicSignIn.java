package org.telegram.pluma.music;

import android.content.Context;
import android.net.Uri;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.support.customtabs.CustomTabsIntent;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LaunchActivity;

// The sign-in to another music service, which gives the server the person's whole library once. The
// page of the service opens in the browser of the system: the services do not let their sign-in into
// an app's own view, and nobody but the browser sees the password. The page comes back to the app
// with a ticket (plm://musicsignin); shown by the one who began the sign-in, it lets the server read.
public final class PlumaMusicSignIn {
    private static final String PAGE = "https://oauth.sckra.dev/music/start/";
    private static final String SCHEME = "plm", BACK = "musicsignin";
    // How often the server is asked whether it has read the library.
    private static final long EVERY = 3000;

    // What the screen of the transfers shows of it.
    interface Listener {
        // The library is being read, or no longer is.
        void onSignInChanged();

        // The server is done; error is null when it gave everything.
        void onSignInDone(String error);
    }

    // The sign-in of an account: one at a time, the latest.
    private static int account = -1;
    private static String id;
    private static boolean reading;
    private static Listener listener;
    // What it ended with while no screen was there to tell of it.
    private static String untold;

    private PlumaMusicSignIn() {
    }

    static void listen(int of, Listener value) {
        listener = value;
        if (untold != null && of == account) {
            final String error = untold;
            untold = null;
            value.onSignInDone(error);
        }
    }

    static void forget(Listener value) {
        if (listener == value) {
            listener = null;
        }
    }

    static boolean isReading(int of) {
        return reading && of == account;
    }

    // Opens the page of the service; done gets the error, or null when the browser is open.
    static void start(int of, Context context, String service, Utilities.Callback<String> done) {
        final TL_plumaMusic.TL_startSignIn method = new TL_plumaMusic.TL_startSignIn();
        method.service = service;
        PlumaMusicApi.send(of, method, (signIn, error) -> {
            if (signIn == null) {
                done.run(error);
                return;
            }
            try {
                new CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(PAGE + Uri.encode(signIn.id)));
            } catch (Exception e) { // no browser at all
                FileLog.e(e);
                done.run(PlumaMusicApi.NO_ANSWER);
                return;
            }
            account = of;
            id = signIn.id;
            reading = false;
            untold = null;
            done.run(null);
        });
    }

    // The link the app was opened by, or null when it was the way back from the page of a service.
    public static Uri take(Uri link) {
        if (link == null || !SCHEME.equals(link.getScheme()) || !BACK.equals(link.getHost())) {
            return link;
        }
        final String of = link.getQueryParameter("id"), ticket = link.getQueryParameter("ticket");
        // Without them the person refused, and the page has said so. The app may have been closed
        // while the browser was in front: then the sign-in is of the account it opens with.
        final int by = of != null && of.equals(id) ? account : UserConfig.selectedAccount;
        if (of != null && ticket != null && UserConfig.getInstance(by).isClientActivated()) {
            AndroidUtilities.runOnUIThread(() -> finish(by, of, ticket));
        }
        return null;
    }

    private static void finish(int by, String of, String ticket) {
        account = by;
        id = of;
        reading = true;
        untold = null;
        final BaseFragment last = LaunchActivity.getSafeLastFragment();
        if (last != null && !(last instanceof PlumaMusicTransferActivity) && by == UserConfig.selectedAccount) {
            last.presentFragment(new PlumaMusicTransferActivity());
        }
        changed();
        final TL_plumaMusic.TL_finishSignIn method = new TL_plumaMusic.TL_finishSignIn();
        method.id = of;
        method.ticket = ticket;
        PlumaMusicApi.send(by, method, (signIn, error) -> answered(of, signIn, error));
    }

    private static void ask(String of) {
        if (!reading || !of.equals(id)) {
            return;
        }
        final TL_plumaMusic.TL_getSignIn method = new TL_plumaMusic.TL_getSignIn();
        method.id = of;
        PlumaMusicApi.send(account, method, (signIn, error) -> {
            if (signIn == null && !PlumaMusicRules.SIGN_IN_INVALID.equals(error)) {
                AndroidUtilities.runOnUIThread(() -> ask(of), EVERY); // no network, or too often
            } else {
                answered(of, signIn, error);
            }
        });
    }

    private static void answered(String of, TL_plumaMusic.TL_plumaMusicSignIn signIn, String error) {
        if (!of.equals(id)) {
            return; // another one was begun
        }
        if (signIn != null && !signIn.done) {
            AndroidUtilities.runOnUIThread(() -> ask(of), EVERY);
            return;
        }
        reading = false;
        id = null;
        PlumaMusicLibrary.getInstance(account).edited();
        changed();
        final String result = signIn == null ? PlumaMusicRules.SIGN_IN_FAILED : signIn.error;
        if (listener != null) {
            listener.onSignInDone(result);
        } else {
            untold = result;
        }
    }

    private static void changed() {
        if (listener != null) {
            listener.onSignInChanged();
        }
    }
}
