package com.educycle.infrastructure.platform.service;

import com.educycle.infrastructure.platform.domain.MeetingPlace;
import com.educycle.infrastructure.platform.repository.MeetingPlaceRepository;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.platform.dto.MeetingPlaceDto;
import com.educycle.infrastructure.platform.dto.MeetingPlaceRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 面交点维护（01 §2.2）。 */
@Service
public class MeetingPlaceService {

    private final MeetingPlaceRepository repository;

    public MeetingPlaceService(MeetingPlaceRepository repository) {
        this.repository = repository;
    }

    /** 学生端：有效面交点列表，供下单选择。 */
    @Transactional(readOnly = true)
    public List<MeetingPlaceDto> activeList() {
        return repository.findByActiveTrueOrderByIdAsc().stream().map(MeetingPlaceDto::from).toList();
    }

    /** 管理端：全部（含停用）。 */
    @Transactional(readOnly = true)
    public List<MeetingPlaceDto> adminList() {
        return repository.findAllByOrderByIdAsc().stream().map(MeetingPlaceDto::from).toList();
    }

    @Transactional
    public MeetingPlaceDto create(MeetingPlaceRequest request) {
        if (request.name() == null || request.name().isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "面交点名称必填");
        }
        String name = request.name().trim();
        if (repository.existsByName(name)) {
            throw new BizException(ErrorCode.CONFLICT, "面交点名称已存在");
        }
        MeetingPlace place = new MeetingPlace();
        place.setName(name);
        place.setArea(request.area() == null ? "" : request.area().trim());
        place.setNote(request.note() == null ? "" : request.note().trim());
        place.setActive(true);
        return MeetingPlaceDto.from(repository.save(place));
    }

    /** 修改：字段均可选，仅更新提供的字段。 */
    @Transactional
    public MeetingPlaceDto update(Long id, MeetingPlaceRequest request) {
        MeetingPlace place = get(id);
        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "面交点名称不能为空");
            }
            String name = request.name().trim();
            if (!name.equals(place.getName()) && repository.existsByName(name)) {
                throw new BizException(ErrorCode.CONFLICT, "面交点名称已存在");
            }
            place.setName(name);
        }
        if (request.area() != null) {
            place.setArea(request.area().trim());
        }
        if (request.note() != null) {
            place.setNote(request.note().trim());
        }
        return MeetingPlaceDto.from(repository.save(place));
    }

    @Transactional
    public MeetingPlaceDto setActive(Long id, boolean active) {
        MeetingPlace place = get(id);
        place.setActive(active);
        return MeetingPlaceDto.from(repository.save(place));
    }

    private MeetingPlace get(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "面交点不存在"));
    }
}
