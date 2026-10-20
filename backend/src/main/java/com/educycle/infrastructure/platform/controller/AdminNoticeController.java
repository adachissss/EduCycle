package com.educycle.infrastructure.platform.controller;

import com.educycle.infrastructure.platform.service.NoticeService;
import com.educycle.infrastructure.platform.dto.NoticeDto;
import com.educycle.infrastructure.platform.dto.NoticeRequest;
import com.educycle.infrastructure.web.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 管理端须知维护（01 §2.2，REVIEWER 或 ADMIN）。 */
@RestController
@RequestMapping("/api/v1/admin/notices")
public class AdminNoticeController {

    private final NoticeService service;

    public AdminNoticeController(NoticeService service) {
        this.service = service;
    }

    /** 须知版本列表。 */
    @GetMapping
    public List<NoticeDto> list() {
        return service.list();
    }

    /** 发布新版本；同事务把旧版 is_current 置 false。 */
    @PostMapping
    public NoticeDto publish(@Valid @RequestBody NoticeRequest request) {
        return service.publish(request, CurrentUser.require());
    }
}
