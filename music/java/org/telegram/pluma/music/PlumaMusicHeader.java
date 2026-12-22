package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;

// The header of the section's first screen, on the app's glass: the switch between the home and the
// library, the search and the user's picture, which leads to their profile; while searching, the
// field in their place.
@SuppressLint("ViewConstructor")
final class PlumaMusicHeader extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {
    interface Delegate {
        void onSection(PlumaMusicActivity.Section section);

        void onProfile();

        void onType(String text);

        void onSubmit(String text);
    }

    private static final int SIDE = 44;
    // The glass draws its shadow inside the view.
    private static final int GLASS = 7;

    private final PlumaMusicActivity screen;
    private final BaseFragmentSimpleGlass glass;
    private final Delegate delegate;
    private final Theme.ResourcesProvider resourcesProvider;
    private final FrameLayout browse, search;
    private final TextView home, library;
    private final ImageView searchButton, backButton, clearButton, fieldIcon;
    private final BackupImageView avatar;
    private final EditTextBoldCursor field;
    private boolean silent;

    PlumaMusicHeader(Context context, PlumaMusicActivity screen, BaseFragmentSimpleGlass glass, Delegate delegate) {
        super(context);
        this.screen = screen;
        this.glass = glass;
        this.delegate = delegate;
        resourcesProvider = screen.getResourceProvider();

        browse = new FrameLayout(context);
        addView(browse, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        final LinearLayout sections = new LinearLayout(context);
        sections.setPadding(dp(GLASS + 4), dp(GLASS + 4), dp(GLASS + 4), dp(GLASS + 4));
        home = section(context, R.string.PlumaMusicMain, PlumaMusicActivity.Section.HOME);
        library = section(context, R.string.PlumaMusicLibrary, PlumaMusicActivity.Section.LIBRARY);
        sections.addView(LocaleController.isRTL ? library : home, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT));
        sections.addView(LocaleController.isRTL ? home : library, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT));
        onGlass(sections);
        browse.addView(sections, PlumaMusicUi.at(LayoutHelper.WRAP_CONTENT, SIDE + GLASS * 2, false, Gravity.CENTER_VERTICAL, PlumaMusicUi.MARGIN - GLASS - 4, 0, 0, 0));

        avatar = new BackupImageView(context);
        avatar.setRoundRadius(dp(SIDE / 2f));
        avatar.setContentDescription(LocaleController.getString(R.string.MyProfile));
        avatar.setForeground(Theme.createSelectorDrawable(0x26000000, Theme.RIPPLE_MASK_CIRCLE_20DP));
        avatar.setOnClickListener(v -> delegate.onProfile());
        browse.addView(avatar, PlumaMusicUi.at(SIDE, SIDE, true, Gravity.CENTER_VERTICAL, 0, 0, PlumaMusicUi.MARGIN - 4, 0));
        searchButton = button(context, R.drawable.outline_header_search, R.string.Search);
        searchButton.setOnClickListener(v -> delegate.onSection(PlumaMusicActivity.Section.SEARCH));
        browse.addView(searchButton, PlumaMusicUi.at(SIDE + GLASS * 2, SIDE + GLASS * 2, true, Gravity.CENTER_VERTICAL, 0, 0, PlumaMusicUi.MARGIN - 4 + SIDE + 8 - GLASS, 0));

        search = new FrameLayout(context);
        addView(search, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        backButton = button(context, R.drawable.ic_ab_back, R.string.AccDescrGoBack);
        backButton.setScaleX(LocaleController.isRTL ? -1 : 1);
        backButton.setOnClickListener(v -> screen.onBackPressed(true));
        search.addView(backButton, PlumaMusicUi.at(SIDE + GLASS * 2, SIDE + GLASS * 2, false, Gravity.CENTER_VERTICAL, PlumaMusicUi.MARGIN - 4 - GLASS, 0, 0, 0));
        final FrameLayout holder = new FrameLayout(context);
        onGlass(holder);
        search.addView(holder, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, SIDE + GLASS * 2, false, Gravity.CENTER_VERTICAL,
                PlumaMusicUi.MARGIN - 4 + SIDE + 8 - GLASS, 0, PlumaMusicUi.MARGIN - 4 - GLASS, 0));
        fieldIcon = new ImageView(context);
        fieldIcon.setScaleType(ImageView.ScaleType.CENTER);
        fieldIcon.setImageResource(R.drawable.msg_search);
        holder.addView(fieldIcon, PlumaMusicUi.at(24, 24, false, Gravity.CENTER_VERTICAL, GLASS + 12, 0, 0, 0));
        field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        field.setBackground(null);
        field.setPadding(0, 0, 0, 0);
        field.setSingleLine(true);
        field.setGravity(PlumaMusicUi.start() | Gravity.CENTER_VERTICAL);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setHint(LocaleController.getString(R.string.PlumaMusicSearchHint));
        field.setCursorSize(dp(20));
        field.setCursorWidth(1.5f);
        holder.addView(field, PlumaMusicUi.at(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, false, Gravity.CENTER_VERTICAL, GLASS + 44, 0, GLASS + 42, 0));
        clearButton = PlumaMusicUi.icon(context, R.drawable.miniplayer_close, R.string.Clear);
        clearButton.setOnClickListener(v -> setText(""));
        holder.addView(clearButton, PlumaMusicUi.at(40, 40, true, Gravity.CENTER_VERTICAL, 0, 0, GLASS + 2, 0));
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                clearButton.setVisibility(text.length() == 0 ? GONE : VISIBLE);
                if (!silent) {
                    delegate.onType(text.toString());
                }
            }
        });
        clearButton.setVisibility(GONE);
        field.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH || event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER) {
                delegate.onSubmit(field.getText().toString());
                hideKeyboard();
                return true;
            }
            return false;
        });
        updateColors();
    }

    private TextView section(Context context, int text, PlumaMusicActivity.Section section) {
        final TextView view = PlumaMusicUi.textView(context, 15, true, 1);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), 0, dp(14), 0);
        view.setText(LocaleController.getString(text));
        view.setOnClickListener(v -> delegate.onSection(section));
        return view;
    }

    private ImageView button(Context context, int icon, int description) {
        final ImageView view = PlumaMusicUi.icon(context, icon, description);
        onGlass(view);
        return view;
    }

    private void onGlass(View view) {
        view.setBackground(glass.factory.create(view)
                .setColorProvider(BlurredBackgroundProviderImpl.topPanel(resourcesProvider))
                .setRadius(dp(SIDE / 2f))
                .setPadding(dp(GLASS)));
    }

    void setSection(PlumaMusicActivity.Section section, boolean animated) {
        final boolean searching = section == PlumaMusicActivity.Section.SEARCH;
        home.setSelected(section == PlumaMusicActivity.Section.HOME);
        library.setSelected(section == PlumaMusicActivity.Section.LIBRARY);
        updateColors();
        show(browse, !searching, animated);
        show(search, searching, animated);
        if (searching) {
            field.requestFocus();
            AndroidUtilities.showKeyboard(field);
        } else {
            hideKeyboard();
            if (field.length() > 0) {
                setText("");
            }
        }
    }

    private static void show(View view, boolean shown, boolean animated) {
        view.animate().cancel();
        if (!animated) {
            view.setAlpha(shown ? 1 : 0);
            view.setVisibility(shown ? VISIBLE : INVISIBLE);
            return;
        }
        view.setVisibility(VISIBLE);
        view.animate().alpha(shown ? 1 : 0).setDuration(200).setInterpolator(CubicBezierInterpolator.DEFAULT).withEndAction(() -> {
            if (!shown) {
                view.setVisibility(INVISIBLE);
            }
        }).start();
    }

    // The text of the field as if it was typed; the caller of a whole query searches for it itself.
    void setText(String text) {
        silent = !text.isEmpty();
        field.setText(text);
        field.setSelection(field.length());
        silent = false;
        if (!text.isEmpty()) {
            hideKeyboard();
        }
    }

    void hideKeyboard() {
        if (field.isFocused()) {
            AndroidUtilities.hideKeyboard(field);
            field.clearFocus();
        }
    }

    void updateColors() {
        for (TextView view : new TextView[]{home, library}) {
            view.setTextColor(view.isSelected() ? PlumaMusicUi.accent(resourcesProvider) : PlumaMusicUi.text(resourcesProvider));
            PlumaMusicUi.round(view, view.isSelected() ? PlumaMusicUi.fill(resourcesProvider) : 0, resourcesProvider, 18);
        }
        final int icon = PlumaMusicUi.text(resourcesProvider), gray = PlumaMusicUi.gray(resourcesProvider);
        PlumaMusicUi.tint(searchButton, icon);
        PlumaMusicUi.tint(backButton, icon);
        PlumaMusicUi.tint(clearButton, gray);
        PlumaMusicUi.tint(fieldIcon, gray);
        field.setTextColor(icon);
        field.setHintTextColor(gray);
        field.setCursorColor(PlumaMusicUi.accent(resourcesProvider));
    }

    private void updateAvatar() {
        final TLRPC.User user = UserConfig.getInstance(screen.getCurrentAccount()).getCurrentUser();
        final AvatarDrawable drawable = new AvatarDrawable();
        if (user != null) {
            drawable.setInfo(user);
            avatar.getImageReceiver().setCurrentAccount(screen.getCurrentAccount());
            avatar.setForUserOrChat(user, drawable);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(getPaddingTop() + ActionBar.getCurrentActionBarHeight(), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotificationCenter.getInstance(screen.getCurrentAccount()).addObserver(this, NotificationCenter.mainUserInfoChanged);
        updateAvatar();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        NotificationCenter.getInstance(screen.getCurrentAccount()).removeObserver(this, NotificationCenter.mainUserInfoChanged);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        updateAvatar();
    }
}
