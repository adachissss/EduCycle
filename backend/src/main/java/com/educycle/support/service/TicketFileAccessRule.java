package com.educycle.support.service;

import com.educycle.infrastructure.file.*;
import com.educycle.support.repository.SupportTicketRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
public class TicketFileAccessRule implements FileAccessRule {
    private final FileAttachmentRepository attachments;
    private final SupportTicketRepository tickets;
    public String businessType() { return "support_ticket"; }
    public boolean canRead(long fileId, long userId) {
        return attachments.findBusinessIdsByFileIdAndBusinessType(fileId, businessType()).stream()
            .anyMatch(id -> tickets.findById(id).map(t -> t.getUserId().equals(userId)).orElse(false));
    }
}
