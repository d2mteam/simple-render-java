package com.simplerender.render;

import com.simplerender.asset.HdrImage;
import com.simplerender.render.gl.FullscreenQuad;
import com.simplerender.render.gl.HdrTexture;
import com.simplerender.render.gl.RenderTarget;
import com.simplerender.render.gl.ShaderProgram;

/**
 * Replaces the colours of a drawn scene with those of a path traced picture of it. The depth stays, for the
 * effects that need it. Pictures are rare, so nothing is kept between them.
 */
final class TracedPicturePass {
    private static final int IMAGE_UNIT = 7;

    private TracedPicturePass() {
    }

    /** @param image as large as the target, top row first */
    static void render(HdrImage image, RenderTarget target) {
        try (ShaderProgram shader = ShaderLibrary.loadScreenShader("traced.frag");
                HdrTexture texture = new HdrTexture(image);
                FullscreenQuad quad = new FullscreenQuad()) {
            shader.use();
            shader.setInt("uImage", IMAGE_UNIT);
            texture.bind(IMAGE_UNIT);
            target.bindWithoutDepth();
            quad.draw();
            RenderTarget.unbindTexture(IMAGE_UNIT);
        }
    }
}
