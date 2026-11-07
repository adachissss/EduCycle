package com.educycle.feedback.repository;

import com.educycle.feedback.domain.UserFeedback;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface UserFeedbackRepository
        extends JpaRepository<UserFeedback, Long>, JpaSpecificationExecutor<UserFeedback> {
}
