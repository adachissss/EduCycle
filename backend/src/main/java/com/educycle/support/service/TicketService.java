package com.educycle.support.service;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.support.domain.TicketCategory;
import com.educycle.support.domain.TicketStatus;
import com.educycle.support.dto.TicketDto.CloseRequest;
import com.educycle.support.dto.TicketDto.CreateRequest;
import com.educycle.support.dto.TicketDto.MessageView;
import com.educycle.support.dto.TicketDto.ReplyRequest;
import com.educycle.support.dto.TicketDto.TicketView;

/** 支持工单的创建、回复、结单及查询。 */
public interface TicketService {

    TicketView create(CurrentUser user, CreateRequest req);

    PageResponse<TicketView> list(CurrentUser user, boolean admin, TicketStatus status, TicketCategory category,
                                  String keyword, PageQuery query);

    TicketView detail(CurrentUser user, long id, boolean admin);

    PageResponse<MessageView> messages(CurrentUser user, long id, boolean admin, PageQuery query);

    TicketView reply(CurrentUser user, long id, boolean admin, ReplyRequest req);

    TicketView close(CurrentUser user, long id, CloseRequest req);
}
