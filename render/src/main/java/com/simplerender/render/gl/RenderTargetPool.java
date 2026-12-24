package com.simplerender.render.gl;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Lends out images for the intermediate results of a frame, so passes need not own any.
 *
 * <p>An image is kept only as long as every frame asks for one like it. When an effect is switched
 * off or the output size changes, the images that are no longer needed are deleted by themselves.
 */
public final class RenderTargetPool implements AutoCloseable {
    private final List<RenderTarget> inUse = new ArrayList<>();
    private final List<RenderTarget> available = new ArrayList<>(); // from the previous frame

    /**
     * An image (with depth if the format says so), for the caller alone until {@link #endFrame}. It still
     * holds some old picture. A width or height below 1 becomes 1.
     */
    public RenderTarget borrow(RenderTarget.Format format, int width, int height) {
        RenderTarget target = takeAvailable(format, Math.max(width, 1), Math.max(height, 1));
        inUse.add(target);
        return target;
    }

    /** Takes back everything that was lent out, and deletes what nobody asked for in this frame. */
    public void endFrame() {
        available.forEach(RenderTarget::close);
        available.clear();
        available.addAll(inUse);
        inUse.clear();
    }

    @Override
    public void close() {
        endFrame();
        endFrame();
    }

    private RenderTarget takeAvailable(RenderTarget.Format format, int width, int height) {
        for (Iterator<RenderTarget> targets = available.iterator(); targets.hasNext(); ) {
            RenderTarget target = targets.next();
            if (target.format() == format && target.width() == width && target.height() == height) {
                targets.remove();
                return target;
            }
        }
        return RenderTarget.colorOnly(format, width, height);
    }
}
