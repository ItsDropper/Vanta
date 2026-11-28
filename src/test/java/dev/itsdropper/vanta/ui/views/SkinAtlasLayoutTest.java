package dev.itsdropper.vanta.ui.views;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class SkinAtlasLayoutTest {

    @Test
    void classicLeftArmOverlayUsesTheLeftArmAtlasRegion() {
        assertArrayEquals(new SkinAtlasLayout.Uv[]{
                new SkinAtlasLayout.Uv(52, 52, 4, 12),
                new SkinAtlasLayout.Uv(60, 52, 4, 12),
                new SkinAtlasLayout.Uv(48, 52, 4, 12),
                new SkinAtlasLayout.Uv(56, 52, 4, 12),
                new SkinAtlasLayout.Uv(52, 48, 4, 4),
                new SkinAtlasLayout.Uv(56, 48, 4, 4)
        }, SkinAtlasLayout.leftArmOverlay(false));
    }

    @Test
    void slimLeftArmOverlayKeepsThreePixelFrontAndTopFaces() {
        assertArrayEquals(new SkinAtlasLayout.Uv[]{
                new SkinAtlasLayout.Uv(52, 52, 3, 12),
                new SkinAtlasLayout.Uv(59, 52, 3, 12),
                new SkinAtlasLayout.Uv(48, 52, 4, 12),
                new SkinAtlasLayout.Uv(55, 52, 4, 12),
                new SkinAtlasLayout.Uv(52, 48, 3, 4),
                new SkinAtlasLayout.Uv(55, 48, 3, 4)
        }, SkinAtlasLayout.leftArmOverlay(true));
    }

    @Test
    void rightArmBlockMatchesTheClassicAndSlimSpec() {
        assertArrayEquals(new SkinAtlasLayout.Uv[]{
                new SkinAtlasLayout.Uv(44, 20, 4, 12),
                new SkinAtlasLayout.Uv(52, 20, 4, 12),
                new SkinAtlasLayout.Uv(40, 20, 4, 12),
                new SkinAtlasLayout.Uv(48, 20, 4, 12),
                new SkinAtlasLayout.Uv(44, 16, 4, 4),
                new SkinAtlasLayout.Uv(48, 16, 4, 4)
        }, SkinAtlasLayout.arm(40, 16, false));
        assertArrayEquals(new SkinAtlasLayout.Uv[]{
                new SkinAtlasLayout.Uv(44, 20, 3, 12),
                new SkinAtlasLayout.Uv(51, 20, 3, 12),
                new SkinAtlasLayout.Uv(40, 20, 4, 12),
                new SkinAtlasLayout.Uv(47, 20, 4, 12),
                new SkinAtlasLayout.Uv(44, 16, 3, 4),
                new SkinAtlasLayout.Uv(47, 16, 3, 4)
        }, SkinAtlasLayout.arm(40, 16, true));
    }

    @Test
    void leftArmBlockStartsAtTheLowerLeftRegion() {
        assertArrayEquals(new SkinAtlasLayout.Uv[]{
                new SkinAtlasLayout.Uv(36, 52, 4, 12),
                new SkinAtlasLayout.Uv(44, 52, 4, 12),
                new SkinAtlasLayout.Uv(32, 52, 4, 12),
                new SkinAtlasLayout.Uv(40, 52, 4, 12),
                new SkinAtlasLayout.Uv(36, 48, 4, 4),
                new SkinAtlasLayout.Uv(40, 48, 4, 4)
        }, SkinAtlasLayout.arm(32, 48, false));
    }
}
