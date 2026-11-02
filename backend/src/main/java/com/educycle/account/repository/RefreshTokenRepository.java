package com.educycle.account.repository;

import com.educycle.account.domain.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    java.util.Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** 串行处理同一令牌的轮换，首次轮换时间只写一次。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RefreshToken t where t.tokenHash = :tokenHash")
    java.util.Optional<RefreshToken> lockByTokenHash(@Param("tokenHash") String tokenHash);


    /** 吊销某用户全部 refresh 令牌（02 §3）。 */
    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.userId = :userId and t.revokedAt is null")
    int revokeAll(@Param("userId") Long userId, @Param("now") Instant now);
}
