package com.educycle.account.controller;

import com.educycle.account.dto.VerificationMeResponse;
import com.educycle.account.dto.VerificationSubmitRequest;
import com.educycle.account.dto.VerificationSubmitResponse;
import com.educycle.account.service.VerificationService;
import com.educycle.infrastructure.web.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 校园认证（学生端，02 §2.3）。 */
@RestController
@RequestMapping("/api/v1/verifications")
public class VerificationController {

    private final VerificationService service;

    public VerificationController(VerificationService service) {
        this.service = service;
    }

    /** 提交认证。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VerificationSubmitResponse submit(@Valid @RequestBody VerificationSubmitRequest request) {
        return service.submit(CurrentUser.require().id(), request);
    }

    /** 我的认证状态。 */
    @GetMapping("/me")
    public VerificationMeResponse me() {
        return service.me(CurrentUser.require().id());
    }
}
