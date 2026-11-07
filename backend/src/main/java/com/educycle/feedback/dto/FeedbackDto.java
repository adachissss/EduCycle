package com.educycle.feedback.dto;

import com.educycle.feedback.domain.FeedbackCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** 快捷匿名反馈的请求与响应。 */
public final class FeedbackDto {

    private FeedbackDto() {
    }

    public record CreateRequest(
            @NotNull FeedbackCategory category,
            @NotBlank @Size(max = 1000) String content) {
    }

    public record FeedbackView(
            String id,
            FeedbackCategory category,
            String content,
            Instant createdAt) {
    }
}
