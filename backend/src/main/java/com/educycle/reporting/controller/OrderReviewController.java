package com.educycle.reporting.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.reporting.dto.ReviewDto;
import com.educycle.reporting.service.ReviewService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 订单评价（09 §2.1）。 */
@Validated
@RestController
@RequestMapping("/api/v1/orders")
public class OrderReviewController {

    private final ReviewService reviewService;

    public OrderReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    /** 评价：订单 COMPLETED，参与者，每人每单一次。 */
    @PostMapping("/{id}/reviews")
    public ResponseEntity<ReviewDto.CreateResponse> create(
            @PathVariable("id") long id,
            @Valid @RequestBody ReviewDto.CreateRequest req) {
        return ResponseEntity.status(201)
                .body(reviewService.create(CurrentUser.require().id(), id, req));
    }

    /** 订单评价列表：仅参与者与后台。 */
    @GetMapping("/{id}/reviews")
    public ReviewDto.OrderReviewPage list(
            @PathVariable("id") long id,
            @Valid PageQuery query) {
        return reviewService.orderPage(CurrentUser.require().id(), id, query);
    }
}
