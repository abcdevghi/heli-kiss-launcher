package fr.neamar.kiss.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import fr.neamar.kiss.R;
import fr.neamar.kiss.UIColors;
import fr.neamar.kiss.result.Result;
import fr.neamar.kiss.utils.DrawableUtils;
import fr.neamar.kiss.utils.IconColorUtils;

/**
 * Full-screen "Open Sesame" card expansion overlay ported from kiss-recents.
 * Expands from the tapped item/favorite bounds cleanly to fullscreen while fading sibling UI.
 */
public class OpenSesameOverlay extends FrameLayout {

    public interface ProgressListener {
        void onOpenSesameProgress(float progress);
    }

    private static final long EXPAND_DURATION_MS = 190L;
    private static final long STUCK_FALLBACK_RESET_MS = 900L;
    private static final Interpolator FAST_OUT_SLOW_IN = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    private final FrameLayout cardContainer;
    private final LinearLayout cardContent;
    private final ImageView iconView;
    private final TextView titleView;
    private final GradientDrawable cardBackground;
    private final float baseCornerRadiusPx;
    private final float strokeWidthPx;

    @ColorInt
    private int cardFillColor = 0xFF14171E;
    @ColorInt
    private int cardOutlineColor = UIColors.COLOR_DEFAULT;

    private float startLeft;
    private float startTop;
    private float startWidth;
    private float startHeight;
    private float progress = 0f;
    private boolean active = false;

    @Nullable
    private ValueAnimator animator;
    @Nullable
    private ProgressListener activeProgressListener;
    @Nullable
    private Runnable stuckSafetyRunnable;

    public OpenSesameOverlay(@NonNull Context context) {
        this(context, null);
    }

    public OpenSesameOverlay(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public OpenSesameOverlay(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setClipChildren(false);
        setClipToPadding(false);

        baseCornerRadiusPx = getResources().getDimension(R.dimen.open_sesame_card_corner_radius);
        strokeWidthPx = DrawableUtils.dpToPx(context, 1.5f);

        cardBackground = new GradientDrawable();
        cardBackground.setCornerRadius(baseCornerRadiusPx);

        cardContainer = new FrameLayout(context);
        cardContainer.setBackground(cardBackground);
        cardContainer.setClipToOutline(true);

        cardContent = new LinearLayout(context);
        cardContent.setOrientation(LinearLayout.VERTICAL);
        cardContent.setGravity(Gravity.CENTER);
        int contentPad = DrawableUtils.dpToPx(context, 16f);
        cardContent.setPadding(contentPad, contentPad, contentPad, contentPad);

        iconView = new ImageView(context);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int iconSize = DrawableUtils.dpToPx(context, 52f);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        cardContent.addView(iconView, iconLp);

        titleView = new TextView(context);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = DrawableUtils.dpToPx(context, 10f);
        cardContent.addView(titleView, titleLp);

        LayoutParams contentLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        cardContainer.addView(cardContent, contentLp);

        addView(cardContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setVisibility(View.GONE);
    }

    public boolean isActive() {
        return active;
    }

    public void launch(
            @NonNull Result<?> result,
            @Nullable View sourceView,
            @NonNull Runnable launchAction,
            @Nullable ProgressListener progressListener) {
        if (active) {
            return;
        }
        int rootW = getWidth();
        int rootH = getHeight();
        if (rootW <= 0 || rootH <= 0) {
            Result.withSuppressLaunchAnimation(true, launchAction);
            return;
        }

        cancelAnimator();
        clearStuckCallback();

        if (sourceView != null && sourceView.getWidth() > 0 && sourceView.getHeight() > 0) {
            int[] rootLoc = new int[2];
            int[] srcLoc = new int[2];
            getLocationInWindow(rootLoc);
            sourceView.getLocationInWindow(srcLoc);
            startLeft = srcLoc[0] - rootLoc[0];
            startTop = srcLoc[1] - rootLoc[1];
            startWidth = Math.max(1f, sourceView.getWidth() * sourceView.getScaleX());
            startHeight = Math.max(1f, sourceView.getHeight() * sourceView.getScaleY());
        } else {
            float hMargin = DrawableUtils.dpToPx(getContext(), 22f);
            startLeft = hMargin;
            startWidth = Math.max(1f, rootW - 2f * hMargin);
            startHeight = getResources().getDimensionPixelSize(R.dimen.result_height);
            startTop = (rootH - startHeight) * 0.5f;
        }

        Drawable icon = findSourceIconDrawable(sourceView);
        if (icon == null) {
            icon = result.getDrawable(getContext());
        }
        Drawable iconCopy = null;
        if (icon != null && icon.getConstantState() != null) {
            iconCopy = icon.getConstantState().newDrawable(getResources());
        }
        iconView.setImageDrawable(iconCopy != null ? iconCopy : icon);
        iconView.setVisibility(icon != null ? View.VISIBLE : View.GONE);

        String label = result.toString();
        titleView.setText(label != null ? label : "");

        int fallbackAccent = UIColors.getPrimaryColor(getContext());
        cardOutlineColor = IconColorUtils.extractDominantColor(icon, fallbackAccent);
        cardFillColor = ColorUtils.blendARGB(0xFF14171E, cardOutlineColor, 0.18f);

        active = true;
        progress = 0f;
        activeProgressListener = progressListener;
        setVisibility(View.VISIBLE);
        bringToFront();
        applyLayout(rootW, rootH);

        if (activeProgressListener != null) {
            activeProgressListener.onOpenSesameProgress(0f);
        }

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(EXPAND_DURATION_MS);
        animator.setInterpolator(FAST_OUT_SLOW_IN);
        animator.addUpdateListener(anim -> {
            progress = (float) anim.getAnimatedValue();
            applyLayout(getWidth(), getHeight());
            if (activeProgressListener != null) {
                activeProgressListener.onOpenSesameProgress(progress);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled || !active) {
                    return;
                }
                progress = 1f;
                applyLayout(getWidth(), getHeight());
                if (activeProgressListener != null) {
                    activeProgressListener.onOpenSesameProgress(1f);
                }
                Result.withSuppressLaunchAnimation(true, launchAction);

                // Safety reset in case launch failed in-place (e.g. disabled app Toast without leaving activity)
                stuckSafetyRunnable = () -> {
                    if (active && isAttachedToWindow() && hasWindowFocus()) {
                        reset();
                    }
                };
                postDelayed(stuckSafetyRunnable, STUCK_FALLBACK_RESET_MS);
            }
        });
        animator.start();
    }

    public void reset() {
        clearStuckCallback();
        cancelAnimator();
        boolean wasActive = active;
        active = false;
        progress = 0f;
        iconView.setImageDrawable(null);
        setVisibility(View.GONE);
        if (wasActive && activeProgressListener != null) {
            activeProgressListener.onOpenSesameProgress(0f);
        }
        activeProgressListener = null;
    }

    private void applyLayout(int rootW, int rootH) {
        if (rootW <= 0 || rootH <= 0) {
            return;
        }
        float p = Math.max(0f, Math.min(1f, progress));
        float curLeft = startLeft + (0f - startLeft) * p;
        float curTop = startTop + (0f - startTop) * p;
        float curW = startWidth + (rootW - startWidth) * p;
        float curH = startHeight + (rootH - startHeight) * p;

        int w = Math.max(1, Math.round(curW));
        int h = Math.max(1, Math.round(curH));
        if (cardContainer.getMeasuredWidth() != w || cardContainer.getMeasuredHeight() != h) {
            cardContainer.measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
        cardContainer.layout(0, 0, w, h);
        cardContainer.setTranslationX(curLeft);
        cardContainer.setTranslationY(curTop);

        float curRadius = baseCornerRadiusPx * (1f - p);
        cardBackground.setCornerRadius(curRadius);
        cardBackground.setColor(cardFillColor);
        float uiFade = Math.max(0f, 1f - p * 2.1f);
        int outlineWithAlpha = ColorUtils.setAlphaComponent(cardOutlineColor, Math.round(255f * uiFade));
        cardBackground.setStroke(Math.round(strokeWidthPx), outlineWithAlpha);

        cardContent.setAlpha(uiFade);
        // Hide title when expanding from compact circular favorites
        titleView.setVisibility(startHeight < startWidth * 1.4f && startWidth > DrawableUtils.dpToPx(getContext(), 90f)
                ? View.VISIBLE : View.GONE);
    }

    @Nullable
    private static Drawable findSourceIconDrawable(@Nullable View sourceView) {
        if (sourceView == null) {
            return null;
        }
        int[] candidateIds = new int[]{
                R.id.item_app_icon,
                R.id.item_shortcut_icon,
                R.id.item_contact_icon,
                R.id.item_phone_icon,
                R.id.item_search_icon,
                R.id.item_setting_icon,
                R.id.favorite
        };
        for (int id : candidateIds) {
            View child = sourceView.findViewById(id);
            if (child instanceof ImageView) {
                Drawable d = ((ImageView) child).getDrawable();
                if (d != null) {
                    return d;
                }
            }
        }
        if (sourceView instanceof ImageView) {
            return ((ImageView) sourceView).getDrawable();
        }
        return null;
    }

    private void cancelAnimator() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private void clearStuckCallback() {
        if (stuckSafetyRunnable != null) {
            removeCallbacks(stuckSafetyRunnable);
            stuckSafetyRunnable = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        clearStuckCallback();
        cancelAnimator();
    }
}
