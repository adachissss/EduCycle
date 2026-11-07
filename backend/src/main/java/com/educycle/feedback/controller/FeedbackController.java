package com.educycle.feedback.controller;

import com.educycle.feedback.dto.FeedbackDto.CreateRequest;
import com.educycle.feedback.service.FeedbackService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** 学生端快捷匿名反馈：登录即可提交，服务端不留存提交者身份。 */
@RestController
@Validated
@RequiredArgsConstructor
@RequestMapping("/api/v1/feedbacks")
public class FeedbackController {

    private final FeedbackService service;

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void create(@Valid @RequestBody CreateRequest request) {
        service.create(request);
    }
}
