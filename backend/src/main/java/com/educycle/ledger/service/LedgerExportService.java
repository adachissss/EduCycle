package com.educycle.ledger.service;

import java.time.LocalDate;

/**
 * 台账导出（07 §2.2）：三类 CSV 金额各自分列、默认脱敏、演示标记、
 * 公式注入转义、CRLF 换行、UTF-8 带 BOM、单次上限 10000 行。
 */
public interface LedgerExportService {

    record Export(byte[] bytes, String filename) {
    }

    Export export(long actorId, String type, LocalDate from, LocalDate to,
                  String fundType, String orderNo, String settlement, Boolean confirmed,
                  String orderType, String stage);
}
