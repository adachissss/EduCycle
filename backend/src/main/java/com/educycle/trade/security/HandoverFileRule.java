package com.educycle.trade.security;

import com.educycle.infrastructure.file.FileAccessRule;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 交接照片/视频读权限（05 §3.5）：文件经 handover_photo / handover_video 绑定到交接单后，
 * 该交接单所属订单的参与者（买家/物主）可读；后台账号由 FileService 前置判定放行。
 */
public class HandoverFileRule implements FileAccessRule {

    private final String type;
    private final FileAttachmentRepository attachmentRepository;
    private final HandoverRecordRepository handoverRepository;
    private final TradeOrderRepository orderRepository;

    public HandoverFileRule(String type, FileAttachmentRepository attachmentRepository,
                            HandoverRecordRepository handoverRepository, TradeOrderRepository orderRepository) {
        this.type = type;
        this.attachmentRepository = attachmentRepository;
        this.handoverRepository = handoverRepository;
        this.orderRepository = orderRepository;
    }

    @Override
    public String businessType() {
        return type;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean canRead(long fileId, long userId) {
        List<Long> handoverIds = attachmentRepository.findBusinessIdsByFileIdAndBusinessType(fileId, type);
        if (handoverIds.isEmpty()) {
            return false;
        }
        List<Long> orderIds = handoverRepository.findOrderIdsByIds(handoverIds);
        for (Long orderId : orderIds) {
            TradeOrder order = orderRepository.findById(orderId).orElse(null);
            if (order != null && order.isParticipant(userId)) {
                return true;
            }
        }
        return false;
    }
}
