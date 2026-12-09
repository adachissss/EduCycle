package com.educycle.catalog.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.infrastructure.persistence.CrudMapper;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Mapper
public interface ItemRepository extends CrudMapper<Item> {

    /** 交易锁顺序：订单行 → 商品行；始终在当前事务重新读取锁定行。 */
    Optional<Item> lockById(@Param("id") long id);

    record StudentFilter(String keyword, Long categoryId, String mode, Long priceMin,
                         Long priceMax, List<String> availabilitySet, Long ownerId) {}

    record AdminFilter(String reviewStatus, String availability, Long categoryId, String keyword) {}

    default Page<StudentRow> studentPage(String keyword, Long categoryId, String mode,
                                        Long priceMin, Long priceMax, List<String> availabilitySet,
                                        Long ownerId, Pageable pageable) {
        var filter = new StudentFilter(keyword, categoryId, mode, priceMin, priceMax, availabilitySet, ownerId);
        return PageableExecutionUtils.getPage(studentRows(filter, pageable), pageable, () -> countStudent(filter));
    }

    List<StudentRow> studentRows(@Param("f") StudentFilter filter, @Param("page") Pageable pageable);

    long countStudent(@Param("f") StudentFilter filter);

    default Page<AdminRow> adminPage(String reviewStatus, String availability, Long categoryId,
                                     String keyword, Pageable pageable) {
        var filter = new AdminFilter(reviewStatus, availability, categoryId, keyword);
        return PageableExecutionUtils.getPage(adminRows(filter, pageable), pageable, () -> countAdmin(filter));
    }

    List<AdminRow> adminRows(@Param("f") AdminFilter filter, @Param("page") Pageable pageable);

    long countAdmin(@Param("f") AdminFilter filter);

    default Page<Item> ownerPage(long me, ReviewStatus reviewStatus, Availability availability,
                                 Pageable pageable) {
        return PageableExecutionUtils.getPage(ownerRows(me, reviewStatus, availability, pageable),
                pageable, () -> countOwner(me, reviewStatus, availability));
    }

    List<Item> ownerRows(@Param("me") long me, @Param("reviewStatus") ReviewStatus reviewStatus,
                         @Param("availability") Availability availability, @Param("page") Pageable pageable);

    long countOwner(@Param("me") long me, @Param("reviewStatus") ReviewStatus reviewStatus,
                    @Param("availability") Availability availability);

    default List<Item> findByOwnerIdAndAvailability(long ownerId, Availability availability) {
        return selectList(Wrappers.<Item>lambdaQuery().eq(Item::getOwnerId, ownerId)
                .eq(Item::getAvailability, availability));
    }

    List<Item> pricingSamples(@Param("categoryId") long categoryId, @Param("excludeId") Long excludeId,
                              @Param("page") Pageable pageable);

    /** 学生端列表行（每商品一行；图片由 Java 侧批量富化）。 */
    @Getter
    @Setter
    class StudentRow {
        private Long id;
        private String title;
        private Long categoryId;
        private String categoryName;
        private String conditionGrade;
        private Boolean forSale;
        private Long salePriceCents;
        private Boolean forRent;
        private Long dailyRentCents;
        private String availability;
        private Long ownerId;
        private String ownerNickname;
        private Long ownerAvatarFileId;
    }

    /** 后台列表行。 */
    @Getter
    @Setter
    class AdminRow {
        private Long id;
        private String title;
        private Long categoryId;
        private String categoryName;
        private String conditionGrade;
        private Boolean forSale;
        private Long salePriceCents;
        private Boolean forRent;
        private Long dailyRentCents;
        private String reviewStatus;
        private String reviewReason;
        private String availability;
        private LocalDateTime createdAt;
        private LocalDateTime publishedAt;
        private Long ownerId;
        private String ownerUsername;
        private String ownerNickname;
        private Long ownerAvatarFileId;
    }
}
