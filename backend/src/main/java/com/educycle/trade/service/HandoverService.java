package com.educycle.trade.service;

import com.educycle.trade.domain.HandoverRecord;
import com.educycle.trade.dto.HandoverDto;

import java.util.List;

/**
 * 交接单（05 §3.5）：提交即自动确认提交人；对方确认后冻结；
 * 修订（SUPERSEDED）不删除确认行。
 */
public interface HandoverService {

    /** 提交交接单：阶段约束 + 修订规则 + 提交人自动确认。 */
    void submit(long actorId, long orderId, HandoverDto.SubmitRequest req);

    /** 对方确认：双方确认行齐全 → CONFIRMED → 触发完成判定。 */
    void confirm(long actorId, long handoverId);

    /** 各 kind 最新修订（订单详情用）。 */
    List<HandoverRecord> latestPerKind(long orderId);

    /** 交接单列表：该订单全部修订（05 §2）。 */
    List<HandoverDto.ListItem> list(long userId, long orderId);

    /** 交接单详情：含双方确认行与照片/视频（05 §2）。 */
    HandoverDto.DetailItem detail(long userId, long handoverId);

    /**
     * 模板（05 §3.5 / 10 §4.5）：品类交接模板 + 商品固有缺陷/配件 + 最新成功 AI 建议；
     * 无 AI 结果（失败或未生成）时 aiExtraItems/shootHints 为空，只返回固定模板。
     */
    HandoverDto.TemplateResponse template(long userId, long orderId, String kind);
}
