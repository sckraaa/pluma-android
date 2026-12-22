package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.Editable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.ChatAttachAlert;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.messenger.utils.TextWatcherImpl;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;

// The Music tab of the paperclip's sheet, second after the gallery: what the user listens to and has
// saved, in the rows of the sheet, not the screens of the section. A tap sends at once, a long press
// selects several with the numbers of their order, and the time of a track opens the line of its
// timecode. Upstream's tab of the device's audio stays where the section is not, and in the files.
@SuppressLint("ViewConstructor")
public final class PlumaMusicAttach extends ChatAttachAlert.AttachAlertLayout implements FactorAnimator.Target {
    // Whether the sheet of this chat has the tab: no secret chat takes music.
    public static boolean isOffered(BaseFragment fragment) {
        return fragment instanceof ChatActivity && !((ChatActivity) fragment).isSecretChat() && PlumaMusic.isAvailable(fragment.getCurrentAccount());
    }

    private static final int TRACKS = 0, PLAYLISTS = 1, ALBUMS = 2;
    private static final int MORE = 1;
    private static final int FEW_RECENT = 5, FEW_SAVED = 5, FEW_FOUND = 3;
    private static final long SEARCH_AFTER_MS = 400;

    // A part of the sheet: what it asks for, and what has come.
    private final class Part {
        final PlumaMusicPages pages;
        final ArrayList<PlumaMusicItem> items = new ArrayList<>();
        boolean loaded;
        String error;

        Part(PlumaMusicPages pages) {
            this.pages = pages;
        }

        void load() {
            error = null;
            pages.load(parentAlert.currentAccount, (answer, failure) -> {
                error = failure;
                if (answer != null) {
                    loaded = true;
                    for (TL_plumaMusic.TL_plumaMusicAlbum album : answer.albums) {
                        items.add(PlumaMusicItem.of(album));
                    }
                    for (TL_plumaMusic.TL_plumaMusicPlaylist playlist : answer.playlists) {
                        items.add(PlumaMusicItem.of(playlist).in(PlumaMusicPalette.ROW_PLAYLISTS, items.size()));
                    }
                    for (TL_plumaMusic.TL_plumaMusicTrack track : answer.tracks) {
                        items.add(PlumaMusicItem.of(track));
                    }
                }
                update();
            });
        }
    }

    private final BoolAnimator fadeShown = new BoolAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380);
    private final FrameLayout top;
    private final ChatAttachAlert.AttachSearchField searchField;
    private final ChatAttachAlert.LayoutTopFadeView fade;
    private final UniversalRecyclerView list;
    private final PlumaMusicCells.PillsView pills;
    private final PlumaMusicCells.StateView state;
    private final PlumaMusicPreview preview;
    private int availableHeight;

    private final Part recent, tracks, playlists, albums;
    private Part found;
    private String query = "";
    private int section = TRACKS;
    private boolean moreSaved;

    // What plays as the sheet opens, with the choice of sending it from its place.
    private TL_plumaMusic.TL_plumaMusicTrack now;
    private PlumaMusicTimecode nowTimecode;
    private long nowTimecodeOf;

    // The timecodes chosen here, by track, and the track whose line is open.
    private final HashMap<Long, Integer> times = new HashMap<>();
    private long timing;

    private final LinkedHashMap<String, PlumaMusicItem> selected = new LinkedHashMap<>();
    private int most = -1;
    private boolean sent;

    public PlumaMusicAttach(ChatAttachAlert alert, Context context, Theme.ResourcesProvider resourcesProvider, BlurredBackgroundDrawableViewFactory glass) {
        super(alert, context, resourcesProvider);
        preview = new PlumaMusicPreview(alert.currentAccount);
        recent = new Part(PlumaMusicPages.history());
        tracks = new Part(PlumaMusicPages.library(new TL_plumaMusic.TL_plumaMusicFilterTracks()));
        playlists = new Part(PlumaMusicPages.library(new TL_plumaMusic.TL_plumaMusicFilterPlaylists()));
        albums = new Part(PlumaMusicPages.library(new TL_plumaMusic.TL_plumaMusicFilterAlbums()));
        state = new PlumaMusicCells.StateView(context, resourcesProvider);
        state.setPadding(dp(32), dp(40), dp(32), dp(40));
        pills = new PlumaMusicCells.PillsView(context, resourcesProvider, new CharSequence[]{LocaleController.getString(R.string.PlumaMusicTracks),
                LocaleController.getString(R.string.PlumaMusicPlaylists), LocaleController.getString(R.string.PlumaMusicAlbums)}, chosen -> {
            section = chosen;
            final Part part = section == PLAYLISTS ? playlists : section == ALBUMS ? albums : tracks;
            if (!part.loaded) {
                part.load();
            }
            update();
        });

        top = new FrameLayout(context);
        searchField = new ChatAttachAlert.AttachSearchField(context, alert, resourcesProvider);
        fade = new ChatAttachAlert.LayoutTopFadeView(context, alert, () -> searchField.getBottom());
        searchField.setPadding(dp(4), dp(4), dp(4), dp(4));
        searchField.editText.setHint(LocaleController.getString(R.string.PlumaMusicSearchHint));
        searchField.editText.addTextChangedListener(new TextWatcherImpl() {
            @Override
            public void afterTextChanged(Editable text) {
                final String typed = text.toString().trim();
                if (typed.equals(query)) {
                    return;
                }
                query = typed;
                found = null;
                AndroidUtilities.cancelRunOnUIThread(search);
                if (!query.isEmpty()) {
                    AndroidUtilities.runOnUIThread(search, SEARCH_AFTER_MS);
                }
                update();
                list.scrollToPosition(0);
            }
        });
        searchField.setupBlurredBackground(glass.create(searchField, BlurredBackgroundProviderImpl.topPanel(resourcesProvider)));
        top.addView(fade, LayoutHelper.createFrameMatchParent());
        final MarginLayoutParams place = LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48, Gravity.TOP | Gravity.LEFT, 7, 8, 7, 4);
        place.topMargin += alert.getSafeInsetTop();
        top.addView(searchField, place);

        list = new UniversalRecyclerView(context, alert.currentAccount, 0, this::fill, (item, view, position, x, y) -> onClick(item),
                (item, view, position, x, y) -> onLongClick(item), resourcesProvider) {
            @Override
            protected boolean allowSelectChildAtPosition(float x, float y) {
                return y >= parentAlert.getSheetMetrics().itemTop[0] + dp(30) + (!parentAlert.inBubbleMode ? parentAlert.getSafeInsetTop() : 0);
            }

            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                parentAlert.updateLayout(PlumaMusicAttach.this, true, 0);
            }

            @Override
            protected void onLayoutUpdate() {
                parentAlert.updateLayout(PlumaMusicAttach.this, true, 0);
            }
        };
        list.adapter.setApplyBackground(false);
        list.setSections();
        setBlur3Capture(list);
        occupyStatusBar = true;
        occupyNavigationBar = true;
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        list.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@androidx.annotation.NonNull RecyclerView view, int dx, int dy) {
                parentAlert.updateLayout(PlumaMusicAttach.this, true, dy);
                if (list.layoutManager.findLastVisibleItemPosition() >= list.adapter.getItemCount() - 6) {
                    more();
                }
            }

            @Override
            public void onScrollStateChanged(@androidx.annotation.NonNull RecyclerView view, int scroll) {
                if (scroll == RecyclerView.SCROLL_STATE_DRAGGING) {
                    AndroidUtilities.hideKeyboard(searchField.editText);
                }
            }
        });
        addView(top, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 200, Gravity.LEFT | Gravity.TOP));
        list.adapter.update(false);
        updatePadding();
    }

    // The slow mode of a group lets one message go.
    public void setMost(int most) {
        this.most = most;
    }

    // --- What is asked for ---

    private final Runnable search = () -> {
        found = new Part(PlumaMusicPages.search(query, new TL_plumaMusic.TL_plumaMusicFilterAll(), 30));
        found.load();
    };

    private void more() {
        if (!query.isEmpty()) {
            return; // what was found is short, and a word more finds better
        }
        final Part part = section == PLAYLISTS ? playlists : section == ALBUMS ? albums : moreSaved ? tracks : null;
        if (part != null && part.loaded && part.error == null && part.pages.hasMore() && !part.pages.isLoading()) {
            part.load();
        }
    }

    private void update() {
        list.adapter.update(true);
    }

    @Override
    public void onShow(ChatAttachAlert.AttachAlertLayout previous) {
        final PlumaMusicFile playing = PlumaMusicPlayer.current();
        now = playing == null ? null : playing.track;
        final long line = now != null && now.duration > 1 ? now.id : 0;
        if (nowTimecodeOf != line) {
            nowTimecodeOf = line;
            nowTimecode = null; // of the track that played before
        }
        if (line != 0 && nowTimecode == null) {
            nowTimecode = new PlumaMusicTimecode(getContext(), resourcesProvider, now, PlumaMusicShare.now(now), false, preview, () -> {
            });
            nowTimecode.setPadding(dp(14), 0, dp(14), dp(4));
        }
        if (!recent.loaded) {
            recent.load();
        }
        if (!tracks.loaded) {
            tracks.load();
        }
        list.layoutManager.scrollToPositionWithOffset(0, 0);
        list.adapter.update(false);
    }

    // --- The list ---

    private void fill(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asSpace(-100, dp(1)));
        if (!query.isEmpty()) {
            fillFound(items, adapter);
            items.add(UItem.asShadow(-99, null));
            return;
        }
        if (now != null) {
            adapter.whiteSectionStart();
            items.add(UItem.asHeader(-1, LocaleController.getString(R.string.PlumaMusicNowPlaying)));
            items.add(PlumaMusicAttachCell.Factory.of(PlumaMusicItem.of(now), this, true));
            if (nowTimecode != null) {
                items.add(UItem.asCustom(-2, nowTimecode));
            }
            adapter.whiteSectionEnd();
            items.add(UItem.asShadow(-3, null));
        }
        items.add(UItem.asCustom(-4, pills));
        if (section != TRACKS) {
            final Part part = section == PLAYLISTS ? playlists : albums;
            section(items, adapter, -5, section == PLAYLISTS ? R.string.PlumaMusicPlaylists : R.string.PlumaMusicAlbums, part.items, part.items.size(), false);
            state(items, part, R.string.PlumaMusicEmptyLibraryText);
        } else {
            section(items, adapter, -6, R.string.PlumaMusicHomeRecent, recent.items, Math.min(FEW_RECENT, recent.items.size()), false);
            if (!recent.items.isEmpty() && !tracks.items.isEmpty()) {
                items.add(UItem.asShadow(-7, null));
            }
            final boolean few = !moreSaved && tracks.items.size() > FEW_SAVED;
            section(items, adapter, -8, R.string.PlumaMusicInLibrary, tracks.items, few ? FEW_SAVED : tracks.items.size(), few);
            if (recent.items.isEmpty()) {
                state(items, tracks, R.string.PlumaMusicEmptyLibraryText);
            }
        }
        items.add(UItem.asShadow(-99, null));
    }

    private void section(ArrayList<UItem> items, UniversalAdapter adapter, int id, int title, ArrayList<PlumaMusicItem> all, int shown, boolean more) {
        if (shown == 0) {
            return;
        }
        adapter.whiteSectionStart();
        items.add(UItem.asHeader(id, LocaleController.getString(title)));
        for (int i = 0; i < shown; i++) {
            items.add(PlumaMusicAttachCell.Factory.of(all.get(i), this, false));
        }
        if (more) {
            items.add(UItem.asButton(MORE, R.drawable.arrow_more, LocaleController.getString(R.string.ShowMore)).accent());
        }
        adapter.whiteSectionEnd();
    }

    private void state(ArrayList<UItem> items, Part part, int empty) {
        if (part == null || !part.loaded && part.error == null) {
            items.add(UItem.asCustom(-9, state.loading()));
        } else if (part.error != null && part.items.isEmpty()) {
            items.add(UItem.asCustom(-9, state.error(part.error, () -> {
                part.load();
                update();
            })));
        } else if (part.items.isEmpty()) {
            items.add(UItem.asCustom(-9, state.empty(R.drawable.music_empty, LocaleController.getString(R.string.PlumaMusicEmpty), LocaleController.getString(empty))));
        }
    }

    private void fillFound(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (found == null || !found.loaded || found.items.isEmpty()) {
            if (found != null && found.loaded && found.error == null) {
                items.add(UItem.asCustom(-9, state.empty(R.drawable.msg_search, LocaleController.getString(R.string.PlumaMusicNothingFound),
                        LocaleController.getString(R.string.PlumaMusicNothingFoundText))));
            } else {
                state(items, found, R.string.PlumaMusicNothingFoundText);
            }
            return;
        }
        final ArrayList<PlumaMusicItem> songs = new ArrayList<>(), records = new ArrayList<>(), lists = new ArrayList<>();
        for (PlumaMusicItem item : found.items) {
            (item.kind == PlumaMusicItem.Kind.TRACK ? songs : item.kind == PlumaMusicItem.Kind.ALBUM ? records : lists).add(item);
        }
        section(items, adapter, -11, R.string.PlumaMusicTracks, songs, songs.size(), false);
        if (!songs.isEmpty() && !records.isEmpty()) {
            items.add(UItem.asShadow(-12, null));
        }
        section(items, adapter, -13, R.string.PlumaMusicAlbums, records, Math.min(FEW_FOUND, records.size()), false);
        if (!lists.isEmpty()) {
            items.add(UItem.asShadow(-14, null));
        }
        section(items, adapter, -15, R.string.PlumaMusicPlaylists, lists, Math.min(FEW_FOUND, lists.size()), false);
    }

    // --- What a row asks ---

    boolean isSelecting() {
        return !selected.isEmpty();
    }

    // The place of an item in the order of the selection from 1, 0 for one not selected.
    int numberOf(PlumaMusicItem item) {
        int number = 0;
        for (String key : selected.keySet()) {
            number++;
            if (key.equals(key(item))) {
                return number;
            }
        }
        return 0;
    }

    private static String key(PlumaMusicItem item) {
        return item.kind + " " + item.id;
    }

    int timeOf(long track) {
        final Integer time = times.get(track);
        return time == null ? 0 : time;
    }

    boolean isTiming(long track) {
        return timing == track;
    }

    void openTime(long track) {
        timing = timing == track ? 0 : track;
        rows();
    }

    void setTime(TL_plumaMusic.TL_plumaMusicTrack track, int second, boolean last) {
        times.put(track.id, second);
        preview.move(track, second, last);
    }

    void clearTime(long track) {
        times.remove(track);
        timing = 0;
        rows();
    }

    private void rows() {
        for (int i = 0; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof PlumaMusicAttachCell) {
                ((PlumaMusicAttachCell) list.getChildAt(i)).update(true);
            }
        }
    }

    private void onClick(UItem item) {
        if (item.id == MORE) {
            moreSaved = true;
            update();
        } else if (item.object instanceof PlumaMusicItem) {
            if (isSelecting()) {
                select((PlumaMusicItem) item.object);
            } else {
                sendOne((PlumaMusicItem) item.object);
            }
        }
    }

    private boolean onLongClick(UItem item) {
        if (!(item.object instanceof PlumaMusicItem)) {
            return false;
        }
        select((PlumaMusicItem) item.object);
        return true;
    }

    private void select(PlumaMusicItem item) {
        final String key = key(item);
        final boolean add = !selected.containsKey(key);
        if (add && most > 0 && selected.size() >= most) {
            AlertsCreator.showSimpleAlert(parentAlert.baseFragment, LocaleController.getString(R.string.Slowmode), LocaleController.getString(R.string.SlowmodeSendError));
            return;
        }
        if (add) {
            selected.put(key, item);
        } else {
            selected.remove(key);
        }
        rows();
        parentAlert.updateCountButton(add ? 1 : 2);
    }

    // --- Sending ---

    private TLRPC.MessageMedia mediaOf(PlumaMusicItem item) {
        int start = 0;
        if (item.kind == PlumaMusicItem.Kind.TRACK) {
            start = now != null && nowTimecode != null && item.id == now.id && nowTimecode.get() > 0 ? nowTimecode.get() : timeOf(item.id);
        }
        return PlumaMusicMedia.of(item, start);
    }

    private void sendOne(PlumaMusicItem item) {
        final ArrayList<TLRPC.MessageMedia> media = new ArrayList<>();
        media.add(mediaOf(item));
        send(media, null, true, 0, 0, 0);
    }

    @Override
    public boolean sendSelectedItems(boolean notify, int scheduleDate, int scheduleRepeatPeriod, long effectId, boolean invertMedia) {
        final ArrayList<TLRPC.MessageMedia> media = new ArrayList<>();
        for (PlumaMusicItem item : selected.values()) {
            media.add(mediaOf(item));
        }
        return !media.isEmpty() && send(media, parentAlert.getCommentView().getText(), notify, scheduleDate, scheduleRepeatPeriod, effectId);
    }

    private boolean send(ArrayList<TLRPC.MessageMedia> media, CharSequence caption, boolean notify, int scheduleDate, int repeat, long effectId) {
        if (sent) {
            return false;
        }
        final ChatActivity chat = (ChatActivity) parentAlert.baseFragment;
        return AlertsCreator.ensurePaidMessageConfirmation(parentAlert.currentAccount, parentAlert.getDialogId(), media.size() + parentAlert.getAdditionalMessagesCount(), payStars -> {
            if (sent) {
                return;
            }
            sent = true;
            preview.end();
            chat.sendPlumaMusic(media, caption, notify, scheduleDate, repeat, effectId, payStars);
            parentAlert.dismiss(true);
        });
    }

    @Override
    public int getSelectedItemsCount() {
        return selected.size();
    }

    // --- The sheet ---

    @Override
    public void onHide() {
        preview.end();
    }

    @Override
    public boolean onDismiss() {
        preview.end();
        return super.onDismiss();
    }

    @Override
    public void onDestroy() {
        AndroidUtilities.cancelRunOnUIThread(search);
        preview.end();
    }

    @Override
    public void onHidden() {
        selected.clear();
        rows();
    }

    @Override
    public void scrollToTop() {
        list.smoothScrollToPosition(0);
    }

    @Override
    public int needsActionBar() {
        return 0;
    }

    private void updatePadding() {
        final boolean keyboard = parentAlert.sizeNotifierFrameLayout.measureKeyboardHeight() > dp(20);
        final int above = keyboard ? dp(8) : parentAlert.isLandscapeSheet() ? (int) (availableHeight / 3.5f) : availableHeight / 5 * 2;
        if (parentAlert.getCurrentAttachLayout() == this || parentAlert.getNextAttachLayout() == this) {
            parentAlert.setAllowNestedScroll(!keyboard);
        }
        list.setPadding(0, above + parentAlert.getSafeInsetTop() + dp(56), 0, listPaddingBottom);
    }

    @Override
    public void onPreMeasure(int width, int height) {
        availableHeight = height;
        updatePadding();
    }

    @Override
    public int getCurrentItemTop() {
        boolean first = false;
        int highest = Integer.MAX_VALUE;
        for (int i = 0; i < list.getChildCount(); i++) {
            final View child = list.getChildAt(i);
            final int position = list.getChildAdapterPosition(child);
            first |= position == 0;
            if (position >= 0) {
                highest = Math.min(highest, child.getTop());
            }
        }
        if (highest == Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        final int over = highest - dp(56) - parentAlert.getSafeInsetTop() - dp(8);
        final boolean resting = over >= 0 && first;
        fadeShown.setValue(!resting, true);
        final int offset = resting ? over : 0;
        top.setTranslationY(offset);
        return offset + dp(12);
    }

    @Override
    public int getFirstOffset() {
        return getListTopPadding() + dp(4);
    }

    @Override
    public int getListTopPadding() {
        return list.getPaddingTop() - dp(56);
    }

    @Override
    public void setTranslationY(float translationY) {
        super.setTranslationY(translationY);
        parentAlert.getSheetContainer().invalidate();
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        fade.setFadeAlpha(factor);
    }

    @Override
    public void checkColors() {
        pills.select(section);
        rows();
        if (nowTimecode != null) {
            nowTimecode.update();
        }
    }
}
