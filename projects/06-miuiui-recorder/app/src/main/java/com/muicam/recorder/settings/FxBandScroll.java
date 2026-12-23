package com.miuicam.recorder.settings;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.OverScroller;
import android.widget.ScrollView;

/** Give the filter list first use of the drag, then pass the remaining distance and fling to the page. */
final class FxBandScroll extends ScrollView {
    private final int slop, maximumVelocity;
    private final OverScroller inertia;
    private final Runnable scrollFrame = this::advance;
    private VelocityTracker velocity;
    private ScrollView outside;
    private float startY, lastY;
    private int previousFlingY;
    private boolean dragging, listCanScroll;

    FxBandScroll(Context context) {
        super(context);
        ViewConfiguration rules = ViewConfiguration.get(context);
        slop = rules.getScaledTouchSlop();
        maximumVelocity = rules.getScaledMaximumFlingVelocity();
        inertia = new OverScroller(context);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setContentDescription("均衡器滤波器列表");
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            stopFling();
            clearVelocity();
            dragging = false;
            startY = lastY = event.getRawY();
            listCanScroll = canScrollVertically(1) || canScrollVertically(-1);
            outside = findPage();
            if (listCanScroll) {
                velocity = VelocityTracker.obtain();
                getParent().requestDisallowInterceptTouchEvent(true);
            }
        }
        if (velocity != null) {
            MotionEvent raw = MotionEvent.obtain(event);
            raw.offsetLocation(event.getRawX() - event.getX(), event.getRawY() - event.getY());
            velocity.addMovement(raw);
            raw.recycle();
        }
        boolean handled = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            clearVelocity();
            getParent().requestDisallowInterceptTouchEvent(false);
        }
        return handled;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        return listCanScroll && event.getActionMasked() == MotionEvent.ACTION_MOVE && beginDrag(event.getRawY());
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!listCanScroll) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                float y = event.getRawY();
                if (beginDrag(y)) {
                    int distance = Math.round(lastY - y);
                    scrollBoth(distance);
                    lastY -= distance;
                }
                break;
            case MotionEvent.ACTION_UP:
                if (dragging && velocity != null) {
                    velocity.computeCurrentVelocity(1000, maximumVelocity);
                    int speed = (int)-velocity.getYVelocity();
                    if (Math.abs(speed) >= ViewConfiguration.get(getContext()).getScaledMinimumFlingVelocity())
                        fling(speed);
                }
                dragging = false;
                break;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
            default:
                break;
        }
        return true;
    }

    private boolean beginDrag(float y) {
        float distance = startY - y;
        if (!dragging && Math.abs(distance) > slop) {
            dragging = true;
            lastY = startY - Math.copySign(slop, distance);
        }
        return dragging;
    }

    private boolean scrollBoth(int distance) {
        int listBefore = getScrollY(), pageBefore = outside == null ? 0 : outside.getScrollY();
        scrollBy(0, distance);
        if (outside != null) outside.scrollBy(0, distance - (getScrollY() - listBefore));
        return listBefore != getScrollY() || (outside != null && pageBefore != outside.getScrollY());
    }

    @Override public void fling(int velocityY) {
        stopFling();
        outside = findPage();
        previousFlingY = 0;
        inertia.fling(0, 0, 0, velocityY, 0, 0, -20000, 20000);
        postOnAnimation(scrollFrame);
    }

    private void advance() {
        if (!inertia.computeScrollOffset()) return;
        int y = inertia.getCurrY();
        if (y == previousFlingY || scrollBoth(y - previousFlingY)) {
            previousFlingY = y;
            postOnAnimation(scrollFrame);
        } else {
            stopFling();
        }
    }

    private ScrollView findPage() {
        ViewParent parent = getParent();
        while (parent != null && !(parent instanceof ScrollView)) parent = parent.getParent();
        return (ScrollView)parent;
    }

    private void stopFling() {
        removeCallbacks(scrollFrame);
        if (!inertia.isFinished()) inertia.abortAnimation();
    }

    private void clearVelocity() {
        if (velocity != null) velocity.recycle();
        velocity = null;
    }

    @Override protected void onDetachedFromWindow() {
        stopFling();
        clearVelocity();
        outside = null;
        super.onDetachedFromWindow();
    }
}
