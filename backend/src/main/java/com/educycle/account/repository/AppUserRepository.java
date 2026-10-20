package com.educycle.account.repository;

import com.educycle.account.domain.AppUser;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    java.util.List<AppUser> findByRoleIn(java.util.List<com.educycle.infrastructure.common.Role> roles);

    Optional<AppUser> findByUsername(String username);

    boolean existsByUsername(String username);

    long countByRole(Role role);

    /** 后台列表：keyword 匹配 username/nickname，authStatus/role 可选（02 §2.4）。 */
    @Query("select u from AppUser u where " +
            "(:keyword is null or u.username like %:keyword% or u.nickname like %:keyword%) " +
            "and (:authStatus is null or u.authStatus = :authStatus) " +
            "and (:role is null or u.role = :role) " +
            "order by u.id desc")
    Page<AppUser> searchPage(@Param("keyword") String keyword,
                             @Param("authStatus") AuthStatus authStatus,
                             @Param("role") Role role,
                             Pageable pageable);
}
