package com.educycle.account.repository;

import com.educycle.account.domain.CampusVerification;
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
public interface CampusVerificationRepository extends CrudMapper<CampusVerification> {

    @Select("SELECT * FROM campus_verification WHERE user_id = #{userId}")
    Optional<CampusVerification> findByUserId(@Param("userId") Long userId);

    @Select("SELECT EXISTS (SELECT 1 FROM campus_verification WHERE proof_file_id = #{proofFileId} AND user_id = #{userId})")
    boolean existsByProofFileIdAndUserId(@Param("proofFileId") Long proofFileId, @Param("userId") Long userId);

    default Page<CampusVerification> findByStatusPage(CampusVerification.Status status, Pageable page) {
        return PageableExecutionUtils.getPage(listByStatus(status, page), page,
                () -> countByStatus(status));
    }

    List<CampusVerification> listByStatus(@Param("status") CampusVerification.Status status,
                                                  @Param("page") Pageable page);

    long countByStatus(@Param("status") CampusVerification.Status status);
}
