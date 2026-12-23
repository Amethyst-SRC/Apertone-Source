package com.miuicam.recorder.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.HorizontalScrollView;

/** The camera selects the centred label after its neighbouring slot settles. */
public final class ModeScrollView extends HorizontalScrollView {
    private final ModeBar bar;
    private final int slop, minVelocity;
    private ValueAnimator snap;
    private int snapTarget;
    private VelocityTracker velocity;
    private int origin, first, pointer;
    private float downX;
    private boolean dragging, commitAtRest;

    public ModeScrollView(Context context, ModeBar bar) {
        super(context);
        this.bar = bar;
        ViewConfiguration config = ViewConfiguration.get(context);
        slop = config.getScaledTouchSlop();
        minVelocity = config.getScaledMinimumFlingVelocity();
    }

    private int centre(int index) {
        View label = bar.getChildAt(index);
        return getPaddingLeft() + label.getLeft() + label.getWidth()/2 - getWidth()/2;
    }

    private void stopSnap() {
        if (snap != null) {
            snap.removeAllListeners();
            snap.cancel();
            snap = null;
        }
    }

    public void centreSelected(boolean animate) {
        if (!bar.isLaidOut()) {
            bar.addOnLayoutChangeListener(new OnLayoutChangeListener() {
                public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob) {
                    bar.removeOnLayoutChangeListener(this);
                    centreSelected(false);
                }
            });
            return;
        }
        int selected = bar.getSelected();
        if (!commitAtRest && (snap == null || snapTarget != centre(selected))) {
            settle(selected, animate, false, false);
        }
    }

    private void settle(int index, boolean animate, boolean select, boolean fling) {
        stopSnap();
        int start = getScrollX(), target = centre(index);
        if (!animate || start == target) {
            scrollTo(target, 0);
            if (select) commit(index);
            return;
        }
        int distance = Math.abs(target - start);
        snapTarget = target;
        snap = ValueAnimator.ofInt(start, target);
        if (fling) {
            double ms = Math.ceil(distance * 100.0 / getResources().getDisplayMetrics().densityDpi);
            snap.setDuration((long)Math.ceil(ms / .3356));
            snap.setInterpolator(new DecelerateInterpolator());
        } else {
            snap.setDuration(Math.min(2000, (int)(300 * (1 + distance/(float)getWidth()))));
            snap.setInterpolator(t -> 1 + (float)Math.pow(t - 1, 5));
        }
        snap.addUpdateListener(a -> scrollTo((int)a.getAnimatedValue(), 0));
        snap.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                snap = null;
                if (select) commit(index);
            }
        });
        snap.start();
    }

    private void commit(int index) {
        if (index == bar.getSelected()) return;
        commitAtRest = true;
        try { bar.getChildAt(index).performClick(); }
        finally { commitAtRest = false; }
    }

    @Override protected void onScrollChanged(int x,int y,int oldX,int oldY) {
        super.onScrollChanged(x,y,oldX,oldY);
        if (bar == null || !bar.isLaidOut()) return;
        int nearest = bar.getSelected();
        for (int i = 0; i < bar.getChildCount(); i++) {
            if (Math.abs(centre(i)-x) < Math.abs(centre(nearest)-x)) nearest = i;
        }
        bar.highlightNearest(nearest);
    }

    @Override public boolean performAccessibilityAction(int action, android.os.Bundle args) {
        int forward = android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        int back = android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
        if (action == forward || action == back) {
            int target = bar.getSelected() + (action == forward ? 1 : -1);
            if (target < 0 || target >= bar.getChildCount()) return false;
            settle(target,true,true,true);
            return true;
        }
        return super.performAccessibilityAction(action,args);
    }

    private void releaseTracker() {
        if (velocity != null) velocity.recycle();
        velocity = null;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            stopSnap();
            releaseTracker();
            velocity = VelocityTracker.obtain();
            downX = e.getX();
            pointer = e.getPointerId(0);
            first = bar.getSelected();
            origin = getScrollX();
            dragging = false;
        }
        if (velocity == null) return super.dispatchTouchEvent(e);
        velocity.addMovement(e);
        int slot = e.findPointerIndex(pointer);
        if (action == MotionEvent.ACTION_POINTER_UP && e.getActionIndex() == slot) {
            int next = slot == 0 ? 1 : 0;
            downX = e.getX(next) + getScrollX() - origin;
            pointer = e.getPointerId(next);
        }
        int left = Math.max(0, first-1), right = Math.min(bar.getChildCount()-1, first+1);
        if (action == MotionEvent.ACTION_MOVE && slot >= 0) {
            float dx = downX - e.getX(slot);
            if (!dragging && Math.abs(dx) > slop) {
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                dragging = true;
            }
            if (dragging) {
                int lower = centre(left), upper = centre(right);
                if (left > 0) lower -= (lower-centre(left-1))/2-1;
                if (right+1 < bar.getChildCount()) upper += (centre(right+1)-upper)/2-1;
                scrollTo(Math.max(lower, Math.min(upper, origin + Math.round(dx))), 0);
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (dragging) {
                velocity.computeCurrentVelocity(1000);
                float speed = -velocity.getXVelocity(pointer);
                boolean fling = action == MotionEvent.ACTION_UP && Math.abs(speed) > minVelocity;
                int target = first;
                if (fling) target = speed < 0 ? left : right;
                else if (action == MotionEvent.ACTION_UP)
                    for (int i = left; i <= right; i++)
                        if (Math.abs(centre(i)-getScrollX()) < Math.abs(centre(target)-getScrollX())) target = i;
                releaseTracker();
                dragging = false;
                settle(target, true, true, fling);
                return true;
            }
            releaseTracker();
            boolean handled = super.dispatchTouchEvent(e);
            if (snap == null) centreSelected(true);
            return handled;
        }
        return dragging || super.dispatchTouchEvent(e);
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed,visibility);
        if (visibility != VISIBLE && bar != null) {
            stopSnap();
            releaseTracker();
            dragging = false;
            if (bar.isLaidOut()) scrollTo(centre(bar.getSelected()),0);
        }
    }

    @Override protected void onDetachedFromWindow() {
        stopSnap();
        releaseTracker();
        super.onDetachedFromWindow();
    }
}
