package com.trust.acc;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

/**
 * RecyclerView supporting smooth pinch-to-zoom (1.0x - 3.5x), double-tap zoom,
 * and 2D horizontal/vertical panning for reading musical score PDFs.
 */
public class ZoomableRecyclerView extends RecyclerView {

    private static final float MIN_SCALE = 1.0f;
    private static final float MAX_SCALE = 3.5f;
    private static final float DOUBLE_TAP_SCALE = 2.2f;

    private float scaleFactor = 1.0f;
    private float translateX = 0f;
    private float translateY = 0f;
    private float scrollRemainderY = 0f;

    private float lastTouchX;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private boolean isScaling = false;
    private boolean resetTouchAnchorAfterScale = false;

    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;

    public ZoomableRecyclerView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public ZoomableRecyclerView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public ZoomableRecyclerView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        super.setLayoutManager(new ZoomLinearLayoutManager(context));

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(@NonNull ScaleGestureDetector detector) {
                isScaling = true;
                resetTouchAnchorAfterScale = false;
                scrollRemainderY = 0f;
                return true;
            }

            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                float prevScale = scaleFactor;
                scaleFactor *= detector.getScaleFactor();
                scaleFactor = Math.max(MIN_SCALE, Math.min(scaleFactor, MAX_SCALE));

                if (prevScale != scaleFactor) {
                    float focusX = detector.getFocusX();
                    float focusY = detector.getFocusY();
                    float scaleChange = scaleFactor / prevScale;
                    translateX = focusX - (focusX - translateX) * scaleChange;
                    translateY = focusY - (focusY - translateY) * scaleChange;
                    clampTranslations();
                    invalidate();
                }
                return true;
            }

            @Override
            public void onScaleEnd(@NonNull ScaleGestureDetector detector) {
                isScaling = false;
                resetTouchAnchorAfterScale = true;
                if (scaleFactor <= 1.02f) {
                    resetZoom();
                }
            }
        });

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                if (scaleFactor > 1.05f) {
                    resetZoom();
                } else {
                    float targetScale = DOUBLE_TAP_SCALE;
                    float focusX = e.getX();
                    float focusY = e.getY();
                    float scaleChange = targetScale / scaleFactor;
                    scaleFactor = targetScale;
                    translateX = focusX - (focusX - translateX) * scaleChange;
                    translateY = focusY - (focusY - translateY) * scaleChange;
                    clampTranslations();
                    invalidate();
                }
                return true;
            }
        });
    }

    @Override
    public void setLayoutManager(@Nullable LayoutManager layout) {
        if (layout instanceof LinearLayoutManager && !(layout instanceof ZoomLinearLayoutManager)) {
            LinearLayoutManager llm = (LinearLayoutManager) layout;
            if (llm.getOrientation() == LinearLayoutManager.VERTICAL && !llm.getReverseLayout()) {
                super.setLayoutManager(new ZoomLinearLayoutManager(getContext()));
                return;
            }
        }
        super.setLayoutManager(layout);
    }

    public void resetZoom() {
        scaleFactor = 1.0f;
        translateX = 0f;
        translateY = 0f;
        scrollRemainderY = 0f;
        resetTouchAnchorAfterScale = false;
        invalidate();
    }

    public boolean isZoomed() {
        return scaleFactor > 1.02f;
    }

    static float computeClampedTranslation(float candidate, int viewportSize, float scale) {
        if (viewportSize <= 0 || !Float.isFinite(scale) || scale <= 1.0f || !Float.isFinite(candidate)) {
            return 0f;
        }
        float min = -viewportSize * (scale - 1.0f);
        return Math.max(min, Math.min(0f, candidate));
    }

    static float[] computePanStep(float currentTranslateX, float touchX, float lastTouchX,
                                  boolean resetAnchor, int viewportWidth, float scale) {
        if (!Float.isFinite(touchX)) {
            return new float[]{computeClampedTranslation(currentTranslateX, viewportWidth, scale), lastTouchX};
        }
        if (resetAnchor || !Float.isFinite(lastTouchX)) {
            return new float[]{computeClampedTranslation(currentTranslateX, viewportWidth, scale), touchX};
        }
        float dx = touchX - lastTouchX;
        float nextTranslate = computeClampedTranslation(currentTranslateX + dx, viewportWidth, scale);
        return new float[]{nextTranslate, touchX};
    }

    private void clampTranslations() {
        translateX = computeClampedTranslation(translateX, getWidth(), scaleFactor);
        translateY = computeClampedTranslation(translateY, getHeight(), scaleFactor);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clampTranslations();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        boolean wasScaling = isScaling;
        gestureDetector.onTouchEvent(ev);
        scaleDetector.onTouchEvent(ev);

        if (!wasScaling && isScaling) {
            // Cancel any in-flight RecyclerView scroll when pinch-zoom begins
            MotionEvent cancel = MotionEvent.obtain(ev);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.onTouchEvent(cancel);
            cancel.recycle();
            return true;
        }

        final int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                final int pointerIndex = ev.getActionIndex();
                lastTouchX = ev.getX(pointerIndex);
                activePointerId = ev.getPointerId(pointerIndex);
                resetTouchAnchorAfterScale = false;
                scrollRemainderY = 0f;
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (isScaling) {
                    return true;
                }
                if (scaleFactor > 1.0f) {
                    final int pointerIndex = ev.findPointerIndex(activePointerId);
                    if (pointerIndex != -1) {
                        final float x = ev.getX(pointerIndex);
                        float prevTranslateX = translateX;
                        float[] step = computePanStep(translateX, x, lastTouchX,
                                resetTouchAnchorAfterScale, getWidth(), scaleFactor);
                        translateX = step[0];
                        lastTouchX = step[1];
                        resetTouchAnchorAfterScale = false;
                        if (translateX != prevTranslateX) {
                            invalidate();
                        }
                    }
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                isScaling = false;
                resetTouchAnchorAfterScale = false;
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                final int pointerIndex = ev.getActionIndex();
                final int pointerId = ev.getPointerId(pointerIndex);
                resetTouchAnchorAfterScale = true;
                if (pointerId == activePointerId) {
                    final int newPointerIndex = pointerIndex == 0 ? 1 : 0;
                    if (newPointerIndex < ev.getPointerCount()) {
                        lastTouchX = ev.getX(newPointerIndex);
                        activePointerId = ev.getPointerId(newPointerIndex);
                    }
                }
                break;
            }
        }

        if (isScaling) {
            return true;
        }
        return super.onTouchEvent(ev);
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        canvas.save();
        canvas.translate(translateX, translateY);
        canvas.scale(scaleFactor, scaleFactor);
        super.dispatchDraw(canvas);
        canvas.restore();
    }

    private final class ZoomLinearLayoutManager extends LinearLayoutManager {

        ZoomLinearLayoutManager(Context context) {
            super(context, LinearLayoutManager.VERTICAL, false);
        }

        @Override
        public int scrollVerticallyBy(int dy, Recycler recycler, State state) {
            if (scaleFactor <= 1.0f || dy == 0) {
                scrollRemainderY = 0f;
                return super.scrollVerticallyBy(dy, recycler, state);
            }

            // Convert screen-space dy into unscaled layout-space pixels so zoomed content moves 1:1 with finger/fling
            float desiredLayoutDy = (dy / scaleFactor) + scrollRemainderY;
            int layoutStep = (int) desiredLayoutDy;
            int scrollDir = dy > 0 ? 1 : -1;

            if (layoutStep == 0 && ZoomableRecyclerView.this.canScrollVertically(scrollDir)) {
                scrollRemainderY = desiredLayoutDy;
                return dy;
            }

            int actualLayout = layoutStep != 0 ? super.scrollVerticallyBy(layoutStep, recycler, state) : 0;
            if (layoutStep != 0 && actualLayout == layoutStep) {
                scrollRemainderY = desiredLayoutDy - layoutStep;
                return dy;
            }

            // Reached top/bottom layout boundary: pan translateY smoothly across the scaled viewport edge
            scrollRemainderY = 0f;
            float consumedScreen = actualLayout * scaleFactor;
            float remainingScreenDy = dy - consumedScreen;
            float prevTranslateY = translateY;
            translateY -= remainingScreenDy;
            clampTranslations();
            float pannedScreen = prevTranslateY - translateY;
            if (pannedScreen != 0f) {
                invalidate();
            }

            int totalConsumed = Math.round(consumedScreen + pannedScreen);
            if (dy > 0) {
                return Math.max(0, Math.min(dy, totalConsumed));
            } else {
                return Math.min(0, Math.max(dy, totalConsumed));
            }
        }
    }
}
