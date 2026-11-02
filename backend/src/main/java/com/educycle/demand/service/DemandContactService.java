package com.educycle.demand.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.demand.domain.DemandContact;
import com.educycle.demand.domain.DemandContactStatus;
import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.dto.DemandDto;
import com.educycle.demand.repository.DemandContactRepository;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.UserNotifier;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.messaging.domain.Conversation;
import com.educycle.messaging.dto.MessageDto;
import com.educycle.messaging.repository.ConversationRepository;
import com.educycle.messaging.service.ConversationService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 求租反向联系（08 §4）：物主在求租墙选择自己的一件在租商品联系求租者，建立/复用商品会话。
 * 一个（需求, 物主）只有一条联系记录和一个会话；后续约定、订单、交接复用 05 租赁流程。
 */
@Service
public class DemandContactService {

    private final RentalDemandRepository demandRepository;
    private final DemandContactRepository contactRepository;
    private final ItemRepository itemRepository;
    private final AppUserRepository userRepository;
    private final ConversationRepository conversationRepository;
    private final ConversationService conversationService;
    private final FileAttachmentRepository attachmentRepository;
    private final UserNotifier notifier;

    public DemandContactService(RentalDemandRepository demandRepository,
                                DemandContactRepository contactRepository,
                                ItemRepository itemRepository,
                                AppUserRepository userRepository,
                                ConversationRepository conversationRepository,
                                ConversationService conversationService,
                                FileAttachmentRepository attachmentRepository,
                                UserNotifier notifier) {
        this.demandRepository = demandRepository;
        this.contactRepository = contactRepository;
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.conversationRepository = conversationRepository;
        this.conversationService = conversationService;
        this.attachmentRepository = attachmentRepository;
        this.notifier = notifier;
    }

    /** 联系结果：created=false 表示已有联系记录，直接返回原会话（幂等）。 */
    public record ContactResult(DemandDto.ContactResponse response, boolean created) {
    }

    @Transactional
    public ContactResult contact(long me, long demandId, DemandDto.ContactRequest req) {
        AppUser user = requireContactable(me);
        RentalDemand demand = requireActiveDemand(demandId);
        if (demand.getPublisherId().equals(me)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "不能联系自己的求租");
        }
        Item item = req.itemId() == null ? null : requireContactItem(me, req.itemId());

        DemandContact existing = contactRepository.findByDemandIdAndOwnerId(demandId, me).orElse(null);
        if (existing != null) {
            // 先沟通（无商品）后再选择商品：升级为商品会话，后续约定仍可追溯来源需求
            if (item != null && existing.getItemId() == null) {
                long oldConversationId = existing.getConversationId();
                Conversation conv = itemConversation(item, demand, me);
                existing.setItemId(item.getId());
                existing.setConversationId(conv.getId());
                contactRepository.save(existing);
                conversationService.sendSystemMessage(oldConversationId,
                        "已选择商品「" + item.getTitle() + "」，后续交易协商请在商品会话进行。");
                notifier.notify(new NotificationEvent(demand.getPublisherId(), "DEMAND_CONTACT_ITEM",
                        "DEMAND_CONTACT_ITEM:" + existing.getId(), "对方选择了商品",
                        user.getNickname() + " 选择了「" + item.getTitle() + "」与你协商求租，请到商品会话继续。",
                        "DEMAND", demandId));
            }
            return new ContactResult(toResponse(existing), false);
        }

        Conversation conv = item != null ? itemConversation(item, demand, me) : demandConversation(demand, me);
        DemandContact contact = new DemandContact();
        contact.setDemandId(demandId);
        contact.setOwnerId(me);
        contact.setItemId(item == null ? null : item.getId());
        contact.setConversationId(conv.getId());
        contact.setStatus(DemandContactStatus.OPEN);
        try {
            contact = contactRepository.saveAndFlush(contact);
        } catch (DataIntegrityViolationException ex) {
            DemandContact concurrent = contactRepository.findByDemandIdAndOwnerId(demandId, me)
                    .orElseThrow(() -> ex);
            return new ContactResult(toResponse(concurrent), false);
        }

        String text = req.message() == null ? "" : req.message().trim();
        if (!text.isEmpty()) {
            conversationService.send(me, conv.getId(), new MessageDto.SendRequest(text, null, "contact-" + contact.getId()));
        }
        notifier.notify(new NotificationEvent(demand.getPublisherId(), "DEMAND_CONTACT",
                "DEMAND_CONTACT:" + contact.getId(),
                item == null ? "有人联系你的求租" : "有物主想出租给你",
                item == null
                        ? user.getNickname() + " 联系了你的求租「" + demand.getTitle() + "」，快去会话看看吧。"
                        : user.getNickname() + " 想用「" + item.getTitle() + "」联系你的求租「"
                        + demand.getTitle() + "」，快去会话看看吧。",
                "DEMAND", demandId));
        return new ContactResult(toResponse(contact), true);
    }

    /** 带商品联系：建/复用商品会话（同一商品同两人唯一），并写入来源需求。 */
    private Conversation itemConversation(Item item, RentalDemand demand, long me) {
        long p1 = Math.min(me, demand.getPublisherId());
        long p2 = Math.max(me, demand.getPublisherId());
        Conversation conv = conversationRepository
                .findByKindAndItemIdAndParticipant1IdAndParticipant2Id(Conversation.Kind.ITEM, item.getId(), p1, p2)
                .orElseGet(() -> {
                    Conversation c = new Conversation();
                    c.setKind(Conversation.Kind.ITEM);
                    c.setItemId(item.getId());
                    c.setParticipant1Id(p1);
                    c.setParticipant2Id(p2);
                    c.setSourceDemandId(demand.getId());
                    try {
                        return conversationRepository.saveAndFlush(c);
                    } catch (DataIntegrityViolationException ex) {
                        return conversationRepository
                                .findByKindAndItemIdAndParticipant1IdAndParticipant2Id(
                                        Conversation.Kind.ITEM, item.getId(), p1, p2)
                                .orElseThrow(() -> ex);
                    }
                });
        // 会话绑定来源需求：为空或原需求已结束（商品归还后再次被联系）时更新为当前需求
        if (conv.getSourceDemandId() == null || !conv.getSourceDemandId().equals(demand.getId())) {
            boolean rebind = conv.getSourceDemandId() == null
                    || demandRepository.findById(conv.getSourceDemandId())
                    .map(old -> old.getStatus().terminal())
                    .orElse(true);
            if (rebind) {
                conv.setSourceDemandId(demand.getId());
                conversationRepository.save(conv);
            }
        }
        return conv;
    }

    /** 不带商品联系：建/复用求租沟通会话（同一需求同两人唯一，无商品，可先聊）。 */
    private Conversation demandConversation(RentalDemand demand, long me) {
        long p1 = Math.min(me, demand.getPublisherId());
        long p2 = Math.max(me, demand.getPublisherId());
        return conversationRepository
                .findByKindAndSourceDemandIdAndParticipant1IdAndParticipant2Id(
                        Conversation.Kind.DEMAND, demand.getId(), p1, p2)
                .orElseGet(() -> {
                    Conversation c = new Conversation();
                    c.setKind(Conversation.Kind.DEMAND);
                    c.setSourceDemandId(demand.getId());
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
    }

    /** 需求回应列表：发布者与后台可见。 */
    @Transactional(readOnly = true)
    public List<DemandDto.ContactItem> contacts(long me, long demandId, boolean backend) {
        RentalDemand demand = demandRepository.findById(demandId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
        if (!backend && !demand.getPublisherId().equals(me)) {
            throw new BizException(ErrorCode.NOT_FOUND, "求租需求不存在");
        }
        List<DemandDto.ContactItem> items = new ArrayList<>();
        for (DemandContact c : contactRepository.findByDemandIdOrderByCreatedAtDesc(demandId)) {
            AppUser owner = userRepository.findById(c.getOwnerId()).orElse(null);
            Item item = c.getItemId() == null ? null : itemRepository.findById(c.getItemId()).orElse(null);
            String image = item == null ? null : firstImage(item.getId());
            items.add(new DemandDto.ContactItem(
                    String.valueOf(c.getId()),
                    owner == null ? null : new DemandDto.Publisher(
                            String.valueOf(owner.getId()), owner.getNickname(),
                            owner.getAvatarFileId() == null ? null : String.valueOf(owner.getAvatarFileId())),
                    item == null ? null : new DemandDto.ContactItemRef(
                            String.valueOf(item.getId()), item.getTitle(), image, item.getDailyRentCents()),
                    String.valueOf(c.getConversationId()),
                    c.getStatus().name(),
                    c.getOrderId() == null ? null : String.valueOf(c.getOrderId()),
                    c.getCreatedAt()));
        }
        return items;
    }

    // ---------- 内部 ----------

    /** 联系资格：登录 + 认证通过 + 账号未停用。 */
    private AppUser requireContactable(long me) {
        AppUser user = userRepository.findById(me)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需完成校园身份认证后才能联系求租者");
        }
        if (user.getAccountStatus() == AccountStatus.DISABLED) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用");
        }
        if (user.getAccountStatus() == AccountStatus.SUSPENDED) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "账号暂停中，暂不能联系求租者");
        }
        return user;
    }

    private RentalDemand requireActiveDemand(long demandId) {
        RentalDemand demand = demandRepository.findById(demandId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
        if (demand.getStatus() != DemandStatus.ACTIVE || !demand.getExpiresAt().isAfter(Instant.now())) {
            String reason = switch (demand.getStatus()) {
                case RESOLVED -> "该求租已成交";
                case CLOSED -> "该求租已关闭";
                case EXPIRED -> "该求租已过期";
                default -> demand.getExpiresAt().isAfter(Instant.now())
                        ? "求租需求不可用" : "该求租已过期";
            };
            throw new BizException(ErrorCode.DEMAND_NOT_ACTIVE, reason);
        }
        return demand;
    }

    /** 可选商品：本人所有、审核通过、启用出租、当前可用（不再限制同品类）。 */
    private Item requireContactItem(long me, Long itemId) {
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        if (!item.getOwnerId().equals(me)) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能选择自己的商品");
        }
        if (item.getReviewStatus() != ReviewStatus.APPROVED) {
            throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品未通过审核");
        }
        if (!Boolean.TRUE.equals(item.getForRent())) {
            throw new BizException(ErrorCode.ITEM_NOT_AVAILABLE, "商品不支持出租");
        }
        if (item.getAvailability() != Availability.AVAILABLE) {
            throw new BizException(ErrorCode.ITEM_OCCUPIED, "商品已被占用或不可租");
        }
        return item;
    }

    private DemandDto.ContactResponse toResponse(DemandContact c) {
        return new DemandDto.ContactResponse(String.valueOf(c.getConversationId()), String.valueOf(c.getId()));
    }

    private String firstImage(long itemId) {
        List<Object[]> rows = attachmentRepository
                .findFileIdsByBusinessTypeAndBusinessIdIn("item_image", List.of(itemId));
        return rows.isEmpty() ? null : String.valueOf(rows.get(0)[1]);
    }
}
