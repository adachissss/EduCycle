package com.educycle.governance.security;

import com.educycle.governance.domain.CaseRecord;
import com.educycle.governance.repository.CaseRecordRepository;
import com.educycle.infrastructure.file.FileAccessRule;
import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 案件证据读权限（06 §2）：文件经 case_evidence 绑定到案件后，
 * 案件发起人、被举报人、关联订单参与者可读；后台账号由 FileService 前置判定放行。
 */
@Component
public class CaseEvidenceFileRule implements FileAccessRule {

    public static final String BUSINESS_TYPE = "case_evidence";

    private final FileAttachmentRepository attachmentRepository;
    private final CaseRecordRepository caseRepository;
    private final TradeOrderRepository orderRepository;

    public CaseEvidenceFileRule(FileAttachmentRepository attachmentRepository,
                                CaseRecordRepository caseRepository,
                                TradeOrderRepository orderRepository) {
        this.attachmentRepository = attachmentRepository;
        this.caseRepository = caseRepository;
        this.orderRepository = orderRepository;
    }

    @Override
    public String businessType() {
        return BUSINESS_TYPE;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean canRead(long fileId, long userId) {
        List<Long> caseIds = attachmentRepository.findBusinessIdsByFileIdAndBusinessType(fileId, BUSINESS_TYPE);
        if (caseIds.isEmpty()) {
            return false;
        }
        for (CaseRecord c : caseRepository.findAllById(caseIds)) {
            if (c.getReporterId() != null && c.getReporterId().equals(userId)) {
                return true;
            }
            if (c.getTargetUserId() != null && c.getTargetUserId().equals(userId)) {
                return true;
            }
            if (c.getOrderId() != null) {
                TradeOrder order = orderRepository.findById(c.getOrderId()).orElse(null);
                if (order != null && order.isParticipant(userId)) {
                    return true;
                }
            }
        }
        return false;
    }
}
