package dev.intuitile.launcher;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Scroller;

/** Side-by-side full-screen pages, switched by a horizontal swipe. */
final class Pager extends ViewGroup {
    interface Listener { void onPage(int page); }

    private final Scroller scroller;
    private final int slop, fling;
    private VelocityTracker velocity;
    private float downX, downY, lastX;
    private boolean dragging;
    private int page;
    Listener listener;
    /** Whether pages glide into place; a finger still drags them either way. */
    boolean animate;
    /** Past the last space comes the first again, and the other way round. */
    boolean loop;

    Pager(Context c) {
        super(c);
        scroller = new Scroller(c);
        ViewConfiguration v = ViewConfiguration.get(c);
        slop = v.getScaledTouchSlop();
        fling = v.getScaledMinimumFlingVelocity() * 4;
    }

    int page() {
        return page;
    }

    @Override protected void onMeasure(int w, int h) {
        super.onMeasure(w, h);
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l;
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t);
        if (scroller.isFinished()) scrollTo(page * w, 0);
    }

    void show(int target, boolean glide) {
        int next = Math.max(0, Math.min(getChildCount() - 1, target));
        int x = next * getWidth();
        scroller.forceFinished(true);
        if (glide && animate) {
            scroller.startScroll(getScrollX(), 0, x - getScrollX(), 0, 200);
            postInvalidateOnAnimation();
        } else {
            scrollTo(x, 0);
        }
        if (next != page) {
            page = next;
            if (listener != null) listener.onPage(page);
        }
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.getCurrX(), 0);
            postInvalidateOnAnimation();
        }
    }

    /** Takes the gesture over from a child once it is clearly horizontal. */
    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = e.getY();
                dragging = false;
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = Math.abs(e.getX() - downX);
                if (dx > slop && dx > Math.abs(e.getY() - downY)) {
                    dragging = true;
                    lastX = e.getX();
                }
                break;
        }
        return dragging;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (velocity == null) velocity = VelocityTracker.obtain();
        velocity.addMovement(e);
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = lastX = e.getX();
            downY = e.getY();
            dragging = false;
            scroller.forceFinished(true);
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (!dragging && Math.abs(e.getX() - downX) > slop) {
                dragging = true;
                lastX = e.getX();
            }
            if (dragging) {
                int max = (getChildCount() - 1) * getWidth();
                int over = loop && getChildCount() > 1 ? getWidth() / 3 : 0;
                int x = getScrollX() + Math.round(lastX - e.getX());
                scrollTo(Math.max(-over, Math.min(max + over, x)), 0);
                lastX = e.getX();
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            velocity.computeCurrentVelocity(1000);
            float vx = velocity.getXVelocity();
            int target = (getScrollX() + getWidth() / 2) / Math.max(1, getWidth());
            if (action == MotionEvent.ACTION_UP && Math.abs(vx) > fling) target = page + (vx < 0 ? 1 : -1);
            int last = getChildCount() - 1;
            if (getScrollX() < -getWidth() / 6) target = -1;
            if (getScrollX() > last * getWidth() + getWidth() / 6) target = last + 1;
            if (loop && last > 0 && (target < 0 || target > last)) {
                show(target < 0 ? last : 0, false); // round to the other end
            } else {
                show(target, true);
            }
            velocity.recycle();
            velocity = null;
            dragging = false;
        }
        return true;
    }
}
