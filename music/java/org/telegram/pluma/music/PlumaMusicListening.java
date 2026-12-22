package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;

// What others listen to now (updatePlumaUserListening, plumaMusic.getListening): a line under the
// name in the chat, a mark in the list of chats, the strip of music in the profile. Who is shown it
// the server decides, by the person's own setting; each state goes out at its time, also when no
// update comes. The app asks for it as it asks for a status, by the edits of ci/patch.py.
public final class PlumaMusicListening {
    private static final PlumaMusicListening[] instances = new PlumaMusicListening[UserConfig.MAX_ACCOUNT_COUNT];

    private static PlumaMusicListening getInstance(int account) {
        final long user = UserConfig.getInstance(account).getClientUserId();
        if (instances[account] == null || instances[account].user != user) {
            instances[account] = new PlumaMusicListening(account, user);
        }
        return instances[account];
    }

    // The server takes so many people at a time, and tells of those who start by itself: they are
    // asked for when they come on the screen, not more often than this.
    private static final int AT_ONCE = 100;
    private static final long ASK_AGAIN_MS = 60 * 1000;
    private static final long GATHER_MS = 300;

    private final int account;
    private final long user;
    private final HashMap<Long, TL_plumaMusic.TL_plumaUserListening> listening = new HashMap<>();
    private final HashMap<Long, Long> askedAt = new HashMap<>();
    private final LinkedHashSet<Long> wanted = new LinkedHashSet<>();

    private PlumaMusicListening(int account, long user) {
        this.account = account;
        this.user = user;
    }

    // --- The state ---

    static void onUpdate(int account, TL_plumaMusic.TL_plumaUserListening state) {
        getInstance(account).set(state);
    }

    private long left(TL_plumaMusic.TL_plumaUserListening state) {
        return state.expires - ConnectionsManager.getInstance(account).getCurrentTimeMillis() / 1000;
    }

    private void set(TL_plumaMusic.TL_plumaUserListening state) {
        final long id = state.user_id;
        final TL_plumaMusic.TL_plumaUserListening before = listening.get(id);
        final long left = left(state);
        if (state.track == null || left <= 0) {
            if (listening.remove(id) != null) {
                changed(id);
            }
            return;
        }
        listening.put(id, state);
        if (before == null || before.track.id != state.track.id) {
            changed(id);
        }
        AndroidUtilities.runOnUIThread(() -> {
            // A later state has its own end.
            if (listening.get(id) == state) {
                listening.remove(id);
                changed(id);
            }
        }, left * 1000);
    }

    private void changed(long id) {
        final NotificationCenter center = NotificationCenter.getInstance(account);
        center.postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_STATUS);
        center.postNotificationName(NotificationCenter.profileMusicUpdated, id);
    }

    private TL_plumaMusic.TL_plumaMusicTrack track(long id) {
        if (id == user) {
            final PlumaMusicFile playing = PlumaMusicPlayer.current();
            return playing != null && playing.message.currentAccount == account && PlumaMusicPlayer.isPlaying() && !PlumaMusicPreview.isTried(playing.message)
                    ? playing.track : null;
        }
        want(id);
        final TL_plumaMusic.TL_plumaUserListening state = listening.get(id);
        return state == null || left(state) <= 0 ? null : state.track;
    }

    private void want(long id) {
        final Long asked = askedAt.get(id);
        final long now = SystemClock.elapsedRealtime();
        if (asked != null && now - asked < ASK_AGAIN_MS) {
            return;
        }
        askedAt.put(id, now);
        if (wanted.isEmpty()) {
            AndroidUtilities.runOnUIThread(this::ask, GATHER_MS);
        }
        wanted.add(id);
    }

    private void ask() {
        final TL_plumaMusic.TL_getListening method = new TL_plumaMusic.TL_getListening();
        final ArrayList<Long> ids = new ArrayList<>();
        for (Long id : new ArrayList<>(wanted)) {
            if (ids.size() == AT_ONCE) {
                break;
            }
            wanted.remove(id);
            final TLRPC.InputUser input = MessagesController.getInstance(account).getInputUser(id);
            if (!(input instanceof TLRPC.TL_inputUserEmpty)) {
                ids.add(id);
                method.id.add(input);
            }
        }
        if (!wanted.isEmpty()) {
            AndroidUtilities.runOnUIThread(this::ask, 2000);
        }
        if (ids.isEmpty() || UserConfig.getInstance(account).getClientUserId() != user) {
            return;
        }
        PlumaMusicApi.send(account, method, (states, error) -> {
            if (states == null) {
                for (Long id : ids) {
                    askedAt.remove(id); // asked for again when they are drawn again
                }
                return;
            }
            for (Object state : states.objects) {
                set((TL_plumaMusic.TL_plumaUserListening) state);
            }
        });
    }

    // --- What the app shows (ci/patch.py) ---

    private static TL_plumaMusic.TL_plumaMusicTrack track(int account, TLRPC.User person) {
        if (person == null || person.bot || person.deleted || UserObject.isService(person.id) || !PlumaMusic.isAvailable(account)) {
            return null;
        }
        return getInstance(account).track(person.id);
    }

    // The mark in the list of chats; not beside the user's own messages to themselves.
    public static boolean isListening(int account, TLRPC.User person) {
        return person != null && person.id != UserConfig.getInstance(account).getClientUserId() && track(account, person) != null;
    }

    // The line under the name in a chat, null when the person's status stands there.
    public static CharSequence line(int account, TLRPC.User person) {
        if (person == null || person.id == UserConfig.getInstance(account).getClientUserId()) {
            return null;
        }
        final TL_plumaMusic.TL_plumaMusicTrack track = track(account, person);
        return track == null ? null : LocaleController.getString(R.string.PlumaMusicListeningTo) + " " + track.performer + " — " + track.title;
    }

    // The music of the strip in a profile: what the person listens to now, or what their profile has.
    public static TLRPC.Document strip(int account, long person, TLRPC.Document saved) {
        final TL_plumaMusic.TL_plumaMusicTrack track = track(account, MessagesController.getInstance(account).getUser(person));
        return track == null ? saved : PlumaMusicMedia.of(track, 0).document;
    }

    // A tap on that strip plays the track here. False: it is the music of the profile.
    public static boolean play(BaseFragment profile, long person) {
        final int account = profile.getCurrentAccount();
        final TL_plumaMusic.TL_plumaMusicTrack track = track(account, MessagesController.getInstance(account).getUser(person));
        if (track == null) {
            return false;
        }
        if (!PlumaMusicPlayer.isCurrent(track.id)) {
            PlumaMusicPlayer.getInstance().play(account, Collections.singletonList(track), 0,
                    LocaleController.getString(R.string.PlumaMusicNowPlaying), null, 0);
        }
        if (PlumaMusicPlayer.current() != null) {
            profile.showDialog(PlumaMusicPlayerSheet.create(profile.getContext(), profile.getResourceProvider()));
        }
        return true;
    }

    // The mark: three bars that move while the music does.
    public static final class Mark extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int height;

        public Mark(int height, int color) {
            this.height = height;
            paint.setColor(color);
        }

        @Override
        public void draw(Canvas canvas) {
            draw(canvas, getBounds().left, getBounds().exactCenterY() + dp(height) / 2f, dp(height), paint);
            invalidateSelf();
        }

        static void draw(Canvas canvas, float x, float bottom, float height, Paint paint) {
            final double time = SystemClock.uptimeMillis() / 1000.0;
            final float width = dpf2(2.33f), gap = dpf2(1.5f);
            for (int i = 0; i < 3; i++) {
                final float bar = Math.max(width, height * (float) (0.35 + 0.65 * Math.abs(Math.sin(time * (2.2 + i * 0.7) + i))));
                final float left = x + i * (width + gap);
                canvas.drawRoundRect(left, bottom - bar, left + width, bottom, width / 2, width / 2, paint);
            }
        }

        @Override
        public int getIntrinsicWidth() {
            return dp(11);
        }

        @Override
        public int getIntrinsicHeight() {
            return dp(height);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    // How much of the line of a name the mark takes, in dp.
    public static final int MARK = 20;
    private static final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Draws the mark beside a name in the list of chats: from x, around the middle y.
    public static void drawMark(Canvas canvas, View cell, float x, float y, Theme.ResourcesProvider resourcesProvider) {
        markPaint.setColor(Theme.getColor(Theme.key_chats_verifiedBackground, resourcesProvider));
        Mark.draw(canvas, x, y + dpf2(5.5f), dp(11), markPaint);
        cell.postInvalidateDelayed(40);
    }
}
