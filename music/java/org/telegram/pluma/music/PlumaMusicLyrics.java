package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.HashMap;

// The words of the track in the player: large lines that follow the music, the one that is sung
// bright and the others dim, and a tap on a line goes to it. Words without times stand as a text.
@SuppressLint("ViewConstructor")
final class PlumaMusicLyrics extends FrameLayout {
    // What the server has answered, by account and track, while the app runs.
    @SuppressWarnings("unchecked")
    private static final HashMap<Long, TL_plumaMusic.TL_lyrics>[] known = new HashMap[UserConfig.MAX_ACCOUNT_COUNT];
    // The list goes back to the music some time after a finger has moved it.
    private static final long BACK_MS = 4000;

    private final int ink;
    private final RecyclerListView list;
    private final LinearLayoutManager manager;
    private final TextView message, retry;
    private final RadialProgressView progress;
    private final Adapter adapter = new Adapter();
    private int account;
    private long track;
    private int request;
    private ArrayList<TL_plumaMusic.TL_plumaMusicLyricsLine> lines = new ArrayList<>();
    private int[] times = new int[0];
    private boolean synced;
    private int line = -1;
    private long touchedAt;
    // A clip is another recording: the times of the song are not its own.
    private boolean follows = true;

    PlumaMusicLyrics(Context context, int ink) {
        super(context);
        this.ink = ink;
        list = new RecyclerListView(context) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                touchedAt = SystemClock.elapsedRealtime();
                return super.dispatchTouchEvent(event);
            }
        };
        manager = new LinearLayoutManager(context);
        list.setLayoutManager(manager);
        list.setAdapter(adapter);
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        list.setSelectorDrawableColor(0);
        list.setItemAnimator(null);
        list.setOnItemClickListener((view, position) -> {
            if (synced && follows && position < times.length && times[position] >= 0) {
                final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
                if (playing != null && MediaController.getInstance().seekToProgressMs(playing, times[position])) {
                    touchedAt = 0;
                    PlumaMusicUi.tick();
                    if (MediaController.getInstance().isMessagePaused()) {
                        MediaController.getInstance().playMessage(playing);
                    }
                    follow(times[position], true);
                    scroll(position, true); // at once, and not with the next line
                }
            }
        });
        addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        progress = new RadialProgressView(context);
        progress.setSize(dp(32));
        progress.setProgressColor(ink);
        addView(progress, LayoutHelper.createFrame(48, 48, Gravity.CENTER));
        message = PlumaMusicUi.textView(context, 17, true, 3);
        message.setGravity(Gravity.CENTER);
        message.setTextColor(Theme.multAlpha(ink, 0.6f));
        addView(message, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 40, 0, 40, 0));
        retry = PlumaMusicUi.textView(context, 15, true, 1);
        retry.setGravity(Gravity.CENTER);
        retry.setText(LocaleController.getString(R.string.PlumaMusicRetry));
        retry.setTextColor(ink);
        retry.setPadding(dp(20), 0, dp(20), 0);
        retry.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(18), Theme.multAlpha(ink, 0.14f), Theme.multAlpha(ink, 0.25f)));
        retry.setOnClickListener(v -> load());
        addView(retry, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 36, Gravity.CENTER, 0, 64, 0, 0));
        state(true, null, false);
    }

    private final PlumaMusicUi.EdgeFade edges = new PlumaMusicUi.EdgeFade();
    private boolean touched;

    // The finger on the list is the list's: PlumaMusicPlayerSheet would close under it.
    boolean keepsTouch() {
        return touched && list.canScrollVertically(-1);
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        final int action = event.getActionMasked();
        touched = action != android.view.MotionEvent.ACTION_UP && action != android.view.MotionEvent.ACTION_CANCEL;
        return super.dispatchTouchEvent(event);
    }

    @Override
    protected void dispatchDraw(android.graphics.Canvas canvas) {
        edges.draw(this, canvas, dp(28), dp(56), () -> super.dispatchDraw(canvas));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        super.onSizeChanged(w, h, oldWidth, oldHeight);
        list.setPadding(0, dp(24), 0, Math.max(dp(60), h * 6 / 10));
    }

    void set(int account, TL_plumaMusic.TL_plumaMusicTrack track) {
        if (this.track == track.id && this.account == account) {
            return;
        }
        this.account = account;
        this.track = track.id;
        load();
    }

    void setFollows(boolean follows) {
        if (this.follows != follows) {
            this.follows = follows;
            line = -1;
            repaint(true);
        }
    }

    private void state(boolean loading, CharSequence text, boolean again) {
        progress.setVisibility(loading ? VISIBLE : GONE);
        message.setVisibility(text == null ? GONE : VISIBLE);
        message.setText(text);
        retry.setVisibility(again ? VISIBLE : GONE);
        list.setVisibility(loading || text != null ? INVISIBLE : VISIBLE);
    }

    private void load() {
        PlumaMusicApi.cancel(account, request);
        request = 0;
        line = -1;
        final TL_plumaMusic.TL_lyrics ready = known[account] == null ? null : known[account].get(track);
        if (ready != null) {
            show(ready);
            return;
        }
        // The words of a downloaded track are on the device with it. The server may have better ones
        // since; they take the place of these when it answers.
        final long asked = track;
        final TL_plumaMusic.TL_lyrics kept = PlumaMusicDownloads.getInstance(account).lyricsOf(asked);
        if (kept != null) {
            show(kept);
        } else {
            state(true, null, false);
        }
        final TL_plumaMusic.TL_getLyrics method = new TL_plumaMusic.TL_getLyrics();
        method.track_id = asked;
        request = PlumaMusicApi.send(account, method, (lyrics, error) -> {
            if (asked != track) {
                return;
            }
            request = 0;
            if (lyrics == null && kept != null) {
                return;
            }
            if (lyrics == null) {
                state(false, PlumaMusicApi.message(error, R.string.PlumaMusicLoadFailed), true);
                return;
            }
            if (known[account] == null) {
                known[account] = new HashMap<>();
            }
            known[account].put(asked, lyrics);
            PlumaMusicDownloads.getInstance(account).keepLyrics(asked, lyrics);
            if (kept == null || !same(kept, lyrics)) {
                show(lyrics);
            }
        });
    }

    private static boolean same(TL_plumaMusic.TL_lyrics one, TL_plumaMusic.TL_lyrics other) {
        if (one.synced != other.synced || one.lines.size() != other.lines.size()) {
            return false;
        }
        for (int i = 0; i < one.lines.size(); i++) {
            if (one.lines.get(i).time_ms != other.lines.get(i).time_ms || !one.lines.get(i).text.equals(other.lines.get(i).text)) {
                return false;
            }
        }
        return true;
    }

    private void show(TL_plumaMusic.TL_lyrics lyrics) {
        line = -1;
        lines = lyrics.lines;
        synced = lyrics.synced;
        times = new int[lines.size()];
        for (int i = 0; i < times.length; i++) {
            times[i] = synced && (lines.get(i).flags & org.telegram.tgnet.TLObject.FLAG_0) != 0 ? lines.get(i).time_ms : -1;
        }
        adapter.notifyDataSetChanged();
        manager.scrollToPositionWithOffset(0, 0);
        state(false, lines.isEmpty() ? LocaleController.getString(R.string.PlumaMusicNoLyrics) : null, false);
        final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
        if (playing != null) {
            follow(MediaController.getInstance().getProgressMs(playing), false);
        }
    }

    // The music is at this moment.
    void follow(long now, boolean animated) {
        if (!synced || !follows || lines.isEmpty()) {
            return;
        }
        final int at = PlumaMusicRules.lineAt(times, now);
        if (at == line) {
            return;
        }
        line = at;
        repaint(animated);
        if (SystemClock.elapsedRealtime() - touchedAt >= BACK_MS) {
            scroll(Math.max(0, at), animated);
        }
    }

    private void repaint(boolean animated) {
        for (int i = 0; i < list.getChildCount(); i++) {
            final View child = list.getChildAt(i);
            paint((TextView) child, list.getChildAdapterPosition(child), animated);
        }
    }

    private void scroll(int target, boolean animated) {
        final int offset = getHeight() / 4;
        if (animated && getHeight() > 0) {
            final LinearSmoothScroller scroller = new LinearSmoothScroller(getContext()) {
                @Override
                protected int getVerticalSnapPreference() {
                    return SNAP_TO_START;
                }

                @Override
                public int calculateDtToFit(int viewStart, int viewEnd, int boxStart, int boxEnd, int snapPreference) {
                    return super.calculateDtToFit(viewStart, viewEnd, boxStart + offset, boxEnd, snapPreference);
                }

                @Override
                protected int calculateTimeForScrolling(int dx) {
                    return Math.max(320, super.calculateTimeForScrolling(dx) * 4);
                }
            };
            scroller.setTargetPosition(target);
            manager.startSmoothScroll(scroller);
        } else {
            manager.scrollToPositionWithOffset(target, offset);
        }
    }

    private void paint(TextView view, int position, boolean animated) {
        final boolean plain = !synced || !follows;
        final float alpha = plain ? 0.9f : position == line ? 1 : 0.32f;
        view.setTextColor(ink);
        view.animate().cancel();
        view.setPivotX(LocaleController.isRTL ? view.getWidth() : 0);
        view.setPivotY(view.getHeight() / 2f);
        final float scale = plain || position == line ? 1 : 0.96f;
        if (animated) {
            view.animate().alpha(alpha).scaleX(scale).scaleY(scale).setDuration(320).start();
        } else {
            view.setAlpha(alpha);
            view.setScaleX(scale);
            view.setScaleY(scale);
        }
    }

    private final class Adapter extends RecyclerListView.SelectionAdapter {
        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return synced;
        }

        @Override
        public int getItemCount() {
            return lines.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final TextView view = PlumaMusicUi.textView(parent.getContext(), 28, true, Integer.MAX_VALUE);
            view.setEllipsize(null);
            view.setPadding(dp(28), dp(10), dp(28), dp(10));
            view.setLayoutParams(new RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            final TextView view = (TextView) holder.itemView;
            view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, synced ? 28 : 19);
            final String text = lines.get(position).text;
            view.setText(text.isEmpty() ? "♪" : text);
            paint(view, position, false);
        }
    }
}
