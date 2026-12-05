package fr.neamar.kiss.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.AbsListView;
import android.widget.ListAdapter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;

import fr.neamar.kiss.utils.DrawableUtils;

/**
 * Enhanced KISS ListView porting kiss-recents motion physics:
 * - Curved arc offset
 * - Distance shrink/fade + touch press grab
 * - Scroll velocity sway/tilt & elastic overscroll rubber-band
 * - Tactile scroll snapping & center-item tick haptics
 * - Staggered launch entrance & exit slide/fade
 * - Swipe-to-dismiss & curved swipe context menu trigger
 * - Dynamic auto-hiding draggable scrollbar
 * - Smooth 220ms reflow on item removal/change
 */
public class AnimatedListView extends BlockableListView {

    public interface MotionCallback {
        boolean canDismissItem(int adapterPosition);

        void onDismissItem(int adapterPosition);

        void onOpenContextMenu(int adapterPosition, @NonNull View anchorView, float centerYInList);

        void onContextMenuProgress(float progress, float anchorCenterYInList);

        void onLaunchTransitionChanged(float alphaFactor, float translationXPx);
    }

    private enum DragMode {
        NONE,
        SCROLL_VERTICAL,
        SWIPE_CONTEXT,
        SWIPE_DISMISS,
        SCROLLBAR_DRAG
    }

    private static final long NO_ITEM_ID = Long.MIN_VALUE;
    private static final float GRAB_SCALE = 0.90f;
    private static final float DISMISS_THRESHOLD_RATIO = 0.35f;
    private static final int REFLOW_DURATION_MS = 220;
    private static final long LAUNCH_ENTRANCE_DURATION_MS = 245L;
    private static final long LAUNCH_EXIT_DURATION_MS = 205L;
    private static final long SCROLLBAR_HIDE_DELAY_MS = 850L;

    private static final Interpolator LINEAR = new LinearInterpolator();
    private static final Interpolator FAST_OUT_SLOW_IN = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
    private static final Interpolator DECELERATE = new DecelerateInterpolator(1.6f);
    private static final Interpolator ENTRANCE_EASE_OUT = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    private static final Interpolator EXIT_EASE_IN = new PathInterpolator(0.35f, 0f, 0.85f, 0.65f);
    private static final Interpolator OVERSHOOT = new OvershootInterpolator(0.95f);
    private static final Interpolator ELASTIC_SNAP = new OvershootInterpolator(0.85f);
    private static final Interpolator ACCELERATE = new AccelerateInterpolator(1.4f);

    protected final HashMap<Long, ItemInfo> mItemMap = new HashMap<>();

    private final int touchSlop;
    private final int minFlingVelocity;
    private final int maxFlingVelocity;
    private final float arcMinRadiusPx;
    private final int contextShiftPx;
    private final int maxScrollSwayPx;
    private final int launchSlideDistancePx;
    private final int scrollbarHitWidthPx;
    private final int scrollbarPaddingVPx;
    private final float scrollbarOffsetXPx;
    private final float scrollbarIdleWidthPx;
    private final float scrollbarActiveWidthPx;
    private final float scrollbarMinThumbPx;

    private final Paint scrollbarTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrollbarThumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF scrollbarTrackRect = new RectF();
    private final RectF scrollbarThumbRect = new RectF();

    @Nullable
    private MotionCallback motionCallback;
    @Nullable
    private OnScrollListener externalScrollListener;

    // Motion feature toggles
    private boolean carouselArc = true;
    private boolean carouselDepthEffects = true;
    private boolean tiltSwayOvershoot = true;
    private boolean tactileScrollSnapping = true;
    private boolean launchEntranceAnim = true;
    private boolean curvedContextMenu = true;
    private boolean swipeToDismiss = true;
    private boolean showScrollbar = true;

    // Touch & gesture state
    private DragMode dragMode = DragMode.NONE;
    private float downX;
    private float downY;
    private float lastY;
    private float swipeStartX;
    private float swipeStartOffsetPx;
    private int downAdapterPos = -1;
    @Nullable
    private VelocityTracker velocityTracker;

    // Press grab state (tracked by itemId so recycling never leaks scale)
    private long grabbedItemId = NO_ITEM_ID;
    private boolean grabbed = false;
    private float grabScale = 1f;
    @Nullable
    private ValueAnimator grabAnimator;

    // Horizontal context menu & swipe-to-dismiss state
    private float horizontalSwipePx = 0f;
    private float contextMenuProgress = 0f;
    private int contextAdapterPos = -1;
    private long contextItemId = NO_ITEM_ID;
    private float contextAnchorCenterY = -1f;
    private boolean suppressContextOnHorizontalSnap = false;
    @Nullable
    private ValueAnimator horizontalAnimator;

    private int dismissingAdapterPos = -1;
    private long dismissingItemId = NO_ITEM_ID;
    private float dismissingDx = 0f;
    private boolean dismissHapticFired = false;
    private boolean animatingSingleDismiss = false;
    @Nullable
    private ValueAnimator dismissAnimator;

    // Scroll sway & elastic edge overscroll
    private float scrollSwayPx = 0f;
    @Nullable
    private ValueAnimator swayAnimator;
    private float overscrollRawPx = 0f;
    private float overscrollOffsetPx = 0f;
    @Nullable
    private ValueAnimator overscrollAnimator;

    // Scroll tracking for fling sway & tactile haptics/snap
    private int currentScrollState = OnScrollListener.SCROLL_STATE_IDLE;
    private int lastFlingTopPos = -1;
    private int lastFlingTopOffset = 0;
    private long lastFocalItemId = NO_ITEM_ID;
    private long lastHapticUptimeMs = 0L;
    private boolean suppressNextSnap = false;

    // Launch entrance / exit animation state
    private float launchEntranceProgress = 1f;
    private boolean pendingLaunchEntrance = false;
    @Nullable
    private ValueAnimator launchEntranceAnimator;
    private boolean launchExitActive = false;
    private float launchExitProgress = 0f;
    @Nullable
    private Runnable launchExitEndAction;
    @Nullable
    private ValueAnimator launchExitAnimator;

    // Reflow animation state
    private float reflowProgress = 1f;
    @Nullable
    private ValueAnimator reflowAnimator;

    // Dynamic scrollbar state
    private float scrollbarEngagement = 0f;
    private boolean scrollbarEngaged = false;
    private float scrollbarVisibility = 0f;
    private boolean scrollbarVisibilityTargetShown = false;
    @Nullable
    private ValueAnimator scrollbarAnimator;
    @Nullable
    private ValueAnimator scrollbarVisibilityAnimator;
    private final Runnable hideScrollbarRunnable = this::fadeOutScrollbar;

    public AnimatedListView(Context context) {
        this(context, null);
    }

    public AnimatedListView(Context context, AttributeSet attrs) {
        this(context, attrs, android.R.attr.listViewStyle);
    }

    public AnimatedListView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setClipChildren(false);
        setClipToPadding(false);

        ViewConfiguration vc = ViewConfiguration.get(context);
        touchSlop = vc.getScaledTouchSlop();
        minFlingVelocity = Math.round(vc.getScaledMinimumFlingVelocity() * 2.0f);
        maxFlingVelocity = vc.getScaledMaximumFlingVelocity();

        arcMinRadiusPx = DrawableUtils.dpToPx(context, 520f);
        contextShiftPx = DrawableUtils.dpToPx(context, 60f);
        maxScrollSwayPx = DrawableUtils.dpToPx(context, 14f);
        launchSlideDistancePx = DrawableUtils.dpToPx(context, 44f);
        scrollbarHitWidthPx = DrawableUtils.dpToPx(context, 20f);
        scrollbarPaddingVPx = DrawableUtils.dpToPx(context, 18f);
        float density = context.getResources().getDisplayMetrics().density;
        scrollbarOffsetXPx = 4.5f * density;
        scrollbarIdleWidthPx = Math.max(2f, 1.75f * density);
        scrollbarActiveWidthPx = Math.max(3.5f, 3.25f * density);
        scrollbarMinThumbPx = 22f * density;

        scrollbarTrackPaint.setStyle(Paint.Style.FILL);
        scrollbarTrackPaint.setColor(0x14FFFFFF);
        scrollbarThumbPaint.setStyle(Paint.Style.FILL);
        scrollbarThumbPaint.setColor(0xFFFFFFFF);

        super.setOnScrollListener(new OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                handleScrollStateChanged(scrollState);
                if (externalScrollListener != null) {
                    externalScrollListener.onScrollStateChanged(view, scrollState);
                }
            }

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                handleOnScroll(firstVisibleItem, visibleItemCount, totalItemCount);
                if (externalScrollListener != null) {
                    externalScrollListener.onScroll(view, firstVisibleItem, visibleItemCount, totalItemCount);
                }
            }
        });
    }

    @Override
    public void setOnScrollListener(@Nullable OnScrollListener l) {
        this.externalScrollListener = l;
    }

    public void setMotionCallback(@Nullable MotionCallback callback) {
        this.motionCallback = callback;
    }

    public void setCarouselArc(boolean carouselArc) {
        if (this.carouselArc != carouselArc) {
            this.carouselArc = carouselArc;
            applyMotionTransforms();
            invalidate();
        }
    }

    public void setCarouselDepthEffects(boolean carouselDepthEffects) {
        if (this.carouselDepthEffects != carouselDepthEffects) {
            this.carouselDepthEffects = carouselDepthEffects;
            if (!carouselDepthEffects) {
                cancelAnimator(grabAnimator);
                grabbed = false;
                grabbedItemId = NO_ITEM_ID;
                grabScale = 1f;
            }
            applyMotionTransforms();
            invalidate();
        }
    }

    public void setTiltSwayOvershoot(boolean tiltSwayOvershoot) {
        if (this.tiltSwayOvershoot != tiltSwayOvershoot) {
            this.tiltSwayOvershoot = tiltSwayOvershoot;
            if (!tiltSwayOvershoot) {
                cancelAnimator(swayAnimator);
                cancelAnimator(overscrollAnimator);
                scrollSwayPx = 0f;
                overscrollRawPx = 0f;
                overscrollOffsetPx = 0f;
            }
            applyMotionTransforms();
            invalidate();
        }
    }

    public void setTactileScrollSnapping(boolean tactileScrollSnapping) {
        this.tactileScrollSnapping = tactileScrollSnapping;
    }

    public void setLaunchEntranceAnim(boolean launchEntranceAnim) {
        if (this.launchEntranceAnim != launchEntranceAnim) {
            this.launchEntranceAnim = launchEntranceAnim;
            if (!launchEntranceAnim) {
                cancelAnimator(launchEntranceAnimator);
                pendingLaunchEntrance = false;
                launchEntranceProgress = 1f;
                notifyLaunchTransition();
                applyMotionTransforms();
            }
        }
    }

    public void setCurvedContextMenu(boolean curvedContextMenu) {
        if (this.curvedContextMenu != curvedContextMenu) {
            this.curvedContextMenu = curvedContextMenu;
            if (!curvedContextMenu) {
                closeContextMenu();
            }
        }
    }

    public void setSwipeToDismiss(boolean swipeToDismiss) {
        this.swipeToDismiss = swipeToDismiss;
        if (!swipeToDismiss && !animatingSingleDismiss) {
            dismissingAdapterPos = -1;
            dismissingItemId = NO_ITEM_ID;
            dismissingDx = 0f;
            applyMotionTransforms();
        }
    }

    public void setShowScrollbar(boolean showScrollbar) {
        if (this.showScrollbar != showScrollbar) {
            this.showScrollbar = showScrollbar;
            if (!showScrollbar) {
                removeCallbacks(hideScrollbarRunnable);
                cancelAnimator(scrollbarVisibilityAnimator);
                cancelAnimator(scrollbarAnimator);
                scrollbarVisibility = 0f;
                scrollbarVisibilityTargetShown = false;
                scrollbarEngaged = false;
                scrollbarEngagement = 0f;
            } else {
                setVerticalScrollBarEnabled(false);
            }
            invalidate();
        }
    }

    @Override
    public void setVerticalScrollBarEnabled(boolean verticalScrollBarEnabled) {
        // When our sleek custom scrollbar is active (and not in fastScroll all-apps alphabet mode),
        // suppress the stock system vertical bar so they never overlap.
        boolean effective = (!showScrollbar || isFastScrollEnabled()) && verticalScrollBarEnabled;
        super.setVerticalScrollBarEnabled(effective);
    }

    @Override
    public void setFastScrollEnabled(boolean enabled) {
        super.setFastScrollEnabled(enabled);
        if (enabled) {
            dismissScrollbarNow();
        }
        invalidate();
    }

    public boolean isContextMenuOpen() {
        return contextMenuProgress > 0.05f;
    }

    public boolean isMotionAnimating() {
        return animatingSingleDismiss || reflowProgress < 1f || launchExitActive;
    }

    public boolean isExitActive() {
        return launchExitActive;
    }

    public void triggerLaunchEntranceIfEnabled() {
        if (!launchEntranceAnim || launchExitActive || animatingSingleDismiss) {
            pendingLaunchEntrance = false;
            launchEntranceProgress = 1f;
            notifyLaunchTransition();
            applyMotionTransforms();
            return;
        }
        pendingLaunchEntrance = true;
        launchEntranceProgress = 0f;
        notifyLaunchTransition();

        if (getAdapter() != null && getAdapter().getCount() > 0 && getChildCount() > 0) {
            startLaunchEntranceAnimation();
        } else {
            post(() -> {
                if (pendingLaunchEntrance && launchEntranceAnim) {
                    startLaunchEntranceAnimation();
                }
            });
        }
    }

    public boolean startLaunchExitAnimation(@NonNull Runnable onComplete) {
        if (launchExitActive) {
            return true;
        }
        if (!launchEntranceAnim || animatingSingleDismiss) {
            return false;
        }
        if (getWidth() <= 0 || getHeight() <= 0 || getChildCount() == 0) {
            return false;
        }
        removeCallbacks(hideScrollbarRunnable);
        cancelAnimator(launchEntranceAnimator);
        cancelAnimator(horizontalAnimator);
        cancelAnimator(grabAnimator);
        cancelAnimator(swayAnimator);
        cancelAnimator(overscrollAnimator);

        dragMode = DragMode.NONE;
        grabbed = false;
        grabbedItemId = NO_ITEM_ID;
        grabScale = 1f;
        horizontalSwipePx = 0f;
        contextMenuProgress = 0f;
        contextAdapterPos = -1;
        contextItemId = NO_ITEM_ID;
        notifyContextProgress();
        dismissingAdapterPos = -1;
        dismissingItemId = NO_ITEM_ID;
        dismissingDx = 0f;
        pendingLaunchEntrance = false;
        launchEntranceProgress = 1f;

        launchExitActive = true;
        launchExitProgress = 0f;
        launchExitEndAction = onComplete;
        notifyLaunchTransition();
        cancelAnimator(launchExitAnimator);
        launchExitAnimator = ValueAnimator.ofFloat(0f, 1f);
        launchExitAnimator.setDuration(LAUNCH_EXIT_DURATION_MS);
        launchExitAnimator.setInterpolator(LINEAR);
        launchExitAnimator.addUpdateListener(anim -> {
            launchExitProgress = (float) anim.getAnimatedValue();
            notifyLaunchTransition();
            applyMotionTransforms();
        });
        launchExitAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                Runnable end = launchExitEndAction;
                launchExitEndAction = null;
                launchExitProgress = 1f;
                notifyLaunchTransition();
                applyMotionTransforms();
                launchExitActive = false;
                if (end != null) {
                    end.run();
                }
            }
        });
        launchExitAnimator.start();
        return true;
    }

    public void cancelLaunchExitAnimation() {
        launchExitEndAction = null;
        if (launchExitActive) {
            launchExitActive = false;
            launchExitProgress = 0f;
            cancelAnimator(launchExitAnimator);
            notifyLaunchTransition();
            applyMotionTransforms();
        } else {
            cancelAnimator(launchExitAnimator);
        }
    }

    public void openContextMenuForPosition(int adapterPos, @NonNull View anchorView) {
        if (!curvedContextMenu || getAdapter() == null || adapterPos < 0 || adapterPos >= getAdapter().getCount()) {
            return;
        }
        releaseGrab();
        contextAdapterPos = adapterPos;
        contextItemId = getAdapter().getItemId(adapterPos);
        contextAnchorCenterY = anchorView.getTop() + anchorView.getHeight() * 0.5f;
        if (motionCallback != null) {
            motionCallback.onOpenContextMenu(adapterPos, anchorView, contextAnchorCenterY);
        }
        dismissScrollbarForContext();
        animateHorizontalTo(-contextShiftPx);
    }

    public void closeContextMenu() {
        if (contextMenuProgress > 0f || horizontalSwipePx < 0f) {
            animateHorizontalTo(0f);
        }
    }

    public void releaseGrab() {
        setGrabbedItemId(NO_ITEM_ID, false);
    }

    public void resetMotionState() {
        cancelLaunchExitAnimation();
        cancelAnimator(launchEntranceAnimator);
        cancelAnimator(horizontalAnimator);
        cancelAnimator(grabAnimator);
        cancelAnimator(swayAnimator);
        cancelAnimator(overscrollAnimator);
        cancelAnimator(dismissAnimator);
        dragMode = DragMode.NONE;
        grabbed = false;
        grabbedItemId = NO_ITEM_ID;
        grabScale = 1f;
        horizontalSwipePx = 0f;
        contextMenuProgress = 0f;
        contextAdapterPos = -1;
        contextItemId = NO_ITEM_ID;
        notifyContextProgress();
        dismissingAdapterPos = -1;
        dismissingItemId = NO_ITEM_ID;
        dismissingDx = 0f;
        animatingSingleDismiss = false;
        scrollSwayPx = 0f;
        overscrollRawPx = 0f;
        overscrollOffsetPx = 0f;
        pendingLaunchEntrance = false;
        launchEntranceProgress = 1f;
        notifyLaunchTransition();
        applyMotionTransforms();
    }

    public void prepareChangeAnim() {
        mItemMap.clear();
        ListAdapter adapter = getAdapter();
        if (adapter == null) {
            return;
        }

        // Capture visual top including any active translationY so reflow interpolates smoothly
        int firstVisiblePosition = this.getFirstVisiblePosition();
        int nCount = Math.min(this.getChildCount(), adapter.getCount() - firstVisiblePosition);
        for (int i = 0; i < nCount; i += 1) {
            View child = this.getChildAt(i);
            child.clearAnimation();
            int position = firstVisiblePosition + i;
            long itemId = adapter.getItemId(position);
            int visualTop = Math.round(child.getTop() + child.getTranslationY() - overscrollOffsetPx);
            mItemMap.put(itemId, new ItemInfo(i, visualTop, child.getTranslationX(), child.getAlpha()));
        }
    }

    public void animateChange() {
        if (mItemMap.isEmpty()) {
            return;
        }
        final ListAdapter adapter = getAdapter();
        if (adapter == null) {
            mItemMap.clear();
            return;
        }

        final ViewTreeObserver observer = this.getViewTreeObserver();
        if (!observer.isAlive()) {
            return;
        }

        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (!observer.isAlive()) {
                    return true;
                }
                observer.removeOnPreDrawListener(this);
                startReflowAnimator();
                return true;
            }
        });
    }

    private void startReflowAnimator() {
        cancelAnimator(reflowAnimator);
        reflowProgress = 0f;
        applyMotionTransforms();
        reflowAnimator = ValueAnimator.ofFloat(0f, 1f);
        reflowAnimator.setDuration(REFLOW_DURATION_MS);
        reflowAnimator.setInterpolator(FAST_OUT_SLOW_IN);
        reflowAnimator.addUpdateListener(anim -> {
            reflowProgress = (float) anim.getAnimatedValue();
            applyMotionTransforms();
        });
        reflowAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                reflowProgress = 1f;
                mItemMap.clear();
                applyMotionTransforms();
            }
        });
        reflowAnimator.start();
    }

    private void startLaunchEntranceAnimation() {
        cancelAnimator(launchEntranceAnimator);
        pendingLaunchEntrance = false;
        launchEntranceProgress = 0f;
        notifyLaunchTransition();
        applyMotionTransforms();

        launchEntranceAnimator = ValueAnimator.ofFloat(0f, 1f);
        launchEntranceAnimator.setDuration(LAUNCH_ENTRANCE_DURATION_MS);
        launchEntranceAnimator.setInterpolator(LINEAR);
        launchEntranceAnimator.addUpdateListener(anim -> {
            launchEntranceProgress = (float) anim.getAnimatedValue();
            notifyLaunchTransition();
            applyMotionTransforms();
        });
        launchEntranceAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                launchEntranceProgress = 1f;
                notifyLaunchTransition();
                applyMotionTransforms();
            }
        });
        launchEntranceAnimator.start();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (pendingLaunchEntrance && launchEntranceAnim && getChildCount() > 0) {
            startLaunchEntranceAnimation();
        }
        applyMotionTransforms();
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        applyMotionTransforms();
        super.dispatchDraw(canvas);
        drawDynamicScrollbar(canvas);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (isTouchEventsBlocked() || animatingSingleDismiss || launchExitActive) {
            return super.onTouchEvent(ev);
        }

        ListAdapter adapter = getAdapter();
        int count = adapter != null ? adapter.getCount() : 0;
        if (count == 0) {
            return super.onTouchEvent(ev);
        }

        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                return handleTouchDown(ev, adapter, count);
            case MotionEvent.ACTION_MOVE:
                return handleTouchMove(ev, adapter, count);
            case MotionEvent.ACTION_UP:
                return handleTouchUp(ev);
            case MotionEvent.ACTION_CANCEL:
                return handleTouchCancel(ev);
            default:
                return super.onTouchEvent(ev);
        }
    }

    private boolean handleTouchDown(MotionEvent ev, ListAdapter adapter, int count) {
        cancelAnimator(swayAnimator);
        cancelAnimator(overscrollAnimator);
        if (!animatingSingleDismiss) {
            cancelAnimator(dismissAnimator);
            dismissingAdapterPos = -1;
            dismissingItemId = NO_ITEM_ID;
            dismissingDx = 0f;
        }
        if (horizontalAnimator != null) {
            cancelAnimator(horizontalAnimator);
        }

        downX = ev.getX();
        downY = ev.getY();
        lastY = downY;
        dragMode = DragMode.NONE;
        dismissHapticFired = false;
        suppressContextOnHorizontalSnap = false;
        swipeStartX = downX;
        swipeStartOffsetPx = horizontalSwipePx;

        recycleVelocityTracker();
        velocityTracker = VelocityTracker.obtain();
        velocityTracker.addMovement(ev);

        // Check right-edge dynamic scrollbar drag
        if (showScrollbar && !isFastScrollEnabled() && !isContextMenuOpen()
                && canScrollVerticallyAny() && downX >= (getWidth() - scrollbarHitWidthPx)) {
            dragMode = DragMode.SCROLLBAR_DRAG;
            setScrollbarEngaged(true);
            scrubToScrollbarY(downY);
            return true;
        }

        int childIdx = findChildIndexAt(downX, downY);
        downAdapterPos = childIdx >= 0 ? (getFirstVisiblePosition() + childIdx) : -1;
        if (downAdapterPos >= count) {
            downAdapterPos = -1;
        }

        if (isContextMenuOpen()) {
            // While curved context menu is open, don't pass taps down to ListView items
            return true;
        }

        if (downAdapterPos >= 0) {
            setGrabbedItemId(adapter.getItemId(downAdapterPos), true);
        }
        return super.onTouchEvent(ev);
    }

    private boolean handleTouchMove(MotionEvent ev, ListAdapter adapter, int count) {
        if (velocityTracker != null) {
            velocityTracker.addMovement(ev);
        }
        float x = ev.getX();
        float y = ev.getY();
        float dx = x - downX;
        float dy = y - downY;

        if (dragMode == DragMode.SCROLLBAR_DRAG) {
            scrubToScrollbarY(y);
            lastY = y;
            return true;
        }

        if (dragMode == DragMode.NONE) {
            if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                boolean canSwipeLeftContext = dx < 0f && curvedContextMenu && (isContextMenuOpen() || downAdapterPos >= 0);
                boolean canSwipeRightDismiss = dx > 0f && !isContextMenuOpen() && swipeToDismiss
                        && downAdapterPos >= 0 && downAdapterPos < count
                        && motionCallback != null && motionCallback.canDismissItem(downAdapterPos);
                boolean canSwipeRightContextClose = dx > 0f && isContextMenuOpen();
                boolean canSwipeRightElastic = dx > 0f && tiltSwayOvershoot && !isContextMenuOpen();

                if (canSwipeLeftContext || canSwipeRightDismiss || canSwipeRightContextClose || canSwipeRightElastic) {
                    cancelListViewGesture(ev);
                    swipeStartX = downX + (dx >= 0f ? touchSlop : -touchSlop);
                    swipeStartOffsetPx = horizontalSwipePx;

                    if (dx < 0f) {
                        if (!isContextMenuOpen() && downAdapterPos >= 0 && downAdapterPos < count) {
                            View child = getChildAt(downAdapterPos - getFirstVisiblePosition());
                            if (child != null) {
                                contextAdapterPos = downAdapterPos;
                                contextItemId = adapter.getItemId(downAdapterPos);
                                contextAnchorCenterY = child.getTop() + child.getHeight() * 0.5f;
                                if (motionCallback != null) {
                                    motionCallback.onOpenContextMenu(downAdapterPos, child, contextAnchorCenterY);
                                }
                            }
                        }
                        if (contextItemId != NO_ITEM_ID) {
                            setGrabbedItemId(contextItemId, true);
                        }
                        dragMode = DragMode.SWIPE_CONTEXT;
                        dismissScrollbarForContext();
                    } else if (isContextMenuOpen()) {
                        if (contextItemId != NO_ITEM_ID) {
                            setGrabbedItemId(contextItemId, true);
                        }
                        dragMode = DragMode.SWIPE_CONTEXT;
                    } else {
                        if (canSwipeRightDismiss) {
                            dismissingAdapterPos = downAdapterPos;
                            dismissingItemId = adapter.getItemId(downAdapterPos);
                            setGrabbedItemId(dismissingItemId, true);
                        } else {
                            setGrabbedItemId(NO_ITEM_ID, false);
                        }
                        dragMode = DragMode.SWIPE_DISMISS;
                    }
                }
            } else if (Math.abs(dy) > touchSlop && Math.abs(dy) >= Math.abs(dx)) {
                setGrabbedItemId(NO_ITEM_ID, false);
                if (isContextMenuOpen()) {
                    cancelListViewGesture(ev);
                    animateHorizontalTo(0f);
                }
                dragMode = DragMode.SCROLL_VERTICAL;
                if (showScrollbar && !isFastScrollEnabled() && canScrollVerticallyAny()) {
                    setScrollbarEngaged(true);
                }
            }
        }

        if (dragMode == DragMode.SWIPE_CONTEXT || dragMode == DragMode.SWIPE_DISMISS) {
            float rawSwipe = swipeStartOffsetPx + (x - swipeStartX);
            horizontalSwipePx = rawSwipe;
            if (dragMode == DragMode.SWIPE_CONTEXT) {
                contextMenuProgress = clamp(-horizontalSwipePx / Math.max(1f, contextShiftPx), 0f, 1f);
            } else {
                contextMenuProgress = 0f;
            }
            if (dragMode == DragMode.SWIPE_DISMISS && dismissingItemId != NO_ITEM_ID) {
                dismissingDx = Math.max(0f, rawSwipe);
                boolean over = dismissingDx > getWidth() * DISMISS_THRESHOLD_RATIO;
                if (over != dismissHapticFired) {
                    dismissHapticFired = over;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
            }
            notifyContextProgress();
            applyMotionTransforms();
            lastY = y;
            return true;
        }

        if (dragMode == DragMode.SCROLL_VERTICAL) {
            float stepDy = y - lastY;
            if (tiltSwayOvershoot && !isContextMenuOpen()) {
                scrollSwayPx = clamp(-stepDy * 0.35f, -maxScrollSwayPx, maxScrollSwayPx);

                // Elastic rubber-band overscroll at top or bottom bounds when ListView can't scroll further
                boolean atTop = !canScrollVertically(-1);
                boolean atBottom = !canScrollVertically(1);
                if (overscrollRawPx > 0f || (atTop && stepDy > 0f)) {
                    overscrollRawPx = Math.max(0f, overscrollRawPx + stepDy);
                    overscrollOffsetPx = rubberBand(overscrollRawPx, Math.max(120f, getHeight() * 0.28f));
                    applyMotionTransforms();
                    if (showScrollbar && !isFastScrollEnabled() && canScrollVerticallyAny()) {
                        invalidate();
                    }
                    lastY = y;
                    if (overscrollRawPx > 0.5f) {
                        return true;
                    }
                } else if (overscrollRawPx < 0f || (atBottom && stepDy < 0f)) {
                    overscrollRawPx = Math.min(0f, overscrollRawPx + stepDy);
                    overscrollOffsetPx = -rubberBand(-overscrollRawPx, Math.max(120f, getHeight() * 0.28f));
                    applyMotionTransforms();
                    if (showScrollbar && !isFastScrollEnabled() && canScrollVerticallyAny()) {
                        invalidate();
                    }
                    lastY = y;
                    if (overscrollRawPx < -0.5f) {
                        return true;
                    }
                }
            } else {
                scrollSwayPx = 0f;
            }
        }

        lastY = y;
        if (isContextMenuOpen()) {
            return true;
        }
        return super.onTouchEvent(ev);
    }

    private boolean handleTouchUp(MotionEvent ev) {
        setGrabbedItemId(NO_ITEM_ID, false);

        float vx = 0f;
        float vy = 0f;
        if (velocityTracker != null) {
            velocityTracker.addMovement(ev);
            velocityTracker.computeCurrentVelocity(1000, maxFlingVelocity);
            vx = velocityTracker.getXVelocity();
            vy = velocityTracker.getYVelocity();
        }
        recycleVelocityTracker();

        if (Math.abs(overscrollOffsetPx) > 0.5f) {
            animateOverscrollToZero();
        }

        if (dragMode == DragMode.SCROLLBAR_DRAG) {
            dragMode = DragMode.NONE;
            setScrollbarEngaged(false);
            return true;
        }

        if (dragMode == DragMode.SWIPE_CONTEXT) {
            dragMode = DragMode.NONE;
            boolean shouldOpen = horizontalSwipePx < -contextShiftPx * 0.35f || vx < -minFlingVelocity;
            if (swipeStartOffsetPx < -contextShiftPx * 0.5f
                    && (vx > minFlingVelocity || horizontalSwipePx > -contextShiftPx * 0.65f)) {
                shouldOpen = false;
            }
            animateHorizontalTo(shouldOpen ? -contextShiftPx : 0f);
            return true;
        }

        if (dragMode == DragMode.SWIPE_DISMISS) {
            dragMode = DragMode.NONE;
            if (dismissingItemId != NO_ITEM_ID) {
                boolean shouldDismiss = dismissingDx > getWidth() * DISMISS_THRESHOLD_RATIO
                        || (vx > minFlingVelocity && dismissingDx > touchSlop * 2f);
                if (shouldDismiss) {
                    completeSingleDismiss(dismissingAdapterPos, dismissingItemId);
                    return true;
                }
            }
            animateHorizontalTo(0f);
            return true;
        }

        boolean wasContextOpen = isContextMenuOpen();
        if (dragMode == DragMode.NONE && wasContextOpen) {
            animateHorizontalTo(0f);
            return true;
        }

        dragMode = DragMode.NONE;
        if (Math.abs(horizontalSwipePx) > 0.5f && !wasContextOpen) {
            animateHorizontalTo(0f);
        }
        if (Math.abs(vy) < minFlingVelocity * 0.5f) {
            releaseScrollSway();
            setScrollbarEngaged(false);
        }
        suppressNextSnap = isTouchEventsBlocked();
        return super.onTouchEvent(ev);
    }

    private boolean handleTouchCancel(MotionEvent ev) {
        setGrabbedItemId(NO_ITEM_ID, false);
        recycleVelocityTracker();
        if (Math.abs(overscrollOffsetPx) > 0.5f) {
            animateOverscrollToZero();
        }
        releaseScrollSway();
        setScrollbarEngaged(false);

        if (dragMode == DragMode.SCROLLBAR_DRAG) {
            dragMode = DragMode.NONE;
            return true;
        }
        if (dragMode == DragMode.SWIPE_CONTEXT) {
            dragMode = DragMode.NONE;
            boolean shouldOpen = horizontalSwipePx < -contextShiftPx * 0.5f;
            animateHorizontalTo(shouldOpen ? -contextShiftPx : 0f);
            return true;
        }
        if (dragMode == DragMode.SWIPE_DISMISS) {
            dragMode = DragMode.NONE;
            animateHorizontalTo(0f);
            return true;
        }
        dragMode = DragMode.NONE;
        return super.onTouchEvent(ev);
    }

    private void cancelListViewGesture(MotionEvent ev) {
        MotionEvent cancel = MotionEvent.obtain(ev);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.onTouchEvent(cancel);
        cancel.recycle();
        ViewParent p = getParent();
        if (p != null) {
            p.requestDisallowInterceptTouchEvent(true);
        }
    }

    private void handleScrollStateChanged(int scrollState) {
        currentScrollState = scrollState;
        if (scrollState == OnScrollListener.SCROLL_STATE_FLING) {
            View topChild = getChildAt(0);
            lastFlingTopPos = getFirstVisiblePosition();
            lastFlingTopOffset = topChild != null ? topChild.getTop() : 0;
            if (showScrollbar && !isFastScrollEnabled() && canScrollVerticallyAny()) {
                setScrollbarEngaged(true);
            }
        } else if (scrollState == OnScrollListener.SCROLL_STATE_IDLE) {
            lastFlingTopPos = -1;
            releaseScrollSway();
            setScrollbarEngaged(false);
            if (tactileScrollSnapping && !suppressNextSnap && !isFastScrollEnabled()
                    && !isTouchEventsBlocked() && Math.abs(overscrollOffsetPx) < 1f) {
                smoothSnapNearestRow();
            }
            suppressNextSnap = false;
        }
    }

    private void handleOnScroll(int firstVisibleItem, int visibleItemCount, int totalItemCount) {
        if (visibleItemCount <= 0 || totalItemCount <= 0) {
            return;
        }

        if (currentScrollState == OnScrollListener.SCROLL_STATE_FLING) {
            View topChild = getChildAt(0);
            if (topChild != null && lastFlingTopPos == firstVisibleItem) {
                float stepDy = topChild.getTop() - lastFlingTopOffset;
                scrollSwayPx = tiltSwayOvershoot
                        ? clamp(-stepDy * 0.35f, -maxScrollSwayPx, maxScrollSwayPx)
                        : 0f;
            }
            lastFlingTopPos = firstVisibleItem;
            lastFlingTopOffset = topChild != null ? topChild.getTop() : 0;
        }

        if (tactileScrollSnapping && !isFastScrollEnabled()
                && currentScrollState != OnScrollListener.SCROLL_STATE_IDLE) {
            long focalId = findClosestItemIdToFocalY();
            if (focalId != NO_ITEM_ID && focalId != lastFocalItemId) {
                long now = SystemClock.uptimeMillis();
                if (lastFocalItemId != NO_ITEM_ID && (now - lastHapticUptimeMs) > 22L) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    lastHapticUptimeMs = now;
                }
                lastFocalItemId = focalId;
            }
        }

        if (showScrollbar && !isFastScrollEnabled() && canScrollVerticallyAny()
                && currentScrollState != OnScrollListener.SCROLL_STATE_IDLE) {
            showScrollbarTemporarily(currentScrollState == OnScrollListener.SCROLL_STATE_TOUCH_SCROLL);
        }

        applyMotionTransforms();
    }

    private long findClosestItemIdToFocalY() {
        ListAdapter adapter = getAdapter();
        int count = getChildCount();
        if (adapter == null || count == 0 || getHeight() <= 0) {
            return NO_ITEM_ID;
        }
        float focalY = getHeight() * 0.52f;
        float bestDist = Float.MAX_VALUE;
        long bestId = NO_ITEM_ID;
        int firstPos = getFirstVisiblePosition();
        for (int i = 0; i < count; i++) {
            int pos = firstPos + i;
            if (pos >= adapter.getCount()) {
                break;
            }
            View child = getChildAt(i);
            float centerY = child.getTop() + child.getHeight() * 0.5f;
            float dist = Math.abs(centerY - focalY);
            if (dist < bestDist) {
                bestDist = dist;
                bestId = adapter.getItemId(pos);
            }
        }
        return bestId;
    }

    private void smoothSnapNearestRow() {
        int childCount = getChildCount();
        if (childCount == 0 || getHeight() <= 0) {
            return;
        }
        // Only snap when the list isn't already flush at the top or bottom limit
        if (!canScrollVertically(-1) || !canScrollVertically(1)) {
            return;
        }
        int padTop = getListPaddingTop();
        View topChild = getChildAt(0);
        if (topChild == null) {
            return;
        }
        int divider = getDividerHeight();
        int slotH = Math.max(1, topChild.getHeight() + divider);
        int offsetFromTop = topChild.getTop() - padTop;
        // Align the partially clipped top item either flush down or flush up
        int snapDy;
        if (Math.abs(offsetFromTop) <= slotH * 0.5f) {
            snapDy = offsetFromTop;
        } else {
            snapDy = offsetFromTop + slotH;
        }
        if (Math.abs(snapDy) >= 3 && Math.abs(snapDy) < slotH) {
            suppressNextSnap = true;
            smoothScrollBy(snapDy, 185);
        }
    }

    private void applyMotionTransforms() {
        int width = getWidth();
        int height = getHeight();
        int childCount = getChildCount();
        ListAdapter adapter = getAdapter();
        if (width <= 0 || height <= 0 || childCount == 0 || adapter == null) {
            return;
        }

        int firstVisible = getFirstVisiblePosition();
        int adapterCount = adapter.getCount();
        float focalY = height * 0.52f;
        float arcRadius = Math.max(height * 0.95f, arcMinRadiusPx);
        float horizontalRubberRange = Math.max(160f, width * 0.75f);

        View firstChild = getChildAt(0);
        View lastChild = getChildAt(childCount - 1);
        float midScreenY = (firstChild != null && lastChild != null)
                ? (firstChild.getTop() + lastChild.getBottom()) * 0.5f
                : height * 0.5f;

        boolean reflowActive = reflowProgress < 1f && !mItemMap.isEmpty();
        boolean entranceActive = launchEntranceAnim && (pendingLaunchEntrance || launchEntranceProgress < 1f);

        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            int adapterPos = firstVisible + i;
            long itemId = adapterPos < adapterCount ? adapter.getItemId(adapterPos) : NO_ITEM_ID;

            int childHeight = Math.max(1, child.getHeight());
            float targetCenterY = child.getTop() + childHeight * 0.5f;
            float dy = targetCenterY - focalY;
            float normDist = Math.min(1.4f, Math.abs(dy) / Math.max(1f, height * 0.48f));

            float arcOffset = 0f;
            if (carouselArc) {
                double underSqrt = Math.max(0.0, (double) arcRadius * arcRadius - (double) dy * dy);
                arcOffset = (float) (arcRadius - Math.sqrt(underSqrt)) * 1.65f;
                arcOffset = Math.min(arcOffset, width * 0.36f);
            }

            boolean isContextTarget = contextItemId != NO_ITEM_ID && itemId == contextItemId;
            if (isContextTarget && contextMenuProgress > 0.01f) {
                contextAnchorCenterY = targetCenterY + overscrollOffsetPx;
            }

            boolean isDismissTarget = dismissingItemId != NO_ITEM_ID && itemId == dismissingItemId;
            float dismissAlpha = isDismissTarget
                    ? Math.max(0f, 1f - dismissingDx / (Math.max(1f, width) * 0.8f))
                    : 1f;

            float horizTx;
            if (isDismissTarget && (animatingSingleDismiss || horizontalSwipePx > 0f)) {
                horizTx = dismissingDx;
            } else if (horizontalSwipePx < 0f && curvedContextMenu) {
                float leftPull;
                if (-horizontalSwipePx <= contextShiftPx) {
                    leftPull = horizontalSwipePx;
                } else {
                    float over = -horizontalSwipePx - contextShiftPx;
                    leftPull = -contextShiftPx - rubberBand(over, horizontalRubberRange);
                }
                if (isContextTarget) {
                    horizTx = leftPull;
                } else {
                    float contextFalloff = Math.max(0.30f, 1.0f - normDist * 0.50f);
                    horizTx = leftPull * 0.85f * contextFalloff;
                }
            } else if (horizontalSwipePx > 0f && tiltSwayOvershoot) {
                float rightPull;
                if (horizontalSwipePx <= contextShiftPx) {
                    rightPull = horizontalSwipePx;
                } else {
                    float over = horizontalSwipePx - contextShiftPx;
                    rightPull = contextShiftPx + rubberBand(over, horizontalRubberRange);
                }
                float swayScale = dismissingItemId != NO_ITEM_ID ? 0.65f : 0.85f;
                float falloff = Math.max(0.30f, 1.0f - normDist * 0.50f);
                horizTx = rightPull * swayScale * falloff;
            } else {
                horizTx = 0f;
            }

            float scale = carouselDepthEffects ? Math.max(0.78f, 0.96f - normDist * 0.14f) : 1f;
            if (carouselDepthEffects && grabbedItemId != NO_ITEM_ID && itemId == grabbedItemId) {
                scale *= grabScale;
            }

            float alpha = carouselDepthEffects ? Math.max(0.55f, 1.0f - normDist * 0.28f) : 1f;
            alpha *= dismissAlpha;

            float swayTx = tiltSwayOvershoot ? scrollSwayPx * (0.65f + normDist * 0.35f) : 0f;
            float rotation = tiltSwayOvershoot ? clamp(scrollSwayPx * 0.08f, -1.4f, 1.4f) : 0f;

            float finalTx = arcOffset + horizTx + swayTx;
            float finalTy = overscrollOffsetPx;
            float finalScaleY = scale;

            if (reflowActive && itemId != NO_ITEM_ID) {
                ItemInfo info = mItemMap.get(itemId);
                if (info != null) {
                    int deltaY = info.top - child.getTop();
                    finalTy += deltaY * (1f - reflowProgress);
                    finalTx += info.tx * (1f - reflowProgress);
                    alpha = info.alpha + (alpha - info.alpha) * reflowProgress;
                } else if (i == 0) {
                    int deltaY = -childHeight - getDividerHeight();
                    finalTy += deltaY * (1f - reflowProgress);
                } else {
                    finalScaleY *= reflowProgress;
                }
            }

            float distSlots = Math.min(5f, Math.abs(targetCenterY - midScreenY) / Math.max(1f, childHeight));
            if (launchExitActive) {
                float slideStagger = distSlots * 0.045f;
                float slideWindow = Math.max(0.50f, 1f - slideStagger);
                float slideRaw = clamp((launchExitProgress - slideStagger) / slideWindow, 0f, 1f);
                float slideEased = EXIT_EASE_IN.getInterpolation(slideRaw);
                float fadeRaw = clamp((launchExitProgress - slideStagger) / Math.max(0.45f, slideWindow * 0.90f), 0f, 1f);
                float fadeEased = FAST_OUT_SLOW_IN.getInterpolation(fadeRaw);
                alpha *= (1f - fadeEased);
                finalTx += launchSlideDistancePx * slideEased;
            } else if (entranceActive) {
                float entProgress = pendingLaunchEntrance ? 0f : launchEntranceProgress;
                float slideStagger = distSlots * 0.055f;
                float slideWindow = Math.max(0.45f, 1f - slideStagger);
                float slideRaw = clamp((entProgress - slideStagger) / slideWindow, 0f, 1f);
                float slideEased = ENTRANCE_EASE_OUT.getInterpolation(slideRaw);
                float fadeDelay = slideStagger + distSlots * 0.028f;
                float fadeWindow = Math.max(0.45f, 1f - fadeDelay);
                float fadeRaw = clamp((entProgress - fadeDelay) / fadeWindow, 0f, 1f);
                float fadeEased = ENTRANCE_EASE_OUT.getInterpolation(fadeRaw);
                alpha *= fadeEased;
                finalTx += launchSlideDistancePx * (1f - slideEased);
            }

            child.setPivotX(0f);
            child.setPivotY(childHeight * 0.5f);
            child.setScaleX(scale);
            child.setScaleY(finalScaleY);
            child.setAlpha(alpha);
            child.setTranslationX(finalTx);
            child.setTranslationY(finalTy);
            child.setRotation(rotation);
        }

        if (isContextMenuOpen() && motionCallback != null) {
            motionCallback.onContextMenuProgress(contextMenuProgress, contextAnchorCenterY);
        }
    }

    private void completeSingleDismiss(final int adapterPos, final long itemId) {
        if (motionCallback == null || adapterPos < 0) {
            dismissingAdapterPos = -1;
            dismissingItemId = NO_ITEM_ID;
            dismissingDx = 0f;
            return;
        }
        animatingSingleDismiss = true;
        cancelAnimator(dismissAnimator);
        float targetX = Math.max(getWidth(), 800);
        dismissAnimator = ValueAnimator.ofFloat(dismissingDx, targetX);
        dismissAnimator.setDuration(170L);
        dismissAnimator.setInterpolator(ACCELERATE);
        dismissAnimator.addUpdateListener(anim -> {
            dismissingDx = (float) anim.getAnimatedValue();
            applyMotionTransforms();
        });
        dismissAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                animatingSingleDismiss = false;
                dismissingAdapterPos = -1;
                dismissingItemId = NO_ITEM_ID;
                dismissingDx = 0f;
                horizontalSwipePx = 0f;
                contextMenuProgress = 0f;
                motionCallback.onDismissItem(adapterPos);
            }
        });
        dismissAnimator.start();
    }

    private void animateHorizontalTo(final float targetPx) {
        cancelAnimator(horizontalAnimator);
        suppressContextOnHorizontalSnap = (targetPx == 0f && horizontalSwipePx >= 0f);
        horizontalAnimator = ValueAnimator.ofFloat(horizontalSwipePx, targetPx);
        horizontalAnimator.setDuration(195L);
        horizontalAnimator.setInterpolator(tiltSwayOvershoot ? ELASTIC_SNAP : FAST_OUT_SLOW_IN);
        horizontalAnimator.addUpdateListener(anim -> {
            horizontalSwipePx = (float) anim.getAnimatedValue();
            contextMenuProgress = suppressContextOnHorizontalSnap
                    ? 0f
                    : clamp(-horizontalSwipePx / Math.max(1f, contextShiftPx), 0f, 1f);
            if (!animatingSingleDismiss && dismissingItemId != NO_ITEM_ID) {
                dismissingDx = Math.max(0f, horizontalSwipePx);
            }
            notifyContextProgress();
            applyMotionTransforms();
        });
        horizontalAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                suppressContextOnHorizontalSnap = false;
                horizontalSwipePx = targetPx;
                contextMenuProgress = clamp(-horizontalSwipePx / Math.max(1f, contextShiftPx), 0f, 1f);
                if (!animatingSingleDismiss) {
                    dismissingAdapterPos = -1;
                    dismissingItemId = NO_ITEM_ID;
                    dismissingDx = 0f;
                }
                if (targetPx == 0f) {
                    contextAdapterPos = -1;
                    contextItemId = NO_ITEM_ID;
                }
                notifyContextProgress();
                applyMotionTransforms();
            }
        });
        horizontalAnimator.start();
    }

    private void setGrabbedItemId(long itemId, final boolean nextGrabbed) {
        if (!carouselDepthEffects) {
            cancelAnimator(grabAnimator);
            grabbed = false;
            grabbedItemId = NO_ITEM_ID;
            grabScale = 1f;
            return;
        }
        if (nextGrabbed) {
            if (itemId == NO_ITEM_ID) {
                return;
            }
            if (grabbed && grabbedItemId == itemId) {
                return;
            }
            grabbed = true;
            grabbedItemId = itemId;
        } else {
            if (!grabbed) {
                return;
            }
            grabbed = false;
        }
        cancelAnimator(grabAnimator);
        grabAnimator = ValueAnimator.ofFloat(grabScale, nextGrabbed ? GRAB_SCALE : 1.0f);
        grabAnimator.setDuration(nextGrabbed ? 90L : 170L);
        grabAnimator.setInterpolator(nextGrabbed ? DECELERATE : (tiltSwayOvershoot ? OVERSHOOT : DECELERATE));
        grabAnimator.addUpdateListener(anim -> {
            grabScale = (float) anim.getAnimatedValue();
            applyMotionTransforms();
        });
        grabAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (!grabbed) {
                    grabbedItemId = NO_ITEM_ID;
                    grabScale = 1f;
                }
                applyMotionTransforms();
            }
        });
        grabAnimator.start();
    }

    private void releaseScrollSway() {
        if (!tiltSwayOvershoot || Math.abs(scrollSwayPx) < 0.5f) {
            scrollSwayPx = 0f;
            applyMotionTransforms();
            return;
        }
        cancelAnimator(swayAnimator);
        swayAnimator = ValueAnimator.ofFloat(scrollSwayPx, 0f);
        swayAnimator.setDuration(200L);
        swayAnimator.setInterpolator(OVERSHOOT);
        swayAnimator.addUpdateListener(anim -> {
            scrollSwayPx = (float) anim.getAnimatedValue();
            applyMotionTransforms();
        });
        swayAnimator.start();
    }

    private void animateOverscrollToZero() {
        cancelAnimator(overscrollAnimator);
        overscrollAnimator = ValueAnimator.ofFloat(overscrollOffsetPx, 0f);
        overscrollAnimator.setDuration(210L);
        overscrollAnimator.setInterpolator(ELASTIC_SNAP);
        overscrollAnimator.addUpdateListener(anim -> {
            overscrollOffsetPx = (float) anim.getAnimatedValue();
            overscrollRawPx = 0f;
            applyMotionTransforms();
            invalidate();
        });
        overscrollAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                overscrollOffsetPx = 0f;
                overscrollRawPx = 0f;
                applyMotionTransforms();
                invalidate();
            }
        });
        overscrollAnimator.start();
    }

    private void scrubToScrollbarY(float y) {
        ListAdapter adapter = getAdapter();
        int count = adapter != null ? adapter.getCount() : 0;
        int height = getHeight();
        if (count <= 1 || height <= 0) {
            return;
        }
        showScrollbarTemporarily(true);
        float trackTop = scrollbarPaddingVPx;
        float trackBottom = Math.max(trackTop + 1f, height - scrollbarPaddingVPx);
        float trackHeight = trackBottom - trackTop;
        float thumbH = computeScrollbarThumbHeight(trackHeight);
        float usable = Math.max(1f, trackHeight - thumbH);
        float frac = clamp((y - trackTop - thumbH * 0.5f) / usable, 0f, 1f);
        int targetPos = Math.round(frac * Math.max(0, count - 1));
        setSelectionFromTop(targetPos, 0);
        if (tactileScrollSnapping && adapter != null) {
            long id = adapter.getItemId(targetPos);
            if (id != lastFocalItemId) {
                lastFocalItemId = id;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
        }
        applyMotionTransforms();
        invalidate();
    }

    private float computeScrollbarThumbHeight(float trackHeight) {
        int range = computeVerticalScrollRange();
        int extent = computeVerticalScrollExtent();
        if (range <= 0 || extent <= 0 || range <= extent) {
            return trackHeight;
        }
        float visibleFraction = clamp((float) extent / range, 0.08f, 0.85f);
        return clamp(trackHeight * visibleFraction, scrollbarMinThumbPx, trackHeight * 0.85f);
    }

    private void showScrollbarTemporarily(boolean keepAwake) {
        if (!showScrollbar || isFastScrollEnabled() || isContextMenuOpen() || dragMode == DragMode.SWIPE_CONTEXT) {
            return;
        }
        removeCallbacks(hideScrollbarRunnable);
        if (!scrollbarVisibilityTargetShown) {
            scrollbarVisibilityTargetShown = true;
            cancelAnimator(scrollbarVisibilityAnimator);
            if (scrollbarVisibility < 0.99f) {
                scrollbarVisibilityAnimator = ValueAnimator.ofFloat(scrollbarVisibility, 1f);
                scrollbarVisibilityAnimator.setDuration(110L);
                scrollbarVisibilityAnimator.setInterpolator(FAST_OUT_SLOW_IN);
                scrollbarVisibilityAnimator.addUpdateListener(anim -> {
                    scrollbarVisibility = (float) anim.getAnimatedValue();
                    invalidate();
                });
                scrollbarVisibilityAnimator.start();
            } else {
                scrollbarVisibility = 1f;
                invalidate();
            }
        }
        if (!keepAwake) {
            postDelayed(hideScrollbarRunnable, SCROLLBAR_HIDE_DELAY_MS);
        }
    }

    private void fadeOutScrollbar() {
        removeCallbacks(hideScrollbarRunnable);
        if (!showScrollbar || scrollbarEngaged || dragMode == DragMode.SCROLLBAR_DRAG || dragMode == DragMode.SCROLL_VERTICAL) {
            return;
        }
        scrollbarVisibilityTargetShown = false;
        cancelAnimator(scrollbarVisibilityAnimator);
        scrollbarVisibilityAnimator = ValueAnimator.ofFloat(scrollbarVisibility, 0f);
        scrollbarVisibilityAnimator.setDuration(260L);
        scrollbarVisibilityAnimator.setInterpolator(FAST_OUT_SLOW_IN);
        scrollbarVisibilityAnimator.addUpdateListener(anim -> {
            scrollbarVisibility = (float) anim.getAnimatedValue();
            invalidate();
        });
        scrollbarVisibilityAnimator.start();
    }

    private void dismissScrollbarForContext() {
        if (!showScrollbar) {
            return;
        }
        removeCallbacks(hideScrollbarRunnable);
        if (scrollbarEngaged) {
            scrollbarEngaged = false;
            cancelAnimator(scrollbarAnimator);
            scrollbarAnimator = ValueAnimator.ofFloat(scrollbarEngagement, 0f);
            scrollbarAnimator.setDuration(120L);
            scrollbarAnimator.setInterpolator(FAST_OUT_SLOW_IN);
            scrollbarAnimator.addUpdateListener(anim -> {
                scrollbarEngagement = (float) anim.getAnimatedValue();
                invalidate();
            });
            scrollbarAnimator.start();
        }
        if (scrollbarVisibility > 0.005f || scrollbarVisibilityTargetShown) {
            scrollbarVisibilityTargetShown = false;
            cancelAnimator(scrollbarVisibilityAnimator);
            scrollbarVisibilityAnimator = ValueAnimator.ofFloat(scrollbarVisibility, 0f);
            scrollbarVisibilityAnimator.setDuration(120L);
            scrollbarVisibilityAnimator.setInterpolator(FAST_OUT_SLOW_IN);
            scrollbarVisibilityAnimator.addUpdateListener(anim -> {
                scrollbarVisibility = (float) anim.getAnimatedValue();
                invalidate();
            });
            scrollbarVisibilityAnimator.start();
        }
    }

    private void dismissScrollbarNow() {
        removeCallbacks(hideScrollbarRunnable);
        cancelAnimator(scrollbarAnimator);
        cancelAnimator(scrollbarVisibilityAnimator);
        scrollbarEngaged = false;
        scrollbarEngagement = 0f;
        scrollbarVisibility = 0f;
        scrollbarVisibilityTargetShown = false;
    }

    private void setScrollbarEngaged(boolean engaged) {
        if (!showScrollbar || isFastScrollEnabled()) {
            return;
        }
        if (engaged) {
            showScrollbarTemporarily(true);
        } else {
            showScrollbarTemporarily(false);
        }
        if (scrollbarEngaged == engaged) {
            return;
        }
        scrollbarEngaged = engaged;
        cancelAnimator(scrollbarAnimator);
        scrollbarAnimator = ValueAnimator.ofFloat(scrollbarEngagement, engaged ? 1f : 0f);
        scrollbarAnimator.setDuration(engaged ? 110L : 220L);
        scrollbarAnimator.setInterpolator(FAST_OUT_SLOW_IN);
        scrollbarAnimator.addUpdateListener(anim -> {
            scrollbarEngagement = (float) anim.getAnimatedValue();
            invalidate();
        });
        scrollbarAnimator.start();
    }

    private void drawDynamicScrollbar(@NonNull Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        if (!showScrollbar || isFastScrollEnabled() || height <= 0 || width <= 0
                || (scrollbarVisibility <= 0.005f && !scrollbarEngaged)) {
            return;
        }
        int range = computeVerticalScrollRange();
        int extent = computeVerticalScrollExtent();
        int maxScroll = Math.max(0, range - extent);
        if (maxScroll <= 0) {
            return;
        }
        float visAlpha = clamp(scrollbarVisibility, 0f, 1f);
        if (contextMenuProgress > 0.001f) {
            visAlpha *= (1f - clamp(contextMenuProgress * 2.5f, 0f, 1f));
        }
        if (launchExitActive) {
            visAlpha *= (1f - clamp(launchExitProgress * 1.6f, 0f, 1f));
        }
        if (visAlpha <= 0.003f) {
            return;
        }

        float trackTop = scrollbarPaddingVPx;
        float trackBottom = Math.max(trackTop + 1f, height - scrollbarPaddingVPx);
        float trackHeight = trackBottom - trackTop;
        float baseThumbH = computeScrollbarThumbHeight(trackHeight);

        int offset = computeVerticalScrollOffset();
        float norm = clamp((float) offset / maxScroll, 0f, 1f);
        float overscrollFrac = clamp(Math.abs(overscrollOffsetPx) / Math.max(1f, height * 0.25f), 0f, 0.45f);
        float thumbH = Math.max(scrollbarMinThumbPx * 0.6f, baseThumbH * (1f - overscrollFrac));
        float thumbTop = trackTop + norm * (trackHeight - thumbH);

        float widthBar = scrollbarIdleWidthPx + (scrollbarActiveWidthPx - scrollbarIdleWidthPx) * scrollbarEngagement;
        float right = width - scrollbarOffsetXPx;
        float left = right - widthBar;
        float radius = widthBar * 0.5f;

        scrollbarTrackPaint.setAlpha(Math.round(0x14 * (0.25f + 0.75f * scrollbarEngagement) * visAlpha));
        scrollbarTrackRect.set(left, trackTop, right, trackBottom);
        canvas.drawRoundRect(scrollbarTrackRect, radius, radius, scrollbarTrackPaint);

        scrollbarThumbPaint.setAlpha(Math.round(255f * (0.22f + 0.36f * scrollbarEngagement) * visAlpha));
        scrollbarThumbRect.set(left, thumbTop, right, thumbTop + thumbH);
        canvas.drawRoundRect(scrollbarThumbRect, radius, radius, scrollbarThumbPaint);
    }

    private int findChildIndexAt(float x, float y) {
        int count = getChildCount();
        for (int i = count - 1; i >= 0; i--) {
            View child = getChildAt(i);
            float left = child.getLeft() + child.getTranslationX();
            float top = child.getTop() + child.getTranslationY();
            float right = left + child.getWidth();
            float bottom = top + child.getHeight();
            if (x >= left && x <= right && y >= top && y <= bottom) {
                return i;
            }
        }
        return -1;
    }

    private boolean canScrollVerticallyAny() {
        return canScrollVertically(-1) || canScrollVertically(1);
    }

    private void notifyContextProgress() {
        if (motionCallback != null) {
            motionCallback.onContextMenuProgress(contextMenuProgress, contextAnchorCenterY);
        }
    }

    private void notifyLaunchTransition() {
        if (motionCallback == null) {
            return;
        }
        if (launchExitActive) {
            float slideEased = EXIT_EASE_IN.getInterpolation(launchExitProgress);
            float fadeRaw = clamp(launchExitProgress / 0.90f, 0f, 1f);
            float fadeEased = FAST_OUT_SLOW_IN.getInterpolation(fadeRaw);
            motionCallback.onLaunchTransitionChanged(1f - fadeEased, launchSlideDistancePx * slideEased);
        } else if (launchEntranceAnim && (pendingLaunchEntrance || launchEntranceProgress < 1f)) {
            float p = pendingLaunchEntrance ? 0f : launchEntranceProgress;
            float eased = ENTRANCE_EASE_OUT.getInterpolation(p);
            motionCallback.onLaunchTransitionChanged(eased, launchSlideDistancePx * (1f - eased));
        } else {
            motionCallback.onLaunchTransitionChanged(1f, 0f);
        }
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    private static float rubberBand(float distance, float range) {
        if (distance <= 0f || range <= 0f) {
            return 0f;
        }
        return (distance * range) / (distance + range);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void cancelAnimator(@Nullable ValueAnimator animator) {
        if (animator != null) {
            animator.cancel();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(hideScrollbarRunnable);
        cancelAnimator(grabAnimator);
        cancelAnimator(horizontalAnimator);
        cancelAnimator(swayAnimator);
        cancelAnimator(overscrollAnimator);
        cancelAnimator(dismissAnimator);
        cancelAnimator(reflowAnimator);
        cancelAnimator(scrollbarAnimator);
        cancelAnimator(scrollbarVisibilityAnimator);
        cancelAnimator(launchEntranceAnimator);
        cancelAnimator(launchExitAnimator);
        launchExitEndAction = null;
        launchExitActive = false;
        recycleVelocityTracker();
    }

    protected static class ItemInfo {
        final int top;
        final int viewIndex;
        final float tx;
        final float alpha;

        ItemInfo(int viewIndex, int top, float tx, float alpha) {
            this.viewIndex = viewIndex;
            this.top = top;
            this.tx = tx;
            this.alpha = alpha;
        }
    }
}
