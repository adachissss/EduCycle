package com.educycle.feedback.service;

import com.educycle.feedback.domain.FeedbackCategory;
import com.educycle.infrastructure.web.CurrentUser;

import java.time.LocalDate;

/** 按条件导出匿名反馈。 */
public interface FeedbackExportService {

    record Export(byte[] bytes, String filename) {}

    Export export(CurrentUser admin, FeedbackCategory category, String keyword, LocalDate from, LocalDate to);
}
