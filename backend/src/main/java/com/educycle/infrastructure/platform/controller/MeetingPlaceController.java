package com.educycle.infrastructure.platform.controller;

import com.educycle.infrastructure.platform.service.MeetingPlaceService;
import com.educycle.infrastructure.platform.dto.MeetingPlaceDto;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 学生端面交点查询（01 §2.2，登录即可）。 */
@RestController
@RequestMapping("/api/v1/meeting-places")
public class MeetingPlaceController {

    private final MeetingPlaceService service;

    public MeetingPlaceController(MeetingPlaceService service) {
        this.service = service;
    }

    /** 有效面交点列表，供下单选择。 */
    @GetMapping
    public List<MeetingPlaceDto> activeList() {
        return service.activeList();
    }
}
