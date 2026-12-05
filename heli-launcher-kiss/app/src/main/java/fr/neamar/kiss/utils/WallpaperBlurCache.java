package fr.neamar.kiss.utils;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Caches a Dual-Kawase blurred static wallpaper bitmap keyed by system wallpaper ID when
 * WallpaperManager allows read access. On restricted Android 13+ configurations without storage
 * access, returns null cleanly so native cross-window blur takes over when supported.
 */
public final class WallpaperBlurCache {

    private static final long MIN_RETRY_MS = 10_000L;
    private static final long WALLPAPER_ID_CHECK_INTERVAL_MS = 2_000L;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean LOADING = new AtomicBoolean(false);

    @Nullable
    private static volatile Bitmap cachedBlurred;
    private static volatile int cachedWallpaperId = Integer.MIN_VALUE;
    private static volatile int lastObservedWallpaperId = Integer.MIN_VALUE;
    private static volatile long lastWallpaperIdCheckMs = 0L;
    private static volatile long lastAttemptMs = 0L;

    private WallpaperBlurCache() {
    }

    @Nullable
    public static Bitmap get(@NonNull Context context) {
        return get(context, null);
    }

    @Nullable
    public static Bitmap get(@NonNull Context context, @Nullable Runnable onReady) {
        Bitmap current = cachedBlurred;
        if (current != null && !current.isRecycled()) {
            int currentId = readWallpaperIdCached(context, false);
            if (currentId == Integer.MIN_VALUE || cachedWallpaperId == currentId) {
                return current;
            }
        }
        requestAsyncIfNeeded(context, onReady);
        return null;
    }

    public static void requestAsyncIfNeeded(@NonNull Context context, @Nullable Runnable onReady) {
        int freshId = readWallpaperIdCached(context, true);
        Bitmap existing = cachedBlurred;
        if (existing != null && !existing.isRecycled()
                && (freshId == Integer.MIN_VALUE || cachedWallpaperId == freshId)) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (lastAttemptMs > 0L && (now - lastAttemptMs) < MIN_RETRY_MS
                && (freshId == Integer.MIN_VALUE || freshId == cachedWallpaperId)) {
            return;
        }
        if (!LOADING.compareAndSet(false, true)) {
            return;
        }
        lastAttemptMs = now;
        final Context appContext = context.getApplicationContext();
        final int targetWallpaperId = freshId != Integer.MIN_VALUE ? freshId : readWallpaperId(appContext);
        Utilities.getDefaultExecutor().execute(() -> {
            Bitmap blurred = null;
            try {
                WallpaperManager wm = WallpaperManager.getInstance(appContext);
                if (wm != null && wm.getWallpaperInfo() == null) {
                    Drawable drawable = wm.peekDrawable();
                    if (drawable == null) {
                        drawable = wm.getDrawable();
                    }
                    if (drawable != null) {
                        Bitmap raw = DrawableUtils.drawableToBitmap(drawable);
                        if (raw != null && !raw.isRecycled() && raw.getWidth() > 1 && raw.getHeight() > 1) {
                            blurred = DualKawaseBlur.blur(raw, 4, 1.75f);
                        }
                    }
                }
            } catch (SecurityException | RuntimeException | OutOfMemoryError ignored) {
                blurred = null;
            } finally {
                if (blurred != null) {
                    cachedBlurred = blurred;
                    cachedWallpaperId = targetWallpaperId;
                    lastObservedWallpaperId = targetWallpaperId;
                    lastWallpaperIdCheckMs = SystemClock.uptimeMillis();
                }
                LOADING.set(false);
                if (blurred != null && onReady != null) {
                    MAIN_HANDLER.post(onReady);
                }
            }
        });
    }

    public static void invalidate() {
        cachedBlurred = null;
        cachedWallpaperId = Integer.MIN_VALUE;
        lastObservedWallpaperId = Integer.MIN_VALUE;
        lastWallpaperIdCheckMs = 0L;
        lastAttemptMs = 0L;
    }

    private static int readWallpaperIdCached(@NonNull Context context, boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && lastWallpaperIdCheckMs > 0L
                && (now - lastWallpaperIdCheckMs) < WALLPAPER_ID_CHECK_INTERVAL_MS) {
            return lastObservedWallpaperId;
        }
        int id = readWallpaperId(context);
        lastObservedWallpaperId = id;
        lastWallpaperIdCheckMs = now;
        return id;
    }

    private static int readWallpaperId(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return Integer.MIN_VALUE;
        }
        try {
            WallpaperManager wm = WallpaperManager.getInstance(context);
            return wm != null ? wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) : Integer.MIN_VALUE;
        } catch (Throwable ignored) {
            return Integer.MIN_VALUE;
        }
    }
}
