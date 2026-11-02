package com.educycle.demand.repository;

import com.educycle.demand.domain.DemandContact;
import com.educycle.demand.domain.DemandContactStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DemandContactRepository extends JpaRepository<DemandContact, Long> {

    Optional<DemandContact> findByDemandIdAndOwnerId(long demandId, long ownerId);

    Optional<DemandContact> findByConversationId(long conversationId);

    List<DemandContact> findByDemandIdOrderByCreatedAtDesc(long demandId);

    List<DemandContact> findByDemandIdAndOwnerIdNot(long demandId, long ownerId);

    List<DemandContact> findByDemandIdAndStatus(long demandId, DemandContactStatus status);
}
