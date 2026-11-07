package com.educycle.feedback.controller;

import com.educycle.feedback.domain.FeedbackCategory;
import com.educycle.feedback.dto.FeedbackDto.FeedbackView;
import com.educycle.feedback.service.FeedbackExportService;
import com.educycle.feedback.service.FeedbackService;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/** 管理端反馈查看与导出（仅 ADMIN；REVIEWER 由服务层拒绝）。 */
@RestController
@Validated
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/feedbacks")
public class AdminFeedbackController {

    private final FeedbackService service;
    private final FeedbackExportService exportService;

    @GetMapping
    public PageResponse<FeedbackView> list(
            @RequestParam(required = false) FeedbackCategory category,
            @RequestParam(required = false) @Size(max = 100) String keyword,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @Valid PageQuery query) {
        return service.list(CurrentUser.require(), category, keyword, from, to, query);
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) FeedbackCategory category,
            @RequestParam(required = false) @Size(max = 100) String keyword,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to) {
        FeedbackExportService.Export export = exportService.export(
                CurrentUser.require(), category, keyword, from, to);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv;charset=UTF-8"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + export.filename() + "\"");
        return ResponseEntity.ok().headers(headers).body(export.bytes());
    }
}
