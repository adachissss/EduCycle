package com.educycle.messaging.repository;

import com.educycle.messaging.domain.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /**
     * 事件实例去重写入（04 §1）：(user_id, event_key) 已存在时忽略，
     * 同一事件实例重复扫描/重复通知不重复入库。
     */
    @Modifying
    @Query(value =
            "insert into notification (user_id, event_type, event_key, ref_type, ref_id, title, body) " +
            "values (:userId, :type, :eventKey, :refType, :refId, :title, :body) " +
            "on duplicate key update id = notification.id",
            nativeQuery = true)
    void insertIgnore(@Param("userId") long userId, @Param("type") String type, @Param("eventKey") String eventKey,
                      @Param("refType") String refType, @Param("refId") Long refId,
                      @Param("title") String title, @Param("body") String body);

    @Query("select n from Notification n where n.userId = :userId " +
            "and (:unreadOnly = false or n.readAt is null) " +
            "order by n.createdAt desc, n.id desc")
    Page<Notification> listPage(@Param("userId") long userId, @Param("unreadOnly") boolean unreadOnly,
                                Pageable pageable);

    long countByUserIdAndReadAtIsNull(long userId);

    Optional<Notification> findByIdAndUserId(long id, long userId);

    @Modifying
    @Query("update Notification n set n.readAt = :now where n.userId = :userId and n.readAt is null")
    void markAllRead(@Param("userId") long userId, @Param("now") Instant now);
}
