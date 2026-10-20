package com.educycle.infrastructure.platform.repository;

import com.educycle.infrastructure.platform.domain.Notice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface NoticeRepository extends JpaRepository<Notice, Long> {

    List<Notice> findAllByOrderByPublishedAtDesc();

    Optional<Notice> findFirstByIsCurrentTrue();

    @Modifying
    @Query("update Notice n set n.isCurrent = false where n.isCurrent = true")
    void clearCurrent();
}
