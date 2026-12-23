package org.telegram.pluma.music;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLMethod;
import org.telegram.tgnet.TLObject;

// The section's requests: the methods of TL_plumaMusic sent to the server of the account, answered
// on the UI thread with the result or the server's error, one of the two.
final class PlumaMusicApi {
    // The most items the server gives in one page.
    static final int PAGE = 100;

    private PlumaMusicApi() {
    }

    // The error of an answer that came without one: an answer of another type.
    static final String NO_ANSWER = "NO_ANSWER";

    static <T extends TLObject> int send(int account, TLMethod<T> method, Utilities.Callback2<T, String> done) {
        return ConnectionsManager.getInstance(account).sendRequestTyped(method, AndroidUtilities::runOnUIThread, (result, error) -> {
            if (result != null) {
                done.run(result, null);
                return;
            }
            final String text = error == null || error.text == null ? NO_ANSWER : error.text;
            FileLog.e("pluma music: " + method.getClass().getSimpleName() + " answered " + text);
            done.run(null, text);
        });
    }

    static void cancel(int account, int request) {
        if (request != 0) {
            ConnectionsManager.getInstance(account).cancelRequest(request, true);
        }
    }

    // What the user is told of an error; other is the text of what was not done, for an error the
    // user can do nothing about.
    static CharSequence message(String error, int other) {
        if (PlumaMusicRules.floodWait(error) > 0) {
            return LocaleController.getString(R.string.FloodWait);
        }
        if (PlumaMusicRules.TRACK_UNAVAILABLE.equals(error) || PlumaMusicRules.TRACK_INVALID.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicTrackUnavailable);
        }
        if (PlumaMusicRules.UNAVAILABLE.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicUnavailable);
        }
        if (PlumaMusicRules.PREPARING.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicPreparingLong);
        }
        if (PlumaMusicRules.LINK_INVALID.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicTransferLinkInvalid);
        }
        if (PlumaMusicRules.FILE_INVALID.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicTransferFileInvalid);
        }
        if (PlumaMusicRules.TRANSFERS_TOO_MUCH.equals(error) || PlumaMusicRules.SIGN_IN_TOO_MUCH.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicTransferTooMany);
        }
        if (PlumaMusicRules.SIGN_IN_EMPTY.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicTransferSignInEmpty);
        }
        if (PlumaMusicRules.SIGN_IN_REFUSED.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicTransferSignInRefused);
        }
        if (PlumaMusicRules.SIGN_IN_LIMITED.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicTransferSignInLimited);
        }
        if (PlumaMusicRules.SIGN_IN_PARTIAL.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicTransferSignInPartial);
        }
        if (PlumaMusicRules.SIGN_IN_FAILED.equals(error) || PlumaMusicRules.SIGN_IN_INVALID.equals(error)) {
            return LocaleController.getString(R.string.PlumaMusicTransferSignInFailed);
        }
        return LocaleController.getString(other);
    }
}
