package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.audioinfo.AudioInfo;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackupImageView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

// The picture of an album, an artist, a playlist or a track: the photo the server gives, with a thin
// line around it, so that a light one does not melt into the screen; or a drawn one, in the
// colours of its place, for what has none. All of them come from Pluma.
class PlumaMusicCoverView extends BackupImageView {
    private final Theme.ResourcesProvider resourcesProvider;
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float radius;
    private boolean round;

    PlumaMusicCoverView(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Math.max(1, dp(0.33f)));
        setWillNotDraw(false);
    }

    // side is the size of the view, and radius of its corners, in dp; the title is drawn on a large
    // picture that has no photo, an icon on a small one.
    void set(PlumaMusicItem item, int side, float radius) {
        if (item.kind == PlumaMusicItem.Kind.TRACK) {
            set((TL_plumaMusic.TL_plumaMusicTrack) item.source, side, radius);
            return;
        }
        want(null, 0, 0);
        final boolean large = side >= 90 && (item.kind == PlumaMusicItem.Kind.MIX || item.kind == PlumaMusicItem.Kind.PLAYLIST || item.kind == PlumaMusicItem.Kind.CHART);
        set(item.cover, item, side, radius, item.round(), new Drawn(item.colors, large ? item.title : null, icon(item.kind)));
    }

    void set(TL_plumaMusic.TL_plumaMusicTrack track, int side, float radius) {
        want(track, side, radius);
        set(track.cover, track, side, radius, false, new Drawn(null, null, R.drawable.files_music));
    }

    // --- A cover that is found later ---

    private TL_plumaMusic.TL_plumaMusicTrack bare;
    private int bareSide;
    private float bareRadius;
    private final PlumaMusicCovers.Waiter waiter = () -> {
        final TL_plumaMusic.TL_plumaMusicTrack track = bare;
        if (track != null) {
            getImageReceiver().setCrossfadeWithOldImage(true);
            set(track, bareSide, bareRadius);
        }
    };

    private void want(TL_plumaMusic.TL_plumaMusicTrack track, int side, float radius) {
        if (bare != null && bare != track) {
            covers().forget(bare, waiter);
        }
        bare = null;
        if (track != null && track.cover == null) {
            covers().want(track, waiter);
            if (track.cover == null) {
                bare = track;
                bareSide = side;
                bareRadius = radius;
            }
        }
    }

    private static PlumaMusicCovers covers() {
        return PlumaMusicCovers.getInstance(UserConfig.selectedAccount);
    }

    // The picture of any music the app plays: the one inside of the file, or the file's thumb.
    void set(MessageObject message, int side, float radius) {
        want(null, 0, 0);
        final Drawn drawn = new Drawn(null, null, R.drawable.files_music);
        getImageReceiver().setCurrentAccount(message.currentAccount);
        set(null, message, side, radius, false, drawn);
        final AudioInfo info = MediaController.getInstance().isPlayingMessage(message) ? MediaController.getInstance().getAudioInfo() : null;
        final TLRPC.Document document = message.getDocument();
        final TLRPC.PhotoSize thumb = document == null ? null : FileLoader.getClosestPhotoSizeWithSize(document.thumbs, dp(side));
        if (info != null && info.getCover() != null) {
            setImageBitmap(info.getCover());
        } else if (thumb instanceof TLRPC.TL_photoSize || thumb instanceof TLRPC.TL_photoSizeProgressive) {
            setImage(ImageLocation.getForDocument(thumb, document), side + "_" + side, null, null, drawn, message);
        }
    }

    void set(TLRPC.Photo photo, Object parent, int side, float radius, boolean round, Drawable drawn) {
        this.radius = radius;
        this.round = round;
        setRoundRadius(dp(round ? side / 2f : radius));
        if (drawn instanceof Drawn) {
            ((Drawn) drawn).resolve(resourcesProvider);
            ((Drawn) drawn).setRadius(dp(round ? side / 2f : radius));
        }
        final TLRPC.PhotoSize size = photo == null ? null : FileLoader.getClosestPhotoSizeWithSize(photo.sizes, dp(side));
        if (size == null) {
            load = null;
            setImage(null, null, null, null, drawn, null);
        } else {
            final String filter = side + "_" + side;
            final Seen ready = ready(photo.id, side);
            final TLRPC.PhotoSize stripped = ready == null ? strippedSize(photo) : null;
            final ImageLocation thumb = ready != null ? ready.location : stripped == null ? null : ImageLocation.getForPhoto(stripped, photo);
            load = () -> setImage(ImageLocation.getForPhoto(size, photo), filter, thumb, ready != null ? ready.filter : thumb == null ? null : filter + "_b", drawn, photo);
            load.run();
            remember(photo.id, new Seen(ImageLocation.getForPhoto(size, photo), filter, side));
        }
        again = 0;
        removeCallbacks(check);
        if (size != null) {
            postDelayed(check, CHECK_MS);
        }
        invalidate();
    }

    // --- A picture that has been shown stays sharp ---

    // The sizes of a photo the section has shown: while one of them is in the memory, the same photo
    // of another size starts from it and not from a blur.
    private static final class Seen {
        final ImageLocation location;
        final String filter;
        final int side;

        Seen(ImageLocation location, String filter, int side) {
            this.location = location;
            this.filter = filter;
            this.side = side;
        }
    }

    private static final int MOST_SEEN = 400;
    private static final LinkedHashMap<Long, ArrayList<Seen>> seen = new LinkedHashMap<Long, ArrayList<Seen>>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, ArrayList<Seen>> eldest) {
            return size() > MOST_SEEN;
        }
    };

    private static void remember(long photo, Seen shown) {
        ArrayList<Seen> sizes = seen.get(photo);
        if (sizes == null) {
            seen.put(photo, sizes = new ArrayList<>(2));
        }
        for (Seen size : sizes) {
            if (size.side == shown.side) {
                return;
            }
        }
        sizes.add(shown);
    }

    // The largest one in the memory that is not the asked one itself.
    private static Seen ready(long photo, int side) {
        final ArrayList<Seen> sizes = seen.get(photo);
        Seen best = null;
        if (sizes != null) {
            for (Seen size : sizes) {
                if (size.side != side && (best == null || size.side > best.side) && size.location.location != null
                        && ImageLoader.getInstance().isInMemCache(size.location.getKey(null, null, false) + "@" + size.filter, false)) {
                    best = size;
                }
            }
        }
        return best;
    }

    // A picture whose loading was cut off is asked for again: nothing else would ever ask, and it
    // would stay blurred until its page is opened.
    private static final long CHECK_MS = 5000;
    private static final int MOST_AGAIN = 4;
    private Runnable load;
    private int again;
    private final Runnable check = this::check;

    private void check() {
        if (load == null || getImageReceiver().hasImageLoaded() || !isAttachedToWindow() || again >= MOST_AGAIN) {
            return;
        }
        again++;
        getImageReceiver().cancelLoadImage();
        load.run();
        postDelayed(check, CHECK_MS * (again + 1));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(check);
        if (load != null) {
            postDelayed(check, CHECK_MS);
        }
        if (bare != null) {
            covers().want(bare, waiter);
            if (bare.cover != null) {
                waiter.onCover();
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(check);
        if (bare != null) {
            covers().forget(bare, waiter);
        }
    }

    private static TLRPC.PhotoSize strippedSize(TLRPC.Photo photo) {
        for (TLRPC.PhotoSize size : photo.sizes) {
            if (size instanceof TLRPC.TL_photoStrippedSize) {
                return size;
            }
        }
        return null;
    }

    private static int icon(PlumaMusicItem.Kind kind) {
        switch (kind) {
            case ARTIST:
            case STATION:
                return R.drawable.msg_openprofile;
            case CHART:
                return R.drawable.msg_stats;
            case LIKED:
                return R.drawable.media_like_active;
            case RECENT:
                return R.drawable.msg_recent;
            case DOWNLOADS:
                return R.drawable.msg_download;
            default:
                return R.drawable.files_music;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        border.setColor(Theme.multAlpha(PlumaMusicUi.text(resourcesProvider), 0.1f));
        final float half = border.getStrokeWidth() / 2, r = round ? getWidth() / 2f : dp(radius);
        canvas.drawRoundRect(half, half, getWidth() - half, getHeight() - half, r, r, border);
    }

    // A drawn picture: a gradient with a light spot and two circles, a title or an icon over it.
    static final class Drawn extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint spot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint circle = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();
        private final int[] colors;
        private final CharSequence title;
        private final Drawable icon;
        private int plain, plainIcon;
        private float radius;
        private StaticLayout layout;
        private int laidWidth;

        // colors is null for a plain grey place of a picture.
        Drawn(int[] colors, CharSequence title, int icon) {
            this.colors = colors;
            this.title = title;
            this.icon = icon == 0 ? null : org.telegram.messenger.ApplicationLoader.applicationContext.getResources().getDrawable(icon).mutate();
            text.setColor(0xffffffff);
            text.setTypeface(AndroidUtilities.bold());
            circle.setStyle(Paint.Style.STROKE);
        }

        void resolve(Theme.ResourcesProvider resourcesProvider) {
            plain = PlumaMusicUi.fill(resourcesProvider);
            plainIcon = PlumaMusicUi.gray(resourcesProvider);
            if (icon != null) {
                icon.setColorFilter(new PorterDuffColorFilter(colors == null ? plainIcon : 0xffffffff, PorterDuff.Mode.SRC_IN));
            }
        }

        void setRadius(float radius) {
            this.radius = radius;
        }

        @Override
        protected void onBoundsChange(android.graphics.Rect bounds) {
            if (colors == null) {
                return;
            }
            final float w = bounds.width(), h = bounds.height();
            paint.setShader(new LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom, colors[0], colors[1], Shader.TileMode.CLAMP));
            if (w > 0 && h > 0) {
                spot.setShader(new RadialGradient(bounds.left + w * 0.82f, bounds.top + h * 0.2f, Math.max(w, h) * 0.55f,
                        colors[2], colors[2] & 0x00ffffff, Shader.TileMode.CLAMP));
            }
        }

        @Override
        public void draw(Canvas canvas) {
            rect.set(getBounds());
            if (rect.isEmpty()) {
                return;
            }
            final float w = rect.width();
            canvas.save();
            clip.rewind();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            canvas.clipPath(clip);
            if (colors == null) {
                paint.setColor(plain);
                canvas.drawRect(rect, paint);
            } else {
                canvas.drawRect(rect, paint);
                canvas.drawRect(rect, spot);
                circle.setStrokeWidth(Math.max(1, w * 0.012f));
                final float x = rect.left + w * 0.12f, y = rect.bottom - w * 0.08f;
                circle.setColor(0x38ffffff);
                canvas.drawCircle(x, y, w * 0.47f, circle);
                circle.setColor(0x24ffffff);
                canvas.drawCircle(x, y, w * 0.31f, circle);
            }
            if (title != null) {
                drawTitle(canvas, w);
            } else if (icon != null) {
                final int side = (int) Math.min(w * 0.46f, dp(64));
                final int left = (int) (rect.centerX() - side / 2f), top = (int) (rect.centerY() - side / 2f);
                icon.setBounds(left, top, left + side, top + side);
                icon.draw(canvas);
            }
            canvas.restore();
        }

        private void drawTitle(Canvas canvas, float w) {
            final int margin = (int) (w * 0.09f), width = (int) w - margin * 2;
            if (width <= 0) {
                return;
            }
            if (layout == null || laidWidth != width) {
                laidWidth = width;
                text.setTextSize(Math.max(dp(12), w * 0.125f));
                layout = StaticLayout.Builder.obtain(title, 0, title.length(), text, width).setMaxLines(3)
                        .setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build();
            }
            canvas.save();
            canvas.translate(rect.left + margin, rect.bottom - margin - layout.getHeight());
            layout.draw(canvas);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            spot.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
