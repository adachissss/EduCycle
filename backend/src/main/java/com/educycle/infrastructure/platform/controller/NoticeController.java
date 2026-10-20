package com.educycle.infrastructure.platform.controller;

import com.educycle.infrastructure.platform.service.NoticeService;
import com.educycle.infrastructure.platform.dto.NoticeDto;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 学生端须知（01 §2.2，登录即可）。 */
@RestController
@RequestMapping("/api/v1/notices")
public class NoticeController {

    private final NoticeService service;

    public NoticeController(NoticeService service) {
        this.service = service;
    }

    /** 当前版本，供下单页展示。 */
    @GetMapping("/current")
    public NoticeDto current() {
        return service.current();
    }
}
