package com.educycle.catalog.repository;

import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ItemRepository extends JpaRepository<Item, Long> {

    /** 悲观锁读取（05 全局锁顺序：先订单行、后商品行）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Item i where i.id = :id")
    Optional<Item> lockById(@Param("id") long id);

    // ---- 学生端列表（03 §2.1）：分页作用于商品行；首 3 图由 Service 批量富化，避免图片行干扰分页 ----

    /** :availabilitySet 为逗号分隔的可展示状态集合（服务层解析 availability 参数；数据与分页总数同一条件）。 */
    String STUDENT_LIST_FILTER =
            "where i.review_status = 'APPROVED' " +
            "and i.availability = any(string_to_array(cast(:availabilitySet as varchar), ',')) " +
            "and (cast(:ownerId as bigint) is null or i.owner_id = :ownerId) " +
            "and (cast(:keyword as varchar) is null or i.search_text ilike '%' || cast(:keyword as varchar) || '%') " +
            "and (cast(:categoryId as bigint) is null or i.category_id = :categoryId) " +
            "and (cast(:mode as varchar) is null " +
            "     or (cast(:mode as varchar) = 'sale' and i.for_sale) " +
            "     or (cast(:mode as varchar) = 'rent' and i.for_rent)) " +
            "and (cast(:priceMin as bigint) is null or cast(:mode as varchar) is null " +
            "     or (cast(:mode as varchar) = 'sale' and i.sale_price_cents >= :priceMin) " +
            "     or (cast(:mode as varchar) = 'rent' and i.daily_rent_cents >= :priceMin)) " +
            "and (cast(:priceMax as bigint) is null or cast(:mode as varchar) is null " +
            "     or (cast(:mode as varchar) = 'sale' and i.sale_price_cents <= :priceMax) " +
            "     or (cast(:mode as varchar) = 'rent' and i.daily_rent_cents <= :priceMax)) ";

    @Query(value =
            "select i.id as id, i.title as title, i.category_id as categoryId, c.name as categoryName, " +
            "i.condition_grade as conditionGrade, i.for_sale as forSale, i.sale_price_cents as salePriceCents, " +
            "i.for_rent as forRent, i.daily_rent_cents as dailyRentCents, i.availability as availability, " +
            "u.id as ownerId, u.nickname as ownerNickname, u.avatar_file_id as ownerAvatarFileId " +
            "from item i " +
            "join app_user u on u.id = i.owner_id " +
            "join category c on c.id = i.category_id " +
            STUDENT_LIST_FILTER +
            "order by i.created_at desc, i.id desc",
            countQuery =
            "select count(*) from item i " +
            STUDENT_LIST_FILTER,
            nativeQuery = true)
    Page<StudentRow> studentPage(@Param("keyword") String keyword,
                                 @Param("categoryId") Long categoryId,
                                 @Param("mode") String mode,
                                 @Param("priceMin") Long priceMin,
                                 @Param("priceMax") Long priceMax,
                                 @Param("availabilitySet") String availabilitySet,
                                 @Param("ownerId") Long ownerId,
                                 Pageable pageable);

    // ---- 后台列表（03 §2.2）：含草稿与驳回 ----

    String ADMIN_LIST_FILTER =
            "where (cast(:reviewStatus as varchar) is null or i.review_status = :reviewStatus) " +
            "and (cast(:availability as varchar) is null or i.availability = :availability) " +
            "and (cast(:categoryId as bigint) is null or i.category_id = :categoryId) " +
            "and (cast(:keyword as varchar) is null or i.search_text ilike '%' || cast(:keyword as varchar) || '%') ";

    @Query(value =
            "select i.id as id, i.title as title, i.category_id as categoryId, c.name as categoryName, " +
            "i.condition_grade as conditionGrade, i.for_sale as forSale, i.sale_price_cents as salePriceCents, " +
            "i.for_rent as forRent, i.daily_rent_cents as dailyRentCents, " +
            "i.review_status as reviewStatus, i.review_reason as reviewReason, i.availability as availability, " +
            "i.created_at as createdAt, i.published_at as publishedAt, " +
            "u.id as ownerId, u.username as ownerUsername, u.nickname as ownerNickname, " +
            "u.avatar_file_id as ownerAvatarFileId " +
            "from item i " +
            "join app_user u on u.id = i.owner_id " +
            "join category c on c.id = i.category_id " +
            ADMIN_LIST_FILTER +
            "order by i.created_at desc, i.id desc",
            countQuery = "select count(*) from item i " + ADMIN_LIST_FILTER,
            nativeQuery = true)
    Page<AdminRow> adminPage(@Param("reviewStatus") String reviewStatus,
                             @Param("availability") String availability,
                             @Param("categoryId") Long categoryId,
                             @Param("keyword") String keyword,
                             Pageable pageable);

    // ---- 我的商品（03 §2.1，reviewStatus 与 availability 过滤按状态值二选一） ----

    @Query("select i from Item i where i.ownerId = :me " +
            "and (:reviewStatus is null or i.reviewStatus = :reviewStatus) " +
            "and (:availability is null or i.availability = :availability) " +
            "order by i.createdAt desc, i.id desc")
    Page<Item> ownerPage(@Param("me") long me,
                         @Param("reviewStatus") ReviewStatus reviewStatus,
                         @Param("availability") Availability availability,
                         Pageable pageable);

    /** 处罚下架（06 §2.2 ITEM_TAKEDOWN）：用户全部在售商品。 */
    java.util.List<Item> findByOwnerIdAndAvailability(long ownerId, Availability availability);

    /** 双轨定价站内样本（10 §4.2）：同品类、审核通过、含出售或日租价格，排除指定商品，按上架时间倒序。 */
    @Query("select i from Item i where i.categoryId = :categoryId "
            + "and i.reviewStatus = com.educycle.catalog.domain.ReviewStatus.APPROVED "
            + "and (:excludeId is null or i.id <> :excludeId) "
            + "and ((i.forSale and i.salePriceCents is not null) "
            + "or (i.forRent and i.dailyRentCents is not null)) "
            + "order by i.publishedAt desc nulls last, i.createdAt desc, i.id desc")
    List<Item> pricingSamples(@Param("categoryId") long categoryId,
                              @Param("excludeId") Long excludeId, Pageable pageable);

    /** 学生端列表行（每商品一行；图片由 Java 侧批量富化）。 */
    interface StudentRow {
        Long getId();

        String getTitle();

        Long getCategoryId();

        String getCategoryName();

        String getConditionGrade();

        Boolean getForSale();

        Long getSalePriceCents();

        Boolean getForRent();

        Long getDailyRentCents();

        String getAvailability();

        Long getOwnerId();

        String getOwnerNickname();

        Long getOwnerAvatarFileId();
    }

    /** 后台列表行。 */
    interface AdminRow {
        Long getId();

        String getTitle();

        Long getCategoryId();

        String getCategoryName();

        String getConditionGrade();

        Boolean getForSale();

        Long getSalePriceCents();

        Boolean getForRent();

        Long getDailyRentCents();

        String getReviewStatus();

        String getReviewReason();

        String getAvailability();

        Instant getCreatedAt();

        Instant getPublishedAt();

        Long getOwnerId();

        String getOwnerUsername();

        String getOwnerNickname();

        Long getOwnerAvatarFileId();
    }
}
