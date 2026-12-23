package com.miuicam.recorder.settings;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ScrollView;

/** Horizontal paging over independent vertical lists, with a shared collapsing header. */
final class SettingsPager extends FrameLayout {
    interface Listener {
        void onPosition(float position, int collapsed);
        void onSelected(int index);
    }

    private final ScrollView[] pages;
    private final Listener listener;
    private final View title;
    private final int shelfHeight, slop;
    private final float density;
    private int[] restore;
    private int target;
    private float position, startPosition, downX, downY;
    private boolean dragging, vertical;
    private VelocityTracker velocity;
    private ValueAnimator motion;

    SettingsPager(Context context, View title, int shelfHeight, int selected, int[] offsets, Listener listener) {
        super(context);
        this.title = title;
        this.shelfHeight = shelfHeight;
        this.listener = listener;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        density = getResources().getDisplayMetrics().density;
        restore = offsets;
        position = target = selected;
        pages = new ScrollView[offsets.length];
        for (int i = 0; i < pages.length; i++) {
            ScrollView page = pages[i] = new ScrollView(context);
            page.setClipToPadding(false);
            page.setVerticalScrollBarEnabled(false);
            page.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
                if (v.getVisibility() != VISIBLE || isInLayout()) return;
                if (!dragging && motion == null && y != oldY) v.setVerticalScrollBarEnabled(true);
                placePages();
            });
            addView(page, -1, -1);
        }
        addView(title, -1, -2);
    }

    ScrollView page(int index) { return pages[index]; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        measureChild(title, widthSpec, heightSpec);
        int inset = title.getMeasuredHeight() + shelfHeight;
        for (ScrollView page : pages) {
            if (page.getPaddingTop() != inset) page.setPadding(0, inset, 0, 0);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (restore != null) {
            for (int i = 0; i < pages.length; i++) pages[i].scrollTo(0, restore[i]);
            restore = null;
        }
        placePages();
    }

    private int direction() { return getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -1 : 1; }

    private int collapse(int i) {
        return Math.min(title.getHeight(), Math.max(0, pages[i].getScrollY()));
    }

    private void placePages() {
        int first = (int)position;
        int second = Math.min(first + 1, pages.length - 1);
        int top = collapse(first) + Math.round((collapse(second) - collapse(first)) * (position - first));
        for (int i = 0; i < pages.length; i++) {
            ScrollView page = pages[i];
            float distance = i - position;
            boolean visible = Math.abs(distance) < 1;
            // A newly visible ScrollView can flash a scrollbar along the moving page seam.
            if (distance != 0 && page.isVerticalScrollBarEnabled()) page.setVerticalScrollBarEnabled(false);
            page.setVisibility(visible ? VISIBLE : INVISIBLE);
            if (!visible) continue;
            page.setTranslationX(distance * getWidth() * direction());
            // Align both lists to one moving header without overwriting either scroll position.
            page.getChildAt(0).setTranslationY(collapse(i) - top);
        }
        title.setTranslationY(-top);
        listener.onPosition(position, top);
    }

    private void cancelMotion() {
        if (motion == null) return;
        motion.removeAllListeners();
        motion.cancel();
        motion = null;
    }

    void select(int index) {
        cancelMotion();
        target = Math.max(0, Math.min(pages.length - 1, index));
        float remaining = Math.abs(target - position);
        if (remaining < .001f || getWidth() == 0) {
            finishMotion();
            return;
        }
        motion = ValueAnimator.ofFloat(position, target);
        motion.setDuration(145 + Math.round(125 * Math.min(1.5f, remaining)));
        motion.setInterpolator(new DecelerateInterpolator(1.6f));
        motion.addUpdateListener(a -> {
            position = (float)a.getAnimatedValue();
            placePages();
        });
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                motion = null;
                finishMotion();
            }
        });
        motion.start();
    }

    void finishMotion() {
        cancelMotion();
        resetGesture();
        position = target;
        if (isLaidOut()) placePages();
        listener.onSelected(target);
    }

    private void resetGesture() {
        if (velocity != null) velocity.recycle();
        velocity = null;
        dragging = vertical = false;
    }

    private void dragTo(float x) {
        float dx = (downX - x) * direction();
        float travel = Math.copySign(Math.max(0, Math.abs(dx) - slop), dx);
        float next = startPosition + travel / Math.max(1, getWidth());
        position = Math.max(0, Math.min(pages.length - 1, next));
        placePages();
    }

    private int destination(float dx) {
        velocity.computeCurrentVelocity(1000);
        float speed = -velocity.getXVelocity() * direction();
        boolean fling = Math.abs(speed) > density * 600 && Math.abs(dx) > slop * 2;
        int anchor = Math.round(startPosition);
        float threshold = Math.min(64 * density, getWidth() * .22f);
        if (fling) return speed > 0 ? (int)Math.floor(position) + 1 : (int)Math.ceil(position) - 1;
        if (Math.abs(dx) <= slop) return target;
        if (Math.abs(position - anchor) * getWidth() < threshold) return anchor;
        return anchor + (position > anchor ? 1 : -1);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            resetGesture();
            downX = event.getX();
            downY = event.getY();
            velocity = VelocityTracker.obtain();
            // Catch a moving page without pressing a setting sliding underneath the finger.
            if (motion != null && downY > title.getY() + title.getHeight() + shelfHeight) {
                cancelMotion();
                dragging = true;
                startPosition = position;
            }
        }
        if (velocity == null) return super.dispatchTouchEvent(event);
        velocity.addMovement(event);
        float dx = event.getX() - downX, dy = event.getY() - downY;
        if (!dragging && action == MotionEvent.ACTION_POINTER_DOWN) vertical = true;
        if (!dragging && !vertical && action == MotionEvent.ACTION_MOVE) {
            if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                cancelMotion();
                dragging = true;
                startPosition = position;
            } else if (Math.abs(dy) > slop) vertical = true;
        }
        if (dragging) {
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                resetGesture();
                select(target);
            } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                dragTo(event.getX());
                if (action == MotionEvent.ACTION_UP) {
                    int dest = destination(dx);
                    resetGesture();
                    select(dest);
                }
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) resetGesture();
        return super.dispatchTouchEvent(event) || action == MotionEvent.ACTION_DOWN;
    }

    @Override protected void onDetachedFromWindow() {
        cancelMotion();
        resetGesture();
        super.onDetachedFromWindow();
    }
}
