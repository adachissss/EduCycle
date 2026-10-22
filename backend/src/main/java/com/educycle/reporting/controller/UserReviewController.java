package com.educycle.reporting.controller;

import jakarta.validation.Valid;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.reporting.dto.ReviewDto;
import com.educycle.reporting.service.ReviewService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 用户公开评价（09 §2.1）：商品详情页展示物主履约评价，仅 VISIBLE。 */
@Validated
@RestController
@RequestMapping("/api/v1/users")
public class UserReviewController {

    private final ReviewService reviewService;

    public UserReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/{id}/reviews")
    public ReviewDto.PublicReviewPage list(@PathVariable("id") long id, @Valid PageQuery query) {
        return reviewService.publicPage(id, query);
    }
}
