package com.educycle.support.dto;

import com.educycle.support.domain.*;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public final class TicketDto {
    private TicketDto() {}
    public record CreateRequest(
        @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{8,64}") String clientRequestId,
        @NotNull TicketCategory category,
        @NotBlank @Size(max = 80) String title,
        @NotBlank @Size(max = 4000) String content,
        @Size(max = 200) String pagePath,
        @Size(max = 5) List<@NotNull @Positive Long> fileIds) {}
    public record ReplyRequest(
        @NotBlank @Size(max = 4000) String content,
        @Size(max = 5) List<@NotNull @Positive Long> fileIds,
        TicketStatus status,
        @NotNull @Min(0) Integer version) {}
    public record CloseRequest(@NotNull @Min(0) Integer version) {}
    public record TicketView(String id, String userId, String userNickname,
        TicketCategory category, String title, String pagePath, TicketStatus status,
        int version, int messageCount, Instant createdAt, Instant updatedAt) {}
    public record MessageView(String id, String authorId, boolean adminReply, String content,
        List<String> fileIds, TicketStatus status, Instant createdAt) {}
}
