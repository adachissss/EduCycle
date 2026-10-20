package com.educycle.infrastructure.file;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 魔数识别与扩展名一致性（01 §2.1）。 */
class MagicNumberDetectorTest {

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    @Test
    void detectsJpeg() {
        byte[] data = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08};
        MagicNumberDetector.Detected d = MagicNumberDetector.detect(data);
        assertNotNull(d);
        assertEquals("image/jpeg", d.mimeType());
        assertEquals("jpg", d.extension());
    }

    @Test
    void detectsPng() {
        byte[] data = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        assertEquals("image/png", MagicNumberDetector.detect(data).mimeType());
    }

    @Test
    void detectsWebp() {
        byte[] data = new byte[12];
        System.arraycopy(ascii("RIFF"), 0, data, 0, 4);
        System.arraycopy(ascii("WEBP"), 0, data, 8, 4);
        assertEquals("image/webp", MagicNumberDetector.detect(data).mimeType());
    }

    @Test
    void detectsMp4() {
        byte[] data = new byte[12];
        System.arraycopy(ascii("ftyp"), 0, data, 4, 4);
        System.arraycopy(ascii("isom"), 0, data, 8, 4);
        assertEquals("video/mp4", MagicNumberDetector.detect(data).mimeType());
    }

    @Test
    void detectsMov() {
        byte[] data = new byte[12];
        System.arraycopy(ascii("ftyp"), 0, data, 4, 4);
        System.arraycopy(ascii("qt  "), 0, data, 8, 4);
        MagicNumberDetector.Detected d = MagicNumberDetector.detect(data);
        assertEquals("video/quicktime", d.mimeType());
        assertEquals("mov", d.extension());
    }

    @Test
    void detectsWebm() {
        byte[] data = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0, 0, 0, 0, 0, 0, 0, 0};
        assertEquals("video/webm", MagicNumberDetector.detect(data).mimeType());
    }

    @Test
    void detectsPdf() {
        assertEquals("application/pdf", MagicNumberDetector.detect(ascii("%PDF-1.7")).mimeType());
    }

    @Test
    void rejectsUnknownTypes() {
        // SVG / HTML / ELF / 空
        assertNull(MagicNumberDetector.detect(ascii("<svg xmlns")));
        assertNull(MagicNumberDetector.detect(ascii("<!DOCTYPE ht")));
        assertNull(MagicNumberDetector.detect(new byte[]{(byte) 0x7F, 'E', 'L', 'F', 0, 0, 0, 0, 0, 0, 0, 0}));
        assertNull(MagicNumberDetector.detect(new byte[0]));
    }

    @Test
    void extensionMustMatchDetectedType() {
        byte[] data = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        MagicNumberDetector.Detected jpeg = MagicNumberDetector.detect(data);
        assertTrue(MagicNumberDetector.extensionMatches("photo.jpg", jpeg));
        assertTrue(MagicNumberDetector.extensionMatches("photo.jpeg", jpeg));
        assertFalse(MagicNumberDetector.extensionMatches("photo.png", jpeg));
        assertFalse(MagicNumberDetector.extensionMatches("photo", jpeg));
        assertFalse(MagicNumberDetector.extensionMatches(null, jpeg));
    }
}
