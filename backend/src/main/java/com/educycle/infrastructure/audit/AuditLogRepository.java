package com.educycle.infrastructure.audit;

import com.educycle.infrastructure.persistence.CrudMapper;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AuditLogRepository extends CrudMapper<AuditLog> {
    @Getter @Setter
    class AuditLogView {
        private Long id;
        private String action;
        private String targetType;
        private Long targetId;
        private String reason;
        private LocalDateTime createdAt;
        private Long actorId;
        private String actorNickname;
    }

    record Filter(Long actorId, String action, Instant from, Instant to) {}

    default Page<AuditLogView> searchPage(Long actorId, String action, Instant from, Instant to, Pageable page) {
        var filter = new Filter(actorId, action, from, to);
        return PageableExecutionUtils.getPage(selectRows(filter, page), page, () -> countRows(filter));
    }

    List<AuditLogView> selectRows(@Param("f") Filter filter, @Param("page") Pageable page);
    long countRows(@Param("f") Filter filter);
}
