package com.educycle.infrastructure.platform.controller;

import com.educycle.infrastructure.platform.service.MeetingPlaceService;
import com.educycle.infrastructure.platform.dto.MeetingPlaceDto;
import com.educycle.infrastructure.platform.dto.MeetingPlaceRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 管理端面交点维护（01 §2.2，REVIEWER 或 ADMIN）。 */
@RestController
@RequestMapping("/api/v1/admin/meeting-places")
public class AdminMeetingPlaceController {

    private final MeetingPlaceService service;

    public AdminMeetingPlaceController(MeetingPlaceService service) {
        this.service = service;
    }

    /** 面交点列表（含停用）。 */
    @GetMapping
    public List<MeetingPlaceDto> list() {
        return service.adminList();
    }

    /** 创建；重名 CONFLICT。 */
    @PostMapping
    public MeetingPlaceDto create(@Valid @RequestBody MeetingPlaceRequest request) {
        return service.create(request);
    }

    /** 修改。 */
    @PutMapping("/{id}")
    public MeetingPlaceDto update(@PathVariable Long id, @Valid @RequestBody MeetingPlaceRequest request) {
        return service.update(id, request);
    }

    /** 启用/停用；停用后不可被新订单选择。 */
    @PutMapping("/{id}/active")
    public MeetingPlaceDto setActive(@PathVariable Long id, @RequestBody ActiveRequest request) {
        return service.setActive(id, request.active());
    }

    public record ActiveRequest(boolean active) {
    }
}
