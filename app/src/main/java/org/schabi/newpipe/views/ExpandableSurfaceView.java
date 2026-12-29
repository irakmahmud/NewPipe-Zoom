package org.schabi.newpipe.views;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.SurfaceView;
import android.view.View;

import androidx.core.math.MathUtils;

import com.google.android.exoplayer2.ui.AspectRatioFrameLayout;

import static com.google.android.exoplayer2.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT;
import static com.google.android.exoplayer2.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM;

public class ExpandableSurfaceView extends SurfaceView {
    public static final float MIN_ZOOM = 1.0f;
    public static final float MAX_ZOOM = 8.0f;
    private static final float ZOOM_EPSILON = 0.001f;

    private int resizeMode = RESIZE_MODE_FIT;
    private int baseHeight = 0;
    private int maxHeight = 0;
    private float videoAspectRatio = 0.0f;
    private float scaleX = 1.0f;
    private float scaleY = 1.0f;
    private float zoomFactor = MIN_ZOOM;
    private float panX = 0.0f;
    private float panY = 0.0f;
    private final Rect clipRect = new Rect();

    public ExpandableSurfaceView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (videoAspectRatio == 0.0f) {
            return;
        }

        int width = MeasureSpec.getSize(widthMeasureSpec);
        final boolean verticalVideo = videoAspectRatio < 1;
        // Use maxHeight only on non-fit resize mode and in vertical videos
        int height = maxHeight != 0
                && resizeMode != RESIZE_MODE_FIT
                && verticalVideo ? maxHeight : baseHeight;

        if (width == 0 || height == 0) {
            return;
        }

        final float viewAspectRatio = width / ((float) height);
        final float aspectDeformation = (videoAspectRatio / viewAspectRatio) - 1;
        scaleX = 1.0f;
        scaleY = 1.0f;

        if (resizeMode == RESIZE_MODE_FIT) {
            if (aspectDeformation > 0) {
                height = (int) (width / videoAspectRatio);
            } else {
                width = (int) (height * videoAspectRatio);
            }
        } else if (resizeMode == RESIZE_MODE_ZOOM) {
            if (aspectDeformation < 0) {
                scaleY = viewAspectRatio / videoAspectRatio;
            } else {
                scaleX = videoAspectRatio / viewAspectRatio;
            }
        }

        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    /**
     * Scale view only in {@link #onLayout} to make transition for ZOOM mode as smooth as possible.
     */
    @Override
    protected void onLayout(final boolean changed,
                            final int left, final int top, final int right, final int bottom) {
        applyTransform(left, top, right - left, bottom - top);
    }

    private void applyTransform() {
        applyTransform(getLeft(), getTop(), getWidth(), getHeight());
    }

    private void applyTransform(final int left, final int top, final int vw, final int vh) {
        final float totalScaleX = scaleX * zoomFactor;
        final float totalScaleY = scaleY * zoomFactor;

        if (!(getParent() instanceof View) || vw <= 0 || vh <= 0) {
            setScaleX(totalScaleX);
            setScaleY(totalScaleY);
            setTranslationX(0.0f);
            setTranslationY(0.0f);
            setClipBounds(null);
            return;
        }

        final View parent = (View) getParent();
        final int parentW = parent.getWidth();
        final int parentH = parent.getHeight();
        if (parentW <= 0 || parentH <= 0) {
            setScaleX(totalScaleX);
            setScaleY(totalScaleY);
            setTranslationX(panX);
            setTranslationY(panY);
            setClipBounds(null);
            return;
        }

        if (zoomFactor <= MIN_ZOOM + ZOOM_EPSILON) {
            panX = 0.0f;
            panY = 0.0f;
            setScaleX(scaleX);
            setScaleY(scaleY);
            setTranslationX(0.0f);
            setTranslationY(0.0f);
            setClipBounds(null);
            return;
        }

        final float effectiveW = vw * totalScaleX;
        final float effectiveH = vh * totalScaleY;
        final float maxPanX = Math.max(0.0f, (effectiveW - parentW) / 2.0f);
        final float maxPanY = Math.max(0.0f, (effectiveH - parentH) / 2.0f);
        panX = MathUtils.clamp(panX, -maxPanX, maxPanX);
        panY = MathUtils.clamp(panY, -maxPanY, maxPanY);

        setScaleX(totalScaleX);
        setScaleY(totalScaleY);
        setTranslationX(panX);
        setTranslationY(panY);

        // Clip SurfaceView itself so hardware-composited video never bleeds outside popup bounds
        final float halfW = vw / 2.0f;
        final float halfH = vh / 2.0f;
        final int clipLeft = MathUtils.clamp(
                (int) Math.floor(halfW + (0.0f - left - halfW - panX) / totalScaleX), 0, vw);
        final int clipRight = MathUtils.clamp(
                (int) Math.ceil(halfW + (parentW - left - halfW - panX) / totalScaleX), 0, vw);
        final int clipTop = MathUtils.clamp(
                (int) Math.floor(halfH + (0.0f - top - halfH - panY) / totalScaleY), 0, vh);
        final int clipBottom = MathUtils.clamp(
                (int) Math.ceil(halfH + (parentH - top - halfH - panY) / totalScaleY), 0, vh);

        clipRect.set(clipLeft, clipTop, clipRight, clipBottom);
        setClipBounds(clipRect);
    }

    public float getZoomFactor() {
        return zoomFactor;
    }

    public boolean isZoomed() {
        return zoomFactor > MIN_ZOOM + ZOOM_EPSILON;
    }

    public void setZoomFactor(final float newZoom) {
        final float oldZoom = zoomFactor;
        final float clamped = Float.isFinite(newZoom)
                ? MathUtils.clamp(newZoom, MIN_ZOOM, MAX_ZOOM)
                : MIN_ZOOM;
        if (clamped <= MIN_ZOOM + ZOOM_EPSILON) {
            zoomFactor = MIN_ZOOM;
            panX = 0.0f;
            panY = 0.0f;
        } else {
            final float ratio = oldZoom > 0.0f ? clamped / oldZoom : 1.0f;
            zoomFactor = clamped;
            panX *= ratio;
            panY *= ratio;
        }
        applyTransform();
    }

    public void panBy(final float dx, final float dy) {
        if (!isZoomed()) {
            return;
        }
        panX += dx;
        panY += dy;
        applyTransform();
    }

    public void resetZoom() {
        zoomFactor = MIN_ZOOM;
        panX = 0.0f;
        panY = 0.0f;
        applyTransform();
    }

    /**
     * @param base The height that will be used in every resize mode as a minimum height
     * @param max  The max height for vertical videos in non-FIT resize modes
     */
    public void setHeights(final int base, final int max) {
        if (baseHeight == base && maxHeight == max) {
            return;
        }
        baseHeight = base;
        maxHeight = max;
        requestLayout();
    }

    public void setResizeMode(@AspectRatioFrameLayout.ResizeMode final int newResizeMode) {
        if (resizeMode == newResizeMode) {
            return;
        }

        resizeMode = newResizeMode;
        requestLayout();
    }

    @AspectRatioFrameLayout.ResizeMode
    public int getResizeMode() {
        return resizeMode;
    }

    public void setAspectRatio(final float aspectRatio) {
        if (videoAspectRatio == aspectRatio || aspectRatio == 0 || !Float.isFinite(aspectRatio)) {
            return;
        }

        videoAspectRatio = aspectRatio;
        requestLayout();
    }
}
