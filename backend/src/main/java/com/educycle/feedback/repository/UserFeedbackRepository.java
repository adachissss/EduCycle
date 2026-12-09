package com.educycle.feedback.repository;

import com.educycle.feedback.domain.FeedbackCategory;
import com.educycle.feedback.domain.UserFeedback;
import com.educycle.infrastructure.persistence.CrudMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;

@Mapper
public interface UserFeedbackRepository extends CrudMapper<UserFeedback> {

    record Filter(FeedbackCategory category, String contentPattern, Instant fromInclusive, Instant toExclusive) {}

    List<UserFeedback> rows(@Param("filter") Filter filter, @Param("ascending") boolean ascending,
                            @Param("offset") long offset, @Param("limit") int limit);

    long countMatching(@Param("filter") Filter filter);
}
