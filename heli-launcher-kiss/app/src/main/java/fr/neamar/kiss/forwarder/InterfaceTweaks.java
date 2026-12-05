package fr.neamar.kiss.forwarder;

import static androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
import static androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO;
import static androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.RelativeLayout;

import androidx.annotation.AttrRes;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StyleableRes;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.UIColors;
import fr.neamar.kiss.result.TagDummyResult;
import fr.neamar.kiss.ui.WallpaperClearLayout;
import fr.neamar.kiss.utils.DrawableUtils;
import fr.neamar.kiss.utils.ViewGroupUtils;
import fr.neamar.kiss.utils.WallpaperBlurCache;

// Deals with any settings in the "User Interface" setting sub-screen
public class InterfaceTweaks extends Forwarder {
    InterfaceTweaks(MainActivity mainActivity) {
        super(mainActivity);

        // Setting the theme needs to be done before setContentView()
        applyTheme(mainActivity, prefs);
    }

    public static void applyTheme(Activity act, SharedPreferences prefs) {
        String theme = getTheme(prefs);
        switch (theme) {
            case "transparent":
                act.setTheme(R.style.AppThemeTransparent);
                break;
            case "semi-transparent":
                act.setTheme(R.style.AppThemeSemiTransparent);
                break;
            case "amoled-dark":
                act.setTheme(R.style.AppThemeAmoledDark);
                break;
            case "opaque":
            default:
                act.setTheme(R.style.AppTheme);
        }

        UIColors.applyOverlay(act, prefs);

        switch (prefs.getString("results-size", "")) {
            case "smallest":
                act.getTheme().applyStyle(R.style.OverlayResultSizeSmallest, true);
                break;
            case "small":
                act.getTheme().applyStyle(R.style.OverlayResultSizeSmall, true);
                break;
            case "medium":
                act.getTheme().applyStyle(R.style.OverlayResultSizeMedium, true);
                break;
            case "large":
                act.getTheme().applyStyle(R.style.OverlayResultSizeLarge, true);
                break;
            case "largest":
                act.getTheme().applyStyle(R.style.OverlayResultSizeLargest, true);
                break;
            case "default":
            default:
                act.getTheme().applyStyle(R.style.OverlayResultSizeStandard, true);
                break;
        }

        if (prefs.getBoolean("icons-hide", false)) {
            act.getTheme().applyStyle(R.style.OverlayResultSizeNoIcons, true);
        }

        if (act instanceof MainActivity && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            applyMainSystemBarInsets(act);
        } else {
            applySystemBarInsets(act.getWindow().getDecorView());
        }
    }

    public static void applySettingsTheme(Activity act, SharedPreferences prefs) {
        String theme = getTheme(prefs);
        switch (theme) {
            case "amoled-dark":
                act.setTheme(R.style.SettingThemeAmoledDark);
                break;
            case "opaque":
            case "semi-transparent":
            case "transparent":
            default:
                act.setTheme(R.style.SettingTheme);
                break;
        }
        UIColors.applyAccentColor(act);
        UIColors.updateThemePrimaryColor(act);
    }

    public static void setDefaultNightMode(@NonNull Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        // special handling of amoled dark theme, there is no light version for this
        String theme = getTheme(prefs);
        if ("amoled-dark".equals(theme)) {
            AppCompatDelegate.setDefaultNightMode(MODE_NIGHT_YES);
            return;
        }

        String darkMode = prefs.getString("night-mode", "follow-system");
        switch (darkMode) {
            case "follow-system":
                AppCompatDelegate.setDefaultNightMode(MODE_NIGHT_FOLLOW_SYSTEM);
                break;
            case "yes":
                AppCompatDelegate.setDefaultNightMode(MODE_NIGHT_YES);
                break;
            case "no":
            default:
                AppCompatDelegate.setDefaultNightMode(MODE_NIGHT_NO);
                break;
        }
    }

    private static String getTheme(SharedPreferences prefs) {
        return prefs.getString("theme", "transparent");
    }

    private static void applyMainSystemBarInsets(Activity act) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Window window = act.getWindow();
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, false);
                View decorView = window.getDecorView();
                InsetsPadding insetsPadding = new InsetsPadding(decorView, decorView);
                ViewCompat.setOnApplyWindowInsetsListener(decorView, insetsPadding);
                ViewCompat.setWindowInsetsAnimationCallback(decorView, insetsPadding);
            }
        }
    }

    private static void applySystemBarInsets(View view) {
        applySystemBarInsets(view, view);
    }

    /**
     * Pad {@code view} for the system bars, giving the top inset to {@code topView}.
     * The status bar can't be colored anymore on edge-to-edge, so settings extend their toolbar behind it instead.
     */
    public static void applySystemBarInsets(View view, View topView) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            InsetsPadding insetsPadding = new InsetsPadding(view, topView);
            ViewCompat.setOnApplyWindowInsetsListener(view, insetsPadding);
            ViewCompat.setWindowInsetsAnimationCallback(view, insetsPadding);
        }
    }

    /**
     * Applies the system bars and keyboard insets as padding, following the keyboard precisely on every frame
     * while it slides in or out instead of jumping to its final position when the animation starts.
     */
    private static class InsetsPadding extends WindowInsetsAnimationCompat.Callback implements androidx.core.view.OnApplyWindowInsetsListener {
        private static final int TYPES = WindowInsetsCompat.Type.systemBars()
                | WindowInsetsCompat.Type.displayCutout()
                | WindowInsetsCompat.Type.ime();
        private final View view;
        private final View topView;
        private final Set<WindowInsetsAnimationCompat> activeImeAnimations = new HashSet<>();

        InsetsPadding(View view, View topView) {
            super(DISPATCH_MODE_STOP);
            this.view = view;
            this.topView = topView;
        }

        private static void applyPaddingIfChanged(View target, int left, int top, int right, int bottom) {
            if (target.getPaddingLeft() != left
                    || target.getPaddingTop() != top
                    || target.getPaddingRight() != right
                    || target.getPaddingBottom() != bottom) {
                target.setPadding(left, top, right, bottom);
            }
        }

        @NonNull
        @Override
        public WindowInsetsCompat onApplyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat insets) {
            Insets systemAndIme = insets.getInsets(TYPES);
            int bottom = activeImeAnimations.isEmpty() ? systemAndIme.bottom : v.getPaddingBottom();
            if (topView == v) {
                applyPaddingIfChanged(v, systemAndIme.left, systemAndIme.top, systemAndIme.right, bottom);
            } else {
                applyPaddingIfChanged(v, systemAndIme.left, 0, systemAndIme.right, bottom);
                applyPaddingIfChanged(topView, topView.getPaddingLeft(), systemAndIme.top, topView.getPaddingRight(), topView.getPaddingBottom());
            }
            return WindowInsetsCompat.CONSUMED;
        }

        @Override
        public void onPrepare(@NonNull WindowInsetsAnimationCompat animation) {
            if ((animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) {
                activeImeAnimations.add(animation);
            }
        }

        @NonNull
        @Override
        public WindowInsetsCompat onProgress(@NonNull WindowInsetsCompat insets, @NonNull List<WindowInsetsAnimationCompat> runningAnimations) {
            boolean imeRunning = false;
            for (WindowInsetsAnimationCompat anim : runningAnimations) {
                if ((anim.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) {
                    imeRunning = true;
                    break;
                }
            }
            if (imeRunning || !activeImeAnimations.isEmpty()) {
                Insets systemAndIme = insets.getInsets(TYPES);
                applyPaddingIfChanged(view, systemAndIme.left, view.getPaddingTop(), systemAndIme.right, systemAndIme.bottom);
            }
            return insets;
        }

        @Override
        public void onEnd(@NonNull WindowInsetsAnimationCompat animation) {
            if ((animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) {
                activeImeAnimations.remove(animation);
                if (activeImeAnimations.isEmpty()) {
                    WindowInsetsCompat rootInsets = ViewCompat.getRootWindowInsets(view);
                    if (rootInsets != null) {
                        onApplyWindowInsets(view, rootInsets);
                    } else {
                        ViewCompat.requestApplyInsets(view);
                    }
                }
            }
        }
    }

    void onCreate() {
        UIColors.clearColorCache();
        UIColors.updateThemePrimaryColor(mainActivity);
        applyRoundedCorners(mainActivity);
        syncWallpaperAndViewport();
        swapKissButtonWithMenu(mainActivity);

        // Transparent Search and Favorites bar
        if (prefs.getBoolean("transparent-favorites", true) && isExternalFavoriteBarEnabled()) {
            mainActivity.favoritesBar.setBackgroundResource(android.R.color.transparent);
            mainActivity.favoritesBar.setElevation(0f);
        }
        if (prefs.getBoolean("transparent-search", false)) {
            View searchEditLayout = mainActivity.findViewById(R.id.searchEditLayout);
            searchEditLayout.setBackgroundResource(android.R.color.transparent);
            searchEditLayout.setElevation(0f);
            mainActivity.searchEditText.setBackgroundResource(android.R.color.transparent);

            @ColorInt int textColor = UIColors.getResultColor(mainActivity);
            mainActivity.searchEditText.setTextColor(textColor);

            float textShadowRadius = getTextShadowRadius();
            @ColorInt int shadowColor = getResultShadowColor();
            mainActivity.searchEditText.setShadowLayer(textShadowRadius, 1, 2, shadowColor);

            @ColorInt int primaryColor = UIColors.getPrimaryColor(mainActivity);
            mainActivity.menuButton.setImageTintList(ColorStateList.valueOf(primaryColor));
            mainActivity.clearButton.setImageTintList(ColorStateList.valueOf(primaryColor));
        }

        if (prefs.getBoolean("pref-hide-search-bar-hint", false)) {
            mainActivity.searchEditText.setHint("");
        }

        // Shift the separator by the icon slot, so it follows result size and hidden icons
        Drawable divider = mainActivity.list.getDivider();
        if (divider != null) {
            TypedArray a = mainActivity.obtainStyledAttributes(new int[]{R.attr.resultIconSize});
            int inset = a.getDimensionPixelSize(0, 0) + mainActivity.getResources().getDimensionPixelSize(R.dimen.result_separator_margin);
            a.recycle();
            int dividerHeight = mainActivity.list.getDividerHeight();
            // The icon slot is on the right in RTL layouts
            boolean rtl = mainActivity.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            mainActivity.list.setDivider(new InsetDrawable(divider, rtl ? 0 : inset, 0, rtl ? inset : 0, 0));
            mainActivity.list.setDividerHeight(dividerHeight);
        }

        if (prefs.getBoolean("large-result-list-margins", false)) {
            ViewGroup.LayoutParams params = mainActivity.listContainer.getLayoutParams();
            if (params instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams marginLayoutParams = (ViewGroup.MarginLayoutParams) params;

                int size = mainActivity.getResources().getDimensionPixelSize(R.dimen.list_margin_horizontal_large);
                marginLayoutParams.setMargins(size, marginLayoutParams.topMargin, size, marginLayoutParams.bottomMargin);
                marginLayoutParams.setMarginStart(size);
                marginLayoutParams.setMarginEnd(size);
            }
        }
    }

    void onResume() {
        boolean largeSearchBar = prefs.getBoolean("large-search-bar", false);
        Resources res = mainActivity.getResources();
        int searchHeight;
        if (largeSearchBar) {
            searchHeight = res.getDimensionPixelSize(R.dimen.large_bar_height);
        } else {
            searchHeight = res.getDimensionPixelSize(R.dimen.bar_height);
        }

        mainActivity.findViewById(R.id.searchEditLayout).getLayoutParams().height = searchHeight;
        mainActivity.kissBar.getLayoutParams().height = searchHeight;
        mainActivity.findViewById(R.id.embeddedFavoritesBar).getLayoutParams().height = searchHeight;
        syncWallpaperAndViewport();
    }

    private void syncWallpaperAndViewport() {
        applyWindowWallpaper(mainActivity, prefs);
        boolean wallpaperOn = isWallpaperEnabled(prefs);
        boolean blurEnabled = wallpaperOn && isBlurEnabled(prefs);
        View root = mainActivity.findViewById(R.id.mainRoot);
        if (root instanceof WallpaperClearLayout) {
            WallpaperClearLayout clearRoot = (WallpaperClearLayout) root;
            clearRoot.setClearTransparentViewport(wallpaperOn);
            clearRoot.setWallpaperBlurEnabled(blurEnabled);
            clearRoot.setDarkWallpaperOverlay(wallpaperOn && prefs.getBoolean("wallpaper-dim-overlay", false));
        }

        if (blurEnabled) {
            final WeakReference<MainActivity> activityRef = new WeakReference<>(mainActivity);
            WallpaperBlurCache.requestAsyncIfNeeded(mainActivity, () -> {
                MainActivity activity = activityRef.get();
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                applyWindowWallpaper(activity, prefs);
                View mainRoot = activity.findViewById(R.id.mainRoot);
                if (mainRoot != null) {
                    mainRoot.invalidate();
                }
                if (activity.getWindow() != null) {
                    activity.getWindow().getDecorView().invalidate();
                }
            });
        }
    }

    public static boolean isWallpaperEnabled(SharedPreferences prefs) {
        String wallpaperStyle = prefs.getString("theme-wallpaper", "default");
        if ("enabled".equals(wallpaperStyle)) {
            return true;
        }
        if ("disabled".equals(wallpaperStyle) || "disabled-light".equals(wallpaperStyle)) {
            return false;
        }
        return !"amoled-dark".equals(getTheme(prefs));
    }

    public static boolean isBlurEnabled(SharedPreferences prefs) {
        return prefs.getBoolean("wallpaper-blur", false);
    }

    public static boolean isCrossWindowBlurSupported(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return false;
        }
        WindowManager wm = context.getSystemService(WindowManager.class);
        return wm != null && wm.isCrossWindowBlurEnabled();
    }

    public static void applyWindowWallpaper(Activity act, SharedPreferences prefs) {
        Window window = act.getWindow();
        if (window == null) {
            return;
        }
        boolean wallpaperOn = isWallpaperEnabled(prefs);
        if (wallpaperOn) {
            final boolean blurEnabled = isBlurEnabled(prefs);
            final boolean dimOverlay = prefs.getBoolean("wallpaper-dim-overlay", false);
            final Bitmap cachedBlur = blurEnabled ? WallpaperBlurCache.get(act) : null;
            final boolean nativeBlur = blurEnabled && cachedBlur == null && isCrossWindowBlurSupported(act);

            window.setFormat(PixelFormat.TRANSLUCENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
            applyWindowBlurState(act, window, nativeBlur);

            final WeakReference<Activity> actRef = new WeakReference<>(act);
            window.setBackgroundDrawable(new Drawable() {
                private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
                private final Rect srcRect = new Rect();
                private final Rect dstRect = new Rect();

                @Override
                public void draw(@NonNull Canvas canvas) {
                    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
                    Activity host = actRef.get();
                    if (blurEnabled && host != null) {
                        Bitmap blurred = WallpaperBlurCache.get(host, this::invalidateSelf);
                        if (blurred != null && !blurred.isRecycled()) {
                            drawCenterCrop(canvas, blurred, bitmapPaint, srcRect, dstRect);
                        }
                    }
                    if (dimOverlay) {
                        canvas.drawColor(0x4D000000, PorterDuff.Mode.SRC_OVER);
                    }
                }

                @Override
                public void setAlpha(int alpha) {
                }

                @Override
                public void setColorFilter(@Nullable ColorFilter colorFilter) {
                }

                @Override
                @SuppressWarnings("deprecation")
                public int getOpacity() {
                    return PixelFormat.TRANSLUCENT;
                }
            });
        } else {
            applyWindowBlurState(act, window, false);
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
            window.setFormat(PixelFormat.OPAQUE);
            try (TypedArray ta = act.obtainStyledAttributes(new int[]{android.R.attr.windowBackground})) {
                Drawable bg = ta.getDrawable(0);
                window.setBackgroundDrawable(bg != null ? bg : new ColorDrawable(Color.BLACK));
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static void applyWindowBlurState(Activity act, Window window, boolean nativeBlur) {
        WindowManager.LayoutParams lp = window.getAttributes();
        if (nativeBlur) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                lp.setBlurBehindRadius(DrawableUtils.dpToPx(act, 26f));
            }
            lp.dimAmount = 0f;
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                lp.setBlurBehindRadius(0);
            }
        }
        window.setAttributes(lp);
    }

    public static void drawCenterCrop(
            @NonNull Canvas canvas,
            @NonNull Bitmap bitmap,
            @NonNull Paint paint,
            @NonNull Rect srcRect,
            @NonNull Rect dstRect) {
        int canvasW = canvas.getWidth();
        int canvasH = canvas.getHeight();
        int bmpW = bitmap.getWidth();
        int bmpH = bitmap.getHeight();
        if (canvasW <= 0 || canvasH <= 0 || bmpW <= 0 || bmpH <= 0) {
            return;
        }
        float canvasRatio = (float) canvasW / canvasH;
        float bmpRatio = (float) bmpW / bmpH;
        if (bmpRatio > canvasRatio) {
            int cropW = Math.max(1, Math.round(bmpH * canvasRatio));
            int left = (bmpW - cropW) / 2;
            srcRect.set(left, 0, left + cropW, bmpH);
        } else {
            int cropH = Math.max(1, Math.round(bmpW / canvasRatio));
            int top = (bmpH - cropH) / 2;
            srcRect.set(0, top, bmpW, top + cropH);
        }
        dstRect.set(0, 0, canvasW, canvasH);
        canvas.drawBitmap(bitmap, srcRect, dstRect, paint);
    }

    private void applyRoundedCorners(MainActivity mainActivity) {
        float opaqueElevation = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 2f, mainActivity.getResources().getDisplayMetrics());
        int listBgColor = resolveAttrColor(mainActivity, R.attr.listBackgroundColor, Color.WHITE);
        int searchBgColor = resolveAttrColor(mainActivity, R.attr.searchBackgroundColor, Color.WHITE);

        View externalFav = mainActivity.findViewById(R.id.externalFavoriteBar);
        View searchEditLayout = mainActivity.findViewById(R.id.searchEditLayout);
        View resultLayout = mainActivity.findViewById(R.id.resultLayout);
        View emptyView = mainActivity.findViewById(R.id.main_empty);

        if (prefs.getBoolean("pref-rounded-bars", true)) {
            mainActivity.kissBar.setBackgroundResource(R.drawable.rounded_kiss_bar);
            externalFav.setBackgroundResource(R.drawable.rounded_search_bar);
            searchEditLayout.setBackgroundResource(R.drawable.rounded_search_bar);
        }

        // Prevent elevation shadow outline artifacts on transparent / semi-transparent bars & list
        externalFav.setElevation(Color.alpha(searchBgColor) == 255 ? opaqueElevation : 0f);
        searchEditLayout.setElevation(Color.alpha(searchBgColor) == 255 ? opaqueElevation : 0f);
        resultLayout.setElevation(Color.alpha(listBgColor) == 255 ? opaqueElevation : 0f);

        if (prefs.getBoolean("pref-rounded-list", false) && Color.alpha(listBgColor) > 0) {
            resultLayout.setBackgroundResource(R.drawable.rounded_result_layout);
            emptyView.setBackgroundResource(R.drawable.rounded_result_layout);
            // clip list content to rounded corners
            mainActivity.listContainer.setClipToOutline(true);
        } else {
            mainActivity.listContainer.setClipToOutline(false);
        }
    }

    private static int resolveAttrColor(Context context, @AttrRes int attr, int fallback) {
        try (TypedArray ta = context.obtainStyledAttributes(new int[]{attr})) {
            return ta.getColor(0, fallback);
        }
    }

    private void swapKissButtonWithMenu(MainActivity mainActivity) {
        if (prefs.getBoolean("pref-swap-kiss-button-with-menu", false)) {
            // swap the content from the left and right button wrappers
            List<View> leftHandSideViews = ViewGroupUtils.removeAndGetDirectChildren(mainActivity.rightHandSideButtonsWrapper);
            List<View> rightHandSideViews = ViewGroupUtils.removeAndGetDirectChildren(mainActivity.leftHandSideButtonsWrapper);
            ViewGroupUtils.addAllViews(mainActivity.rightHandSideButtonsWrapper, rightHandSideViews);
            ViewGroupUtils.addAllViews(mainActivity.leftHandSideButtonsWrapper, leftHandSideViews);
            // align whiteLauncherButton to the right
            RelativeLayout.LayoutParams layoutParams = (RelativeLayout.LayoutParams) mainActivity.whiteLauncherButton.getLayoutParams();
            layoutParams.addRule(RelativeLayout.ALIGN_PARENT_RIGHT, 1);
            layoutParams.addRule(RelativeLayout.ALIGN_PARENT_LEFT, 0);
            layoutParams.addRule(RelativeLayout.ALIGN_PARENT_END, 1);
            layoutParams.addRule(RelativeLayout.ALIGN_PARENT_START, 0);
            // align embeddedFavoritesBar to the left of whiteLauncherButton
            layoutParams = (RelativeLayout.LayoutParams) mainActivity.findViewById(R.id.embeddedFavoritesBar).getLayoutParams();
            layoutParams.addRule(RelativeLayout.RIGHT_OF, 0);
            layoutParams.addRule(RelativeLayout.LEFT_OF, mainActivity.whiteLauncherButton.getId());
            layoutParams.addRule(RelativeLayout.END_OF, 0);
            layoutParams.addRule(RelativeLayout.START_OF, mainActivity.whiteLauncherButton.getId());
        }
    }

    /**
     * @return result shadow color from theme
     */
    @ColorInt
    private int getResultShadowColor() {
        @StyleableRes int[] attrs = new int[]{R.attr.resultShadowColor};
        try (TypedArray ta = mainActivity.obtainStyledAttributes(attrs)) {
            return ta.getColor(0, Color.BLACK);
        }
    }

    /**
     * @return text shadow radius from theme
     */
    private float getTextShadowRadius() {
        @StyleableRes int[] attrs = new int[]{R.attr.textShadowRadius};
        try (TypedArray ta = mainActivity.obtainStyledAttributes(attrs)) {
            return ta.getFloat(0, 0);
        }
    }
    private boolean isExternalFavoriteBarEnabled() {
        return prefs.getBoolean("enable-favorites-bar", true);
    }

    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        UIColors.clearColorCache();
        UIColors.updateThemePrimaryColor(mainActivity);
        TagDummyResult.resetShape();
    }
}
