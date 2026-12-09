package com.educycle.messaging.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.OrderViewPort;
import com.educycle.infrastructure.common.TradeCardPort;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.infrastructure.file.FileObject;
import com.educycle.infrastructure.file.FileObjectRepository;
import com.educycle.infrastructure.file.FilePurpose;
import com.educycle.infrastructure.file.FileService;
import com.educycle.infrastructure.ratelimit.RateLimitScenario;
import com.educycle.infrastructure.ratelimit.RateLimiter;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.messaging.domain.ChatMessage;
import com.educycle.messaging.domain.Conversation;
import com.educycle.messaging.dto.ConversationDto;
import com.educycle.messaging.dto.MessageDto;
import com.educycle.messaging.repository.ChatMessageRepository;
import com.educycle.messaging.repository.ConversationReadRepository;
import com.educycle.messaging.repository.ConversationRepository;
import com.educycle.governance.service.UserCapabilityService;
import com.educycle.messaging.security.ChatImageFileRule;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.educycle.infrastructure.persistence.DatabaseTime.fromUtc;

/**
 * 会话与聊天消息（04 §2.1/§2.2）：校验会话成员、持久化消息、未读与补读。
 * 边界：不通过发送聊天改变订单状态（订单动作必须走 05 的正式流程）。
 */
@Service("conversationService")
public class ConversationServiceImpl implements ConversationService {

    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ConversationReadRepository conversationReadRepository;
    private final ItemRepository itemRepository;
    private final AppUserRepository userRepository;
    private final RentalDemandRepository demandRepository;
    private final FileObjectRepository fileRepository;
    private final FileAttachmentRepository attachmentRepository;
    private final FileService fileService;
    private final OrderViewPort orderViewPort;
    private final RateLimiter rateLimiter;
    private final AuditService auditService;
    private final UserCapabilityService capabilityService;
    private final TradeCardPort tradeCardPort;
    private final SystemUserService systemUserService;

    public ConversationServiceImpl(ConversationRepository conversationRepository,
                               ChatMessageRepository chatMessageRepository,
                               ConversationReadRepository conversationReadRepository,
                               ItemRepository itemRepository, AppUserRepository userRepository,
                               RentalDemandRepository demandRepository,
                               FileObjectRepository fileRepository, FileAttachmentRepository attachmentRepository,
                               FileService fileService, OrderViewPort orderViewPort,
                               RateLimiter rateLimiter, AuditService auditService,
                               UserCapabilityService capabilityService,
                               TradeCardPort tradeCardPort,
                               SystemUserService systemUserService) {
        this.conversationRepository = conversationRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.conversationReadRepository = conversationReadRepository;
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.demandRepository = demandRepository;
        this.fileRepository = fileRepository;
        this.attachmentRepository = attachmentRepository;
        this.fileService = fileService;
        this.orderViewPort = orderViewPort;
        this.rateLimiter = rateLimiter;
        this.auditService = auditService;
        this.capabilityService = capabilityService;
        this.tradeCardPort = tradeCardPort;
        this.systemUserService = systemUserService;
    }

    // ---------- 学生端（04 §2.1） ----------

    /** 会话列表：按最近一条消息时间倒序，含未读数。 */
    @Override
    @Transactional(readOnly = true)
    public PageResponse<ConversationDto.ListItem> list(long me, Pageable pageable) {
        Page<ConversationRepository.ConversationRow> rows = conversationRepository.participantPage(me, pageable);
        Enrichment e = enrich(rows.getContent(), me, false);
        List<ConversationDto.ListItem> items = new ArrayList<>(rows.getContent().size());
        for (ConversationRepository.ConversationRow row : rows.getContent()) {
            items.add(toListItem(row, e, me));
        }
        return PageResponse.of(items, rows.getNumber(), rows.getSize(), rows.getTotalElements());
    }

    /** 全局聊天未读（与列表 unreadCount 同口径；全局数不用分页求和）。 */
    @Override
    @Transactional(readOnly = true)
    public ConversationDto.UnreadCountResponse unreadCount(long me) {
        ConversationRepository.UnreadCountSummary s = conversationRepository.unreadCountSummary(me);
        return new ConversationDto.UnreadCountResponse(
                s.getCount() == null ? 0L : s.getCount(),
                s.getConversationCount() == null ? 0L : s.getConversationCount());
    }

    /** 单会话详情（05 §3.2 头部：对方 + 关联对象）：参与者视图。 */
    @Override
    @Transactional(readOnly = true)
    public ConversationDto.ListItem detail(long me, long conversationId) {
        getParticipantConversation(me, conversationId);
        List<ConversationRepository.ConversationRow> rows =
                conversationRepository.findRowsById(conversationId, me);
        if (rows.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        Enrichment e = enrich(rows, me, false);
        return toListItem(rows.get(0), e, me);
    }

    /** 订单会话 ID（订单详情“协商记录”入口）；未创建返回 empty。 */
    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<Long> findOrderConversationId(long orderId) {
        return conversationRepository.findByKindAndOrderId(Conversation.Kind.ORDER, orderId)
                .map(Conversation::getId);
    }

    /**
     * 获取或创建会话（04 §2.1）：幂等。
     * ITEM：商品须 APPROVED 且非 SOLD；ORDER：须为订单参与者（OrderViewPort，05 实现）。
     */
    @Override
    @Transactional
    public ConversationDto.ListItem getOrCreate(long me, ConversationDto.CreateRequest req) {
        AppUser user = userRepository.findById(me)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需完成校园身份认证后创建会话");
        }
        String kind = req.kind() == null ? "" : req.kind().trim().toUpperCase(Locale.ROOT);
        boolean hasItem = req.itemId() != null;
        boolean hasOrder = req.orderId() != null;
        if (hasItem == hasOrder) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "itemId 与 orderId 二选一");
        }
        Conversation conv;
        if (Conversation.Kind.ITEM.name().equals(kind)) {
            if (!hasItem) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "ITEM 会话需 itemId");
            }
            Item item = itemRepository.findById(req.itemId())
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
            // 物主打开自己商品的咨询：已存在则返回原会话（幂等），否则不能与自己创建
            if (item.getOwnerId().equals(me)) {
                List<Conversation> existing =
                        conversationRepository.findItemConversations(Conversation.Kind.ITEM, item.getId(), me);
                if (existing.isEmpty()) {
                    throw new BizException(ErrorCode.CONFLICT, "不能与自己创建会话");
                }
                if (existing.size() > 1) {
                    throw new BizException(ErrorCode.CONFLICT, "该商品存在多个咨询，请从会话列表进入");
                }
                conv = existing.get(0);
                bindSourceDemand(conv, req.sourceDemandId());
            } else {
                long p1 = Math.min(me, item.getOwnerId());
                long p2 = Math.max(me, item.getOwnerId());
                // 幂等：会话已存在则直接返回
                conv = conversationRepository
                        .findByKindAndItemIdAndParticipant1IdAndParticipant2Id(
                                Conversation.Kind.ITEM, item.getId(), p1, p2)
                        .orElseGet(() -> {
                            if (item.getReviewStatus() != ReviewStatus.APPROVED) {
                                throw new BizException(ErrorCode.NOT_FOUND, "商品不存在");
                            }
                            if (item.getAvailability() == Availability.SOLD) {
                                throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品已售出");
                            }
                            Conversation c = new Conversation();
                            c.setKind(Conversation.Kind.ITEM);
                            c.setItemId(item.getId());
                            c.setParticipant1Id(p1);
                            c.setParticipant2Id(p2);
                            c.setSourceDemandId(sourceDemandIdOf(req.sourceDemandId()));
                            try {
                                return conversationRepository.saveAndFlush(c);
                            } catch (DataIntegrityViolationException ex) {
                                // 并发创建：唯一约束兜底，返回原会话
                                return conversationRepository
                                        .findByKindAndItemIdAndParticipant1IdAndParticipant2Id(
                                                Conversation.Kind.ITEM, item.getId(), p1, p2)
                                        .orElseThrow(() -> ex);
                            }
                        });
                bindSourceDemand(conv, req.sourceDemandId());
            }
        } else if (Conversation.Kind.DEMAND.name().equals(kind)) {
            if (!hasItem || req.sourceDemandId() == null) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "DEMAND 会话需 itemId 与 sourceDemandId");
            }
            RentalDemand demand = demandRepository.findById(req.sourceDemandId())
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
            if (!demand.getPublisherId().equals(me)) {
                throw new BizException(ErrorCode.FORBIDDEN, "只有求租发布者可从匹配发起会话");
            }
            if (demand.getStatus() != DemandStatus.ACTIVE || !demand.getExpiresAt().isAfter(Instant.now())) {
                throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, "该求租已结束，不能再发起会话");
            }
            Item item = itemRepository.findById(req.itemId())
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
            if (item.getOwnerId().equals(me)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "不能联系自己的商品");
            }
            if (item.getReviewStatus() != ReviewStatus.APPROVED) {
                throw new BizException(ErrorCode.NOT_FOUND, "商品不存在");
            }
            if (!Boolean.TRUE.equals(item.getForRent())) {
                throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品不支持出租");
            }
            if (item.getAvailability() != Availability.AVAILABLE) {
                throw new BizException(ErrorCode.ITEM_OCCUPIED, "商品已被占用或不可租");
            }
            long p1 = Math.min(me, item.getOwnerId());
            long p2 = Math.max(me, item.getOwnerId());
            conv = conversationRepository
                    .findByKindAndSourceDemandIdAndParticipant1IdAndParticipant2Id(
                            Conversation.Kind.DEMAND, demand.getId(), p1, p2)
                    .orElseGet(() -> {
                        Conversation c = new Conversation();
                        c.setKind(Conversation.Kind.DEMAND);
                        c.setSourceDemandId(demand.getId());
                        c.setItemId(item.getId());
                        c.setParticipant1Id(p1);
                        c.setParticipant2Id(p2);
                        try {
                            return conversationRepository.saveAndFlush(c);
                        } catch (DataIntegrityViolationException ex) {
                            return conversationRepository
                                    .findByKindAndSourceDemandIdAndParticipant1IdAndParticipant2Id(
                                            Conversation.Kind.DEMAND, demand.getId(), p1, p2)
                                    .orElseThrow(() -> ex);
                        }
                    });
            if (conv.getItemId() == null || !conv.getItemId().equals(item.getId())) {
                conv.setItemId(item.getId());
                conversationRepository.save(conv);
            }
        } else if (Conversation.Kind.ORDER.name().equals(kind)) {
            if (!hasOrder) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "ORDER 会话需 orderId");
            }
            OrderViewPort.OrderSummary order = orderViewPort.findForParticipant(req.orderId(), me)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "订单不存在或您不是参与者"));
            long p1 = Math.min(order.buyerId(), order.ownerId());
            long p2 = Math.max(order.buyerId(), order.ownerId());
            conv = conversationRepository.findByKindAndOrderId(Conversation.Kind.ORDER, order.id())
                    .orElseGet(() -> {
                        Conversation c = new Conversation();
                        c.setKind(Conversation.Kind.ORDER);
                        c.setOrderId(order.id());
                        c.setParticipant1Id(p1);
                        c.setParticipant2Id(p2);
                        try {
                            return conversationRepository.saveAndFlush(c);
                        } catch (DataIntegrityViolationException ex) {
                            return conversationRepository.findByKindAndOrderId(Conversation.Kind.ORDER, order.id())
                                    .orElseThrow(() -> ex);
                        }
                    });
        } else {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "kind 取值应为 ITEM 或 ORDER");
        }
        List<ConversationRepository.ConversationRow> rows =
                conversationRepository.findRowsById(conv.getId(), me);
        Enrichment e = enrich(rows, me, false);
        return toListItem(rows.get(0), e, me);
    }

    /** 消息查询（04 §2.1）：beforeId 翻历史（倒序页）/ afterId 拉新（正序）/ 缺省最新 limit 条。 */
    @Override
    @Transactional(readOnly = true)
    public MessageDto.MessagePage messages(long me, long conversationId, Long beforeId, Long afterId, int limit) {
        getParticipantConversation(me, conversationId);
        if (beforeId != null && afterId != null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "beforeId 与 afterId 互斥");
        }
        List<ChatMessage> rows;
        boolean hasMoreOlder;
        if (beforeId != null) {
            rows = chatMessageRepository.findOlder(
                    conversationId, beforeId, PageRequest.of(0, limit));
            // 页内最旧一条（倒序页末位）是否还有更早
            hasMoreOlder = !rows.isEmpty()
                    && chatMessageRepository.existsOlderThan(conversationId, rows.get(rows.size() - 1).getId());
            rows = new ArrayList<>(rows);
            Collections.reverse(rows);
        } else if (afterId != null) {
            rows = chatMessageRepository.findNewer(
                    conversationId, afterId, PageRequest.of(0, limit));
            hasMoreOlder = false;
        } else {
            rows = chatMessageRepository.findLatest(
                    conversationId, PageRequest.of(0, limit));
            hasMoreOlder = rows.size() == limit
                    && chatMessageRepository.existsOlderThan(conversationId, rows.get(rows.size() - 1).getId());
            rows = new ArrayList<>(rows);
            Collections.reverse(rows);
        }
        List<MessageDto.Message> messages = rows.stream().map(m -> toMessage(m, me, false)).toList();
        return new MessageDto.MessagePage(messages, hasMoreOlder);
    }

    /**
     * 发送消息按用户限流，clientMsgId 幂等
     * （重发返回原消息 200，同 key 不同内容 DUPLICATE_CLIENT_KEY）；图片同事务绑定。
     */
    @Override
    @Transactional
    public SendResult send(long me, long conversationId, MessageDto.SendRequest req) {
        Conversation conv = getParticipantConversation(me, conversationId);
        // 发送能力（06 §3.1）：SUSPENDED 仅可在已有订单会话内发送
        AppUser sender = userRepository.findById(me)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        capabilityService.requireCanSend(sender, conv.getKind() == Conversation.Kind.ORDER);
        if (conv.getStatus() != Conversation.Status.ACTIVE) {
            throw new BizException(ErrorCode.CONFLICT, "会话已关闭");
        }
        boolean hasText = req.text() != null && !req.text().isBlank();
        boolean hasFile = req.fileId() != null;
        if (hasText == hasFile) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "text 与 fileId 二选一");
        }
        Long fileId = null;
        if (hasFile) {
            FileObject file = fileRepository.findById(req.fileId())
                    .orElseThrow(() -> new BizException(ErrorCode.VALIDATION_ERROR, "图片文件不存在"));
            if (!Objects.equals(file.getUploaderId(), me)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "图片必须是本人上传的文件");
            }
            if (!FilePurpose.CHAT_IMAGE.name().equals(file.getPurpose())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "图片必须为 chat_image 用途上传");
            }
            fileId = file.getId();
        }
        ChatMessage existing = chatMessageRepository
                .findByConversationIdAndClientMsgId(conversationId, req.clientMsgId())
                .orElse(null);
        if (existing != null) {
            boolean same = existing.getContentType() == (hasFile ? ChatMessage.ContentType.IMAGE : ChatMessage.ContentType.TEXT)
                    && Objects.equals(existing.getText(), hasFile ? null : req.text().trim())
                    && Objects.equals(existing.getFileId(), fileId);
            if (!same) {
                throw new BizException(ErrorCode.DUPLICATE_CLIENT_KEY, "同一 clientMsgId 内容不一致");
            }
            return new SendResult(toMessage(existing, me, false), false);
        }
        rateLimiter.check(RateLimitScenario.MESSAGE_SEND, String.valueOf(me));
        ChatMessage m = new ChatMessage();
        m.setConversationId(conversationId);
        m.setSenderId(me);
        m.setContentType(hasFile ? ChatMessage.ContentType.IMAGE : ChatMessage.ContentType.TEXT);
        m.setText(hasFile ? null : req.text().trim());
        m.setFileId(fileId);
        m.setClientMsgId(req.clientMsgId());
        ChatMessage saved = chatMessageRepository.saveAndFlush(m);
        if (fileId != null) {
            fileService.bind(fileId, ChatImageFileRule.BUSINESS_TYPE, saved.getId(), 0, me);
        }
        return new SendResult(toMessage(saved, me, false), true);
    }

    /** 已读（04 §2.1）：更新 conversation_read 游标（只进不退）。 */
    @Override
    @Transactional
    public void markRead(long me, long conversationId, long messageId) {
        Conversation conv = getParticipantConversation(me, conversationId);
        chatMessageRepository.findById(messageId)
                .filter(m -> m.getConversationId().equals(conversationId))
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "消息不存在"));
        conversationReadRepository.advanceCursor(conversationId, me, messageId);
    }

    /** 业务系统消息（如“求租已成交，订单自动取消”）：由系统通知账号写入，不参与用户会话权限校验。 */
    @Override
    @Transactional
    public void sendSystemMessage(long conversationId, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        AppUser system = systemUserService.ensure();
        if (system == null) {
            return; // 系统账号创建失败时跳过，不阻塞业务事务
        }
        ChatMessage m = new ChatMessage();
        m.setConversationId(conversationId);
        m.setSenderId(system.getId());
        m.setContentType(ChatMessage.ContentType.TEXT);
        m.setText(text);
        m.setClientMsgId("sys-" + System.nanoTime());
        chatMessageRepository.save(m);
    }

    // ---------- 管理端（04 §2.2，REVIEWER 或 ADMIN） ----------

    /** 会话排查列表：kind/participantId 可选过滤。 */
    @Override
    @Transactional(readOnly = true)
    public PageResponse<ConversationDto.AdminListItem> adminList(String kind, Long participantId, Pageable pageable) {
        // 归一化后再入 SQL（库内为大写枚举值，04 §2.2）
        if (kind != null && !kind.isBlank()) {
            try {
                kind = Conversation.Kind.valueOf(kind.trim().toUpperCase(Locale.ROOT)).name();
            } catch (IllegalArgumentException e) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "kind 取值应为 ITEM 或 ORDER");
            }
        }
        Page<ConversationRepository.ConversationRow> rows =
                conversationRepository.adminPage(kind, participantId, pageable);
        Enrichment e = enrich(rows.getContent(), -1L, true);
        List<ConversationDto.AdminListItem> items = new ArrayList<>(rows.getContent().size());
        for (ConversationRepository.ConversationRow row : rows.getContent()) {
            items.add(toAdminListItem(row, e));
        }
        return PageResponse.of(items, rows.getNumber(), rows.getSize(), rows.getTotalElements());
    }

    /** 单会话排查详情（05 §3.5）：形状同后台列表项，供详情页刷新后自足。 */
    @Override
    @Transactional(readOnly = true)
    public ConversationDto.AdminListItem adminDetail(long conversationId) {
        if (conversationRepository.findById(conversationId).isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        List<ConversationRepository.ConversationRow> rows =
                conversationRepository.findRowsById(conversationId, -1L);
        if (rows.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        Enrichment e = enrich(rows, -1L, true);
        return toAdminListItem(rows.get(0), e);
    }

    /** 消息原文（含 HIDDEN）。 */
    @Override
    @Transactional(readOnly = true)
    public MessageDto.MessagePage adminMessages(long conversationId, Long beforeId, int limit) {
        if (conversationRepository.findById(conversationId).isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        List<ChatMessage> rows = beforeId == null
                ? chatMessageRepository.findLatest(conversationId, PageRequest.of(0, limit))
                : chatMessageRepository.findOlder(
                        conversationId, beforeId, PageRequest.of(0, limit));
        boolean hasMoreOlder = !rows.isEmpty()
                && chatMessageRepository.existsOlderThan(conversationId, rows.get(rows.size() - 1).getId());
        rows = new ArrayList<>(rows);
        Collections.reverse(rows);
        // 后台原文视图：viewer 传 0（后台），TRADE 卡片照常富化
        List<MessageDto.Message> messages = rows.stream().map(m -> toMessage(m, 0L, true)).toList();
        return new MessageDto.MessagePage(messages, hasMoreOlder);
    }

    /** 隐藏消息（04 §2.2）：学生端不可见原文；记审计。 */
    @Override
    @Transactional
    public void hideMessage(long messageId, String reason, long adminId) {
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "隐藏原因必填");
        }
        ChatMessage m = chatMessageRepository.findById(messageId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "消息不存在"));
        if (m.getStatus() == ChatMessage.Status.HIDDEN) {
            throw new BizException(ErrorCode.CONFLICT, "消息已隐藏");
        }
        m.setStatus(ChatMessage.Status.HIDDEN);
        chatMessageRepository.save(m);
        auditService.record(adminId, AuditActions.MESSAGE_HIDE, "chat_message", messageId, reason.trim(), null);
    }

    /** 恢复显示（04 §2.2）：记审计。 */
    @Override
    @Transactional
    public void showMessage(long messageId, long adminId) {
        ChatMessage m = chatMessageRepository.findById(messageId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "消息不存在"));
        if (m.getStatus() == ChatMessage.Status.VISIBLE) {
            throw new BizException(ErrorCode.CONFLICT, "消息已显示");
        }
        m.setStatus(ChatMessage.Status.VISIBLE);
        chatMessageRepository.save(m);
        auditService.record(adminId, AuditActions.MESSAGE_SHOW, "chat_message", messageId);
    }

    // ---------- 内部 ----------

    /** 校验来源需求存在（不在这里限制状态，发起约定时由 05 统一校验）。 */
    private Long sourceDemandIdOf(Long demandId) {
        if (demandId == null) {
            return null;
        }
        return demandRepository.findById(demandId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"))
                .getId();
    }

    /** 商品会话固化来源需求：为空时写入，已有来源不覆盖。 */
    private void bindSourceDemand(Conversation conv, Long demandId) {
        if (demandId == null || conv.getSourceDemandId() != null) {
            return;
        }
        conv.setSourceDemandId(sourceDemandIdOf(demandId));
        conversationRepository.save(conv);
    }

    private Conversation getParticipantConversation(long me, long conversationId) {
        Conversation conv = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "会话不存在"));
        if (!conv.isParticipant(me)) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        return conv;
    }

    /** 列表富化：批量加载 partner/物主、商品、首图、订单摘要、来源求租（无 N+1）。 */
    private Enrichment enrich(List<ConversationRepository.ConversationRow> rows, long viewerId, boolean adminView) {
        Set<Long> userIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> orderIds = new HashSet<>();
        Set<Long> demandIds = new HashSet<>();
        for (ConversationRepository.ConversationRow row : rows) {
            userIds.add(row.getParticipant1Id());
            userIds.add(row.getParticipant2Id());
            if (row.getItemId() != null) {
                itemIds.add(row.getItemId());
            }
            if (row.getOrderId() != null) {
                orderIds.add(row.getOrderId());
            }
            if (row.getSourceDemandId() != null) {
                demandIds.add(row.getSourceDemandId());
            }
        }
        Map<Long, AppUser> users = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (AppUser u : userRepository.findAllById(userIds)) {
                users.put(u.getId(), u);
            }
        }
        Map<Long, Item> items = new HashMap<>();
        if (!itemIds.isEmpty()) {
            for (Item i : itemRepository.findAllById(itemIds)) {
                items.put(i.getId(), i);
            }
        }
        Map<Long, RentalDemand> demands = new HashMap<>();
        if (!demandIds.isEmpty()) {
            for (RentalDemand d : demandRepository.findAllById(demandIds)) {
                demands.put(d.getId(), d);
            }
        }
        Map<Long, Long> firstImages = firstItemImages(itemIds);
        Map<Long, OrderViewPort.OrderSummary> orders = new HashMap<>();
        for (ConversationRepository.ConversationRow row : rows) {
            Long orderId = row.getOrderId();
            if (orderId == null || orders.containsKey(orderId)) {
                continue;
            }
            long orderViewer = adminView ? row.getParticipant1Id() : viewerId;
            orderViewPort.findForParticipant(orderId, orderViewer)
                    .ifPresent(s -> orders.put(orderId, s));
        }
        return new Enrichment(users, items, demands, firstImages, orders);
    }

    /** 各商品首图（sort=0）。 */
    private Map<Long, Long> firstItemImages(Collection<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        List<Object[]> rows = attachmentRepository.findFileIdsByBusinessTypeAndBusinessIdIn(
                "item_image", new ArrayList<>(itemIds));
        Map<Long, Long> first = new HashMap<>();
        for (Object[] r : rows) {
            first.putIfAbsent((Long) r[0], (Long) r[1]);
        }
        return first;
    }

    private ConversationDto.ListItem toListItem(ConversationRepository.ConversationRow row, Enrichment e, long viewerId) {
        long partnerId = row.getParticipant1Id().equals(viewerId)
                ? row.getParticipant2Id() : row.getParticipant1Id();
        return new ConversationDto.ListItem(row.getId(), row.getKind(),
                partner(e, partnerId), itemRef(row.getItemId(), e), orderRef(row.getOrderId(), e),
                sourceDemandRef(row.getSourceDemandId(), e),
                lastMessage(row, true), row.getUnreadCount() == null ? 0L : row.getUnreadCount(), row.getStatus());
    }

    private ConversationDto.AdminListItem toAdminListItem(ConversationRepository.ConversationRow row, Enrichment e) {
        return new ConversationDto.AdminListItem(row.getId(), row.getKind(),
                partner(e, row.getParticipant1Id()), partner(e, row.getParticipant2Id()),
                itemRef(row.getItemId(), e), orderRef(row.getOrderId(), e),
                sourceDemandRef(row.getSourceDemandId(), e),
                lastMessage(row, true), row.getStatus(), fromUtc(row.getCreatedAt()));
    }

    private ConversationDto.Partner partner(Enrichment e, Long userId) {
        if (userId == null) {
            return null;
        }
        AppUser u = e.users().get(userId);
        return u == null ? null : new ConversationDto.Partner(u.getId(), u.getNickname(), u.getAvatarFileId());
    }

    private ConversationDto.ItemRef itemRef(Long itemId, Enrichment e) {
        if (itemId == null) {
            return null;
        }
        Item item = e.items().get(itemId);
        if (item == null) {
            return null;
        }
        return new ConversationDto.ItemRef(item.getId(), item.getTitle(), e.firstImages().get(itemId));
    }

    private ConversationDto.OrderRef orderRef(Long orderId, Enrichment e) {
        if (orderId == null) {
            return null;
        }
        OrderViewPort.OrderSummary s = e.orders().get(orderId);
        return new ConversationDto.OrderRef(orderId,
                s == null ? null : s.orderNo(),
                s == null ? null : s.orderType(),
                s == null ? null : s.stage());
    }

    private ConversationDto.SourceDemandRef sourceDemandRef(Long demandId, Enrichment e) {
        if (demandId == null) {
            return null;
        }
        RentalDemand d = e.demands().get(demandId);
        return d == null ? null
                : new ConversationDto.SourceDemandRef(d.getId(), d.getTitle(), d.getStatus().name(), d.getPublisherId());
    }

    /** 最近一条消息；学生端 HIDDEN 消息不暴露原文（前端显示“该消息已被隐藏”）。 */
    private ConversationDto.LastMessage lastMessage(ConversationRepository.ConversationRow row, boolean hideHiddenContent) {
        if (row.getLastMessageId() == null) {
            return null;
        }
        boolean hidden = "HIDDEN".equals(row.getLastMessageStatus());
        boolean mask = hidden && hideHiddenContent;
        return new ConversationDto.LastMessage(row.getLastMessageId(), row.getLastMessageType(),
                mask ? null : row.getLastMessageText(),
                mask ? null : row.getLastMessageFileId(), hidden, fromUtc(row.getLastMessageAt()));
    }

    private MessageDto.Message toMessage(ChatMessage m, long viewerId, boolean includeHiddenContent) {
        boolean hidden = m.getStatus() == ChatMessage.Status.HIDDEN;
        boolean mask = hidden && !includeHiddenContent;
        TradeCardPort.TradeCardView trade = null;
        if (!mask && m.getContentType() == ChatMessage.ContentType.TRADE && m.getTradeEventId() != null) {
            trade = tradeCardPort.view(m.getTradeEventId(), viewerId).orElse(null);
        }
        return new MessageDto.Message(m.getId(), m.getSenderId(), m.getContentType().name(),
                mask ? null : m.getText(),
                mask ? null : m.getFileId(),
                hidden, m.getCreatedAt(), trade);
    }

    /** 列表富化上下文。 */
    private record Enrichment(
            Map<Long, AppUser> users,
            Map<Long, Item> items,
            Map<Long, RentalDemand> demands,
            Map<Long, Long> firstImages,
            Map<Long, OrderViewPort.OrderSummary> orders) {
    }
}
