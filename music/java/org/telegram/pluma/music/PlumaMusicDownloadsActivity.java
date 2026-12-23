package org.telegram.pluma.music;

import android.content.Context;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// The music kept on the device: how much of the device it takes, what is on its way, the albums and
// playlists that were downloaded as a whole and every track. It needs no network. The library and
// "Data and Storage" lead here.
public class PlumaMusicDownloadsActivity extends PlumaMusicScreen implements PlumaMusicDownloads.Listener {
    // A gigabyte of upstream's sizes (AndroidUtilities.formatFileSize), so that the limits read as whole numbers.
    private static final long GIGABYTE = 1024L * 1024 * 1000;
    private static final long[] LIMITS = {0, GIGABYTE, 5 * GIGABYTE, 10 * GIGABYTE, 50 * GIGABYTE};

    private PlumaMusicCells.StateView state;
    private final PlumaMusicItem playlist = PlumaMusicItem.own(PlumaMusicItem.Kind.DOWNLOADS);
    private View moreButton;
    private List<PlumaMusicDownloads.Entry> done = new ArrayList<>(), coming = new ArrayList<>();

    private PlumaMusicDownloads downloads() {
        return PlumaMusicDownloads.getInstance(currentAccount);
    }

    // How much the music of the account takes, for "Data and Storage".
    public static String size(int account) {
        final long size = PlumaMusicDownloads.getInstance(account).size();
        return size == 0 ? "" : PlumaMusicRules.size(size);
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        downloads().addListener(this);
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        downloads().removeListener(this);
        super.onFragmentDestroy();
    }

    @Override
    public void onMusicDownloads() {
        update(true);
    }

    @Override
    public View createView(Context context) {
        moreButton = simpleActionBar.createMenu().addItem(HEADER_MORE, R.drawable.ic_ab_other);
        moreButton.setContentDescription(string(R.string.AccDescrMoreOptions));
        super.createView(context);
        head = new PlumaMusicCells.PageHead(context, resourceProvider, shuffle ->
                PlumaMusicPlayer.getInstance().playAll(currentAccount, tracks(done), shuffle, string(R.string.PlumaMusicDownloaded), null));
        setHeaderTitle(string(R.string.PlumaMusicDownloaded));
        state = new PlumaMusicCells.StateView(context, resourceProvider);
        listView.adapter.update(false);
        return fragmentView;
    }

    private static ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks(List<PlumaMusicDownloads.Entry> entries) {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
        for (PlumaMusicDownloads.Entry entry : entries) {
            tracks.add(entry.track);
        }
        return tracks;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (state == null) {
            return;
        }
        done = downloads().list(true);
        coming = downloads().list(false);
        head.set(playlist, null, null, done.isEmpty() ? null : PlumaMusicUi.join(PlumaMusicUi.tracks(done.size()), size(currentAccount)), !done.isEmpty());
        items.add(UItem.asCustom(head));
        if (done.isEmpty() && coming.isEmpty()) {
            items.add(UItem.asCustom(state.empty(R.drawable.msg_download, string(R.string.PlumaMusicEmpty), string(R.string.PlumaMusicDownloadsEmptyText))));
            return;
        }
        if (!coming.isEmpty()) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicDownloading), null));
            for (int i = 0; i < coming.size(); i++) {
                final PlumaMusicDownloads.Entry entry = coming.get(i);
                items.add(PlumaMusicTrackCell.Factory.of(entry.track, PlumaMusicTrackCell.Look.COVER, i + 1, status(entry), i == coming.size() - 1,
                        anchor -> actions.trackMenu(entry.track, anchor, null)));
            }
        }
        final List<PlumaMusicDownloads.Collection> whole = downloads().collections();
        if (!whole.isEmpty()) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicAlbums) + ", " + string(R.string.PlumaMusicPlaylists).toLowerCase(), null));
            for (int i = 0; i < whole.size(); i++) {
                items.add(PlumaMusicCells.ItemCell.Factory.of(whole.get(i).item(), null, i == whole.size() - 1));
            }
        }
        if (!done.isEmpty()) {
            items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicTracks), null));
            for (int i = 0; i < done.size(); i++) {
                final PlumaMusicDownloads.Entry entry = done.get(i);
                items.add(PlumaMusicTrackCell.Factory.of(entry.track, PlumaMusicTrackCell.Look.COVER, i + 1,
                        PlumaMusicUi.join(entry.track.performer, PlumaMusicRules.size(entry.size)), i == done.size() - 1,
                        anchor -> actions.trackMenu(entry.track, anchor, null)));
            }
        }
    }

    // How much of the device the music may take, and freeing it, are in the menu of the page.
    @Override
    protected void onHeaderItem(int id) {
        PlumaMusicUi.tick();
        final ItemOptions options = ItemOptions.makeOptions(this, moreButton);
        options.add(R.drawable.files_storage, string(R.string.PlumaMusicDownloadsLimit) + " · " + limitText(downloads().limit()), this::chooseLimit);
        options.addIf(!done.isEmpty() || !coming.isEmpty(), R.drawable.msg_delete, string(R.string.PlumaMusicRemoveAllDownloads), true, this::removeAll);
        options.show();
    }

    private static String limitText(long limit) {
        return limit == 0 ? string(R.string.PlumaMusicNoLimit) : PlumaMusicRules.size(limit * 1024 / 1000);
    }

    private void chooseLimit() {
        final ItemOptions options = ItemOptions.makeOptions(this, moreButton);
        for (long limit : LIMITS) {
            options.addChecked(limit == downloads().limit(), limitText(limit), () -> downloads().setLimit(limit));
        }
        options.show();
    }

    private void removeAll() {
        final AlertDialog dialog = new AlertDialog.Builder(getContext(), resourceProvider)
                .setTitle(string(R.string.PlumaMusicRemoveAllDownloads))
                .setMessage(string(R.string.PlumaMusicRemoveAllDownloadsText))
                .setNegativeButton(string(R.string.Cancel), null)
                .setPositiveButton(string(R.string.Delete), (d, which) -> downloads().removeAll())
                .create();
        showDialog(dialog);
        dialog.redPositive();
    }

    private String status(PlumaMusicDownloads.Entry entry) {
        switch (entry.state) {
            case WAITING:
                return string(R.string.PlumaMusicDownloadWaiting);
            case FAILED:
                return string(R.string.PlumaMusicDownloadFailed);
            default:
                return entry.progress == 0 ? string(R.string.PlumaMusicDownloading)
                        : string(R.string.PlumaMusicDownloading) + " · " + Math.round(entry.progress * 100) + " %";
        }
    }

    @Override
    protected void onItemClick(UItem row, View view) {
        if (row.object instanceof TL_plumaMusic.TL_plumaMusicTrack) {
            final TL_plumaMusic.TL_plumaMusicTrack track = (TL_plumaMusic.TL_plumaMusicTrack) row.object;
            if (downloads().stateOf(track.id) == PlumaMusicDownloads.State.FAILED) {
                downloads().download(Collections.singletonList(track), null);
                return;
            }
            final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> list = tracks(done);
            final int place = list.indexOf(track);
            if (place >= 0) {
                actions.play(list, place, string(R.string.PlumaMusicDownloaded), null);
            }
        } else if (row.object instanceof PlumaMusicItem) {
            actions.onItemClick((PlumaMusicItem) row.object);
        }
    }
}
