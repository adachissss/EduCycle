package com.educycle.support.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.*;
import com.educycle.infrastructure.error.*;
import com.educycle.infrastructure.file.FileService;
import com.educycle.infrastructure.ratelimit.*;
import com.educycle.infrastructure.web.*;
import com.educycle.support.domain.*;
import com.educycle.support.dto.TicketDto.*;
import com.educycle.support.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

@Service("ticketService") @RequiredArgsConstructor
public class TicketServiceImpl implements TicketService {
    private final SupportTicketRepository tickets;
    private final SupportMessageRepository messages;
    private final AppUserRepository users;
    private final FileService files;
    private final RateLimiter limiter;
    private final UserNotifier notifier;
    private final AuditService audit;
    private final EntityManager entityManager;

    @Override
    @Transactional
    public TicketView create(CurrentUser user, CreateRequest req) {
        // 按提交者串行化创建，保证重复网络请求只创建一份工单。
        entityManager.find(AppUser.class, user.id(), LockModeType.PESSIMISTIC_WRITE);
        var existing = tickets.findByUserIdAndClientRequestId(user.id(), req.clientRequestId());
        if (existing.isPresent()) return view(existing.get());
        String pagePath = req.pagePath() == null ? null : req.pagePath().trim();
        if (pagePath != null && !pagePath.isEmpty()
                && (!pagePath.startsWith("/") || pagePath.startsWith("//")
                    || pagePath.contains("?") || pagePath.contains("#") || pagePath.contains("\\")
                    || pagePath.chars().anyMatch(Character::isISOControl))) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "问题页面请填写站内路径，不包含网址、查询参数或片段");
        }
        limiter.check(RateLimitScenario.TICKET_CREATE, user.id().toString());
        SupportTicket ticket = new SupportTicket();
        ticket.setUserId(user.id());
        ticket.setClientRequestId(req.clientRequestId());
        ticket.setTitle(req.title().trim());
        ticket.setCategory(req.category());
        ticket.setPagePath(pagePath == null || pagePath.isEmpty() ? null : pagePath);
        tickets.saveAndFlush(ticket);
        append(ticket, user, req.content(), req.fileIds(), false, null);
        return view(ticket);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TicketView> list(CurrentUser user, boolean admin, TicketStatus status,
                                        TicketCategory category, String keyword, PageQuery query) {
        if (admin) requireAdmin(user);
        String search = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        var page = tickets.findAll((root, cq, cb) -> {
            List<Predicate> filters = new ArrayList<>();
            if (!admin) filters.add(cb.equal(root.get("userId"), user.id()));
            if (status != null) filters.add(cb.equal(root.get("status"), status));
            if (category != null) filters.add(cb.equal(root.get("category"), category));
            if (!search.isEmpty()) {
                String escaped = search.replace("!", "!!").replace("%", "!%").replace("_", "!_");
                filters.add(cb.like(cb.lower(root.get("title")), "%" + escaped + "%", '!'));
            }
            return cb.and(filters.toArray(Predicate[]::new));
        }, PageRequest.of(query.getPage(), query.getSize(), Sort.by(Sort.Direction.DESC, "updatedAt", "id")));
        return PageResponse.of(page.getContent().stream().map(this::view).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public TicketView detail(CurrentUser user, long id, boolean admin) {
        return view(visible(user, id, admin, false));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MessageView> messages(CurrentUser user, long id, boolean admin, PageQuery query) {
        visible(user, id, admin, false);
        var page = messages.findByTicketIdOrderByIdAsc(id, query.toPageable());
        return PageResponse.of(page.getContent().stream().map(m -> new MessageView(
                m.getId().toString(), m.getAuthorId().toString(), m.isAdminReply(), m.getContent(),
                m.getFileIds().stream().map(String::valueOf).toList(), m.getStatus(), m.getCreatedAt())).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements());
    }

    @Override
    @Transactional
    public TicketView reply(CurrentUser user, long id, boolean admin, ReplyRequest req) {
        SupportTicket ticket = visible(user, id, admin, true);
        checkVersion(ticket, req.version());
        if (ticket.getStatus() == TicketStatus.CLOSED)
            throw new BizException(ErrorCode.CONFLICT, "工单已关闭，如有新问题请提交新工单");
        if (!admin && req.status() != null)
            throw new BizException(ErrorCode.FORBIDDEN, "用户补充不能指定处理状态");
        if (!admin) limiter.check(RateLimitScenario.TICKET_REPLY, user.id().toString());
        TicketStatus next = admin && req.status() != null ? req.status() : ticket.getStatus();
        if (admin && next == TicketStatus.OPEN && ticket.getStatus() != TicketStatus.OPEN)
            throw new BizException(ErrorCode.CONFLICT, "处理中的工单不能退回待处理");
        if (!admin && next == TicketStatus.RESOLVED) next = TicketStatus.IN_PROGRESS;
        TicketStatus changed = next != ticket.getStatus() ? next : null;
        ticket.setStatus(next);
        SupportMessage message = append(ticket, user, req.content(), req.fileIds(), admin, changed);
        if (admin) {
            audit.record(user.id(), "SUPPORT_TICKET_REPLY", "support_ticket", id, null,
                    Map.of("status", next.name(), "messageId", message.getId().toString()));
            notifier.notify(new NotificationEvent(ticket.getUserId(), "TICKET_REPLY", "TICKET:" + message.getId(),
                    "反馈工单有新回复", "工单《" + ticket.getTitle() + "》已更新，请查看管理员回复。", "TICKET", id));
        }
        return view(ticket);
    }

    @Override
    @Transactional
    public TicketView close(CurrentUser user, long id, CloseRequest req) {
        SupportTicket ticket = visible(user, id, false, true);
        checkVersion(ticket, req.version());
        if (ticket.getStatus() == TicketStatus.CLOSED) return view(ticket);
        ticket.setStatus(TicketStatus.CLOSED);
        append(ticket, user, "用户已关闭工单", List.of(), false, TicketStatus.CLOSED);
        return view(ticket);
    }

    private SupportMessage append(SupportTicket ticket, CurrentUser user, String content,
                                  List<Long> fileIds, boolean admin, TicketStatus status) {
        List<Long> ids = fileIds == null ? List.of() : fileIds;
        if (new HashSet<>(ids).size() != ids.size())
            throw new BizException(ErrorCode.VALIDATION_ERROR, "截图不能重复");
        for (int i = 0; i < ids.size(); i++) files.bind(ids.get(i), "support_ticket", ticket.getId(), i, user.id());
        SupportMessage message = new SupportMessage();
        message.setTicketId(ticket.getId());
        message.setAuthorId(user.id());
        message.setAdminReply(admin);
        message.setContent(content.trim());
        message.setFileIds(new ArrayList<>(ids));
        message.setStatus(status);
        messages.saveAndFlush(message);
        ticket.setVersion(ticket.getVersion() + 1);
        ticket.setMessageCount(ticket.getMessageCount() + 1);
        ticket.setUpdatedAt(Instant.now());
        return message;
    }

    private SupportTicket visible(CurrentUser user, long id, boolean admin, boolean lock) {
        if (admin) requireAdmin(user);
        SupportTicket ticket = (lock ? tickets.lockById(id) : tickets.findById(id))
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "工单不存在"));
        if (!admin && !Objects.equals(ticket.getUserId(), user.id()))
            throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        return ticket;
    }

    private void requireAdmin(CurrentUser user) {
        if (user.role() != Role.ADMIN) throw new BizException(ErrorCode.FORBIDDEN, "仅管理员可处理反馈工单");
    }

    private void checkVersion(SupportTicket ticket, int version) {
        if (ticket.getVersion() != version)
            throw new BizException(ErrorCode.CONFLICT, "工单已有更新，请刷新后重试");
    }

    private TicketView view(SupportTicket ticket) {
        return new TicketView(ticket.getId().toString(), ticket.getUserId().toString(),
                users.findById(ticket.getUserId()).map(AppUser::getNickname).orElse("用户"), ticket.getCategory(),
                ticket.getTitle(), ticket.getPagePath(), ticket.getStatus(), ticket.getVersion(), ticket.getMessageCount(),
                ticket.getCreatedAt(), ticket.getUpdatedAt());
    }
}
