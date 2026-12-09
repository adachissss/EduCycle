package com.educycle.support.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.support.domain.SupportTicket;
import com.educycle.support.domain.TicketCategory;
import com.educycle.support.domain.TicketStatus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

@Mapper
public interface SupportTicketRepository extends CrudMapper<SupportTicket> {
    default Optional<SupportTicket> findByUserIdAndClientRequestId(Long userId, String clientRequestId) {
        return Optional.ofNullable(selectOne(Wrappers.<SupportTicket>lambdaQuery()
                .eq(SupportTicket::getUserId, userId).eq(SupportTicket::getClientRequestId, clientRequestId)));
    }

    Optional<SupportTicket> lockById(@Param("id") long id);

    default Page<SupportTicket> search(Long userId, TicketStatus status, TicketCategory category, String titlePattern,
                                       Pageable page) {
        return new PageImpl<>(listRows(userId, status, category, titlePattern, page), page,
                countRows(userId, status, category, titlePattern));
    }

    List<SupportTicket> listRows(@Param("userId") Long userId, @Param("status") TicketStatus status,
                                 @Param("category") TicketCategory category, @Param("pattern") String titlePattern,
                                 @Param("page") Pageable page);

    long countRows(@Param("userId") Long userId, @Param("status") TicketStatus status,
                   @Param("category") TicketCategory category, @Param("pattern") String titlePattern);

    void updateAfterMessage(SupportTicket ticket);
}
