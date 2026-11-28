package dev.itsdropper.vanta.ui.views;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Draws a Minecraft player from its skin texture with a small software
 * rasteriser. It needs no GPU and no JavaFX 3D support, so the preview looks
 * the same on every machine and can be tested without a window.
 *
 * <p>Model space has x pointing to the viewer's right, y down and z away from
 * a viewer standing in front of the player. The player faces -z, so the
 * player's left side is +x: the right arm sits at negative x, which is the
 * viewer's left. Faces are depth-tested per pixel and transparent texels are
 * skipped without touching depth, so the hat, jacket and sleeve layers show
 * what is behind them instead of cutting holes.</p>
 */
final class SkinRenderer {

    /** Outer skin layers that can be switched off; base geometry is always drawn. */
    enum Layer { HAT, JACKET, SLEEVES, TROUSERS }

    private record Face(double[][] corners, double[] normal, int texture,
                        int u, int v, int w, int h, boolean mirror, Layer layer) {
    }

    private static final double CAMERA_DISTANCE = 95;
    private static final double FOCAL_PER_HEIGHT = 2.35;
    /** Vertical middle of the model, so it is centred on screen. */
    private static final double MODEL_MIDDLE = 2;

    private final int[][] textures = new int[2][];
    private final int[] textureWidths = new int[2];
    private final int[] textureHeights = new int[2];
    private final List<Face> faces = new ArrayList<>();

    /**
     * @param skin   ARGB pixels of a 64x64 or legacy 64x32 skin
     * @param cape   ARGB pixels of a 64x32 cape, or null
     */
    SkinRenderer(int[] skin, int skinWidth, int skinHeight, boolean slim,
                 int[] cape, int capeWidth, int capeHeight) {
        textures[0] = skin;
        textureWidths[0] = skinWidth;
        textureHeights[0] = skinHeight;
        textures[1] = cape;
        textureWidths[1] = capeWidth;
        textureHeights[1] = capeHeight;
        boolean modern = skinHeight >= 64;
        buildPlayer(slim && modern, modern);
        if (cape != null && capeWidth >= 22 && capeHeight >= 17) {
            buildCape();
        }
    }

    // ------------------------------------------------------------------
    // Geometry
    // ------------------------------------------------------------------

    private void buildPlayer(boolean slim, boolean modern) {
        // Head and hat.
        box(null, 0, 8, 8, 8, 0, -10, 0, 0,
                uv(8, 8, 8, 8), uv(24, 8, 8, 8), uv(0, 8, 8, 8), uv(16, 8, 8, 8),
                uv(8, 0, 8, 8), uv(16, 0, 8, 8), false);
        box(Layer.HAT, 0, 8, 8, 8, 0, -10, 0, 0.5,
                uv(40, 8, 8, 8), uv(56, 8, 8, 8), uv(32, 8, 8, 8), uv(48, 8, 8, 8),
                uv(40, 0, 8, 8), uv(48, 0, 8, 8), false);

        // Torso.
        box(null, 0, 8, 12, 4, 0, 0, 0, 0,
                uv(20, 20, 8, 12), uv(32, 20, 8, 12), uv(16, 20, 4, 12), uv(28, 20, 4, 12),
                uv(20, 16, 8, 4), uv(28, 16, 8, 4), false);

        double armX = slim ? 5.5 : 6;
        double armW = slim ? 3 : 4;
        // The player's right arm is on the viewer's left (negative x).
        arm(null, -armX, armW, SkinAtlasLayout.arm(40, 16, slim), false, 0);
        if (modern) {
            arm(null, armX, armW, SkinAtlasLayout.arm(32, 48, slim), false, 0);
        } else {
            arm(null, armX, armW, SkinAtlasLayout.arm(40, 16, false), true, 0);
        }

        // Legs: the right leg is on the viewer's left.
        leg(null, -2, uvLeg(0, 16), false, 0);
        if (modern) {
            leg(null, 2, uvLeg(16, 48), false, 0);
        } else {
            leg(null, 2, uvLeg(0, 16), true, 0);
        }

        if (modern) {
            box(Layer.JACKET, 0, 8, 12, 4, 0, 0, 0, 0.35,
                    uv(20, 36, 8, 12), uv(32, 36, 8, 12), uv(16, 36, 4, 12), uv(28, 36, 4, 12),
                    uv(20, 32, 8, 4), uv(28, 32, 8, 4), false);
            arm(Layer.SLEEVES, -armX, armW, SkinAtlasLayout.arm(40, 32, slim), false, 0.35);
            arm(Layer.SLEEVES, armX, armW, SkinAtlasLayout.arm(48, 48, slim), false, 0.35);
            leg(Layer.TROUSERS, -2, uvLeg(0, 32), false, 0.35);
            leg(Layer.TROUSERS, 2, uvLeg(0, 48), false, 0.35);
        }
    }

    private void arm(Layer layer, double x, double width, SkinAtlasLayout.Uv[] uv,
                     boolean mirror, double inflate) {
        box(layer, 0, width, 12, 4, x, 0, 0, inflate,
                uv[0], uv[1], uv[2], uv[3], uv[4], uv[5], mirror);
    }

    private void leg(Layer layer, double x, SkinAtlasLayout.Uv[] uv, boolean mirror, double inflate) {
        box(layer, 0, 4, 12, 4, x, 12, 0, inflate,
                uv[0], uv[1], uv[2], uv[3], uv[4], uv[5], mirror);
    }

    /** Leg block at the given atlas origin: front, back, right, left, top, bottom. */
    private static SkinAtlasLayout.Uv[] uvLeg(int originX, int originY) {
        return SkinAtlasLayout.arm(originX, originY, false);
    }

    private void buildCape() {
        // A cape hangs from the shoulders and tilts away from the back.
        double tilt = Math.toRadians(7);
        List<Face> before = new ArrayList<>(faces);
        faces.clear();
        box(null, 1, 10, 16, 1, 0, 8, 0, 0,
                uv(12, 1, 10, 16), uv(1, 1, 10, 16), uv(11, 1, 1, 16), uv(0, 1, 1, 16),
                uv(1, 0, 10, 1), uv(11, 0, 10, 1), false);
        List<Face> capeFaces = new ArrayList<>(faces);
        faces.clear();
        faces.addAll(before);
        double cos = Math.cos(tilt);
        double sin = Math.sin(tilt);
        for (Face face : capeFaces) {
            double[][] moved = new double[4][];
            for (int i = 0; i < 4; i++) {
                double[] p = face.corners[i];
                // Pivot on the top edge (y = 0 here) and swing the bottom backwards (+z),
                // then hang it from the top of the torso, just behind the back.
                double ny = p[1] * cos - p[2] * sin;
                double nz = p[1] * sin + p[2] * cos;
                moved[i] = new double[]{p[0], ny - 6, nz + 2.7};
            }
            double[] n = face.normal;
            double[] rotated = {n[0], n[1] * cos - n[2] * sin, n[1] * sin + n[2] * cos};
            faces.add(new Face(moved, rotated, face.texture, face.u, face.v, face.w, face.h,
                    face.mirror, face.layer));
        }
    }

    private static SkinAtlasLayout.Uv uv(int x, int y, int w, int h) {
        return new SkinAtlasLayout.Uv(x, y, w, h);
    }

    /**
     * Adds the six faces of a box. {@code right} is the player's right side
     * (negative x) and {@code left} the player's left side (positive x), which
     * is how the skin atlas names them. A mirrored box is the left limb of a
     * legacy skin: it reuses the right limb's pixels flipped, with the two
     * sides swapped.
     */
    private void box(Layer layer, int texture, double w, double h, double d,
                     double cx, double cy, double cz, double inflate,
                     SkinAtlasLayout.Uv front, SkinAtlasLayout.Uv back,
                     SkinAtlasLayout.Uv right, SkinAtlasLayout.Uv left,
                     SkinAtlasLayout.Uv top, SkinAtlasLayout.Uv bottom, boolean mirror) {
        double x0 = cx - w / 2 - inflate, x1 = cx + w / 2 + inflate;
        double y0 = cy - h / 2 - inflate, y1 = cy + h / 2 + inflate;
        double z0 = cz - d / 2 - inflate, z1 = cz + d / 2 + inflate;
        SkinAtlasLayout.Uv rightSide = mirror ? left : right;
        SkinAtlasLayout.Uv leftSide = mirror ? right : left;
        // Corner order for every face is top-left, top-right, bottom-right, bottom-left of its texture.
        add(layer, texture, front, mirror, new double[]{0, 0, -1},
                p(x0, y0, z0), p(x1, y0, z0), p(x1, y1, z0), p(x0, y1, z0));
        add(layer, texture, back, mirror, new double[]{0, 0, 1},
                p(x1, y0, z1), p(x0, y0, z1), p(x0, y1, z1), p(x1, y1, z1));
        add(layer, texture, rightSide, mirror, new double[]{-1, 0, 0},
                p(x0, y0, z1), p(x0, y0, z0), p(x0, y1, z0), p(x0, y1, z1));
        add(layer, texture, leftSide, mirror, new double[]{1, 0, 0},
                p(x1, y0, z0), p(x1, y0, z1), p(x1, y1, z1), p(x1, y1, z0));
        add(layer, texture, top, mirror, new double[]{0, -1, 0},
                p(x0, y0, z1), p(x1, y0, z1), p(x1, y0, z0), p(x0, y0, z0));
        add(layer, texture, bottom, mirror, new double[]{0, 1, 0},
                p(x0, y1, z0), p(x1, y1, z0), p(x1, y1, z1), p(x0, y1, z1));
    }

    private void add(Layer layer, int texture, SkinAtlasLayout.Uv uv, boolean mirror,
                     double[] normal, double[]... corners) {
        faces.add(new Face(corners, normal, texture, uv.x(), uv.y(), uv.width(), uv.height(), mirror, layer));
    }

    private static double[] p(double x, double y, double z) {
        return new double[]{x, y, z};
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    /**
     * Renders into {@code out} as premultiplied ARGB, transparent where nothing is drawn.
     *
     * @param yaw   degrees; positive turns the player's front towards the viewer's right
     * @param pitch degrees; positive looks down on the player
     * @param zoom  1 fits the whole player with a margin
     */
    void render(int[] out, int width, int height, double yaw, double pitch, double zoom,
                EnumSet<Layer> hidden) {
        java.util.Arrays.fill(out, 0, width * height, 0);
        float[] depth = new float[width * height];
        double distance = CAMERA_DISTANCE / zoom;
        double focal = height * FOCAL_PER_HEIGHT;
        double cy = Math.cos(Math.toRadians(-yaw)), sy = Math.sin(Math.toRadians(-yaw));
        double cp = Math.cos(Math.toRadians(pitch)), sp = Math.sin(Math.toRadians(pitch));

        for (Face face : faces) {
            if (face.layer != null && hidden.contains(face.layer)) {
                continue;
            }
            double[] normal = rotate(face.normal, cy, sy, cp, sp);
            double[][] view = new double[4][];
            double[] center = new double[3];
            for (int i = 0; i < 4; i++) {
                double[] c = face.corners[i];
                double[] r = rotate(new double[]{c[0], c[1] - MODEL_MIDDLE, c[2]}, cy, sy, cp, sp);
                r[2] += distance;
                view[i] = r;
                center[0] += r[0] / 4;
                center[1] += r[1] / 4;
                center[2] += r[2] / 4;
            }
            if (normal[0] * center[0] + normal[1] * center[1] + normal[2] * center[2] >= 0) {
                continue; // facing away
            }
            double shade = shade(normal);
            drawFace(out, depth, width, height, focal, view, face, shade);
        }
    }

    /** Yaw about the vertical axis, then pitch about the horizontal axis. */
    private static double[] rotate(double[] v, double cy, double sy, double cp, double sp) {
        double x = v[0] * cy + v[2] * sy;
        double z = -v[0] * sy + v[2] * cy;
        double y = v[1] * cp - z * sp;
        double z2 = v[1] * sp + z * cp;
        return new double[]{x, y, z2};
    }

    /** Soft light from the upper left in front: sides and undersides are darker. */
    private static double shade(double[] n) {
        double lx = -0.42, ly = -0.52, lz = -0.74;
        double length = Math.sqrt(lx * lx + ly * ly + lz * lz);
        double dot = (n[0] * lx + n[1] * ly + n[2] * lz) / length;
        return 0.60 + 0.40 * Math.max(0, dot);
    }

    private void drawFace(int[] out, float[] depth, int width, int height, double focal,
                          double[][] view, Face face, double shade) {
        double[] sx = new double[4];
        double[] sy = new double[4];
        double[] invW = new double[4];
        for (int i = 0; i < 4; i++) {
            double z = view[i][2];
            if (z <= 1) {
                return;
            }
            invW[i] = 1 / z;
            sx[i] = width / 2.0 + focal * view[i][0] * invW[i];
            sy[i] = height / 2.0 + focal * view[i][1] * invW[i];
        }
        double[] us = {face.u, face.u + face.w, face.u + face.w, face.u};
        double[] vs = {face.v, face.v, face.v + face.h, face.v + face.h};
        if (face.mirror) {
            double a = us[0];
            us[0] = us[1];
            us[1] = a;
            double b = us[3];
            us[3] = us[2];
            us[2] = b;
        }
        triangle(out, depth, width, height, shade, face, sx, sy, invW, us, vs, 0, 1, 2);
        triangle(out, depth, width, height, shade, face, sx, sy, invW, us, vs, 0, 2, 3);
    }

    private void triangle(int[] out, float[] depth, int width, int height, double shade, Face face,
                          double[] sx, double[] sy, double[] invW, double[] us, double[] vs,
                          int a, int b, int c) {
        double area = (sx[b] - sx[a]) * (sy[c] - sy[a]) - (sx[c] - sx[a]) * (sy[b] - sy[a]);
        if (Math.abs(area) < 1e-9) {
            return;
        }
        int minX = Math.max(0, (int) Math.floor(Math.min(sx[a], Math.min(sx[b], sx[c]))));
        int maxX = Math.min(width - 1, (int) Math.ceil(Math.max(sx[a], Math.max(sx[b], sx[c]))));
        int minY = Math.max(0, (int) Math.floor(Math.min(sy[a], Math.min(sy[b], sy[c]))));
        int maxY = Math.min(height - 1, (int) Math.ceil(Math.max(sy[a], Math.max(sy[b], sy[c]))));
        int[] pixels = textures[face.texture];
        int texW = textureWidths[face.texture];
        int texH = textureHeights[face.texture];
        double eps = -1e-7;

        for (int y = minY; y <= maxY; y++) {
            double py = y + 0.5;
            for (int x = minX; x <= maxX; x++) {
                double px = x + 0.5;
                double l0 = ((sx[b] - px) * (sy[c] - py) - (sx[c] - px) * (sy[b] - py)) / area;
                double l1 = ((sx[c] - px) * (sy[a] - py) - (sx[a] - px) * (sy[c] - py)) / area;
                double l2 = 1 - l0 - l1;
                if (l0 < eps || l1 < eps || l2 < eps) {
                    continue;
                }
                double q = l0 * invW[a] + l1 * invW[b] + l2 * invW[c];
                int index = y * width + x;
                if (q <= depth[index]) {
                    continue;
                }
                double u = (l0 * us[a] * invW[a] + l1 * us[b] * invW[b] + l2 * us[c] * invW[c]) / q;
                double v = (l0 * vs[a] * invW[a] + l1 * vs[b] * invW[b] + l2 * vs[c] * invW[c]) / q;
                int tx = Math.max(face.u, Math.min(face.u + face.w - 1, (int) Math.floor(u)));
                int ty = Math.max(face.v, Math.min(face.v + face.h - 1, (int) Math.floor(v)));
                if (tx >= texW || ty >= texH) {
                    continue;
                }
                int argb = pixels[ty * texW + tx];
                int alpha = argb >>> 24;
                if (alpha == 0) {
                    continue; // transparent texel: leaves depth alone
                }
                int r = (int) Math.min(255, ((argb >> 16) & 0xFF) * shade);
                int g = (int) Math.min(255, ((argb >> 8) & 0xFF) * shade);
                int bl = (int) Math.min(255, (argb & 0xFF) * shade);
                if (alpha == 255) {
                    out[index] = 0xFF000000 | r << 16 | g << 8 | bl;
                    depth[index] = (float) q;
                } else {
                    int dst = out[index];
                    double keep = 1 - alpha / 255.0;
                    int outA = (int) Math.min(255, alpha + (dst >>> 24) * keep);
                    int outR = (int) Math.min(255, r * alpha / 255.0 + ((dst >> 16) & 0xFF) * keep);
                    int outG = (int) Math.min(255, g * alpha / 255.0 + ((dst >> 8) & 0xFF) * keep);
                    int outB = (int) Math.min(255, bl * alpha / 255.0 + (dst & 0xFF) * keep);
                    out[index] = outA << 24 | outR << 16 | outG << 8 | outB;
                }
            }
        }
    }
}
