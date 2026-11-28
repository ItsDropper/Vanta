package dev.itsdropper.vanta.ui.views;

/**
 * UV coordinates for the outer left-arm layer in a modern 64x64 Minecraft skin.
 *
 * The left arm occupies a different atlas region from the right arm. Keeping
 * this mapping explicit prevents the outer sleeve from accidentally sampling
 * the base arm texture.
 */
public final class SkinAtlasLayout {

    private SkinAtlasLayout() {
    }

    public record Uv(int x, int y, int width, int height) {
    }

    /**
     * UV rectangles for one arm (or arm overlay) in the order front, back, right
     * side, left side, top, bottom. {@code originX, originY} is the top-left corner
     * of the arm's block of the atlas: (40,16) right arm, (32,48) left arm,
     * (40,32) right sleeve, (48,48) left sleeve.
     *
     * <p>The block is laid out as top and bottom on the first four rows, then
     * right side, front, left side and back side by side. A slim arm is one
     * pixel narrower on its front, back, top and bottom, so every face after the
     * front moves left by one pixel.</p>
     */
    public static Uv[] arm(int originX, int originY, boolean slim) {
        int w = slim ? 3 : 4;
        int row = originY + 4;
        return new Uv[]{
                new Uv(originX + 4, row, w, 12),
                new Uv(originX + 8 + w, row, w, 12),
                new Uv(originX, row, 4, 12),
                new Uv(originX + 4 + w, row, 4, 12),
                new Uv(originX + 4, originY, w, 4),
                new Uv(originX + 4 + w, originY, w, 4)
        };
    }

    /** Returns front, back, right, left, top and bottom UV rectangles. */
    public static Uv[] leftArmOverlay(boolean slim) {
        return arm(48, 48, slim);
    }
}
