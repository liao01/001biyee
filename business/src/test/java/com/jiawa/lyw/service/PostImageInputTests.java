package com.jiawa.lyw.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PostImageInputTests {
    @Test void acceptsValidPngAndRejectsRemoteOrMismatchedData() {
        assertEquals(".png", PostImageInput.decode(png()).suffix());
        assertThrows(IllegalArgumentException.class, () -> PostImageInput.decode("https://example.invalid/image.png"));
        assertThrows(IllegalArgumentException.class, () -> PostImageInput.decode("data:image/jpeg;base64,iVBORw0KGgo="));
    }

    @Test void rejectsMalformedAndOversizedImages() {
        assertThrows(IllegalArgumentException.class, () -> PostImageInput.decode("data:image/png;base64,%%%"));
        assertThrows(IllegalArgumentException.class, () -> PostImageInput.decode("data:image/svg+xml;base64,PHN2Zz4="));
        assertThrows(IllegalArgumentException.class, () -> PostImageInput.decode("data:image/png;base64," + "A".repeat(3_000_000)));
        assertThrows(IllegalArgumentException.class, () -> PostImageInput.decode("data:image/gif;base64,R0lGODlh"));
        assertThrows(IllegalArgumentException.class, () -> PostImageInput.decode("data:image/png;base64,iVBORw0KGgo="));
    }

    @Test void acceptsCompleteWebp() {
        // 1x1 fixture from TwelveMonkeys ImageIO (BSD-3-Clause), small_1x1.webp.
        String webp = "UklGRlYAAABXRUJQVlA4IDoAAADwAgCdASoBAAEAAEcIhYWIhYSIAgICdaoD+AP6Ag1NGAD+/vNYf/5gZt2KO//mBv/80F4SW6//zLwASUNNVAgAAAB0ZXN0MXgxAA==";
        assertEquals(".webp", PostImageInput.decode("data:image/webp;base64," + webp).suffix());
    }

    @Test void checksDimensionsAndDecodesCommonFormats() throws Exception {
        var normal = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (var format : new String[]{"jpeg", "gif"}) {
            var encoded = new java.io.ByteArrayOutputStream();
            assertTrue(javax.imageio.ImageIO.write(normal, format, encoded));
            String input = "data:image/" + format + ";base64," + java.util.Base64.getEncoder().encodeToString(encoded.toByteArray());
            assertNotNull(PostImageInput.decode(input));
        }
        var oversized = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(4097, 1, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", oversized);
        String input = "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(oversized.toByteArray());
        assertThrows(IllegalArgumentException.class, () -> PostImageInput.decode(input));
    }

    static String png() {
        try {
            var bytes = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", bytes);
            return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch (java.io.IOException e) { throw new AssertionError(e); }
    }
}
