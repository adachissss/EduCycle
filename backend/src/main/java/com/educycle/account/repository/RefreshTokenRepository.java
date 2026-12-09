package com.educycle.account.repository;

import com.educycle.account.domain.RefreshToken;
import com.educycle.infrastructure.persistence.CrudMapper;
import java.time.Instant;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RefreshTokenRepository extends CrudMapper<RefreshToken> {

    @Select("SELECT * FROM refresh_token WHERE token_hash = #{tokenHash}")
    Optional<RefreshToken> findByTokenHash(@Param("tokenHash") String tokenHash);

    /** 串行处理同一令牌的轮换，首次轮换时间只写一次。 */
    @Select("SELECT * FROM refresh_token WHERE token_hash = #{tokenHash} FOR UPDATE")
    Optional<RefreshToken> lockByTokenHash(@Param("tokenHash") String tokenHash);

    @Update("UPDATE refresh_token SET revoked_at = #{now} WHERE user_id = #{userId} AND revoked_at IS NULL")
    int revokeAll(@Param("userId") Long userId, @Param("now") Instant now);
}
