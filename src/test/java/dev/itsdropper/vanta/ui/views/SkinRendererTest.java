package dev.itsdropper.vanta.ui.views;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkinRendererTest {

    private static final int W = 320;
    private static final int H = 400;
    private static final int BLUE = 0xFF2850C8;
    private static final int GREEN = 0xFF28B45A;
    private static final int RED = 0xFFB42828;
    private static final int YELLOW = 0xFFDCC828;
    private static final int GREY = 0xFF3C3C46;

    /** A 64x64 skin where every limb has its own colour, so left and right can be told apart. */
    private static int[] diagnosticSkin() {
        int[] px = new int[64 * 64];
        fill(px, 0, 0, 32, 16, 0xFFD2A078);
        fill(px, 16, 16, 24, 16, GREY);
        fill(px, 40, 16, 16, 16, BLUE);   // right arm block
        fill(px, 32, 48, 16, 16, GREEN);  // left arm block
        fill(px, 0, 16, 16, 16, RED);     // right leg block
        fill(px, 16, 48, 16, 16, YELLOW); // left leg block
        return px;
    }

    private static void fill(int[] px, int x, int y, int w, int h, int argb) {
        for (int j = y; j < y + h; j++) {
            for (int i = x; i < x + w; i++) {
                px[j * 64 + i] = argb;
            }
        }
    }

    private static int[] render(SkinRenderer renderer, double yaw, EnumSet<SkinRenderer.Layer> hidden) {
        int[] out = new int[W * H];
        renderer.render(out, W, H, yaw, 0, 1, hidden);
        return out;
    }

    private static int at(int[] out, double fx, double fy) {
        return out[(int) (fy * H) * W + (int) (fx * W)];
    }

    @Test
    void facingTheViewerPutsThePlayersRightArmAndLegOnTheViewersLeft() {
        SkinRenderer renderer = new SkinRenderer(diagnosticSkin(), 64, 64, false, null, 0, 0);
        int[] out = render(renderer, 0, EnumSet.noneOf(SkinRenderer.Layer.class));
        assertTrue(isBluish(at(out, 0.30, 0.45)), "viewer's left arm is the right arm");
        assertTrue(isGreenish(at(out, 0.70, 0.45)), "viewer's right arm is the left arm");
        assertTrue(isReddish(at(out, 0.42, 0.80)), "viewer's left leg is the right leg");
        assertTrue(isYellowish(at(out, 0.58, 0.80)), "viewer's right leg is the left leg");
    }

    @Test
    void seenFromBehindLeftAndRightSwap() {
        SkinRenderer renderer = new SkinRenderer(diagnosticSkin(), 64, 64, false, null, 0, 0);
        int[] out = render(renderer, 180, EnumSet.noneOf(SkinRenderer.Layer.class));
        assertTrue(isGreenish(at(out, 0.30, 0.45)));
        assertTrue(isBluish(at(out, 0.70, 0.45)));
    }

    @Test
    void transparentOuterLayerTexelsShowTheBodyBehindThem() {
        int[] skin = diagnosticSkin();
        // The jacket region is fully transparent, as in most skins.
        SkinRenderer renderer = new SkinRenderer(skin, 64, 64, false, null, 0, 0);
        int[] out = render(renderer, 0, EnumSet.noneOf(SkinRenderer.Layer.class));
        int torso = at(out, 0.50, 0.45);
        assertEquals(0xFF, torso >>> 24);
        assertTrue(isGreyish(torso), "torso still visible through the empty jacket layer");
    }

    @Test
    void anOpaqueJacketCoversTheTorsoUntilItIsHidden() {
        int[] skin = diagnosticSkin();
        fill(skin, 16, 32, 24, 16, 0xFFFF00FF);
        SkinRenderer renderer = new SkinRenderer(skin, 64, 64, false, null, 0, 0);
        assertTrue(!isGreyish(at(render(renderer, 0, EnumSet.noneOf(SkinRenderer.Layer.class)), 0.50, 0.45)));
        assertTrue(isGreyish(at(render(renderer, 0, EnumSet.of(SkinRenderer.Layer.JACKET)), 0.50, 0.45)));
    }

    @Test
    void legacySkinsMirrorTheRightLimbsOntoTheLeft() {
        int[] skin = new int[64 * 32];
        for (int i = 0; i < skin.length; i++) {
            skin[i] = 0xFF808080;
        }
        SkinRenderer renderer = new SkinRenderer(skin, 64, 32, false, null, 0, 0);
        int[] out = render(renderer, 0, EnumSet.noneOf(SkinRenderer.Layer.class));
        assertEquals(0xFF, at(out, 0.30, 0.45) >>> 24, "right arm drawn");
        assertEquals(0xFF, at(out, 0.70, 0.45) >>> 24, "left arm drawn from the right arm texture");
    }

    @Test
    void slimArmsAreNarrowerThanClassicArms() {
        int[] skin = diagnosticSkin();
        SkinRenderer classic = new SkinRenderer(skin, 64, 64, false, null, 0, 0);
        SkinRenderer slim = new SkinRenderer(skin, 64, 64, true, null, 0, 0);
        int classicWidth = opaqueWidth(render(classic, 0, EnumSet.noneOf(SkinRenderer.Layer.class)), 0.45);
        int slimWidth = opaqueWidth(render(slim, 0, EnumSet.noneOf(SkinRenderer.Layer.class)), 0.45);
        assertTrue(slimWidth < classicWidth, "slim " + slimWidth + " classic " + classicWidth);
    }

    @Test
    void aCapeShowsOnTheBackAndNotTheFront() {
        int[] cape = new int[64 * 32];
        for (int i = 0; i < cape.length; i++) {
            cape[i] = 0xFFC81E1E;
        }
        SkinRenderer renderer = new SkinRenderer(diagnosticSkin(), 64, 64, false, cape, 64, 32);
        int[] front = render(renderer, 0, EnumSet.noneOf(SkinRenderer.Layer.class));
        int[] back = render(renderer, 180, EnumSet.noneOf(SkinRenderer.Layer.class));
        assertTrue(isGreyish(at(front, 0.50, 0.45)), "the torso is in front of the cape");
        assertTrue(isReddish(at(back, 0.50, 0.45)), "the cape covers the back");
    }

    private static int opaqueWidth(int[] out, double fy) {
        int row = (int) (fy * H) * W;
        int count = 0;
        for (int x = 0; x < W; x++) {
            if (out[row + x] >>> 24 != 0) {
                count++;
            }
        }
        return count;
    }

    private static int[] channels(int argb) {
        return new int[]{(argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF};
    }

    private static boolean isBluish(int argb) {
        int[] c = channels(argb);
        return (argb >>> 24) != 0 && c[2] > c[0] + 40 && c[2] > c[1];
    }

    private static boolean isGreenish(int argb) {
        int[] c = channels(argb);
        return (argb >>> 24) != 0 && c[1] > c[0] + 40 && c[1] > c[2] + 20;
    }

    private static boolean isReddish(int argb) {
        int[] c = channels(argb);
        return (argb >>> 24) != 0 && c[0] > c[1] + 50 && c[0] > c[2] + 50;
    }

    private static boolean isYellowish(int argb) {
        int[] c = channels(argb);
        return (argb >>> 24) != 0 && c[0] > c[2] + 60 && c[1] > c[2] + 60;
    }

    private static boolean isGreyish(int argb) {
        int[] c = channels(argb);
        return (argb >>> 24) != 0 && Math.abs(c[0] - c[1]) < 14 && Math.abs(c[1] - c[2]) < 20 && c[0] < 90;
    }
}
