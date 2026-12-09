package com.educycle.support.repository;

import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.support.domain.SupportMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;

@Mapper
public interface SupportMessageRepository extends CrudMapper<SupportMessage> {
    default Page<SupportMessage> findByTicketIdOrderByIdAsc(long ticketId, Pageable page) {
        return new PageImpl<>(listRows(ticketId, page), page, countRows(ticketId));
    }

    List<SupportMessage> listRows(@Param("ticketId") long ticketId, @Param("page") Pageable page);

    long countRows(@Param("ticketId") long ticketId);
}
