package com.educycle.infrastructure.file;

import java.util.Set;

/** 上传用途与允许类型（01 §2.1）。 */
public enum FilePurpose {
    SUPPORT_IMAGE(Set.of("image/jpeg", "image/png", "image/webp"), true),
    ITEM_IMAGE(Set.of("image/jpeg", "image/png", "image/webp"), false),
    HANDOVER_PHOTO(Set.of("image/jpeg", "image/png", "image/webp"), true),
    HANDOVER_VIDEO(Set.of("video/mp4", "video/quicktime", "video/webm"), true),
    VERIFICATION_PROOF(Set.of("image/jpeg", "image/png", "image/webp"), true),
    EVIDENCE(Set.of("image/jpeg", "image/png", "image/webp",
            "video/mp4", "video/quicktime", "video/webm", "application/pdf"), true),
    CHAT_IMAGE(Set.of("image/jpeg", "image/png", "image/webp"), false),
    AVATAR(Set.of("image/jpeg", "image/png", "image/webp"), false);

    private final Set<String> allowedMimeTypes;
    /** 敏感材料：读取记审计（01 §2.1） */
    private final boolean sensitive;

    FilePurpose(Set<String> allowedMimeTypes, boolean sensitive) {
        this.allowedMimeTypes = allowedMimeTypes;
        this.sensitive = sensitive;
    }

    public Set<String> allowedMimeTypes() {
        return allowedMimeTypes;
    }

    public boolean sensitive() {
        return sensitive;
    }

    public static FilePurpose from(String value) {
        try {
            return FilePurpose.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
