package com.educycle.catalog.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Category;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.dto.ItemDto;
import com.educycle.catalog.dto.ItemRequests;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.catalog.security.ItemImageFileRule;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.SanctionCodes;
import com.educycle.infrastructure.common.SanctionQueryPort;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileAttachment;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.infrastructure.file.FileObject;
import com.educycle.infrastructure.file.FileObjectRepository;
import com.educycle.infrastructure.file.FilePurpose;
import com.educycle.infrastructure.file.FileService;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.trade.domain.ItemOccupancy;
import com.educycle.trade.repository.ItemOccupancyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 商品：发布/编辑/列表/详情/上下架（03 §2.1）。实物占用流转由 trade（05）负责。 */
@Service
public class ItemService {

    private static final Logger log = LoggerFactory.getLogger(ItemService.class);

    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;
    private final AppUserRepository userRepository;
    private final FileObjectRepository fileRepository;
    private final FileAttachmentRepository attachmentRepository;
    private final FileService fileService;
    private final SanctionQueryPort sanctionQueryPort;
    private final AuditService auditService;
    private final EduCycleProperties props;
    private final ItemOccupancyRepository occupancyRepository;

    public ItemService(ItemRepository itemRepository, CategoryRepository categoryRepository,
                       AppUserRepository userRepository, FileObjectRepository fileRepository,
                       FileAttachmentRepository attachmentRepository, FileService fileService,
                       SanctionQueryPort sanctionQueryPort,
                       AuditService auditService, EduCycleProperties props,
                       ItemOccupancyRepository occupancyRepository) {
        this.itemRepository = itemRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.fileRepository = fileRepository;
        this.attachmentRepository = attachmentRepository;
        this.fileService = fileService;
        this.sanctionQueryPort = sanctionQueryPort;
        this.auditService = auditService;
        this.props = props;
        this.occupancyRepository = occupancyRepository;
    }

    // ---------- 学生端 ----------

    /** 商品列表（03 §2.1）：APPROVED 且 AVAILABLE/OCCUPIED/RENTING_OUT，单条 SQL 聚合。 */
    @Transactional(readOnly = true)
    public PageResponse<ItemDto.ListItem> search(String keyword, Long categoryId, String mode,
                                                 Long priceMin, Long priceMax, String availability,
                                                 Pageable pageable) {
        String m = blankToNull(mode);
        if (m != null && !"sale".equals(m) && !"rent".equals(m)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "mode 应为 sale 或 rent");
        }
        if (priceMin != null && priceMin < 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "priceMin 不能为负");
        }
        if (priceMax != null && priceMax < 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "priceMax 不能为负");
        }
        Page<ItemRepository.StudentRow> rows =
                itemRepository.studentPage(blankToNull(keyword), categoryId, m, priceMin, priceMax,
                        availabilitySet(availability), pageable);

        // 分页作用于商品行；首 3 图批量富化（按 sort 顺序，每商品至多 3 张）
        Map<Long, List<String>> imagesByItem =
                firstImages(rows.getContent().stream().map(ItemRepository.StudentRow::getId).toList());
        List<ItemDto.ListItem> items = new ArrayList<>(rows.getContent().size());
        for (ItemRepository.StudentRow row : rows.getContent()) {
            items.add(new ItemDto.ListItem(row.getId(), row.getTitle(),
                    imagesByItem.getOrDefault(row.getId(), List.of()),
                    row.getCategoryId(), row.getCategoryName(), row.getConditionGrade(),
                    Boolean.TRUE.equals(row.getForSale()), row.getSalePriceCents(),
                    Boolean.TRUE.equals(row.getForRent()), row.getDailyRentCents(),
                    row.getAvailability(),
                    new ItemDto.Owner(row.getOwnerId(), row.getOwnerNickname(),
                            row.getOwnerAvatarFileId(), null)));
        }
        return PageResponse.of(items, rows.getNumber(), rows.getSize(), rows.getTotalElements());
    }

    /** 批量取商品首 3 图（按 sort、file_id 顺序），供列表富化。 */
    private Map<Long, List<String>> firstImages(List<Long> itemIds) {
        Map<Long, List<String>> result = new LinkedHashMap<>();
        if (itemIds.isEmpty()) {
            return result;
        }
        for (Object[] row : attachmentRepository
                .findFileIdsByBusinessTypeAndBusinessIdIn(ItemImageFileRule.BUSINESS_TYPE, itemIds)) {
            Long itemId = ((Number) row[0]).longValue();
            List<String> images = result.computeIfAbsent(itemId, k -> new ArrayList<>());
            if (images.size() < 3) {
                images.add(String.valueOf(row[1]));
            }
        }
        return result;
    }

    /** 我的商品（03 §2.1）：status 缺省 all；review 状态与 availability 取值二选一过滤。 */
    @Transactional(readOnly = true)
    public PageResponse<ItemDto.MineItem> mine(long userId, String status, Pageable pageable) {
        ReviewStatus reviewStatus = null;
        Availability availability = null;
        String s = blankToNull(status);
        if (s != null && !"all".equals(s)) {
            switch (s) {
                case "draft" -> reviewStatus = ReviewStatus.DRAFT;
                case "pending" -> reviewStatus = ReviewStatus.PENDING;
                case "approved" -> reviewStatus = ReviewStatus.APPROVED;
                case "rejected" -> reviewStatus = ReviewStatus.REJECTED;
                case "off_shelf" -> availability = Availability.OFF_SHELF;
                case "sold" -> availability = Availability.SOLD;
                case "occupied" -> availability = Availability.OCCUPIED;
                case "renting_out" -> availability = Availability.RENTING_OUT;
                default -> throw new BizException(ErrorCode.VALIDATION_ERROR,
                        "status 取值应为 all/draft/pending/approved/rejected/off_shelf/sold/occupied/renting_out");
            }
        }
        Page<Item> page = itemRepository.ownerPage(userId, reviewStatus, availability, pageable);
        Map<Long, Long> occupying = occupyingOrderIds(
                page.getContent().stream().map(Item::getId).toList());
        List<ItemDto.MineItem> items = new ArrayList<>();
        for (Item item : page.getContent()) {
            items.add(toMineItem(item, occupying.get(item.getId())));
        }
        return PageResponse.of(items, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** 商品详情（03 §2.1）：他人仅见 APPROVED（否则 404）；物主/后台视角额外返回审核信息。 */
    @Transactional(readOnly = true)
    public ItemDto.Detail detail(long userId, long itemId, boolean backend) {
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        boolean owner = item.getOwnerId().equals(userId);
        if (!owner && !backend && item.getReviewStatus() != ReviewStatus.APPROVED) {
            throw new BizException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        Category category = categoryRepository.findById(item.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.INTERNAL_ERROR, "品类缺失"));
        AppUser ownerUser = userRepository.findById(item.getOwnerId())
                .orElseThrow(() -> new BizException(ErrorCode.INTERNAL_ERROR, "物主缺失"));
        List<String> images = imageFileIds(item.getId());
        boolean privileged = owner || backend;
        return new ItemDto.Detail(item.getId(), item.getTitle(), item.getDescription(),
                item.getConditionGrade().name(), item.getFlaws(), item.getAccessories(), images,
                item.getCategoryId(), category.getName(), item.getAttrs(),
                item.getForSale(), item.getSalePriceCents(), item.getForRent(), item.getDailyRentCents(),
                item.getDepositCents(), item.getMinRentDays(), item.getMaxRentDays(),
                item.getServiceFeeCents(), item.getServiceFeeNote(), item.getAvailability().name(),
                item.getPublishedAt(), ItemDto.Owner.of(ownerUser.getId(), ownerUser.getNickname(),
                ownerUser.getAvatarFileId()),
                privileged ? item.getReviewStatus().name() : null,
                privileged ? item.getReviewReason() : null);
    }

    /** 发布（03 §2.1）：submit=true → PENDING 并通知后台；false → DRAFT。文件绑定同事务。 */
    @Transactional
    public ItemDto.PublishResult publish(long userId, ItemRequests.PublishRequest req) {
        AppUser user = requireUser(userId);
        requirePublishable(user);
        Category category = categoryRepository.findById(req.categoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        validateTradeAndAttrs(category, req.forSale(), req.salePriceCents(), req.forRent(),
                req.dailyRentCents(), req.depositCents(), req.minRentDays(), req.maxRentDays(),
                req.serviceFeeCents(), req.attrs());
        List<FileObject> files = validateImageFiles(userId, req.imageFileIds());

        Item item = new Item();
        item.setOwnerId(userId);
        item.setCategoryId(category.getId());
        item.setTitle(req.title().trim());
        item.setDescription(req.description() == null ? "" : req.description().trim());
        item.setConditionGrade(req.conditionGrade());
        item.setFlaws(req.flaws() == null ? "" : req.flaws().trim());
        item.setAccessories(req.accessories() == null ? new ArrayList<>() : req.accessories());
        item.setForSale(req.forSale());
        item.setSalePriceCents(req.forSale() ? req.salePriceCents() : null);
        item.setForRent(req.forRent());
        item.setDailyRentCents(req.forRent() ? req.dailyRentCents() : null);
        item.setDepositCents(req.forRent() && req.depositCents() != null ? req.depositCents() : 0L);
        item.setMinRentDays(req.forRent() ? req.minRentDays() : null);
        item.setMaxRentDays(req.forRent() ? req.maxRentDays() : null);
        item.setServiceFeeCents(req.serviceFeeCents() == null ? 0L : req.serviceFeeCents());
        item.setServiceFeeNote(req.serviceFeeNote() == null ? "" : req.serviceFeeNote().trim());
        item.setAttrs(req.attrs() == null ? new HashMap<>() : new HashMap<>(req.attrs()));
        item.setReviewStatus(req.submit() ? ReviewStatus.PENDING : ReviewStatus.DRAFT);
        item.setAvailability(Availability.AVAILABLE);
        Item saved = itemRepository.saveAndFlush(item);

        bindImages(saved.getId(), files);
        if (req.submit()) {
            notifyBackend(item, userId);
        }
        return new ItemDto.PublishResult(saved.getId(), saved.getReviewStatus().name());
    }

    /**
     * 编辑（03 §2.1）：OCCUPIED/RENTING_OUT/SOLD 不可编辑（CONFLICT）；
     * 内容类字段变更回 PENDING 重审（重审期间保持可交易），价格类字段不触发重审。
     */
    @Transactional
    public ItemDto.EditResult edit(long userId, long itemId, ItemRequests.EditRequest req) {
        Item item = getOwnedItem(userId, itemId);
        if (item.inTrade()) {
            throw new BizException(ErrorCode.CONFLICT, "商品处于交易中，暂不能编辑");
        }
        Category category = categoryRepository.findById(
                req.categoryId() == null ? item.getCategoryId() : req.categoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));

        // 合并后的完整状态参与校验
        boolean forSale = req.forSale() != null ? req.forSale() : item.getForSale();
        boolean forRent = req.forRent() != null ? req.forRent() : item.getForRent();
        Long salePrice = req.salePriceCents() != null ? req.salePriceCents() : item.getSalePriceCents();
        Long dailyRent = req.dailyRentCents() != null ? req.dailyRentCents() : item.getDailyRentCents();
        Long deposit = req.depositCents() != null ? req.depositCents() : item.getDepositCents();
        Integer minDays = req.minRentDays() != null ? req.minRentDays() : item.getMinRentDays();
        Integer maxDays = req.maxRentDays() != null ? req.maxRentDays() : item.getMaxRentDays();
        Long fee = req.serviceFeeCents() != null ? req.serviceFeeCents() : item.getServiceFeeCents();
        validateTradeAndAttrs(category, forSale, forSale ? salePrice : null, forRent,
                forRent ? dailyRent : null, deposit, forRent ? minDays : null, forRent ? maxDays : null,
                fee, req.attrs() != null ? req.attrs() : toStringMap(item.getAttrs()));
        List<Long> newImageIds = req.imageFileIds();
        List<FileObject> newFiles = newImageIds != null ? validateImageFiles(userId, newImageIds) : null;

        boolean contentChanged =
                (req.title() != null && !req.title().trim().equals(item.getTitle()))
                || (req.description() != null && !req.description().trim().equals(item.getDescription()))
                || (req.categoryId() != null && !req.categoryId().equals(item.getCategoryId()))
                || (req.flaws() != null && !req.flaws().trim().equals(item.getFlaws()))
                || (req.attrs() != null && !new HashMap<>(req.attrs()).equals(item.getAttrs()))
                || (req.accessories() != null && !req.accessories().equals(item.getAccessories()))
                || (newFiles != null && imageListChanged(item.getId(), newImageIds));

        if (req.title() != null) {
            String title = req.title().trim();
            if (title.isEmpty()) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "标题不能为空");
            }
            item.setTitle(title);
        }
        if (req.description() != null) {
            item.setDescription(req.description().trim());
        }
        if (req.categoryId() != null) {
            item.setCategoryId(req.categoryId());
        }
        if (req.flaws() != null) {
            item.setFlaws(req.flaws().trim());
        }
        if (req.accessories() != null) {
            item.setAccessories(req.accessories());
        }
        if (req.attrs() != null) {
            item.setAttrs(new HashMap<>(req.attrs()));
        }
        item.setForSale(forSale);
        item.setSalePriceCents(forSale ? salePrice : null);
        item.setForRent(forRent);
        item.setDailyRentCents(forRent ? dailyRent : null);
        item.setDepositCents(forRent && deposit != null ? deposit : 0L);
        item.setMinRentDays(forRent ? minDays : null);
        item.setMaxRentDays(forRent ? maxDays : null);
        item.setServiceFeeCents(fee);
        if (req.serviceFeeNote() != null) {
            item.setServiceFeeNote(req.serviceFeeNote().trim());
        }
        if (contentChanged && item.getReviewStatus() != ReviewStatus.DRAFT) {
            // 内容变更回 PENDING（03 §2.1）；草稿保持草稿，经 /publish 提交
            item.setReviewStatus(ReviewStatus.PENDING);
            item.setReviewReason(null);
            item.setReviewedBy(null);
            item.setReviewedAt(null);
        }
        if (newFiles != null) {
            applyImageChanges(item, newFiles);
        }
        itemRepository.save(item);
        return new ItemDto.EditResult(item.getId(), item.getReviewStatus().name(), item.getAvailability().name());
    }

    /** 提交审核（03 §2.1）：仅 DRAFT → PENDING。 */
    @Transactional
    public ItemDto.PublishResult publishDraft(long userId, long itemId) {
        AppUser user = requireUser(userId);
        requirePublishable(user);
        Item item = getOwnedItem(userId, itemId);
        if (item.getReviewStatus() != ReviewStatus.DRAFT) {
            throw new BizException(ErrorCode.CONFLICT, "仅草稿商品可提交审核");
        }
        // 草稿保存后品类配置可能变化：提交前重新校验交易方式/价格/必填属性
        Category category = categoryRepository.findById(item.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        validateTradeAndAttrs(category, item.getForSale(),
                item.getForSale() ? item.getSalePriceCents() : null,
                item.getForRent(), item.getForRent() ? item.getDailyRentCents() : null,
                item.getDepositCents(),
                item.getForRent() ? item.getMinRentDays() : null,
                item.getForRent() ? item.getMaxRentDays() : null,
                item.getServiceFeeCents(), toStringMap(item.getAttrs()));
        item.setReviewStatus(ReviewStatus.PENDING);
        item.setReviewReason(null);
        item.setReviewedBy(null);
        item.setReviewedAt(null);
        itemRepository.save(item);
        notifyBackend(item, userId);
        return new ItemDto.PublishResult(item.getId(), item.getReviewStatus().name());
    }

    /** 上下架（03 §2.1）：下架仅 AVAILABLE；上架需 APPROVED 且 OFF_SHELF。下架不取消已有订单。 */
    @Transactional
    public ItemDto.ShelfResult shelf(long userId, long itemId, boolean on) {
        Item item = getOwnedItem(userId, itemId);
        if (on) {
            if (item.getReviewStatus() != ReviewStatus.APPROVED) {
                throw new BizException(ErrorCode.CONFLICT, "商品未通过审核，不能上架");
            }
            if (item.getAvailability() != Availability.OFF_SHELF) {
                throw new BizException(ErrorCode.CONFLICT, "商品当前未下架");
            }
            item.setAvailability(Availability.AVAILABLE);
        } else {
            if (item.getAvailability() != Availability.AVAILABLE) {
                throw new BizException(ErrorCode.CONFLICT, "商品当前不可下架（占用中/租出中/已售出/已下架）");
            }
            item.setAvailability(Availability.OFF_SHELF);
        }
        itemRepository.save(item);
        return new ItemDto.ShelfResult(item.getId(), item.getAvailability().name());
    }

    // ---------- 内部 ----------

    /** 发布能力判断（06 §3.1）：VERIFIED ∧ 非 SUSPENDED ∧ 无生效 PUBLISH_BAN。 */
    private void requirePublishable(AppUser user) {
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需完成校园身份认证后才能发布");
        }
        if (user.getAccountStatus() == AccountStatus.SUSPENDED) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "账号处于暂停状态，暂不能发布");
        }
        boolean publishBan = sanctionQueryPort.findActive(user.getId()).stream()
                .anyMatch(s -> SanctionCodes.PUBLISH_BAN.equals(s.code()));
        if (publishBan) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "你的账号处于发布限制中，暂不能发布");
        }
    }

    /** 交易方式、价格与品类属性校验（发布/编辑共用，03 §2.1 规则）。 */
    private void validateTradeAndAttrs(Category category, boolean forSale, Long salePrice,
                                       boolean forRent, Long dailyRent, Long deposit,
                                       Integer minDays, Integer maxDays, Long serviceFee,
                                       Map<String, String> attrs) {
        if (!forSale && !forRent) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "至少选择一种交易方式（出售或出租）");
        }
        if (forSale) {
            if (!Boolean.TRUE.equals(category.getSaleEnabled())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "该品类未开放出售");
            }
            if (salePrice == null || salePrice <= 0) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "启用出售需填写大于 0 的售价");
            }
        }
        if (deposit != null && deposit < 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "押金不能为负");
        }
        if (forRent) {
            if (!Boolean.TRUE.equals(category.getRentalEnabled())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "该品类未开放出租");
            }
            if (dailyRent == null || dailyRent <= 0) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "启用出租需填写大于 0 的日租金");
            }
            if (minDays != null && minDays < 1) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "最小租期至少 1 天");
            }
            if (minDays != null && maxDays != null && maxDays < minDays) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "最大租期不能小于最小租期");
            }
        }
        if (serviceFee != null && serviceFee < 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "服务费不能为负");
        }
        validateAttrs(category, attrs);
    }

    /** attrs 按品类 attribute_schema 校验：未知 key 拒绝、必填项（attrs 为空也校验）、select 取值范围（03 §1）。 */
    private void validateAttrs(Category category, Map<String, String> attrs) {
        List<Map<String, Object>> schema = category.getAttributeSchema();
        Map<String, Map<String, Object>> byKey = new HashMap<>();
        for (Map<String, Object> def : schema) {
            byKey.put(String.valueOf(def.get("key")), def);
        }
        Map<String, String> values = attrs == null ? Map.of() : attrs;
        for (String key : values.keySet()) {
            if (!byKey.containsKey(key)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "品类未定义属性：" + key);
            }
        }
        for (Map<String, Object> def : schema) {
            String key = String.valueOf(def.get("key"));
            String label = String.valueOf(def.get("label"));
            String value = values.get(key);
            if (Boolean.TRUE.equals(def.get("required")) && (value == null || value.isBlank())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "属性「" + label + "」必填");
            }
            if (value == null || value.isBlank()) {
                continue;
            }
            if ("select".equals(String.valueOf(def.get("type")))) {
                Object options = def.get("options");
                boolean ok = options instanceof List<?> list && list.stream().anyMatch(o -> String.valueOf(o).equals(value));
                if (!ok) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "属性「" + label + "」取值无效");
                }
            }
        }
    }

    /** 图片文件校验：本人上传、item_image 用途、数量 ≤ 上限、不重复（03 §2.1）。 */
    private List<FileObject> validateImageFiles(long userId, List<Long> fileIds) {
        List<FileObject> files = new ArrayList<>();
        if (fileIds == null) {
            return files;
        }
        if (fileIds.size() > props.getFile().getItemImageCount()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR,
                    "商品图片最多 " + props.getFile().getItemImageCount() + " 张");
        }
        Set<Long> seen = new HashSet<>();
        for (Long fileId : fileIds) {
            if (fileId == null) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "图片文件 ID 不能为空");
            }
            FileObject file = fileRepository.findById(fileId)
                    .orElseThrow(() -> new BizException(ErrorCode.VALIDATION_ERROR, "图片文件不存在"));
            if (!Objects.equals(file.getUploaderId(), userId)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "图片必须是本人上传的文件");
            }
            if (!FilePurpose.ITEM_IMAGE.name().equals(file.getPurpose())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "图片必须为 item_image 用途上传");
            }
            if (!seen.add(file.getId())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "图片文件重复");
            }
            files.add(file);
        }
        return files;
    }

    /** 发布绑定：按传入顺序写 sort（03 §1）。 */
    private void bindImages(long itemId, List<FileObject> files) {
        for (int i = 0; i < files.size(); i++) {
            fileService.bind(files.get(i).getId(), ItemImageFileRule.BUSINESS_TYPE, itemId, i, files.get(i).getUploaderId());
        }
    }

    /**
     * 编辑换图：移除的旧图解绑并保留（retention_until 置空，可能被订单快照引用，03 §1）；
     * 保留与新增文件按传入顺序重写 sort（bind 幂等 + updateSort）。
     */
    private void applyImageChanges(Item item, List<FileObject> newFiles) {
        Set<Long> newSet = new HashSet<>();
        for (FileObject f : newFiles) {
            newSet.add(f.getId());
        }
        List<FileAttachment> current =
                attachmentRepository.findByBusinessTypeAndBusinessId(ItemImageFileRule.BUSINESS_TYPE, item.getId());
        for (FileAttachment att : current) {
            if (!newSet.contains(att.getFile().getId())) {
                fileService.unbind(att.getFile().getId(), ItemImageFileRule.BUSINESS_TYPE, item.getId());
                fileRepository.findById(att.getFile().getId())
                        .ifPresent(f -> f.setRetentionUntil(null));
            }
        }
        for (int i = 0; i < newFiles.size(); i++) {
            fileService.bind(newFiles.get(i).getId(), ItemImageFileRule.BUSINESS_TYPE, item.getId(), i, newFiles.get(i).getUploaderId());
            attachmentRepository.updateSort(newFiles.get(i).getId(), ItemImageFileRule.BUSINESS_TYPE,
                    item.getId(), i);
        }
    }

    /** 当前图片文件 ID（按 sort 顺序）。 */
    private List<Long> currentImageFileIds(long itemId) {
        return attachmentRepository
                .findByBusinessTypeAndBusinessId(ItemImageFileRule.BUSINESS_TYPE, itemId).stream()
                .sorted(Comparator.comparing(FileAttachment::getSort)
                        .thenComparing(a -> a.getFile().getId()))
                .map(a -> a.getFile().getId())
                .toList();
    }

    private boolean imageListChanged(long itemId, List<Long> newIds) {
        return !new ArrayList<>(newIds).equals(currentImageFileIds(itemId));
    }

    /** 我的商品项：完整图片 + 审核状态。 */
    private ItemDto.MineItem toMineItem(Item item, Long occupyingOrderId) {
        Category category = categoryRepository.findById(item.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.INTERNAL_ERROR, "品类缺失"));
        AppUser owner = userRepository.findById(item.getOwnerId())
                .orElseThrow(() -> new BizException(ErrorCode.INTERNAL_ERROR, "物主缺失"));
        return new ItemDto.MineItem(item.getId(), item.getTitle(), imageFileIds(item.getId()),
                item.getCategoryId(), category.getName(), item.getConditionGrade().name(),
                item.getForSale(), item.getSalePriceCents(), item.getForRent(), item.getDailyRentCents(),
                item.getAvailability().name(), item.getReviewStatus().name(), item.getReviewReason(),
                ItemDto.Owner.of(owner.getId(), owner.getNickname(), owner.getAvatarFileId()),
                occupyingOrderId);
    }

    /** 批量查询商品占用订单（item_id → order_id），用于我的发布“占用订单”入口。 */
    private Map<Long, Long> occupyingOrderIds(List<Long> itemIds) {
        Map<Long, Long> map = new HashMap<>();
        if (itemIds.isEmpty()) {
            return map;
        }
        for (ItemOccupancy occ : occupancyRepository.findByItemIdIn(itemIds)) {
            map.putIfAbsent(occ.getItemId(), occ.getOrderId());
        }
        return map;
    }

    /** 图片文件 ID 列表（字符串化，按 sort 顺序）。 */
    private List<String> imageFileIds(long itemId) {
        return currentImageFileIds(itemId).stream().map(String::valueOf).toList();
    }

    private Item getOwnedItem(long userId, long itemId) {
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        if (!item.getOwnerId().equals(userId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "商品不存在");
        }
        return item;
    }

    private AppUser requireUser(long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
    }

    /** 通知后台（03 §2.1：submit=true 进入 PENDING 并通知后台）：审计 + 日志留痕。 */
    private void notifyBackend(Item item, long submitterId) {
        auditService.record(submitterId, AuditActions.ITEM_SUBMIT, "item", item.getId());
        log.info("商品 {} 提交审核（物主={}），待后台审核", item.getId(), submitterId);
    }

    private static Map<String, String> toStringMap(Map<String, Object> map) {
        Map<String, String> result = new HashMap<>();
        for (Map.Entry<String, Object> e : map.entrySet()) {
            result.put(e.getKey(), e.getValue() == null ? null : String.valueOf(e.getValue()));
        }
        return result;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /**
     * 学生端可展示状态集合（03 §2.1）：缺省仅 AVAILABLE；
     * occupied/renting_out 单一状态；all = 可交易 + 已预约 + 租出中。
     */
    private static String availabilitySet(String availability) {
        String a = blankToNull(availability);
        if (a == null || "available".equals(a)) {
            return "AVAILABLE";
        }
        return switch (a) {
            case "occupied" -> "OCCUPIED";
            case "renting_out" -> "RENTING_OUT";
            case "all" -> "AVAILABLE,OCCUPIED,RENTING_OUT";
            default -> throw new BizException(ErrorCode.VALIDATION_ERROR,
                    "availability 取值应为 available/occupied/renting_out/all");
        };
    }
}
