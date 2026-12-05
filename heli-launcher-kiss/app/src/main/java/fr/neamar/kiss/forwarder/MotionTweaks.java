package fr.neamar.kiss.forwarder;

import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.result.Result;
import fr.neamar.kiss.ui.AnimatedListView;
import fr.neamar.kiss.ui.CurvedContextMenuOverlay;
import fr.neamar.kiss.ui.OpenSesameOverlay;

/**
 * Coordinates enhanced motion physics, curved swipe context menu,
 * swipe-to-dismiss, dynamic scrollbar, and Open Sesame launch cards
 * ported from kiss-recents into KISS Launcher.
 */
public class MotionTweaks extends Forwarder {

    private AnimatedListView list;
    private View resultLayout;
    private View emptyListView;
    private View externalFavoriteBar;
    private View searchEditLayout;
    private CurvedContextMenuOverlay contextOverlay;
    private OpenSesameOverlay openSesameOverlay;

    private boolean launchEntranceAnim = true;
    private boolean openSesame = true;
    private boolean curvedContextMenu = true;

    MotionTweaks(MainActivity mainActivity) {
        super(mainActivity);
    }

    void onCreate() {
        list = mainActivity.list;
        resultLayout = mainActivity.listContainer;
        emptyListView = mainActivity.emptyListView;
        externalFavoriteBar = mainActivity.findViewById(R.id.externalFavoriteBar);
        searchEditLayout = mainActivity.findViewById(R.id.searchEditLayout);
        contextOverlay = mainActivity.findViewById(R.id.curvedContextMenu);
        openSesameOverlay = mainActivity.findViewById(R.id.openSesameOverlay);

        if (list != null) {
            list.setMotionCallback(new AnimatedListView.MotionCallback() {
                @Override
                public boolean canDismissItem(int adapterPosition) {
                    Result<?> result = getResultAt(adapterPosition);
                    return result != null
                            && result.isShowingHistoryPublic()
                            && result.canRemoveFromHistoryPublic(mainActivity);
                }

                @Override
                public void onDismissItem(int adapterPosition) {
                    Result<?> result = getResultAt(adapterPosition);
                    if (result != null && mainActivity.adapter != null) {
                        result.removeFromResultsAndHistoryPublic(mainActivity, mainActivity.adapter);
                    }
                }

                @Override
                public void onOpenContextMenu(int adapterPosition, @NonNull View anchorView, float centerYInList) {
                    Result<?> result = getResultAt(adapterPosition);
                    if (result != null && contextOverlay != null) {
                        contextOverlay.bindTarget(adapterPosition, result, anchorView, centerYInList);
                    }
                }

                @Override
                public void onContextMenuProgress(float progress, float anchorCenterYInList) {
                    if (contextOverlay != null) {
                        contextOverlay.updateAnchorCenterY(anchorCenterYInList);
                        contextOverlay.setProgress(progress);
                    }
                }

                @Override
                public void onLaunchTransitionChanged(float alphaFactor, float translationXPx) {
                    if (emptyListView != null && list != null && list.isExitActive()) {
                        emptyListView.setAlpha(alphaFactor);
                        emptyListView.setTranslationX(translationXPx);
                    }
                }
            });
        }

        if (contextOverlay != null) {
            contextOverlay.setCallback(new CurvedContextMenuOverlay.Callback() {
                @Override
                public void onRequestClose() {
                    if (list != null) {
                        list.closeContextMenu();
                    }
                }

                @Override
                public void onExternalAction(@NonNull Result<?> result) {
                    if (list != null) {
                        list.releaseGrab();
                    }
                }

                @Override
                public void onFavoriteToggled(@NonNull Result<?> result, boolean isNowFavorite) {
                    if (prefs.getBoolean("exclude-favorites-history", true)
                            && result.isShowingHistoryPublic()
                            && list != null) {
                        list.closeContextMenu();
                    }
                }

                @Override
                public void onRemoveFromHistory(int adapterPosition, @NonNull Result<?> result) {
                    if (mainActivity.adapter != null) {
                        result.removeFromResultsAndHistoryPublic(mainActivity, mainActivity.adapter);
                    }
                }

                @Override
                public void onShowMoreOptions(int adapterPosition, @NonNull Result<?> result, @Nullable View anchorView) {
                    if (mainActivity.adapter == null
                            || adapterPosition < 0
                            || adapterPosition >= mainActivity.adapter.getCount()) {
                        return;
                    }
                    View targetView = anchorView != null ? anchorView : list;
                    if (targetView != null) {
                        mainActivity.adapter.onLongClick(adapterPosition, targetView);
                    }
                }
            });
        }

        syncPreferences();
    }

    void onResume() {
        syncPreferences();

        if (openSesameOverlay != null) {
            openSesameOverlay.reset();
        }
        applyOpenSesameSiblingFade(0f);

        if (emptyListView != null) {
            emptyListView.setAlpha(1f);
            emptyListView.setTranslationX(0f);
        }

        if (list != null) {
            list.cancelLaunchExitAnimation();
            list.closeContextMenu();
            list.triggerLaunchEntranceIfEnabled();
        }
    }

    void onPause() {
        if (list != null) {
            list.closeContextMenu();
            list.cancelLaunchExitAnimation();
        }
        if (emptyListView != null) {
            emptyListView.setAlpha(1f);
            emptyListView.setTranslationX(0f);
        }
        if (openSesameOverlay == null || !openSesameOverlay.isActive()) {
            applyOpenSesameSiblingFade(0f);
        }
    }

    void onDestroy() {
        if (openSesameOverlay != null) {
            openSesameOverlay.reset();
        }
        if (list != null) {
            list.resetMotionState();
            list.setMotionCallback(null);
        }
        if (contextOverlay != null) {
            contextOverlay.setCallback(null);
        }
    }

    void onDisplayKissBar(boolean display) {
        if (list != null) {
            list.closeContextMenu();
            if (launchEntranceAnim) {
                list.triggerLaunchEntranceIfEnabled();
            }
        }
    }

    public void onItemClick(int position, View v) {
        if (list != null && list.isContextMenuOpen()) {
            list.closeContextMenu();
            return;
        }
        if (openSesame && openSesameOverlay != null && !openSesameOverlay.isActive()) {
            Result<?> result = getResultAt(position);
            if (result != null && result.supportsOpenSesame()) {
                launchWithOpenSesame(v, result, () -> {
                    if (mainActivity.adapter != null) {
                        mainActivity.adapter.onClick(position, v);
                    }
                });
                return;
            }
        }
        if (mainActivity.adapter != null) {
            mainActivity.adapter.onClick(position, v);
        }
    }

    public boolean onItemLongClick(int position, View v) {
        if (mainActivity.adapter == null) {
            return true;
        }
        if (curvedContextMenu && list != null && position >= 0 && position < mainActivity.adapter.getCount()) {
            if (v != null) {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                list.openContextMenuForPosition(position, v);
                return true;
            }
        }
        mainActivity.adapter.onLongClick(position, v);
        return true;
    }

    public void onFavoriteClick(@NonNull View v, @NonNull Result<?> result) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (openSesame && openSesameOverlay != null && !openSesameOverlay.isActive()
                && result.supportsOpenSesame()) {
            launchWithOpenSesame(v, result, () -> result.fastLaunch(mainActivity, v));
            return;
        }
        result.fastLaunch(mainActivity, v);
    }

    public boolean handleBackPressed() {
        if (openSesameOverlay != null && openSesameOverlay.isActive()) {
            return true;
        }
        if (list != null && list.isContextMenuOpen()) {
            list.closeContextMenu();
            return true;
        }
        return false;
    }

    public boolean tryAnimatedExit(@NonNull Runnable onFinish) {
        if (list != null && launchEntranceAnim) {
            return list.startLaunchExitAnimation(onFinish);
        }
        return false;
    }

    public boolean dispatchTouchEvent(@NonNull MotionEvent ev) {
        if (openSesameOverlay != null && openSesameOverlay.isActive()) {
            return true;
        }
        if (contextOverlay != null && contextOverlay.isMenuOpen() && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (isTouchInsideViewBounds(contextOverlay, ev.getRawX(), ev.getRawY())) {
                int[] overlayLoc = new int[2];
                contextOverlay.getLocationOnScreen(overlayLoc);
                float localX = ev.getRawX() - overlayLoc[0];
                float localY = ev.getRawY() - overlayLoc[1];
                if (contextOverlay.isTouchInsideButton(localX, localY)) {
                    return false;
                }
            }
            // Allow swiping right/left directly inside the result list to drag/close the context menu
            if (list != null && isTouchInsideViewBounds(list, ev.getRawX(), ev.getRawY())) {
                return false;
            }
            if (list != null) {
                list.closeContextMenu();
            }
            return true;
        }
        return false;
    }

    private void syncPreferences() {
        launchEntranceAnim = prefs.getBoolean("launch-entrance-anim", true);
        openSesame = prefs.getBoolean("open-sesame", true);
        curvedContextMenu = prefs.getBoolean("curved-context-menu", true);
        boolean showScrollbar = prefs.getBoolean("show-scrollbar", true);

        if (list != null) {
            list.setCarouselArc(prefs.getBoolean("carousel-arc", true));
            list.setCarouselDepthEffects(prefs.getBoolean("carousel-depth-effects", true));
            list.setTiltSwayOvershoot(prefs.getBoolean("tilt-sway-overshoot", true));
            list.setTactileScrollSnapping(prefs.getBoolean("tactile-scroll-snapping", true));
            list.setLaunchEntranceAnim(launchEntranceAnim);
            list.setCurvedContextMenu(curvedContextMenu);
            list.setSwipeToDismiss(prefs.getBoolean("swipe-to-dismiss", true));
            list.setShowScrollbar(showScrollbar);
            if (!showScrollbar) {
                list.setVerticalScrollBarEnabled(!prefs.getBoolean("history-hide", false));
            }
        }
    }

    private void launchWithOpenSesame(@Nullable View sourceView, @NonNull Result<?> result, @NonNull Runnable launchAction) {
        if (openSesameOverlay == null) {
            Result.withSuppressLaunchAnimation(true, launchAction);
            return;
        }
        if (list != null) {
            list.releaseGrab();
        }
        openSesameOverlay.launch(result, sourceView, launchAction, this::applyOpenSesameSiblingFade);
    }

    private void applyOpenSesameSiblingFade(float progress) {
        float uiAlpha = Math.max(0f, 1f - progress * 2.2f);
        if (resultLayout != null) {
            resultLayout.setAlpha(uiAlpha);
        }
        if (externalFavoriteBar != null) {
            externalFavoriteBar.setAlpha(uiAlpha);
        }
        if (searchEditLayout != null) {
            searchEditLayout.setAlpha(uiAlpha);
        }
        if (emptyListView != null) {
            emptyListView.setAlpha(uiAlpha);
        }
    }

    @Nullable
    private Result<?> getResultAt(int position) {
        if (mainActivity.adapter == null || position < 0 || position >= mainActivity.adapter.getCount()) {
            return null;
        }
        return mainActivity.adapter.getItem(position);
    }

    private static boolean isTouchInsideViewBounds(@NonNull View view, float rawX, float rawY) {
        if (view.getVisibility() != View.VISIBLE || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return false;
        }
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        return rawX >= loc[0] && rawX <= loc[0] + view.getWidth()
                && rawY >= loc[1] && rawY <= loc[1] + view.getHeight();
    }
}
