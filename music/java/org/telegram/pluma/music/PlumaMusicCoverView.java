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
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.audioinfo.AudioInfo;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackupImageView;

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
        final boolean large = side >= 90 && (item.kind == PlumaMusicItem.Kind.MIX || item.kind == PlumaMusicItem.Kind.PLAYLIST || item.kind == PlumaMusicItem.Kind.CHART);
        set(item.cover, item, side, radius, item.round(), new Drawn(item.colors, large ? item.title : null, icon(item.kind)));
    }

    void set(TL_plumaMusic.TL_plumaMusicTrack track, int side, float radius) {
        set(track.cover, track, side, radius, false, new Drawn(null, null, R.drawable.files_music));
    }

    // The picture of any music the app plays: the one inside of the file, or the file's thumb.
    void set(MessageObject message, int side, float radius) {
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
            setImage(null, null, null, null, drawn, null);
        } else {
            final TLRPC.PhotoSize stripped = strippedSize(photo);
            final String filter = side + "_" + side;
            setImage(ImageLocation.getForPhoto(size, photo), filter,
                    stripped == null ? null : ImageLocation.getForPhoto(stripped, photo), stripped == null ? null : filter + "_b", drawn, photo);
        }
        invalidate();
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
