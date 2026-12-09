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
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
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
        var page = feedbacks.findAll(spec(category, keyword, from, to),
                PageRequest.of(query.getPage(), query.getSize(),
                        Sort.by(Sort.Direction.DESC, "createdAt", "id")));
        return PageResponse.of(page.getContent().stream().map(FeedbackServiceImpl::view).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements());
    }

    /** 导出用：按创建时间正序取指定上限，超出由调用方判断。 */
    @Override
    @Transactional(readOnly = true)
    public List<FeedbackView> rows(CurrentUser user, FeedbackCategory category, String keyword,
                                   LocalDate from, LocalDate to, int limit) {
        requireAdmin(user);
        validateWindow(from, to);
        var page = feedbacks.findAll(spec(category, keyword, from, to),
                PageRequest.of(0, limit, Sort.by(Sort.Direction.ASC, "createdAt", "id")));
        return page.getContent().stream().map(FeedbackServiceImpl::view).toList();
    }

    static void validateWindow(LocalDate from, LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "截止日期不能早于开始日期");
        }
    }

    private static Specification<UserFeedback> spec(FeedbackCategory category, String keyword,
                                                    LocalDate from, LocalDate to) {
        String search = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        return (root, cq, cb) -> {
            List<Predicate> filters = new ArrayList<>();
            if (category != null) {
                filters.add(cb.equal(root.get("category"), category));
            }
            if (!search.isEmpty()) {
                String escaped = search.replace("!", "!!").replace("%", "!%").replace("_", "!_");
                filters.add(cb.like(cb.lower(root.get("content")), "%" + escaped + "%", '!'));
            }
            if (from != null) {
                filters.add(cb.greaterThanOrEqualTo(root.get("createdAt"),
                        from.atStartOfDay(ZONE).toInstant()));
            }
            if (to != null) {
                filters.add(cb.lessThan(root.get("createdAt"),
                        to.plusDays(1).atStartOfDay(ZONE).toInstant()));
            }
            return cb.and(filters.toArray(Predicate[]::new));
        };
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
