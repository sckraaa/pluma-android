package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.IdentityHashMap;

// Moving music here from other services: the whole library by a sign-in to one, a playlist by its
// link, or a file with lists, and how far each list is. The server does the work (plumaMusic.startTransfer), so it goes on without the app.
public class PlumaMusicTransferActivity extends PlumaMusicScreen implements PlumaMusicSignIn.Listener {
    private static final int LINE_FILE = 200;
    private static final int LINE_YOUTUBE_MUSIC = 201;
    private static final int LINE_SPOTIFY = 202;
    private static final String YOUTUBE_MUSIC = "youtube", SPOTIFY = "spotify";
    private static final int PICK_FILE = 21;
    // The most the server reads of a file, and how often the lists on their way are asked for.
    private static final long MAX_FILE = 32L * 1024 * 1024;
    private static final long EVERY = 3000;

    private LinkView linkView;
    private ArrayList<TL_plumaMusic.TL_plumaMusicTransfer> transfers = new ArrayList<>();
    private final IdentityHashMap<PlumaMusicItem, TL_plumaMusic.TL_plumaMusicTransfer> shown = new IdentityHashMap<>();
    private int moved = -1;
    // The services the server has a sign-in to: an application of ours is registered with them.
    private ArrayList<String> services = new ArrayList<>();
    private boolean asking, sending, visible, opening;
    private final Runnable ask = this::load;

    @Override
    public View createView(Context context) {
        super.createView(context);
        setHeaderTitle(string(R.string.PlumaMusicTransfer));
        linkView = new LinkView(context);
        listView.adapter.update(false);
        loadServices();
        return fragmentView;
    }

    // --- The sign-in to a service ---

    private void loadServices() {
        PlumaMusicApi.send(currentAccount, new TL_plumaMusic.TL_getSignInServices(), (list, error) -> {
            if (list != null) {
                services = new ArrayList<>(list.values);
                update(true);
            }
        });
    }

    private void signIn(String service) {
        if (opening || PlumaMusicSignIn.isReading(currentAccount) || getContext() == null) {
            return;
        }
        opening = true;
        PlumaMusicSignIn.start(currentAccount, getContext(), service, error -> {
            opening = false;
            if (error != null) {
                failed(error);
            }
        });
    }

    @Override
    public void onSignInChanged() {
        update(true);
    }

    @Override
    public void onSignInDone(String error) {
        if (error == null) {
            PlumaMusicUi.done();
        } else {
            failed(error);
        }
        load();
    }

    // --- The lists on their way ---

    @Override
    public void onResume() {
        super.onResume();
        visible = true;
        PlumaMusicSignIn.listen(currentAccount, this);
        load();
    }

    @Override
    public void onPause() {
        super.onPause();
        visible = false;
        PlumaMusicSignIn.forget(this);
        AndroidUtilities.cancelRunOnUIThread(ask);
    }

    private void load() {
        AndroidUtilities.cancelRunOnUIThread(ask);
        if (asking) {
            return;
        }
        asking = true;
        PlumaMusicApi.send(currentAccount, new TL_plumaMusic.TL_getTransfers(), (list, error) -> {
            asking = false;
            if (list != null) {
                arrived(list);
            } else {
                again();
            }
        });
    }

    private void again() {
        AndroidUtilities.cancelRunOnUIThread(ask);
        if (visible) {
            AndroidUtilities.runOnUIThread(ask, EVERY);
        }
    }

    private void arrived(Vector<TL_plumaMusic.TL_plumaMusicTransfer> list) {
        transfers = list.objects;
        int now = 0;
        boolean going = false;
        for (TL_plumaMusic.TL_plumaMusicTransfer transfer : transfers) {
            now += transfer.moved;
            going |= !transfer.done;
        }
        if (moved >= 0 && now > moved) {
            PlumaMusicLibrary.getInstance(currentAccount).edited();
        }
        moved = now;
        update(true);
        if (going) {
            again();
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (linkView == null) {
            return;
        }
        final boolean youtube = services.contains(YOUTUBE_MUSIC), spotify = services.contains(SPOTIFY);
        if (youtube) {
            items.add(PlumaMusicCells.LineCell.Factory.of(LINE_YOUTUBE_MUSIC, R.drawable.msg_add, string(R.string.PlumaMusicTransferYouTubeMusic), true, false, !spotify));
        }
        if (spotify) {
            items.add(PlumaMusicCells.LineCell.Factory.of(LINE_SPOTIFY, R.drawable.msg_add, string(R.string.PlumaMusicTransferSpotify), true, false, true));
        }
        if (PlumaMusicSignIn.isReading(currentAccount)) {
            items.add(PlumaMusicCells.NoteFactory.of(4, string(R.string.PlumaMusicTransferSignInReading)));
        } else if (youtube || spotify) {
            items.add(PlumaMusicCells.NoteFactory.of(5, string(R.string.PlumaMusicTransferSignInText)));
        }
        items.add(UItem.asCustom(linkView));
        items.add(PlumaMusicCells.LineCell.Factory.of(LINE_FILE, R.drawable.msg_sendfile, string(R.string.PlumaMusicTransferFile), true, false, true));
        items.add(PlumaMusicCells.NoteFactory.of(1, string(R.string.PlumaMusicTransferFileText)));
        shown.clear();
        if (transfers.isEmpty()) {
            return;
        }
        boolean going = false, partial = false;
        items.add(PlumaMusicCells.HeaderCell.Factory.of(string(R.string.PlumaMusicTransfers), null));
        for (int i = 0; i < transfers.size(); i++) {
            final TL_plumaMusic.TL_plumaMusicTransfer transfer = transfers.get(i);
            going |= !transfer.done;
            partial |= transfer.listed > transfer.total;
            final PlumaMusicItem item = transfer.playlist == null ? PlumaMusicItem.own(PlumaMusicItem.Kind.LIKED) : PlumaMusicItem.of(transfer.playlist);
            shown.put(item, transfer);
            items.add(PlumaMusicCells.ItemCell.Factory.of(item, state(transfer), i == transfers.size() - 1));
        }
        if (partial) {
            items.add(PlumaMusicCells.NoteFactory.of(2, string(R.string.PlumaMusicTransferPartial)));
        }
        if (going) {
            items.add(PlumaMusicCells.NoteFactory.of(3, string(R.string.PlumaMusicTransfersText)));
        }
    }

    private static String state(TL_plumaMusic.TL_plumaMusicTransfer transfer) {
        return PlumaMusicUi.join(string(R.string.PlumaMusicTransferMoved) + ": " + transfer.moved + " / " + Math.max(transfer.listed, transfer.total),
                transfer.missing == 0 ? null : string(R.string.PlumaMusicTransferMissing) + ": " + transfer.missing);
    }

    @Override
    protected void onItemClick(UItem row, View view) {
        if (row.id == LINE_FILE) {
            PlumaMusicUi.tick();
            pickFile();
        } else if (row.id == LINE_YOUTUBE_MUSIC || row.id == LINE_SPOTIFY) {
            PlumaMusicUi.tick();
            signIn(row.id == LINE_SPOTIFY ? SPOTIFY : YOUTUBE_MUSIC);
        } else if (row.object instanceof PlumaMusicItem) {
            menu((PlumaMusicItem) row.object, view);
        }
    }

    @Override
    protected boolean onItemLongClick(UItem row, View view) {
        if (row.object instanceof PlumaMusicItem) {
            menu((PlumaMusicItem) row.object, view);
            return true;
        }
        return false;
    }

    private void menu(PlumaMusicItem item, View view) {
        final TL_plumaMusic.TL_plumaMusicTransfer transfer = shown.get(item);
        if (transfer == null) {
            return;
        }
        PlumaMusicUi.tick();
        ItemOptions.makeOptions(this, view)
                .add(R.drawable.msg_openin, string(R.string.PlumaMusicTransferOpen), () -> actions.onItemClick(item))
                .addIf(transfer.missing > 0, R.drawable.msg_search, string(R.string.PlumaMusicTransferMissing) + ": " + transfer.missing, () -> showMissing(transfer))
                .add(R.drawable.msg_delete, string(transfer.done ? R.string.PlumaMusicTransferForget : R.string.PlumaMusicTransferStop), true, () -> delete(transfer))
                .show();
    }

    private void showMissing(TL_plumaMusic.TL_plumaMusicTransfer transfer) {
        final TL_plumaMusic.TL_getTransferMissing method = new TL_plumaMusic.TL_getTransferMissing();
        method.id = transfer.id;
        PlumaMusicApi.send(currentAccount, method, (names, error) -> {
            if (names == null) {
                failed(error);
            } else if (getContext() != null) {
                final CharSequence lines = TextUtils.join("\n", names.values);
                showDialog(new AlertDialog.Builder(getContext(), resourceProvider)
                        .setTitle(string(R.string.PlumaMusicTransferMissing))
                        .setMessage(lines)
                        .setPositiveButton(string(R.string.OK), null)
                        .create());
            }
        });
    }

    private void delete(TL_plumaMusic.TL_plumaMusicTransfer transfer) {
        final TL_plumaMusic.TL_deleteTransfer method = new TL_plumaMusic.TL_deleteTransfer();
        method.id = transfer.id;
        PlumaMusicApi.send(currentAccount, method, (done, error) -> {
            if (done == null) {
                failed(error);
            }
            load();
        });
    }

    // --- Giving a list ---

    private void pickFile() {
        try {
            final Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*"); // CSV has a different type in every app that keeps files
            startActivityForResult(Intent.createChooser(intent, string(R.string.PlumaMusicTransferFile)), PICK_FILE);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != PICK_FILE || resultCode != Activity.RESULT_OK || data == null || data.getData() == null || sending) {
            return;
        }
        final Uri uri = data.getData();
        setSending(true);
        Utilities.globalQueue.postRunnable(() -> {
            final String path = MediaController.copyFileToCache(uri, "csv", MAX_FILE);
            AndroidUtilities.runOnUIThread(() -> {
                if (path == null) {
                    setSending(false);
                    failed(PlumaMusicRules.FILE_INVALID);
                    return;
                }
                FileLoader.getInstance(currentAccount).uploadFile(path, file -> {
                    if (file == null) {
                        setSending(false);
                        failed(PlumaMusicApi.NO_ANSWER);
                    } else {
                        start(null, file);
                    }
                });
            });
        });
    }

    private void start(String link, TLRPC.InputFile file) {
        setSending(true);
        final TL_plumaMusic.TL_startTransfer method = new TL_plumaMusic.TL_startTransfer();
        method.link = link;
        method.file = file;
        PlumaMusicApi.send(currentAccount, method, (list, error) -> {
            setSending(false);
            if (list == null) {
                failed(error);
                return;
            }
            PlumaMusicUi.done();
            if (link != null) {
                linkView.field.setText("");
            }
            PlumaMusicLibrary.getInstance(currentAccount).edited();
            arrived(list);
        });
    }

    private void setSending(boolean value) {
        sending = value;
        if (linkView != null) {
            linkView.updateButton();
        }
    }

    private void failed(String error) {
        if (getContext() == null) {
            return;
        }
        PlumaMusicUi.wrong();
        BulletinFactory.of(this).createErrorBulletin(PlumaMusicApi.message(error, R.string.PlumaMusicActionFailed)).show();
    }

    // What the screen is for, the field of a link and its button.
    private final class LinkView extends LinearLayout {
        final EditTextBoldCursor field;
        private final TextView button;

        LinkView(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setPadding(dp(PlumaMusicUi.MARGIN), dp(12), dp(PlumaMusicUi.MARGIN), dp(8));
            final TextView text = PlumaMusicUi.textView(context, 15, false, 6);
            text.setText(string(R.string.PlumaMusicTransferText));
            text.setTextColor(PlumaMusicUi.gray(resourceProvider));
            text.setLineSpacing(dp(2), 1);
            addView(text, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            field = new EditTextBoldCursor(context);
            field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            field.setTextColor(PlumaMusicUi.text(resourceProvider));
            field.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, resourceProvider));
            field.setHint(string(R.string.PlumaMusicTransferLink));
            field.setCursorColor(PlumaMusicUi.accent(resourceProvider));
            field.setCursorWidth(1.5f);
            field.setSingleLine(true);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            field.setImeOptions(EditorInfo.IME_ACTION_DONE);
            field.setPadding(0, 0, 0, 0);
            field.setBackground(null);
            field.setGravity(PlumaMusicUi.start() | Gravity.CENTER_VERTICAL);
            field.setContentDescription(string(R.string.PlumaMusicTransferLink));
            field.setOnEditorActionListener((v, action, event) -> {
                send();
                return true;
            });
            // The margins are of a view around the field: a long link is drawn over the paddings of its own.
            final FrameLayout box = new FrameLayout(context);
            PlumaMusicUi.round(box, PlumaMusicUi.fill(resourceProvider), resourceProvider, 12);
            box.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL, 14, 0, 14, 0));
            addView(box, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 14, 0, 0));
            button = PlumaMusicUi.textView(context, 16, true, 1);
            button.setText(string(R.string.PlumaMusicTransferStart));
            button.setTextColor(PlumaMusicUi.onAccent(resourceProvider));
            button.setGravity(Gravity.CENTER);
            button.setOnClickListener(v -> send());
            PlumaMusicUi.round(button, PlumaMusicUi.accent(resourceProvider), resourceProvider, 12);
            ScaleStateListAnimator.apply(button, 0.03f, 1.5f);
            addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 10, 0, 0));
            updateButton();
        }

        void updateButton() {
            button.setText(string(sending ? R.string.Loading : R.string.PlumaMusicTransferStart));
            button.setEnabled(!sending);
            button.animate().alpha(sending ? 0.5f : 1).setDuration(180).start();
        }

        private void send() {
            if (sending) {
                return;
            }
            final String link = field.getText().toString().trim();
            if (link.isEmpty()) {
                PlumaMusicUi.wrong();
                AndroidUtilities.shakeView(field);
                field.requestFocus();
                AndroidUtilities.showKeyboard(field);
                return;
            }
            AndroidUtilities.hideKeyboard(field);
            start(link, null);
        }
    }
}
