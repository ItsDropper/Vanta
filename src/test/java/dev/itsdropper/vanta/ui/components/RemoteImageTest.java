package dev.itsdropper.vanta.ui.components;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteImageTest {
    @Test
    void bannerFitPreservesSourceArtworkDetail() {
        BufferedImage source = new BufferedImage(256, 64, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int value = ((x / 4) & 1) == 0 ? 0xFFFFFF : 0x101010;
                source.setRGB(x, y, value);
            }
        }
        BufferedImage fitted = RemoteImage.fit(source, 420, 92, 11, RemoteImage.Shape.BANNER);
        int transitions = 0;
        int previous = luminance(fitted.getRGB(0, fitted.getHeight() / 2));
        for (int x = 1; x < fitted.getWidth(); x++) {
            int current = luminance(fitted.getRGB(x, fitted.getHeight() / 2));
            if (Math.abs(current - previous) > 80) transitions++;
            previous = current;
        }
        assertTrue(transitions >= 40,
                "Banner scaling must retain source detail instead of enlarging a tiny blurred thumbnail");
    }

    @Test
    void bannerFallbackSmoothlyScalesSmallProjectIcons() {
        BufferedImage source = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                source.setRGB(x, y, x < 16 ? 0x000000 : 0xFFFFFF);
            }
        }
        BufferedImage fitted = RemoteImage.fit(source, 420, 92, 11, RemoteImage.Shape.BANNER);
        int y = fitted.getHeight() / 2;
        boolean hasSmoothTransition = false;
        for (int x = 1; x < fitted.getWidth(); x++) {
            int value = luminance(fitted.getRGB(x, y));
            if (value > 0 && value < 255) {
                hasSmoothTransition = true;
                break;
            }
        }
        assertTrue(hasSmoothTransition,
                "Low-resolution icon fallbacks should be smoothly resampled, not enlarged with pixel-art nearest-neighbor scaling");
    }

    @Test
    void svgGalleryArtworkIsRasterizedIntoAUsableBannerImage() throws Exception {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" width="64" height="32" viewBox="0 0 64 32">
                  <rect width="64" height="32" fill="#2878d0"/>
                  <circle cx="32" cy="16" r="10" fill="#ffffff"/>
                </svg>
                """;

        BufferedImage decoded = RemoteImage.decode(
                svg.getBytes(StandardCharsets.UTF_8),
                URI.create("https://cdn.modrinth.com/data/example/gallery/banner.svg"),
                420,
                92
        );

        assertNotNull(decoded, "SVG gallery images must be rasterized before display");
        assertTrue(decoded.getWidth() > 0);
        assertTrue(decoded.getHeight() > 0);
    }

    @Test
    void bundledImageIoProvidersIncludeWebpSupport() {
        ImageIO.scanForPlugins();
        assertTrue(ImageIO.getImageReadersByFormatName("webp").hasNext(),
                "The bundled WebP ImageIO provider must be registered");
    }

    private static int luminance(int rgb) {
        int red = (rgb >>> 16) & 0xFF;
        int green = (rgb >>> 8) & 0xFF;
        int blue = rgb & 0xFF;
        return (red * 299 + green * 587 + blue * 114) / 1000;
    }
}
