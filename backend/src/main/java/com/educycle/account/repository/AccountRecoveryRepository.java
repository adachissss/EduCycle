package com.educycle.account.repository;

import com.educycle.account.domain.AccountRecovery;
import com.educycle.infrastructure.persistence.CrudMapper;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AccountRecoveryRepository extends CrudMapper<AccountRecovery> {

    @Select("SELECT * FROM account_recovery WHERE credential_hash = #{credentialHash}")
    Optional<AccountRecovery> findByCredentialHash(@Param("credentialHash") String credentialHash);
}
