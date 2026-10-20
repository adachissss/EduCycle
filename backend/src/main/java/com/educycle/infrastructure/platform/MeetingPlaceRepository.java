package com.educycle.infrastructure.platform;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MeetingPlaceRepository extends JpaRepository<MeetingPlace, Long> {

    List<MeetingPlace> findByActiveTrueOrderByIdAsc();

    List<MeetingPlace> findAllByOrderByIdAsc();

    boolean existsByName(String name);
}
