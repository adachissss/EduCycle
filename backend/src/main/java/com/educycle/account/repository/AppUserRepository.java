package com.educycle.account.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.account.domain.AppUser;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.persistence.CrudMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

@Mapper
public interface AppUserRepository extends CrudMapper<AppUser> {

    default List<AppUser> findByRoleIn(List<Role> roles) {
        if (roles.isEmpty()) return List.of();
        return selectList(Wrappers.<AppUser>lambdaQuery().in(AppUser::getRole, roles));
    }

    @Select("SELECT * FROM app_user WHERE username = #{username}")
    Optional<AppUser> findByUsername(@Param("username") String username);

    @Select("SELECT EXISTS (SELECT 1 FROM app_user WHERE username = #{username})")
    boolean existsByUsername(@Param("username") String username);

    @Select("SELECT COUNT(*) FROM app_user WHERE role = #{role}")
    long countByRole(@Param("role") Role role);

    /** 在当前事务中串行化同一用户的工单提交。 */
    @Select("SELECT * FROM app_user WHERE id = #{id} FOR UPDATE")
    Optional<AppUser> lockById(@Param("id") long id);

    default Page<AppUser> searchPage(String keyword, AuthStatus authStatus, Role role, Pageable page) {
        return PageableExecutionUtils.getPage(listMatchingUsers(keyword, authStatus, role, page), page,
                () -> countMatchingUsers(keyword, authStatus, role));
    }

    List<AppUser> listMatchingUsers(@Param("keyword") String keyword, @Param("authStatus") AuthStatus authStatus,
                                 @Param("role") Role role, @Param("page") Pageable page);

    long countMatchingUsers(@Param("keyword") String keyword, @Param("authStatus") AuthStatus authStatus,
                         @Param("role") Role role);
}
