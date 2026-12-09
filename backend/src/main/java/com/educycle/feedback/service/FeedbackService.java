package com.educycle.feedback.service;

import com.educycle.feedback.domain.FeedbackCategory;
import com.educycle.feedback.dto.FeedbackDto.CreateRequest;
import com.educycle.feedback.dto.FeedbackDto.FeedbackView;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;

import java.time.LocalDate;
import java.util.List;

/** 匿名反馈的提交和后台查询。 */
public interface FeedbackService {

    void create(CreateRequest req);

    PageResponse<FeedbackView> list(CurrentUser user, FeedbackCategory category, String keyword, LocalDate from,
                                    LocalDate to, PageQuery query);

    /** 导出用：按创建时间正序取指定上限，超出由调用方判断。 */
    List<FeedbackView> rows(CurrentUser user, FeedbackCategory category, String keyword, LocalDate from,
                            LocalDate to, int limit);
}
