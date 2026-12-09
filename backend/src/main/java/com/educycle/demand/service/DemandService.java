package com.educycle.demand.service;

import com.educycle.demand.dto.DemandDto;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * 求租需求（08 §2.1/§3）：发布/修改/提交/关闭、规则匹配候选商品。
 * 硬条件：同品类、审核通过、启用出租、无有效占用（AVAILABLE）、日租≤预算、
 * 租期在商品 min/maxRentDays 内、必要规格逐项满足（缺失视为不满足）；
 * 软条件（押金超预算）进入 unmet 提示，不拦截。
 */
public interface DemandService {

    PageResponse<DemandDto.ListItem> listPage(Long categoryId, String keyword, PageQuery query);

    /** 公开主页：某发布者的 ACTIVE 求租列表。 */
    PageResponse<DemandDto.ListItem> publicByPublisher(long publisherId, Pageable pageable);

    DemandDto.CreateResponse publish(long me, DemandDto.CreateRequest req);

    PageResponse<DemandDto.DetailResponse> myPage(long me, String statusFilter, PageQuery query);

    DemandDto.DetailResponse detail(long me, long demandId);

    /** 修改：DRAFT 保持 DRAFT；ACTIVE 回到 PENDING 重新审核（内容变化影响匹配）。 */
    DemandDto.CreateResponse patch(long me, long demandId, DemandDto.CreateRequest req);

    /** 提交审核：DRAFT → PENDING，清空驳回原因；重新校验与发布一致。 */
    DemandDto.CreateResponse submit(long me, long demandId);

    /** 关闭需求：PENDING/ACTIVE → CLOSED；resolved=true → RESOLVED（已满足并解决）。 */
    DemandDto.CreateResponse close(long me, long demandId, Boolean resolved);

    DemandDto.MatchResponse matches(long demandId);

    /** 规则匹配候选集（08 §2.1；10 §4.3 AI 求租撮合复用同一结果集，需求须 ACTIVE 且未过期）。 */
    List<DemandDto.MatchCandidate> ruleMatchCandidates(long demandId);
}
