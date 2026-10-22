package com.educycle.trade.security;

import com.educycle.infrastructure.file.FileAttachmentRepository;
import com.educycle.trade.repository.HandoverRecordRepository;
import com.educycle.trade.repository.TradeOrderRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 交接照片/视频读规则（business_type 分别为 handover_photo / handover_video）。 */
@Configuration
public class HandoverFileRuleConfig {

    public static final String PHOTO = "handover_photo";
    public static final String VIDEO = "handover_video";

    @Bean
    public HandoverFileRule handoverPhotoFileRule(FileAttachmentRepository attachmentRepository,
                                                  HandoverRecordRepository handoverRepository,
                                                  TradeOrderRepository orderRepository) {
        return new HandoverFileRule(PHOTO, attachmentRepository, handoverRepository, orderRepository);
    }

    @Bean
    public HandoverFileRule handoverVideoFileRule(FileAttachmentRepository attachmentRepository,
                                                  HandoverRecordRepository handoverRepository,
                                                  TradeOrderRepository orderRepository) {
        return new HandoverFileRule(VIDEO, attachmentRepository, handoverRepository, orderRepository);
    }
}
