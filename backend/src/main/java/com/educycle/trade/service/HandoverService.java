package com.educycle.trade.service;

import com.educycle.catalog.domain.Category;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.infrastructure.file.FileObject;
import com.educycle.infrastructure.file.FileObjectRepository;
import com.educycle.infrastructure.file.FileService;
import com.educycle.trade.dto.HandoverDto;
import com.educycle.trade.domain.HandoverConfirmation;
import com.educycle.trade.domain.HandoverKind;
import com.educycle.trade.domain.HandoverRecord;
import com.educycle.trade.domain.HandoverStatus;
import com.educycle.trade.domain.OrderStage;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.HandoverConfirmationRepository;
import com.educycle.trade.domain.ChangeStatus;
import com.educycle.trade.domain.ChangeType;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.OrderChangeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 交接单（05 §3.5）：提交即自动确认提交人；对方确认后冻结；
 * 修订（SUPERSEDED）不删除确认行。
 */
@Service
public class HandoverService {

    private final HandoverRecordRepository handoverRepository;
    private final OrderChangeRepository changeRepository;
    private final HandoverConfirmationRepository confirmationRepository;
    private final FileAttachmentRepository attachmentRepository;
    private final FileObjectRepository fileRepository;
    private final FileService fileService;
    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;
    private final TradeOrderService orderService;
    private final TradeCompletionService completionService;
    private final com.educycle.ai.service.AiSuggestionService aiSuggestionService;

    public HandoverService(HandoverRecordRepository handoverRepository,
                           OrderChangeRepository changeRepository,
                           HandoverConfirmationRepository confirmationRepository,
                           FileAttachmentRepository attachmentRepository,
                           FileObjectRepository fileRepository,
                           FileService fileService,
                           ItemRepository itemRepository,
                           CategoryRepository categoryRepository,
                           TradeOrderService orderService,
                           TradeCompletionService completionService,
                           com.educycle.ai.service.AiSuggestionService aiSuggestionService) {
        this.handoverRepository = handoverRepository;
        this.changeRepository = changeRepository;
        this.confirmationRepository = confirmationRepository;
        this.attachmentRepository = attachmentRepository;
        this.fileRepository = fileRepository;
        this.fileService = fileService;
        this.itemRepository = itemRepository;
        this.categoryRepository = categoryRepository;
        this.orderService = orderService;
        this.completionService = completionService;
        this.aiSuggestionService = aiSuggestionService;
    }

    /** 提交交接单：阶段约束 + 修订规则 + 提交人自动确认。 */
    @Transactional
    public void submit(long actorId, long orderId, HandoverDto.SubmitRequest req) {
        TradeOrder order = orderService.requireTrader(orderId, actorId, true);
        HandoverKind kind = parseKind(req.kind());
        requireStageForKind(order, kind);
        if (kind == HandoverKind.RETURN
                && changeRepository.findFirstByOrderIdAndChangeTypeAndStatus(
                        orderId, ChangeType.RETURN_SCHEDULE, ChangeStatus.PENDING).isPresent()) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "请先处理待确认的归还变更");
        }
        boolean isOwner = order.getOwnerId().equals(actorId);
        if (kind == HandoverKind.RETURN && isOwner && !StringUtils.hasText(req.itemState())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "物主提交归还交接需填写商品状态");
        }
        if (req.itemState() != null && !"AVAILABLE".equals(req.itemState()) && !"OFF_SHELF".equals(req.itemState())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "itemState 取值应为 AVAILABLE 或 OFF_SHELF");
        }
        Map<String, Object> settlement = settlementOf(order, kind, req.settlementSummary());

        HandoverRecord latest = handoverRepository.findLatestByOrderAndKind(orderId, kind).orElse(null);
        if (latest != null) {
            if (latest.getStatus() == HandoverStatus.CONFIRMED) {
                throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "交接已确认，不能再次提交");
            }
            boolean otherConfirmed = confirmationRepository.findByHandoverId(latest.getId()).stream()
                    .anyMatch(c -> !c.getUserId().equals(latest.getSubmittedBy()));
            if (otherConfirmed) {
                throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "对方已确认，交接已冻结，不能修订");
            }
            latest.setStatus(HandoverStatus.SUPERSEDED);
            handoverRepository.save(latest);
        }
        int revision = latest == null ? 1 : latest.getRevision() + 1;

        HandoverRecord record = new HandoverRecord();
        record.setOrderId(orderId);
        record.setKind(kind);
        record.setRevision(revision);
        record.setSubmittedBy(actorId);
        record.setChecklist(req.checklist() == null ? new ArrayList<>() : req.checklist());
        record.setFlaws(req.flaws() == null ? "" : req.flaws());
        record.setAccessories(req.accessories() == null ? new ArrayList<>() : req.accessories());
        record.setNote(req.note() == null ? "" : req.note());
        record.setItemState(req.itemState());
        record.setSettlementSummary(settlement);
        record.setStatus(HandoverStatus.SUBMITTED);
        record = handoverRepository.saveAndFlush(record);

        // 照片/视频绑定到交接记录（file_attachment：handover_photo / handover_video）
        int sort = 0;
        if (req.fileIds() != null) {
            for (Long fileId : req.fileIds()) {
                String purpose = filePurpose(fileId, actorId);
                fileService.bind(fileId, purpose, record.getId(), sort++, actorId);
            }
        }
        // 提交人自动确认
        HandoverConfirmation own = new HandoverConfirmation();
        own.setHandoverId(record.getId());
        own.setUserId(actorId);
        confirmationRepository.save(own);

        long eventId = orderService.recordEvent(order, "HANDOVER_SUBMITTED", order.getStage().name(),
                order.getStage().name(), actorId, null,
                Map.of("handoverId", record.getId(), "revision", revision));
        orderService.notify(order, other(order, actorId), "HANDOVER_SUBMITTED",
                "HANDOVER_SUBMITTED:" + eventId, "收到交接单",
                "「" + title(order) + "」的" + kindName(kind) + "交接单已提交，请核对确认。", order.getId());
        completionService.evaluate(orderId);
    }

    /** 对方确认：双方确认行齐全 → CONFIRMED → 触发完成判定。 */
    @Transactional
    public void confirm(long actorId, long handoverId) {
        HandoverRecord record = handoverRepository.findById(handoverId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "交接单不存在"));
        if (record.getStatus() == HandoverStatus.SUPERSEDED) {
            throw new BizException(ErrorCode.HANDOVER_REVISION_CHANGED, "该修订已被新交接单取代");
        }
        TradeOrder order = orderService.requireTrader(record.getOrderId(), actorId, true);
        if (record.getSubmittedBy().equals(actorId)) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "提交人已在提交时自动确认");
        }
        if (confirmationRepository.existsByHandoverIdAndUserId(handoverId, actorId)) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "你已确认过该交接单");
        }
        HandoverConfirmation conf = new HandoverConfirmation();
        conf.setHandoverId(handoverId);
        conf.setUserId(actorId);
        try {
            confirmationRepository.saveAndFlush(conf);
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "你已确认过该交接单");
        }
        long otherId = other(order, actorId);
        if (confirmationRepository.existsByHandoverIdAndUserId(handoverId, otherId)) {
            record.setStatus(HandoverStatus.CONFIRMED);
            handoverRepository.save(record);
            long eventId = orderService.recordEvent(order, "HANDOVER_CONFIRMED", order.getStage().name(),
                    order.getStage().name(), actorId, null,
                    Map.of("handoverId", handoverId, "revision", record.getRevision()));
            orderService.notify(order, record.getSubmittedBy(), "HANDOVER_CONFIRMED",
                    "HANDOVER_CONFIRMED:" + eventId, "交接已确认",
                    "「" + title(order) + "」的" + kindName(record.getKind()) + "交接已双方确认。",
                    record.getOrderId());
        } else {
            orderService.notify(order, otherId, "HANDOVER_PENDING",
                    "HANDOVER_PENDING:" + handoverId, "交接待确认",
                    "「" + title(order) + "」的" + kindName(record.getKind()) + "交接单待你确认。",
                    record.getOrderId());
        }
        completionService.evaluate(record.getOrderId());
    }

    /** 各 kind 最新修订（订单详情用）。 */
    @Transactional(readOnly = true)
    public List<HandoverRecord> latestPerKind(long orderId) {
        return handoverRepository.findLatestPerKind(orderId);
    }

    /** 交接单列表：该订单全部修订（05 §2）。 */
    @Transactional(readOnly = true)
    public List<HandoverDto.ListItem> list(long userId, long orderId) {
        orderService.requireParticipant(orderId, userId, false);
        List<HandoverDto.ListItem> items = new ArrayList<>();
        for (HandoverRecord h : handoverRepository.findByOrderIdAsc(orderId)) {
            List<String> confirmedBy = confirmationRepository.findByHandoverId(h.getId()).stream()
                    .map(c -> String.valueOf(c.getUserId())).toList();
            items.add(new HandoverDto.ListItem(
                    String.valueOf(h.getId()), h.getKind().name(), h.getRevision(),
                    h.getStatus().name(), String.valueOf(h.getSubmittedBy()),
                    h.getItemState(), h.getSettlementSummary(), confirmedBy, h.getCreatedAt()));
        }
        return items;
    }

    /** 交接单详情：含双方确认行与照片/视频（05 §2）。 */
    @Transactional(readOnly = true)
    public HandoverDto.DetailItem detail(long userId, long handoverId) {
        HandoverRecord h = handoverRepository.findById(handoverId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "交接单不存在"));
        orderService.requireParticipant(h.getOrderId(), userId, false);
        List<String> confirmedBy = confirmationRepository.findByHandoverId(handoverId).stream()
                .map(c -> String.valueOf(c.getUserId())).toList();
        List<String> fileIds = attachmentRepository
                .findFileIdsByBusinessTypeAndBusinessIdIn("handover_photo", List.of(handoverId)).stream()
                .map(r -> String.valueOf(r[1])).toList();
        List<String> videoIds = attachmentRepository
                .findFileIdsByBusinessTypeAndBusinessIdIn("handover_video", List.of(handoverId)).stream()
                .map(r -> String.valueOf(r[1])).toList();
        return new HandoverDto.DetailItem(
                String.valueOf(h.getId()), String.valueOf(h.getOrderId()), h.getKind().name(),
                h.getRevision(), h.getStatus().name(), String.valueOf(h.getSubmittedBy()),
                h.getChecklist(), h.getFlaws(), h.getAccessories(), h.getNote(), h.getItemState(),
                h.getSettlementSummary(), confirmedBy, fileIds, videoIds, h.getCreatedAt());
    }

    /**
     * 模板（05 §3.5 / 10 §4.5）：品类交接模板 + 商品固有缺陷/配件 + 最新成功 AI 建议；
     * 无 AI 结果（失败或未生成）时 aiExtraItems/shootHints 为空，只返回固定模板。
     */
    @Transactional(readOnly = true)
    public HandoverDto.TemplateResponse template(long userId, long orderId, String kind) {
        TradeOrder order = orderService.requireParticipant(orderId, userId, false);
        Item item = itemRepository.findById(order.getItemId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        Category category = categoryRepository.findById(item.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));
        List<String> base = category.getHandoverTemplate() == null
                ? new ArrayList<>() : new ArrayList<>(category.getHandoverTemplate());
        List<String> defects = new ArrayList<>(item.getFlaws() == null ? List.of()
                : List.of(item.getFlaws().split(",")));
        List<String> accessories = new ArrayList<>(item.getAccessories());
        com.educycle.ai.dto.AiFlowOutput.HandoverChecklist ai =
                aiSuggestionService.latestHandoverChecklist(item.getId(), kind);
        List<String> aiExtra = ai == null ? List.of() : ai.extraItems();
        List<String> hints = ai == null ? List.of() : ai.shootHints();
        return new HandoverDto.TemplateResponse(base, defects, accessories, aiExtra, hints);
    }

    /** 交接附件：须为本人上传的 handover_photo / handover_video 用途文件（按 file_object.purpose 判定）。 */
    private String filePurpose(Long fileId, long actorId) {
        FileObject obj = fileRepository.findById(fileId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "文件不存在"));
        if (!java.util.Objects.equals(obj.getUploaderId(), actorId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "交接附件须为本人上传的文件");
        }
        if (com.educycle.infrastructure.file.FilePurpose.HANDOVER_VIDEO.name().equals(obj.getPurpose())) {
            return "handover_video";
        }
        if (com.educycle.infrastructure.file.FilePurpose.HANDOVER_PHOTO.name().equals(obj.getPurpose())) {
            return "handover_photo";
        }
        throw new BizException(ErrorCode.VALIDATION_ERROR, "交接附件仅支持图片/视频");
    }

    /**
     * 线下款项处理声明校验（05 §3.5）：SALE/RENT_OUT 必须声明已线下处理；
     * RETURN 且押金 > 0 时，退还+扣除须等于约定押金；0 押金不填押金处理。
     */
    private static Map<String, Object> settlementOf(TradeOrder order, HandoverKind kind, Map<String, Object> raw) {
        Map<String, Object> src = raw == null ? Map.of() : raw;
        if (!Boolean.TRUE.equals(src.get("offlineSettled"))) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "需声明线下款项已处理");
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("offlineSettled", true);
        if (kind == HandoverKind.RETURN && order.getDepositCents() > 0) {
            Long refund = TradeOrderService.asLongOrNull(src.get("depositRefundCents"));
            Long deduction = TradeOrderService.asLongOrNull(src.get("depositDeductionCents"));
            if (refund == null || deduction == null || refund < 0 || deduction < 0) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "押金退还/扣除金额必填且不能为负");
            }
            if (refund + deduction != order.getDepositCents()) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "押金退还与扣除之和须等于约定押金");
            }
            summary.put("depositRefundCents", refund);
            summary.put("depositDeductionCents", deduction);
            String reason = src.get("deductionReason") instanceof String s ? s.trim() : "";
            if (deduction > 0 && reason.isEmpty()) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "押金扣除须填写原因");
            }
            if (!reason.isEmpty()) {
                summary.put("deductionReason", reason);
            }
        }
        return summary;
    }

    private void requireStageForKind(TradeOrder order, HandoverKind kind) {
        if (kind == HandoverKind.SALE) {
            if (order.getOrderType() != com.educycle.trade.domain.OrderType.SALE
                    || order.getStage() != OrderStage.AWAITING_HANDOVER) {
                throw new BizException(ErrorCode.HANDOVER_STAGE_MISMATCH, "当前阶段不能提交出售交接");
            }
        } else if (kind == HandoverKind.RENT_OUT) {
            if (order.getOrderType() != com.educycle.trade.domain.OrderType.RENTAL
                    || order.getStage() != OrderStage.AWAITING_HANDOVER) {
                throw new BizException(ErrorCode.HANDOVER_STAGE_MISMATCH, "当前阶段不能提交租出交接");
            }
        } else {
            if (order.getOrderType() != com.educycle.trade.domain.OrderType.RENTAL
                    || (order.getStage() != OrderStage.RENTING && order.getStage() != OrderStage.AWAITING_RETURN)) {
                throw new BizException(ErrorCode.HANDOVER_STAGE_MISMATCH, "当前阶段不能提交归还交接");
            }
        }
    }

    static HandoverKind parseKind(String s) {
        try {
            return HandoverKind.valueOf(s == null ? "" : s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "kind 取值应为 SALE/RENT_OUT/RETURN");
        }
    }

    private static long other(TradeOrder order, long userId) {
        return order.getBuyerId().equals(userId) ? order.getOwnerId() : order.getBuyerId();
    }

    private static String title(TradeOrder order) {
        Object t = order.getSnapshot().get("item") instanceof Map<?, ?> m ? m.get("title") : null;
        return t == null ? "订单" : t.toString();
    }

    private static String kindName(HandoverKind kind) {
        return switch (kind) {
            case SALE -> "出售";
            case RENT_OUT -> "租出";
            case RETURN -> "归还";
        };
    }
}
