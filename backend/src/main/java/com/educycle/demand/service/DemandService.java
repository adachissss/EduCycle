package com.educycle.demand.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Category;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.dto.DemandDto;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.infrastructure.platform.repository.MeetingPlaceRepository;
import com.educycle.infrastructure.ratelimit.RateLimitScenario;
import com.educycle.infrastructure.ratelimit.RateLimiter;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 求租需求（08 §2.1/§3）：发布/修改/提交/关闭、规则匹配候选商品。
 * 硬条件：同品类、审核通过、启用出租、无有效占用（AVAILABLE）、日租≤预算、
 * 租期在商品 min/maxRentDays 内、必要规格逐项满足（缺失视为不满足）；
 * 软条件（押金超预算）进入 unmet 提示，不拦截。
 */
@Service
public class DemandService {

    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static final int MAX_MATCH_DAYS = 30;
    static final int MATCH_LIMIT = 50;
    private static final Logger log = LoggerFactory.getLogger(DemandService.class);

    private final RentalDemandRepository demandRepository;
    private final CategoryRepository categoryRepository;
    private final ItemRepository itemRepository;
    private final AppUserRepository userRepository;
    private final MeetingPlaceRepository meetingPlaceRepository;
    private final FileAttachmentRepository attachmentRepository;
    private final RateLimiter rateLimiter;
    private final AuditService auditService;
    private final com.educycle.governance.service.UserCapabilityService capabilityService;

    @PersistenceContext
    private EntityManager em;

    public DemandService(RentalDemandRepository demandRepository,
                         CategoryRepository categoryRepository,
                         ItemRepository itemRepository,
                         AppUserRepository userRepository,
                         MeetingPlaceRepository meetingPlaceRepository,
                         FileAttachmentRepository attachmentRepository,
                         RateLimiter rateLimiter,
                         AuditService auditService,
                         com.educycle.governance.service.UserCapabilityService capabilityService) {
        this.demandRepository = demandRepository;
        this.categoryRepository = categoryRepository;
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.meetingPlaceRepository = meetingPlaceRepository;
        this.attachmentRepository = attachmentRepository;
        this.rateLimiter = rateLimiter;
        this.auditService = auditService;
        this.capabilityService = capabilityService;
    }

    // ---------- 学生端（08 §2.1） ----------

    @Transactional(readOnly = true)
    public PageResponse<DemandDto.ListItem> listPage(Long categoryId, String keyword, PageQuery query) {
        Page<Long> ids = demandRepository.listPage(categoryId, blankToNull(keyword), query.toPageable());
        if (ids.getContent().isEmpty()) {
            return PageResponse.of(List.of(), ids.getNumber(), ids.getSize(), ids.getTotalElements());
        }
        Map<Long, RentalDemand> byId = new HashMap<>();
        for (RentalDemand d : demandRepository.findAllById(ids.getContent())) {
            byId.put(d.getId(), d);
        }
        List<DemandDto.ListItem> items = new ArrayList<>();
        for (Long id : ids.getContent()) {
            RentalDemand d = byId.get(id);
            if (d != null) {
                items.add(toListItem(d));
            }
        }
        return PageResponse.of(items, ids.getNumber(), ids.getSize(), ids.getTotalElements());
    }

    /** 公开主页：某发布者的 ACTIVE 求租列表。 */
    @Transactional(readOnly = true)
    public PageResponse<DemandDto.ListItem> publicByPublisher(long publisherId, Pageable pageable) {
        Page<RentalDemand> page = demandRepository.publicByPublisher(publisherId, java.time.Instant.now(), pageable);
        List<DemandDto.ListItem> items = page.getContent().stream().map(this::toListItem).toList();
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    @Transactional
    public DemandDto.CreateResponse publish(long me, DemandDto.CreateRequest req) {
        AppUser user = userRepository.findById(me)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        capabilityService.requirePublishable(user);
        rateLimiter.check(RateLimitScenario.DEMAND_CREATE, String.valueOf(me));
        RentalDemand demand = new RentalDemand();
        demand.setPublisherId(me);
        applyContent(demand, req);
        demand.setStatus(Boolean.TRUE.equals(req.submit()) ? DemandStatus.PENDING : DemandStatus.DRAFT);
        RentalDemand saved = demandRepository.saveAndFlush(demand);
        if (saved.getStatus() == DemandStatus.PENDING) {
            notifyBackend(saved);
        }
        return new DemandDto.CreateResponse(String.valueOf(saved.getId()), saved.getStatus().name());
    }

    @Transactional(readOnly = true)
    public PageResponse<DemandDto.DetailResponse> myPage(long me, String statusFilter, PageQuery query) {
        Page<RentalDemand> page = demandRepository.publisherPage(me, parseStatusFilter(statusFilter),
                query.toPageable());
        List<DemandDto.DetailResponse> items = page.getContent().stream().map(this::toDetail).toList();
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public DemandDto.DetailResponse detail(long me, long demandId) {
        RentalDemand demand = requireDemand(demandId);
        if (demand.getStatus() != DemandStatus.ACTIVE && !demand.getPublisherId().equals(me)) {
            throw new BizException(ErrorCode.NOT_FOUND, "求租需求不存在");
        }
        return toDetail(demand);
    }

    /** 修改：DRAFT 保持 DRAFT；ACTIVE 回到 PENDING 重新审核（内容变化影响匹配）。 */
    @Transactional
    public DemandDto.CreateResponse patch(long me, long demandId, DemandDto.CreateRequest req) {
        requirePublishable(me);
        RentalDemand demand = requireMine(demandId, me);
        boolean active = demand.getStatus() == DemandStatus.ACTIVE;
        if (!active && demand.getStatus() != DemandStatus.DRAFT) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "当前状态不可修改");
        }
        applyContent(demand, req);
        if (active) {
            demand.setStatus(DemandStatus.PENDING);
            clearReview(demand);
            notifyBackend(demand);
        }
        demandRepository.save(demand);
        return new DemandDto.CreateResponse(String.valueOf(demand.getId()), demand.getStatus().name());
    }

    /** 提交审核：DRAFT → PENDING，清空驳回原因；重新校验与发布一致。 */
    @Transactional
    public DemandDto.CreateResponse submit(long me, long demandId) {
        requirePublishable(me);
        RentalDemand demand = requireMine(demandId, me);
        if (demand.getStatus() != DemandStatus.DRAFT) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "仅草稿可提交审核");
        }
        revalidate(demand);
        demand.setStatus(DemandStatus.PENDING);
        clearReview(demand);
        demandRepository.save(demand);
        notifyBackend(demand);
        return new DemandDto.CreateResponse(String.valueOf(demand.getId()), demand.getStatus().name());
    }

    /** 关闭需求：PENDING/ACTIVE → CLOSED；resolved=true → RESOLVED（已满足并解决）。 */
    @Transactional
    public DemandDto.CreateResponse close(long me, long demandId, Boolean resolved) {
        RentalDemand demand = requireMine(demandId, me);
        if (demand.getStatus() == DemandStatus.DRAFT) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "草稿请提交后再关闭");
        }
        if (demand.getStatus().terminal()) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "需求已结束");
        }
        if (Boolean.TRUE.equals(resolved)) {
            demand.setStatus(DemandStatus.RESOLVED);
            demand.setResolvedAt(Instant.now());
        } else {
            demand.setStatus(DemandStatus.CLOSED);
        }
        demandRepository.save(demand);
        return new DemandDto.CreateResponse(String.valueOf(demand.getId()), demand.getStatus().name());
    }

    // ---------- 规则匹配（08 §2.1 GET /{id}/matches） ----------

    @Transactional(readOnly = true)
    public DemandDto.MatchResponse matches(long demandId) {
        List<DemandDto.MatchCandidate> candidates = ruleMatchCandidates(demandId);
        return new DemandDto.MatchResponse(candidates, candidates.size());
    }

    /** 规则匹配候选集（08 §2.1；10 §4.3 AI 求租撮合复用同一结果集，需求须 ACTIVE 且未过期）。 */
    @Transactional(readOnly = true)
    public List<DemandDto.MatchCandidate> ruleMatchCandidates(long demandId) {
        RentalDemand demand = requireDemand(demandId);
        if (demand.getStatus() != DemandStatus.ACTIVE || !demand.getExpiresAt().isAfter(Instant.now())) {
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "需求不处于有效状态");
        }
        Category category = categoryRepository.findById(demand.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        List<Long> itemIds = matchCandidateIds(demand);
        if (itemIds.isEmpty()) {
            return List.of();
        }
        List<Item> items = itemRepository.findAllById(itemIds);
        Map<Long, Item> byId = new HashMap<>();
        for (Item i : items) {
            byId.put(i.getId(), i);
        }
        List<DemandDto.MatchCandidate> candidates = new ArrayList<>();
        for (Long id : itemIds) {
            Item item = byId.get(id);
            if (item != null) {
                candidates.add(toCandidate(demand, category, item));
            }
        }
        return candidates;
    }

    /** 候选 SQL：硬条件即 08 §2.1 四条规则；必要规格 key 存在且值一致。 */
    private List<Long> matchCandidateIds(RentalDemand demand) {
        long rentDays = ChronoUnit.DAYS.between(demand.getStartDate(), demand.getReturnDate());
        Map<String, String> required = stringAttrs(demand.getRequiredAttrs());
        StringBuilder sql = new StringBuilder(
                "select i.id from item i join rental_demand d on d.id = :demandId "
                        + "where i.category_id = d.category_id "
                        + "and i.review_status = 'APPROVED' "
                        + "and i.for_rent = true "
                        + "and i.availability = 'AVAILABLE' "
                        + "and i.daily_rent_cents <= d.max_daily_rent_cents "
                        + "and i.owner_id <> d.publisher_id "
                        + "and (i.min_rent_days is null or i.min_rent_days <= :rentDays) "
                        + "and (i.max_rent_days is null or i.max_rent_days >= :rentDays) ");
        int idx = 0;
        for (Map.Entry<String, String> e : required.entrySet()) {
            // 对属性名做 JSON 转义，按完整键名取字符串值。
            sql.append("and json_unquote(json_extract(i.attrs, concat('$.', json_quote(:k").append(idx)
                    .append(")))) = :v").append(idx).append(" ");
            idx++;
        }
        sql.append("order by i.daily_rent_cents asc, i.published_at desc, i.created_at desc ")
                .append("limit ").append(MATCH_LIMIT);
        var query = em.createNativeQuery(sql.toString()).setParameter("demandId", demand.getId())
                .setParameter("rentDays", rentDays);
        int i = 0;
        for (Map.Entry<String, String> e : required.entrySet()) {
            query.setParameter("k" + i, e.getKey());
            query.setParameter("v" + i, e.getValue());
            i++;
        }
        @SuppressWarnings("unchecked")
        List<Long> ids = query.getResultList().stream().map(r -> (Long) r).toList();
        return ids;
    }

    private DemandDto.MatchCandidate toCandidate(RentalDemand demand, Category category, Item item) {
        Map<String, Object> schemaByKey = new HashMap<>();
        Map<String, String> schemaLabel = new HashMap<>();
        for (Map<String, Object> def : category.getAttributeSchema()) {
            String key = String.valueOf(def.get("key"));
            schemaByKey.put(key, def);
            schemaLabel.put(key, String.valueOf(def.get("label")));
        }
        Map<String, String> required = stringAttrs(demand.getRequiredAttrs());
        List<String> reasons = new ArrayList<>();
        reasons.add("品类一致（" + category.getName() + "）");
        for (Map.Entry<String, String> e : required.entrySet()) {
            String label = schemaLabel.getOrDefault(e.getKey(), e.getKey());
            reasons.add(label + " " + e.getValue() + " 满足要求");
        }
        reasons.add("日租 " + fen(item.getDailyRentCents()) + " 元在预算内");

        List<String> unmet = new ArrayList<>();
        if (demand.getDepositBudgetCents() != null
                && item.getDepositCents() > demand.getDepositBudgetCents()) {
            unmet.add("押金 " + fen(item.getDepositCents()) + " 元 高于预算 "
                    + fen(demand.getDepositBudgetCents()) + " 元（仅提示，不拦截）");
        }
        return new DemandDto.MatchCandidate(
                String.valueOf(item.getId()), item.getTitle(), imageIds(item.getId()),
                item.getDailyRentCents(), item.getDepositCents(), reasons, unmet);
    }

    // ---------- 内部 ----------

    private void applyContent(RentalDemand demand, DemandDto.CreateRequest req) {
        Category category = categoryRepository.findById(req.categoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        if (!Boolean.TRUE.equals(category.getRentalEnabled())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "该品类未启用出租");
        }
        demand.setCategoryId(category.getId());
        demand.setTitle(req.title().trim());
        demand.setPurpose(req.purpose() == null ? "" : req.purpose().trim());
        demand.setStartDate(req.startDate());
        demand.setReturnDate(req.returnDate());
        demand.setMaxDailyRentCents(req.maxDailyRentCents());
        demand.setRequiredAttrs(stringAttrs(req.requiredAttrs()));
        demand.setDepositBudgetCents(req.depositBudgetCents());
        applyMeetingPlace(demand, req);
        validateDates(demand);
        validateAttrs(category, demand.getRequiredAttrs());
        validateDepositBudget(demand);
        // 有效期随租期变化重算：return_date + 7 天
        demand.setExpiresAt(demand.getReturnDate().plusDays(7).atStartOfDay(ZONE).toInstant());
    }

    private void validateDates(RentalDemand demand) {
        LocalDate today = LocalDate.now(ZONE);
        if (demand.getStartDate().isBefore(today)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "开始日期不能早于今天");
        }
        if (!demand.getReturnDate().isAfter(demand.getStartDate())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "归还日期须晚于开始日期");
        }
        long days = ChronoUnit.DAYS.between(demand.getStartDate(), demand.getReturnDate());
        if (days > MAX_MATCH_DAYS) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "租期不能超过 " + MAX_MATCH_DAYS + " 天");
        }
    }

    /** 必要规格：key 必须属于品类属性定义；select 取值须合法。 */
    private void validateAttrs(Category category, Map<String, String> attrs) {
        Map<String, Map<String, Object>> byKey = new HashMap<>();
        for (Map<String, Object> def : category.getAttributeSchema()) {
            byKey.put(String.valueOf(def.get("key")), def);
        }
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            Map<String, Object> def = byKey.get(e.getKey());
            if (def == null) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "品类未定义属性：" + e.getKey());
            }
            if (e.getValue() == null || e.getValue().isBlank()) {
                continue;
            }
            if ("select".equals(String.valueOf(def.get("type")))) {
                Object options = def.get("options");
                boolean ok = options instanceof List<?> list
                        && list.stream().anyMatch(o -> String.valueOf(o).equals(e.getValue()));
                if (!ok) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR,
                            "属性「" + def.get("label") + "」取值无效");
                }
            }
        }
    }

    private void validateDepositBudget(RentalDemand demand) {
        if (demand.getDepositBudgetCents() != null && demand.getDepositBudgetCents() < 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "押金预算不能为负");
        }
    }

    private void revalidate(RentalDemand demand) {
        Category category = categoryRepository.findById(demand.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        validateDates(demand);
        validateAttrs(category, stringAttrs(demand.getRequiredAttrs()));
        validateDepositBudget(demand);
    }

    private void requirePublishable(long userId) {
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        capabilityService.requirePublishable(user);
    }

    private RentalDemand requireDemand(long demandId) {
        return demandRepository.findById(demandId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
    }

    private RentalDemand requireMine(long demandId, long me) {
        RentalDemand demand = requireDemand(demandId);
        if (!demand.getPublisherId().equals(me)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅发布者本人可操作");
        }
        return demand;
    }

    private void clearReview(RentalDemand demand) {
        demand.setReviewReason(null);
        demand.setReviewedBy(null);
        demand.setReviewedAt(null);
    }

    /** 通知后台（08 §2.1）：审计 + 日志留痕。 */
    private void notifyBackend(RentalDemand demand) {
        auditService.record(demand.getPublisherId(), AuditActions.DEMAND_SUBMIT,
                "demand", demand.getId());
        log.info("求租需求 {} 提交审核（发布者={}），待后台审核", demand.getId(), demand.getPublisherId());
    }

    private void requireMeetingPlace(long placeId) {
        if (meetingPlaceRepository.findById(placeId)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .isEmpty()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "面交点不存在或已停用");
        }
    }

    /** 面交点偏好（选填）：平台面交点 id 或自定义文本，id 优先。 */
    private void applyMeetingPlace(RentalDemand demand, DemandDto.CreateRequest req) {
        if (req.meetingPlaceId() != null) {
            requireMeetingPlace(req.meetingPlaceId());
            demand.setMeetingPlaceId(req.meetingPlaceId());
            demand.setMeetingPlaceText(null);
            return;
        }
        String text = req.meetingPlaceText() == null ? "" : req.meetingPlaceText().trim();
        if (text.length() > 40) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "面交点偏好不超过 40 字");
        }
        demand.setMeetingPlaceId(null);
        demand.setMeetingPlaceText(text.isEmpty() ? null : text);
    }

    private DemandDto.ListItem toListItem(RentalDemand d) {
        Category category = categoryRepository.findById(d.getCategoryId()).orElse(null);
        AppUser publisher = userRepository.findById(d.getPublisherId()).orElse(null);
        return new DemandDto.ListItem(
                String.valueOf(d.getId()), d.getTitle(),
                d.getCategoryId() == null ? null : String.valueOf(d.getCategoryId()),
                category == null ? "" : category.getName(),
                d.getStartDate(), d.getReturnDate(), d.getMaxDailyRentCents(),
                stringAttrs(d.getRequiredAttrs()),
                publisher == null ? null
                        : new DemandDto.Publisher(String.valueOf(publisher.getId()),
                        publisher.getNickname(),
                        publisher.getAvatarFileId() == null
                                ? null : String.valueOf(publisher.getAvatarFileId())),
                d.getCreatedAt());
    }

    private DemandDto.DetailResponse toDetail(RentalDemand d) {
        Category category = categoryRepository.findById(d.getCategoryId()).orElse(null);
        AppUser publisher = userRepository.findById(d.getPublisherId()).orElse(null);
        String placeName = d.getMeetingPlaceText() != null && !d.getMeetingPlaceText().isBlank()
                ? d.getMeetingPlaceText()
                : (d.getMeetingPlaceId() == null ? null
                : meetingPlaceRepository.findById(d.getMeetingPlaceId())
                        .map(com.educycle.infrastructure.platform.domain.MeetingPlace::getName)
                        .orElse(null));
        return new DemandDto.DetailResponse(
                String.valueOf(d.getId()), d.getTitle(), d.getPurpose(),
                d.getCategoryId() == null ? null : String.valueOf(d.getCategoryId()),
                category == null ? "" : category.getName(),
                d.getStartDate(), d.getReturnDate(), d.getMaxDailyRentCents(),
                stringAttrs(d.getRequiredAttrs()), d.getDepositBudgetCents(),
                d.getMeetingPlaceId(), d.getMeetingPlaceText(), placeName,
                d.getExpiresAt(), d.getStatus().name(), d.getReviewReason(),
                publisher == null ? null
                        : new DemandDto.Publisher(String.valueOf(publisher.getId()),
                        publisher.getNickname(),
                        publisher.getAvatarFileId() == null
                                ? null : String.valueOf(publisher.getAvatarFileId())),
                d.getCreatedAt());
    }

    private static DemandStatus parseStatusFilter(String s) {
        if (s == null || s.isBlank() || "all".equalsIgnoreCase(s.trim())) {
            return null;
        }
        try {
            return DemandStatus.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR,
                    "status 取值应为 all/draft/pending/active/resolved/closed/expired");
        }
    }

    private static Map<String, String> stringAttrs(Map<String, ?> attrs) {
        Map<String, String> result = new LinkedHashMap<>();
        if (attrs == null) {
            return result;
        }
        for (Map.Entry<String, ?> e : attrs.entrySet()) {
            if (e.getValue() != null) {
                result.put(e.getKey(), String.valueOf(e.getValue()));
            }
        }
        return result;
    }

    private List<String> imageIds(long itemId) {
        return attachmentRepository
                .findFileIdsByBusinessTypeAndBusinessIdIn("item_image", List.of(itemId)).stream()
                .map(r -> String.valueOf(r[1]))
                .toList();
    }

    private static String fen(Long cents) {
        return String.format(Locale.ROOT, "%.0f", (cents == null ? 0L : cents) / 100.0);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
