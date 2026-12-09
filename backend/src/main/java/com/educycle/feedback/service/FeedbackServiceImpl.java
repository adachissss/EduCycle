package com.educycle.feedback.service;

import com.educycle.feedback.domain.FeedbackCategory;
import com.educycle.feedback.domain.UserFeedback;
import com.educycle.feedback.dto.FeedbackDto.CreateRequest;
import com.educycle.feedback.dto.FeedbackDto.FeedbackView;
import com.educycle.feedback.repository.UserFeedbackRepository;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

/** 快捷匿名反馈：提交时不读取、不记录任何用户身份，后台仅按内容维度检索。 */
@Service("feedbackService")
@RequiredArgsConstructor
public class FeedbackServiceImpl implements FeedbackService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final UserFeedbackRepository feedbacks;

    @Override
    @Transactional
    public void create(CreateRequest req) {
        UserFeedback feedback = new UserFeedback();
        feedback.setCategory(req.category());
        feedback.setContent(req.content().trim());
        feedbacks.save(feedback);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<FeedbackView> list(CurrentUser user, FeedbackCategory category, String keyword,
                                           LocalDate from, LocalDate to, PageQuery query) {
        requireAdmin(user);
        validateWindow(from, to);
        var filter = filter(category, keyword, from, to);
        var rows = feedbacks.rows(filter, false, (long) query.getPage() * query.getSize(), query.getSize());
        return PageResponse.of(rows.stream().map(FeedbackServiceImpl::view).toList(),
                query.getPage(), query.getSize(), feedbacks.countMatching(filter));
    }

    /** 导出用：按创建时间正序取指定上限，超出由调用方判断。 */
    @Override
    @Transactional(readOnly = true)
    public List<FeedbackView> rows(CurrentUser user, FeedbackCategory category, String keyword,
                                   LocalDate from, LocalDate to, int limit) {
        requireAdmin(user);
        validateWindow(from, to);
        return feedbacks.rows(filter(category, keyword, from, to), true, 0, limit)
                .stream().map(FeedbackServiceImpl::view).toList();
    }

    static void validateWindow(LocalDate from, LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "截止日期不能早于开始日期");
        }
    }

    private static UserFeedbackRepository.Filter filter(FeedbackCategory category, String keyword,
                                                        LocalDate from, LocalDate to) {
        String search = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String pattern = search.isEmpty() ? null
                : "%" + search.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return new UserFeedbackRepository.Filter(category, pattern,
                from == null ? null : from.atStartOfDay(ZONE).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(ZONE).toInstant());
    }

    private static void requireAdmin(CurrentUser user) {
        if (user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅管理员可查看用户反馈");
        }
    }

    private static FeedbackView view(UserFeedback feedback) {
        return new FeedbackView(feedback.getId().toString(), feedback.getCategory(),
                feedback.getContent(), feedback.getCreatedAt());
    }
}
