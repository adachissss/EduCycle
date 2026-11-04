package com.educycle.support.repository;
import com.educycle.support.domain.SupportMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
public interface SupportMessageRepository extends JpaRepository<SupportMessage, Long> {
    Page<SupportMessage> findByTicketIdOrderByIdAsc(long ticketId, Pageable pageable);
}
