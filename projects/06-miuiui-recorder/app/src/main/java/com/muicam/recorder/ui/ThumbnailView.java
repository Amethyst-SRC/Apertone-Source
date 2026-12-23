package com.miuicam.recorder.ui;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.MediaStore.Files.FileColumns;
import android.util.AttributeSet;
import android.util.Log;
import android.util.Size;
import android.view.View;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Most recently saved photo or video, with the same media URI used for review. */
public class ThumbnailView extends View {
    private static final Executor LOADER = Executors.newSingleThreadExecutor();
    private static final String TAG = "MCAM_THUMB";
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path clip = new Path();
    private final Rect source = new Rect();
    private final RectF dst = new RectF();
    private final ContentResolver resolver;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable reload = this::refresh;
    private final ContentObserver observer = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) {
            removeCallbacks(reload);
            postDelayed(reload, 180);
        }
    };
    private int generation;
    private Uri displayedUri;
    private Bitmap bitmap;

    public ThumbnailView(Context context) { this(context, null); }

    public ThumbnailView(Context context, AttributeSet attrs) {
        super(context, attrs);
        resolver = context.getContentResolver();
        setFocusable(true);
        setContentDescription("最近照片或视频");
    }

    public Uri displayedUri() { return displayedUri; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        resolver.registerContentObserver(Uri.parse("content://media"), true, observer);
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        resolver.unregisterContentObserver(observer);
        removeCallbacks(reload);
        generation++;
        super.onDetachedFromWindow();
    }

    public void refresh() { showPublished(null); }

    public void showPublished(Uri item) {
        final int request = ++generation;
        int target = Math.max(getWidth(), getHeight());
        final int size = target > 0 ? target : getResources().getDimensionPixelSize(
                com.miuicam.recorder.R.dimen.thumb_size);
        LOADER.execute(() -> {
            Uri uri = null;
            Bitmap image = null;
            try {
                // Legacy saves are scanned asynchronously. The media observer reloads
                // the indexed URI once the scanner has finished.
                uri = item != null && ContentResolver.SCHEME_CONTENT.equals(item.getScheme())
                        ? item : newest();
                if (uri != null) image = load(uri, size);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Cannot load thumbnail for " + uri, e);
            }
            Uri result = uri;
            Bitmap thumbnail = image;
            main.post(() -> {
                if (generation != request || !isAttachedToWindow()) return;
                displayedUri = result;
                bitmap = thumbnail;
                invalidate();
                Log.d(TAG, "media=" + result + " thumbnail=" + (thumbnail != null));
            });
        });
    }

    private Uri newest() {
        boolean volumes = Build.VERSION.SDK_INT >= 29;
        String[] projection = volumes ? new String[]{FileColumns._ID, FileColumns.MEDIA_TYPE, FileColumns.VOLUME_NAME}
                : new String[]{FileColumns._ID, FileColumns.MEDIA_TYPE};
        String selection = FileColumns.MEDIA_TYPE + " IN (?,?) AND " + FileColumns.SIZE + ">0";
        if (volumes) selection += " AND " + FileColumns.IS_PENDING + "=0";
        if (Build.VERSION.SDK_INT >= 30) selection += " AND " + FileColumns.IS_TRASHED + "=0";
        String[] types = {String.valueOf(FileColumns.MEDIA_TYPE_IMAGE), String.valueOf(FileColumns.MEDIA_TYPE_VIDEO)};
        try (Cursor c = resolver.query(MediaStore.Files.getContentUri("external"), projection,
                selection, types, FileColumns.DATE_ADDED + " DESC, " + FileColumns._ID + " DESC")) {
            if (c == null || !c.moveToFirst()) return null;
            String volume = volumes ? c.getString(2) : "external";
            Uri collection = c.getInt(1) == FileColumns.MEDIA_TYPE_VIDEO
                    ? MediaStore.Video.Media.getContentUri(volume) : MediaStore.Images.Media.getContentUri(volume);
            return ContentUris.withAppendedId(collection, c.getLong(0));
        }
    }

    private Bitmap load(Uri uri, int size) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            return resolver.loadThumbnail(uri, new Size(size, size), null);
        }
        long id = ContentUris.parseId(uri);
        String mime = resolver.getType(uri);
        return mime != null && mime.startsWith("video/")
                ? MediaStore.Video.Thumbnails.getThumbnail(resolver, id, MediaStore.Video.Thumbnails.MINI_KIND, null)
                : MediaStore.Images.Thumbnails.getThumbnail(resolver, id, MediaStore.Images.Thumbnails.MINI_KIND, null);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        dst.set(0, 0, w, h);
        float radius = Math.min(w, h) * .081f;
        clip.reset();
        clip.addRoundRect(dst, radius, radius, Path.Direction.CW);
    }

    @Override protected void onDraw(Canvas canvas) {
        int saved = canvas.save();
        canvas.clipPath(clip);
        if (bitmap == null) {
            canvas.drawColor(0x33ffffff);
        } else {
            int side = Math.min(bitmap.getWidth(), bitmap.getHeight());
            int left = (bitmap.getWidth() - side) / 2;
            int top = (bitmap.getHeight() - side) / 2;
            source.set(left, top, left + side, top + side);
            canvas.drawBitmap(bitmap, source, dst, paint);
        }
        canvas.restoreToCount(saved);
    }
}

