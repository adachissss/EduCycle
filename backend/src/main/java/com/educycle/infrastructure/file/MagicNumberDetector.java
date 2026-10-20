package com.educycle.infrastructure.file;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 魔数（magic number）识别真实文件类型（01 §2.1）：
 * 不信任扩展名，拒绝可执行文件与未处理的 SVG/HTML。
 */
public final class MagicNumberDetector {

    /** 检测到的真实类型与规范扩展名。 */
    public record Detected(String mimeType, String extension) {
    }

    private MagicNumberDetector() {
    }

    /** 识别文件头；未知类型返回 null。 */
    public static Detected detect(byte[] head) {
        if (head.length >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8
                && (head[2] & 0xFF) == 0xFF) {
            return new Detected("image/jpeg", "jpg");
        }
        if (head.length >= 8 && (head[0] & 0xFF) == 0x89 && (head[1] & 0xFF) == 0x50
                && (head[2] & 0xFF) == 0x4E && (head[3] & 0xFF) == 0x47
                && (head[4] & 0xFF) == 0x0D && (head[5] & 0xFF) == 0x0A
                && (head[6] & 0xFF) == 0x1A && (head[7] & 0xFF) == 0x0A) {
            return new Detected("image/png", "png");
        }
        if (head.length >= 12 && ascii(head, 0, "RIFF") && ascii(head, 8, "WEBP")) {
            return new Detected("image/webp", "webp");
        }
        if (head.length >= 4 && (head[0] & 0xFF) == 0x1A && (head[1] & 0xFF) == 0x45
                && (head[2] & 0xFF) == 0xDF && (head[3] & 0xFF) == 0xA3) {
            return new Detected("video/webm", "webm");
        }
        if (head.length >= 12 && ascii(head, 4, "ftyp")) {
            String brand = new String(head, 8, 4, StandardCharsets.US_ASCII);
            if (brand.startsWith("qt  ")) {
                return new Detected("video/quicktime", "mov");
            }
            return new Detected("video/mp4", "mp4");
        }
        if (head.length >= 4 && (head[0] & 0xFF) == 0x25 && (head[1] & 0xFF) == 0x50
                && (head[2] & 0xFF) == 0x44 && (head[3] & 0xFF) == 0x46) {
            return new Detected("application/pdf", "pdf");
        }
        return null;
    }

    /** 文件扩展名与检测到的类型是否一致（jpg 兼容 jpeg）。 */
    public static boolean extensionMatches(String fileName, Detected detected) {
        String ext = extensionOf(fileName);
        if (ext == null) {
            return false;
        }
        ext = ext.toLowerCase(Locale.ROOT);
        if (ext.equals(detected.extension())) {
            return true;
        }
        return "jpg".equals(detected.extension()) && "jpeg".equals(ext);
    }

    private static String extensionOf(String fileName) {
        if (fileName == null) {
            return null;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return null;
        }
        return fileName.substring(dot + 1);
    }

    private static boolean ascii(byte[] data, int offset, String value) {
        if (data.length < offset + value.length()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if ((data[offset + i] & 0xFF) != (value.charAt(i) & 0xFF)) {
                return false;
            }
        }
        return true;
    }
}
