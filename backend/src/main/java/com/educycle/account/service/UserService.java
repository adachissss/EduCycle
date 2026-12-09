package com.educycle.account.service;

import com.educycle.account.dto.MePatchRequest;
import com.educycle.account.dto.MeResponse;

/** 个人资料（02 §2.2 GET/PATCH /me）。 */
public interface UserService {

    MeResponse me(Long userId);

    /** 修改昵称/头像；头像必须是本人上传的 avatar 文件。 */
    void patch(Long userId, MePatchRequest request);
}
