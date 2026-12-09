package com.educycle.messaging.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.infrastructure.persistence.CrudMapper;
import com.educycle.messaging.domain.Notification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Mapper
public interface NotificationRepository extends CrudMapper<Notification> {

    /** (user_id, event_key) 保证同一事件重复通知不重复入库。 */
    void insertIgnore(@Param("userId") long userId, @Param("type") String type, @Param("eventKey") String eventKey,
                      @Param("refType") String refType, @Param("refId") Long refId,
                      @Param("title") String title, @Param("body") String body);

    default Page<Notification> listPage(long userId, boolean unreadOnly, Pageable page) {
        return new PageImpl<>(listRows(userId, unreadOnly, page), page, countRows(userId, unreadOnly));
    }

    List<Notification> listRows(@Param("userId") long userId, @Param("unreadOnly") boolean unreadOnly,
                                @Param("page") Pageable page);

    long countRows(@Param("userId") long userId, @Param("unreadOnly") boolean unreadOnly);

    default long countByUserIdAndReadAtIsNull(long userId) {
        return countRows(userId, true);
    }

    default Optional<Notification> findByIdAndUserId(long id, long userId) {
        return Optional.ofNullable(selectOne(Wrappers.<Notification>lambdaQuery()
                .eq(Notification::getId, id).eq(Notification::getUserId, userId)));
    }

    default void markRead(long id, long userId, Instant now) {
        update(Wrappers.<Notification>lambdaUpdate().eq(Notification::getId, id).eq(Notification::getUserId, userId)
                .isNull(Notification::getReadAt).set(Notification::getReadAt, now));
    }

    void markAllRead(@Param("userId") long userId, @Param("now") Instant now);
}
