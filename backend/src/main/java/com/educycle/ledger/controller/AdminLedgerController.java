package com.educycle.ledger.controller;

import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import com.educycle.ledger.dto.LedgerDto;
import com.educycle.ledger.service.LedgerExportService;
import com.educycle.ledger.service.LedgerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** 后台台账（07 §2，REVIEWER 或 ADMIN；安全层统一鉴权）。 */
@Validated
@RestController
@RequestMapping("/api/v1/admin/ledger")
public class AdminLedgerController {

    private final LedgerService ledgerService;
    private final LedgerExportService exportService;

    public AdminLedgerController(LedgerService ledgerService, LedgerExportService exportService) {
        this.ledgerService = ledgerService;
        this.exportService = exportService;
    }

    /** 线下款项台账：核对货款/租金/押金/退押金/服务费/调整的真实确认情况。 */
    @GetMapping("/funds")
    public PageResponse<LedgerDto.FundItem> funds(
            @RequestParam("from") LocalDate from,
            @RequestParam("to") LocalDate to,
            @RequestParam(name = "fundType", required = false) String fundType,
            @RequestParam(name = "orderNo", required = false) String orderNo,
            @RequestParam(name = "settlement", required = false) String settlement,
            @RequestParam(name = "confirmed", required = false) Boolean confirmed,
            @Valid PageQuery query) {
        return ledgerService.fundsPage(CurrentUser.require().id(), from, to,
                fundType, orderNo, settlement, confirmed, query);
    }

    /** 服务收支台账：平台服务收入与手工录入成本。 */
    @GetMapping("/service")
    public PageResponse<LedgerDto.ServiceItem> service(
            @RequestParam("from") LocalDate from,
            @RequestParam("to") LocalDate to,
            @RequestParam(name = "direction", required = false) String direction,
            @Valid PageQuery query) {
        return ledgerService.servicePage(CurrentUser.require().id(), from, to, direction, query);
    }

    /** 录入成本（只允许 EXPENSE，须附凭证或说明）。 */
    @PostMapping("/service")
    public ResponseEntity<LedgerDto.ServiceItem> recordExpense(
            @Valid @RequestBody LedgerDto.ExpenseRequest req) {
        LedgerDto.ServiceItem item =
                ledgerService.recordExpense(CurrentUser.require().id(), req);
        return ResponseEntity.status(201).body(item);
    }

    /** CSV 导出：FUNDS | SERVICE | ORDERS；金额各自分列、脱敏、演示标记。 */
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(
            @RequestParam("type") String type,
            @RequestParam("from") LocalDate from,
            @RequestParam("to") LocalDate to,
            @RequestParam(name = "fundType", required = false) String fundType,
            @RequestParam(name = "orderNo", required = false) String orderNo,
            @RequestParam(name = "settlement", required = false) String settlement,
            @RequestParam(name = "confirmed", required = false) Boolean confirmed,
            @RequestParam(name = "orderType", required = false) String orderType,
            @RequestParam(name = "stage", required = false) String stage) {
        LedgerExportService.Export export = exportService.export(
                CurrentUser.require().id(), type, from, to,
                fundType, orderNo, settlement, confirmed, orderType, stage);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv;charset=UTF-8"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + export.filename() + "\"");
        return ResponseEntity.ok().headers(headers).body(export.bytes());
    }
}
