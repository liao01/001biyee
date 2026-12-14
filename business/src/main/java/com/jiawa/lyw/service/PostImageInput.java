package com.jiawa.lyw.service;

import java.util.Base64;

/** Validates bounded inline images before any storage or network access. */
public final class PostImageInput {
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    private PostImageInput() { }
    public record Image(byte[] bytes, String suffix) { }

    public static Image decode(String input) {
        if (input == null || input.length() > (MAX_BYTES * 4 / 3 + 100)) throw new IllegalArgumentException("图片无效或过大");
        int comma = input.indexOf(',');
        if (comma < 0) throw new IllegalArgumentException("仅支持本地上传的图片");
        String prefix = input.substring(0, comma);
        byte[] data;
        try { data = Base64.getDecoder().decode(input.substring(comma + 1)); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("图片编码无效"); }
        return decode(prefix, data);
    }

    static Image multipart(String mime, byte[] data) {
        return decode("data:" + mime + ";base64", data);
    }

    private static Image decode(String prefix, byte[] data) {
        if (data.length == 0 || data.length > MAX_BYTES) throw new IllegalArgumentException("图片无效或过大");
        String suffix;
        if (prefix.equals("data:image/png;base64") && starts(data, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)) suffix = ".png";
        else if (prefix.equals("data:image/jpeg;base64") && starts(data, 0xff, 0xd8, 0xff)) suffix = ".jpg";
        else if (prefix.equals("data:image/gif;base64") && (starts(data, 0x47, 0x49, 0x46, 0x38, 0x37, 0x61) || starts(data, 0x47, 0x49, 0x46, 0x38, 0x39, 0x61))) suffix = ".gif";
        else if (prefix.equals("data:image/webp;base64") && starts(data, 0x52, 0x49, 0x46, 0x46) && data.length >= 12 && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') suffix = ".webp";
        else throw new IllegalArgumentException("图片格式或内容无效");
        validateImage(data, suffix);
        return new Image(data, suffix);
    }

    private static void validateImage(byte[] data, String suffix) {
        try (var input = new javax.imageio.stream.MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(data))) {
            var readers = javax.imageio.ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IllegalArgumentException("图片无法解码");
            var reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(java.util.Locale.ROOT);
                if (!(suffix.equals(".jpg") ? format.equals("jpeg") || format.equals("jpg") : format.equals(suffix.substring(1))))
                    throw new IllegalArgumentException("图片格式不匹配");
                reader.setInput(input, false, false);
                var warned = new java.util.concurrent.atomic.AtomicBoolean();
                reader.addIIOReadWarningListener((source, warning) -> warned.set(true));
                int frames = reader.getNumImages(true);
                if (frames < 1 || frames > 20) throw new IllegalArgumentException("图片帧数超出限制");
                long total = 0;
                for (int index = 0; index < frames; index++) {
                    int width = reader.getWidth(index), height = reader.getHeight(index);
                    long pixels = (long) width * height;
                    if (width < 1 || height < 1 || width > 4096 || height > 4096 || pixels > 4_000_000
                            || (total += pixels) > 16_000_000) throw new IllegalArgumentException("图片尺寸超出限制");
                    if (reader.read(index) == null || warned.get()) throw new IllegalArgumentException("图片损坏");
                }
            } finally { reader.dispose(); }
        } catch (java.io.IOException | IndexOutOfBoundsException error) {
            throw new IllegalArgumentException("图片无法解码");
        }
    }
    private static boolean starts(byte[] data, int... signature) {
        if (data.length < signature.length) return false;
        for (int i = 0; i < signature.length; i++) if ((data[i] & 0xff) != signature[i]) return false;
        return true;
    }
}
