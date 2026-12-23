package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Collections;

// What plays next, in the player: the tracks after the current one in the order they come, moved by
// a handle and taken out by a swipe, and the switches of shuffling, repeating and the music that
// goes on by itself. The queue is the app's own: of the section, or of a chat.
@SuppressLint("ViewConstructor")
final class PlumaMusicNext extends LinearLayout {
    private final int ink, inverse;
    private final TextView from;
    private final ImageView shuffle, repeat, endless;
    private final PlumaMusicGlyph endlessGlyph;
    private final RecyclerListView list;
    private final Adapter adapter = new Adapter();
    private final ItemTouchHelper touch;
    private ArrayList<MessageObject> next = new ArrayList<>();
    // The same as the player had it when it was taken.
    private ArrayList<MessageObject> taken = new ArrayList<>();
    private boolean dragging, touched;

    PlumaMusicNext(Context context, int ink, int inverse) {
        super(context);
        this.ink = ink;
        this.inverse = inverse;
        setOrientation(VERTICAL);
        final LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        final LinearLayout names = new LinearLayout(context);
        names.setOrientation(VERTICAL);
        final TextView title = PlumaMusicUi.textView(context, 20, true, 1);
        title.setText(LocaleController.getString(R.string.PlumaMusicUpNext));
        title.setTextColor(ink);
        names.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        from = PlumaMusicUi.textView(context, 13, false, 1);
        from.setTextColor(Theme.multAlpha(ink, 0.6f));
        names.addView(from, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        shuffle = toggle(context, R.string.PlumaMusicShuffle, v -> {
            if (PlumaMusicPlayer.queue() != null) {
                PlumaMusicPlayer.queue().reshuffled();
            }
            MediaController.getInstance().setPlaybackOrderType(SharedConfig.shuffleMusic ? 0 : 2);
            update();
        });
        shuffle.setImageResource(R.drawable.player_new_shuffle);
        repeat = toggle(context, R.string.PlumaMusicRepeat, v -> {
            SharedConfig.setRepeatMode((SharedConfig.repeatMode + 1) % 3);
            update();
        });
        endless = toggle(context, R.string.PlumaMusicAutoplay, v -> {
            PlumaMusicQueue.setEndless(!PlumaMusicQueue.isEndless());
            update();
        });
        endlessGlyph = new PlumaMusicGlyph(PlumaMusicGlyph.Kind.ENDLESS, 24, ink);
        endless.setImageDrawable(endlessGlyph);
        final View[] parts = LocaleController.isRTL ? new View[]{endless, repeat, shuffle, names} : new View[]{names, shuffle, repeat, endless};
        for (View part : parts) {
            head.addView(part, part == names ? LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f) : LayoutHelper.createLinear(44, 34, 4, 0, 4, 0));
        }
        addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56, 28, 4, 24, 4));

        list = new RecyclerListView(context) {
            private final PlumaMusicUi.EdgeFade edges = new PlumaMusicUi.EdgeFade();

            @Override
            public void draw(Canvas canvas) {
                edges.draw(this, canvas, canScrollVertically(-1) ? dp(20) : 0, dp(44), () -> super.draw(canvas));
            }
        };
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setAdapter(adapter);
        list.setVerticalScrollBarEnabled(false);
        list.setSelectorDrawableColor(Theme.multAlpha(ink, 0.08f));
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, dp(24));
        list.setOnItemClickListener((view, position) -> {
            if (position < next.size()) {
                PlumaMusicPlayer.playNow(next.get(position));
            }
        });
        touch = new ItemTouchHelper(new Moves());
        touch.attachToRecyclerView(list);
        addView(list, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
        update();
    }

    private ImageView toggle(Context context, int description, OnClickListener onClick) {
        final ImageView view = new ImageView(context);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setContentDescription(LocaleController.getString(description));
        view.setOnClickListener(onClick);
        return view;
    }

    private void paint(ImageView view, boolean on) {
        view.setSelected(on);
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(10), Theme.multAlpha(ink, on ? 0.9f : 0.14f), Theme.multAlpha(ink, 0.3f)));
        if (view == endless) {
            endlessGlyph.setColor(on ? inverse : ink);
        } else {
            PlumaMusicUi.tint(view, on ? inverse : ink);
        }
    }

    void update() {
        if (dragging) {
            return;
        }
        final boolean section = PlumaMusicPlayer.queue() != null;
        from.setText(PlumaMusicPlayer.source());
        from.setVisibility(from.length() == 0 ? GONE : VISIBLE);
        repeat.setImageResource(SharedConfig.repeatMode == 2 ? R.drawable.player_new_repeatone : R.drawable.player_new_repeatall);
        paint(shuffle, SharedConfig.shuffleMusic);
        paint(repeat, SharedConfig.repeatMode != 0);
        paint(endless, PlumaMusicQueue.isEndless());
        endless.setVisibility(section ? VISIBLE : GONE); // the music of a chat ends where the chat does
        taken = upcoming();
        next = new ArrayList<>(taken);
        adapter.notifyDataSetChanged();
    }

    // What the player has after the current track, the nearest first.
    private static ArrayList<MessageObject> upcoming() {
        final MediaController controller = MediaController.getInstance();
        final ArrayList<MessageObject> order = controller.getPlumaOrder();
        final int place = controller.getPlumaPlace();
        final ArrayList<MessageObject> now = new ArrayList<>();
        if (place >= 0 && place < order.size()) {
            if (controller.isPlumaOrderForward()) {
                now.addAll(order.subList(place + 1, order.size()));
            } else {
                now.addAll(order.subList(0, place));
                Collections.reverse(now);
            }
        }
        return now;
    }

    // The covers of what plays next are asked for when it is known, not when the list is opened.
    static void prepareCovers() {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
        int account = -1;
        for (MessageObject message : upcoming()) {
            final PlumaMusicFile file = PlumaMusicFile.of(message);
            if (file != null) {
                account = message.currentAccount;
                tracks.add(file.track);
            }
            if (tracks.size() == AHEAD) {
                break;
            }
        }
        if (account >= 0) {
            PlumaMusicCovers.getInstance(account).prepare(tracks);
        }
    }

    private static final int AHEAD = 40;

    // The order after a move or a removal, given to the player.
    private void apply() {
        final MediaController controller = MediaController.getInstance();
        final ArrayList<MessageObject> order = controller.getPlumaOrder();
        final int place = controller.getPlumaPlace();
        if (place < 0 || place >= order.size()) {
            return;
        }
        // The track may have changed under the finger, and more may have come to the end.
        final ArrayList<MessageObject> upcoming = upcoming(), after = new ArrayList<>(next);
        after.retainAll(upcoming);
        upcoming.removeAll(taken);
        after.addAll(upcoming);
        final ArrayList<MessageObject> changed = new ArrayList<>();
        if (controller.isPlumaOrderForward()) {
            changed.addAll(order.subList(0, place + 1));
            changed.addAll(after);
        } else {
            changed.addAll(after);
            Collections.reverse(changed);
            changed.addAll(order.subList(place, order.size()));
        }
        controller.setPlumaOrder(changed);
        if (PlumaMusicPlayer.queue() != null) {
            PlumaMusicPlayer.queue().ordered(changed, SharedConfig.shuffleMusic);
        }
    }

    // The finger on the list is the list's: PlumaMusicPlayerSheet would close under it.
    boolean keepsTouch() {
        return dragging || touched && list.canScrollVertically(-1);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        final int action = event.getActionMasked();
        touched = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
        return super.dispatchTouchEvent(event);
    }

    private final class Moves extends ItemTouchHelper.Callback {
        @Override
        public boolean isLongPressDragEnabled() {
            return false; // the handle moves a row
        }

        @Override
        public int getMovementFlags(@NonNull RecyclerView view, @NonNull RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == 1 ? 0
                    : makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, LocaleController.isRTL ? ItemTouchHelper.RIGHT : ItemTouchHelper.LEFT);
        }

        @Override
        public boolean onMove(@NonNull RecyclerView view, @NonNull RecyclerView.ViewHolder from, @NonNull RecyclerView.ViewHolder to) {
            final int a = from.getAdapterPosition(), b = to.getAdapterPosition();
            if (a < 0 || b < 0 || a >= next.size() || b >= next.size()) {
                return false;
            }
            next.add(b, next.remove(a));
            adapter.notifyItemMoved(a, b);
            return true;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) {
            remove(holder.getAdapterPosition());
        }

        @Override
        public void onSelectedChanged(RecyclerView.ViewHolder holder, int state) {
            super.onSelectedChanged(holder, state);
            dragging = state != ItemTouchHelper.ACTION_STATE_IDLE;
            if (holder != null && state == ItemTouchHelper.ACTION_STATE_DRAG) {
                holder.itemView.setPressed(true);
            }
        }

        @Override
        public void clearView(@NonNull RecyclerView view, @NonNull RecyclerView.ViewHolder holder) {
            super.clearView(view, holder);
            holder.itemView.setPressed(false);
            dragging = false;
            apply();
            view.post(PlumaMusicNext.this::update);
        }
    }

    private void remove(int position) {
        if (position < 0 || position >= next.size()) {
            return;
        }
        next.remove(position);
        adapter.notifyItemRemoved(position);
        apply();
        adapter.notifyItemChanged(next.size());
    }

    private final class Row extends FrameLayout {
        private final PlumaMusicCoverView cover;
        private final TextView title, performer;
        private final Paint divider = new Paint();

        @SuppressLint("ClickableViewAccessibility")
        Row(Context context) {
            super(context);
            setWillNotDraw(false);
            cover = new PlumaMusicCoverView(context, null);
            addView(cover, PlumaMusicUi.at(44, 44, false, Gravity.CENTER_VERTICAL, 28, 0, 0, 0));
            title = PlumaMusicUi.textView(context, 16, false, 1);
            title.setTextColor(ink);
            PlumaMusicUi.glide(title, true);
            addView(title, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 22, false, Gravity.TOP, 84, 8, 60, 0));
            performer = PlumaMusicUi.textView(context, 14, false, 1);
            performer.setTextColor(Theme.multAlpha(ink, 0.6f));
            addView(performer, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, 20, false, Gravity.TOP, 84, 29, 60, 0));
            final ImageView handle = PlumaMusicUi.icon(context, R.drawable.list_reorder, R.string.PlumaMusicChangeOrder);
            PlumaMusicUi.tint(handle, Theme.multAlpha(ink, 0.5f));
            handle.setOnTouchListener((v, event) -> {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    touch.startDrag(list.getChildViewHolder(this));
                }
                return false;
            });
            addView(handle, PlumaMusicUi.at(48, LayoutHelper.MATCH_PARENT, true, Gravity.CENTER_VERTICAL, 0, 0, 12, 0));
            divider.setColor(Theme.multAlpha(ink, 0.12f));
        }

        void set(MessageObject message) {
            final PlumaMusicFile file = PlumaMusicFile.of(message);
            if (file != null) {
                cover.set(file.track, 44, 6);
            } else {
                cover.set(null, null, 44, 6, false, new PlumaMusicCoverView.Drawn(null, null, R.drawable.files_music));
            }
            if (!android.text.TextUtils.equals(title.getText(), message.getMusicTitle())) {
                title.setText(message.getMusicTitle());
            }
            performer.setText(message.getMusicAuthor());
            setContentDescription(message.getMusicTitle() + ", " + message.getMusicAuthor());
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(57), MeasureSpec.EXACTLY));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawRect(LocaleController.isRTL ? 0 : dp(84), getHeight() - 1, LocaleController.isRTL ? getWidth() - dp(84) : getWidth(), getHeight(), divider);
        }
    }

    private final class Adapter extends RecyclerListView.SelectionAdapter {
        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == 0;
        }

        @Override
        public int getItemCount() {
            return next.size() + 1;
        }

        @Override
        public int getItemViewType(int position) {
            return position < next.size() ? 0 : 1;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final View view;
            if (viewType == 0) {
                view = new Row(parent.getContext());
            } else {
                final TextView end = PlumaMusicUi.textView(parent.getContext(), 13, false, 4);
                end.setTextColor(Theme.multAlpha(ink, 0.6f));
                end.setPadding(dp(28), dp(14), dp(28), dp(14));
                view = end;
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (holder.getItemViewType() == 0) {
                ((Row) holder.itemView).set(next.get(position));
                return;
            }
            final boolean goesOn = PlumaMusicPlayer.queue() != null && PlumaMusicQueue.isEndless();
            ((TextView) holder.itemView).setText(LocaleController.getString(goesOn ? R.string.PlumaMusicAutoplayText
                    : next.isEmpty() ? R.string.PlumaMusicQueueEmpty : R.string.PlumaMusicQueueStops));
        }
    }
}
