package com.educycle.account.repository;

import com.educycle.account.domain.AccountRecovery;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AccountRecoveryRepository extends JpaRepository<AccountRecovery, Long> {

    Optional<AccountRecovery> findByCredentialHash(String credentialHash);
}
