package fr.neamar.kiss.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import fr.neamar.kiss.R;
import fr.neamar.kiss.result.AppResult;
import fr.neamar.kiss.result.Result;
import fr.neamar.kiss.utils.DrawableUtils;

/**
 * Right-edge curved radial action menu for search/history items,
 * ported from kiss-recents' ContextMenuOverlay and adapted for all KISS Result types.
 */
public class CurvedContextMenuOverlay extends ViewGroup {

    public interface Callback {
        void onRequestClose();

        void onExternalAction(@NonNull Result<?> result);

        void onFavoriteToggled(@NonNull Result<?> result, boolean isNowFavorite);

        void onRemoveFromHistory(int adapterPosition, @NonNull Result<?> result);

        void onShowMoreOptions(int adapterPosition, @NonNull Result<?> result, @Nullable View anchorView);
    }

    private final int buttonSizePx;
    private final int stepPx;
    private final float baseRightMarginPx;
    private final float arcBowPx;
    private final float verticalPaddingPx;
    private final float slideOffsetPx;

    private final ImageButton btnInfo;
    private final ImageButton btnFavorite;
    private final ImageButton btnRemoveHistory;
    private final ImageButton btnUninstall;
    private final ImageButton btnMore;
    private final ImageButton btnBack;
    private final List<ImageButton> visibleButtons = new ArrayList<>(6);

    @Nullable
    private Callback callback;
    @Nullable
    private Result<?> targetResult;
    private int targetAdapterPosition = -1;
    @Nullable
    private View targetAnchorView;
    private float anchorCenterY = -1f;
    private float progress = 0f;

    public CurvedContextMenuOverlay(@NonNull Context context) {
        this(context, null);
    }

    public CurvedContextMenuOverlay(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CurvedContextMenuOverlay(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setClipChildren(false);
        setClipToPadding(false);

        buttonSizePx = DrawableUtils.dpToPx(context, 44f);
        stepPx = DrawableUtils.dpToPx(context, 52f);
        baseRightMarginPx = DrawableUtils.dpToPx(context, 14f);
        arcBowPx = DrawableUtils.dpToPx(context, 16f);
        verticalPaddingPx = DrawableUtils.dpToPx(context, 12f);
        slideOffsetPx = DrawableUtils.dpToPx(context, 28f);

        btnInfo = createArcButton(context, R.drawable.ic_action_info, R.string.menu_app_details, v -> {
            Result<?> r = targetResult;
            closeMenu();
            if (r instanceof AppResult) {
                if (callback != null) {
                    callback.onExternalAction(r);
                }
                ((AppResult) r).openAppDetails(getContext());
            }
        });

        btnFavorite = createArcButton(context, R.drawable.ic_action_keep_outline, R.string.menu_favorites_add, v -> {
            Result<?> r = targetResult;
            if (r != null && r.isAllowedAsFavoritePublic()) {
                boolean nowFav = r.toggleFavoritePublic(getContext());
                updateFavoriteButtonVisual(nowFav);
                if (callback != null) {
                    callback.onFavoriteToggled(r, nowFav);
                }
            }
        });

        btnRemoveHistory = createArcButton(context, R.drawable.ic_close, R.string.menu_remove, v -> {
            Result<?> r = targetResult;
            int pos = targetAdapterPosition;
            closeMenu();
            if (r != null && callback != null) {
                callback.onRemoveFromHistory(pos, r);
            }
        });

        btnUninstall = createArcButton(context, R.drawable.ic_action_uninstall, R.string.menu_app_uninstall, v -> {
            Result<?> r = targetResult;
            closeMenu();
            if (r instanceof AppResult) {
                if (callback != null) {
                    callback.onExternalAction(r);
                }
                ((AppResult) r).openUninstall(getContext());
            }
        });

        btnMore = createArcButton(context, R.drawable.ic_menu, R.string.menu_more_options, v -> {
            Result<?> r = targetResult;
            int pos = targetAdapterPosition;
            View anchor = targetAnchorView;
            closeMenu();
            if (r != null && callback != null) {
                callback.onShowMoreOptions(pos, r, anchor);
            }
        });

        btnBack = createArcButton(context, R.drawable.ic_action_back, R.string.cd_exit_menu, v -> closeMenu());
    }

    private ImageButton createArcButton(Context context, int iconRes, int contentDescRes, OnClickListener listener) {
        ImageButton btn = new ImageButton(context);
        btn.setBackgroundResource(R.drawable.context_arc_button_bg);
        btn.setImageResource(iconRes);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = DrawableUtils.dpToPx(context, 10f);
        btn.setPadding(pad, pad, pad, pad);
        btn.setContentDescription(context.getString(contentDescRes));
        btn.setOnClickListener(listener);
        addView(btn, new LayoutParams(buttonSizePx, buttonSizePx));
        return btn;
    }

    public void setCallback(@Nullable Callback callback) {
        this.callback = callback;
    }

    public void bindTarget(int adapterPosition, @Nullable Result<?> result, @Nullable View anchorView, float centerYInOverlay) {
        this.targetAdapterPosition = adapterPosition;
        this.targetResult = result;
        this.targetAnchorView = anchorView;
        this.anchorCenterY = centerYInOverlay;

        visibleButtons.clear();
        Context ctx = getContext();

        if (result instanceof AppResult && !result.getPojo().isDisabled()) {
            btnInfo.setVisibility(View.VISIBLE);
            visibleButtons.add(btnInfo);
        } else {
            btnInfo.setVisibility(View.GONE);
        }

        if (result != null && result.isAllowedAsFavoritePublic()) {
            btnFavorite.setVisibility(View.VISIBLE);
            updateFavoriteButtonVisual(result.isFavoritePublic(ctx));
            visibleButtons.add(btnFavorite);
        } else {
            btnFavorite.setVisibility(View.GONE);
        }

        if (result != null && result.isShowingHistoryPublic() && result.canRemoveFromHistoryPublic(ctx)) {
            btnRemoveHistory.setVisibility(View.VISIBLE);
            visibleButtons.add(btnRemoveHistory);
        } else {
            btnRemoveHistory.setVisibility(View.GONE);
        }

        if (result instanceof AppResult && ((AppResult) result).canUninstall(ctx)) {
            btnUninstall.setVisibility(View.VISIBLE);
            visibleButtons.add(btnUninstall);
        } else {
            btnUninstall.setVisibility(View.GONE);
        }

        if (result != null) {
            btnMore.setVisibility(View.VISIBLE);
            visibleButtons.add(btnMore);
        } else {
            btnMore.setVisibility(View.GONE);
        }

        btnBack.setVisibility(View.VISIBLE);
        visibleButtons.add(btnBack);

        layoutButtons();
    }

    public void updateAnchorCenterY(float centerYInOverlay) {
        this.anchorCenterY = centerYInOverlay;
        layoutButtons();
    }

    public void setProgress(float nextProgress) {
        float clamped = clamp(nextProgress, 0f, 1f);
        this.progress = clamped;
        if (clamped > 0.01f) {
            if (getVisibility() != View.VISIBLE) {
                setVisibility(View.VISIBLE);
            }
            layoutButtons();
        } else if (getVisibility() != View.GONE) {
            setVisibility(View.GONE);
        }
    }

    public float getProgress() {
        return progress;
    }

    public boolean isMenuOpen() {
        return progress > 0.05f && getVisibility() == View.VISIBLE;
    }

    public boolean isTouchInsideButton(float localX, float localY) {
        if (!isMenuOpen()) {
            return false;
        }
        for (int i = 0; i < visibleButtons.size(); i++) {
            ImageButton btn = visibleButtons.get(i);
            float left = btn.getLeft() + btn.getTranslationX();
            float top = btn.getTop() + btn.getTranslationY();
            float right = left + btn.getWidth();
            float bottom = top + btn.getHeight();
            if (localX >= left && localX <= right && localY >= top && localY <= bottom) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public Result<?> getTargetResult() {
        return targetResult;
    }

    public int getTargetAdapterPosition() {
        return targetAdapterPosition;
    }

    private void closeMenu() {
        if (callback != null) {
            callback.onRequestClose();
        } else {
            setProgress(0f);
        }
    }

    private void updateFavoriteButtonVisual(boolean isFavorite) {
        if (isFavorite) {
            btnFavorite.setImageResource(R.drawable.ic_action_keep_filled);
            btnFavorite.setColorFilter(0xFFFF5277);
            btnFavorite.setContentDescription(getContext().getString(R.string.menu_favorites_remove));
        } else {
            btnFavorite.setImageResource(R.drawable.ic_action_keep_outline);
            btnFavorite.clearColorFilter();
            btnFavorite.setContentDescription(getContext().getString(R.string.menu_favorites_add));
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(w, h);
        int btnSpec = MeasureSpec.makeMeasureSpec(buttonSizePx, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != GONE) {
                child.measure(btnSpec, btnSpec);
            }
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        layoutButtons();
    }

    private void layoutButtons() {
        if (progress <= 0.01f || visibleButtons.isEmpty()) {
            return;
        }
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }

        int m = visibleButtons.size();
        float totalSpan = (m - 1) * stepPx;
        float halfSpan = totalSpan * 0.5f + buttonSizePx * 0.5f;
        float minCenterY = halfSpan + verticalPaddingPx;
        float maxCenterY = height - halfSpan - verticalPaddingPx;
        float rawAnchorY = anchorCenterY >= 0f ? anchorCenterY : height * 0.5f;
        float arcCenterY = clamp(rawAnchorY, Math.min(minCenterY, height * 0.5f), Math.max(minCenterY, maxCenterY));

        float halfDenom = Math.max(1f, (m - 1) * 0.5f);

        for (int i = 0; i < m; i++) {
            ImageButton btn = visibleButtons.get(i);
            float offsetIdx = i - (m - 1) * 0.5f;
            float norm = offsetIdx / halfDenom;
            float btnCenterY = arcCenterY + offsetIdx * stepPx;
            float rightInset = baseRightMarginPx + arcBowPx * (norm * norm);
            int left = Math.round(width - rightInset - buttonSizePx);
            int top = Math.round(btnCenterY - buttonSizePx * 0.5f);

            if (btn.getMeasuredWidth() != buttonSizePx || btn.getMeasuredHeight() != buttonSizePx || btn.isLayoutRequested()) {
                int btnSpec = MeasureSpec.makeMeasureSpec(buttonSizePx, MeasureSpec.EXACTLY);
                btn.measure(btnSpec, btnSpec);
            }
            btn.layout(left, top, left + buttonSizePx, top + buttonSizePx);

            float stagger = i * 0.045f;
            float localP = clamp((progress - stagger) / Math.max(0.01f, 1f - stagger), 0f, 1f);
            btn.setAlpha(localP);
            float scale = 0.65f + 0.35f * localP;
            btn.setScaleX(scale);
            btn.setScaleY(scale);
            btn.setTranslationX((1f - localP) * slideOffsetPx);
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
