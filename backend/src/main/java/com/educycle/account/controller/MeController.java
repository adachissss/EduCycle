package com.educycle.account.controller;

import com.educycle.account.dto.MePatchRequest;
import com.educycle.account.dto.MeResponse;
import com.educycle.account.service.UserService;
import com.educycle.infrastructure.web.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 个人资料（02 §2.2）。 */
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final UserService userService;

    public MeController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public MeResponse me() {
        return userService.me(CurrentUser.require().id());
    }

    @PatchMapping
    public void patch(@jakarta.validation.Valid @RequestBody MePatchRequest request) {
        userService.patch(CurrentUser.require().id(), request);
    }
}
