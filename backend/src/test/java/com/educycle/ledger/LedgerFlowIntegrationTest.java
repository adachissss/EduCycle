package com.educycle.ledger;

import com.educycle.testing.MySqlTestDatabase;
import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.ledger.service.LedgerService;
import com.educycle.trade.domain.FundConfirmState;
import com.educycle.trade.domain.FundConfirmation;
import com.educycle.trade.domain.FundRecord;
import com.educycle.trade.domain.FundType;
import com.educycle.trade.repository.FundConfirmationRepository;
import com.educycle.trade.repository.FundRecordRepository;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.sql.DriverManager;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage E 验收（07 §4）：手工录入成本（凭证/说明校验）、线下款项台账核对、
 * 服务费结清同事务入账平台收入、CSV 导出（BOM/CRLF/公式转义/脱敏/演示标记）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.captcha.enabled=false",
        "educycle.file.dir=./target/test-files-ledger",
        "educycle.rate-limit.login-per-minute=200",
        "educycle.rate-limit.register-per-hour=200",
        "educycle.rate-limit.verification-per-day=100"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LedgerFlowIntegrationTest {

    static MySQLContainer mysql = MySqlTestDatabase.create();

    static {
        mysql.start();
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        // 平台运营账号固定为 1 号用户（@BeforeAll 中写入）
        registry.add("educycle.platform.service-uid", () -> "1");
    }

    @org.junit.jupiter.api.BeforeAll
    void setupPlatformUser() throws java.sql.SQLException {
        String hash = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("platform12345");
        try (java.sql.Connection conn = DriverManager.getConnection(mysql.getJdbcUrl(),
                mysql.getUsername(), mysql.getPassword());
             var st = conn.createStatement()) {
            try (var rs = st.executeQuery("select id from app_user where username = 'platform_op'")) {
                if (rs.next()) {
                    return;
                }
            }
            st.execute("insert into app_user (id, username, password_hash, nickname, auth_status, role) "
                    + "values (1, 'platform_op', '" + hash + "', '平台运营', 'VERIFIED', 'STUDENT')");
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    FundRecordRepository funds;

    @Autowired
    FundConfirmationRepository confirmations;

    @Autowired
    LedgerService ledger;

    final RestTemplate rest;
    final AtomicInteger studentNo = new AtomicInteger(70000001);

    {
        RestTemplate t = new RestTemplate(new org.springframework.http.client.HttpComponentsClientHttpRequestFactory());
        t.setErrorHandler(new org.springframework.web.client.DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(org.springframework.http.client.ClientHttpResponse response) {
                return false;
            }
        });
        rest = t;
    }

    private String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }

    private static final byte[] TINY_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    record TokenPair(String accessToken, String refreshToken, long userId) {
    }

    // ---------- 基础辅助 ----------

    @SuppressWarnings("unchecked")
    TokenPair login(String username, String password) {
        Map<?, ?> body = rest.postForObject(url("/api/v1/auth/login"),
                Map.of("username", username, "password", password), Map.class);
        assertTrue(body != null, "登录响应为空");
        long uid = userRepository.findByUsername(username).orElseThrow().getId();
        return new TokenPair((String) body.get("accessToken"), (String) body.get("refreshToken"), uid);
    }

    void registerStudent(String username) {
        rest.postForObject(url("/api/v1/auth/register"),
                Map.of("username", username, "password", "password123", "nickname", "u_" + username),
                Map.class);
    }

    TokenPair admin;

    synchronized TokenPair admin() {
        if (admin != null) {
            return admin;
        }
        AppUser u = new AppUser();
        u.setUsername("admin_ledger");
        u.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("admin12345"));
        u.setNickname("管理员");
        u.setRole(Role.ADMIN);
        u.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(u);
        admin = login("admin_ledger", "admin12345");
        return admin;
    }

    TokenPair verifiedStudent(String username) {
        registerStudent(username);
        TokenPair t = login(username, "password123");
        String proof = uploadPng(t.accessToken(), "proof_" + username + ".png", "verification_proof");
        postJson("/api/v1/verifications",
                Map.of("fullName", "同学" + username, "studentNo", String.valueOf(studentNo.getAndIncrement()),
                        "proofFileId", Long.valueOf(proof)),
                t.accessToken());
        Map<String, Object> pending = getJson("/api/v1/admin/verifications", admin().accessToken());
        String verificationId = null;
        for (Object o : (List<?>) pending.get("items")) {
            Map<?, ?> item = (Map<?, ?>) o;
            if (username.equals(item.get("username"))) {
                verificationId = String.valueOf(item.get("id"));
            }
        }
        assertTrue(verificationId != null, "未找到 " + username + " 的待审认证");
        rest.exchange(url("/api/v1/admin/verifications/" + verificationId + "/approve"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(admin().accessToken())), String.class);
        return t;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> postJson(String path, Object body, String token) {
        return rest.postForObject(url(path), new HttpEntity<>(body, jsonHeaders(token)), Map.class);
    }

    int postStatus(String path, Object body, String token) {
        return rest.exchange(url(path), HttpMethod.POST,
                new HttpEntity<>(body, jsonHeaders(token)), Map.class).getStatusCode().value();
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> getJson(String path, String token) {
        HttpHeaders headers = token == null ? new HttpHeaders() : jsonHeaders(token);
        return rest.exchange(url(path), HttpMethod.GET, new HttpEntity<>(headers), Map.class).getBody();
    }

    private HttpHeaders jsonHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    @SuppressWarnings("unchecked")
    String uploadPng(String token, String filename, String purpose) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", new ByteArrayResource(TINY_PNG) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        builder.part("purpose", purpose);
        ResponseEntity<Map> up = rest.exchange(url("/api/v1/files"),
                HttpMethod.POST, new HttpEntity<>(builder.build(), headers), Map.class);
        assertTrue(up.getStatusCode().is2xxSuccessful(), "上传失败 status=" + up.getStatusCode());
        return String.valueOf(((Map<?, ?>) up.getBody()).get("fileId"));
    }

    // ---------- 商品/订单辅助 ----------

    @SuppressWarnings("unchecked")
    Map<String, Object> basePublish(long categoryId, String title, boolean forSale) {
        Map<String, Object> m = new HashMap<>();
        m.put("categoryId", categoryId);
        m.put("title", title);
        m.put("conditionGrade", "LIKE_NEW");
        m.put("forSale", forSale);
        if (forSale) {
            m.put("salePriceCents", 10000L);
        }
        m.put("forRent", !forSale);
        m.put("attrs", Map.of("title", "测试书名" + title));
        m.put("submit", true);
        return m;
    }

    long categoryCodeId(String code, String token) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> categories =
                rest.exchange(url("/api/v1/categories"), HttpMethod.GET,
                        new HttpEntity<>(jsonHeaders(token)), List.class).getBody();
        for (Map<String, Object> m : categories) {
            if (code.equals(m.get("code"))) {
                return Long.parseLong(String.valueOf(m.get("id")));
            }
        }
        throw new IllegalStateException("品类不存在: " + code);
    }

    String publishItem(TokenPair seller, String title, boolean rental, long dailyRent, long deposit,
                       long serviceFee) {
        long categoryId = categoryCodeId("TEXTBOOK", seller.accessToken());
        Map<String, Object> body = basePublish(categoryId, title, !rental);
        if (rental) {
            body.put("forSale", false);
            body.put("forRent", true);
            body.put("dailyRentCents", dailyRent);
            body.put("depositCents", deposit);
            body.put("minRentDays", 1);
            body.put("maxRentDays", 30);
            if (serviceFee > 0) {
                body.put("serviceFeeCents", serviceFee);
                body.put("serviceFeeNote", "清洁服务费");
            }
        }
        int status = postStatus("/api/v1/items", body, seller.accessToken());
        assertEquals(201, status, "发布失败: " + title);
        Map<String, Object> mine = getJson("/api/v1/items/mine", seller.accessToken());
        for (Object o : (List<?>) mine.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (title.equals(m.get("title"))) {
                String id = String.valueOf(m.get("id"));
                rest.exchange(url("/api/v1/admin/items/" + id + "/approve"), HttpMethod.POST,
                        new HttpEntity<>(jsonHeaders(admin().accessToken())), String.class);
                return id;
            }
        }
        throw new IllegalStateException("未找到已发布商品 " + title);
    }

    long meetingPlaceId(TokenPair user) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> places =
                rest.exchange(url("/api/v1/meeting-places"), HttpMethod.GET,
                        new HttpEntity<>(jsonHeaders(user.accessToken())), List.class).getBody();
        return Long.parseLong(String.valueOf(places.get(0).get("id")));
    }

    /** 经当前会话约定 API 下单；发起人已确认，另一方必须确认相同修订号。 */
    long acceptedOrder(TokenPair seller, TokenPair buyer, long itemId, String type) {
        Map<String, Object> conversation = postJson("/api/v1/conversations",
                Map.of("kind", "ITEM", "itemId", itemId), buyer.accessToken());
        Map<String, Object> body = new HashMap<>();
        body.put("orderType", type);
        body.put("meetingPlaceId", meetingPlaceId(buyer));
        body.put("meetingTime", Instant.now().plusSeconds(7200).toString());
        body.put("idempotencyKey", "ledger-" + System.nanoTime());
        if ("RENTAL".equals(type)) {
            body.put("rentDays", 3);
            body.put("startDate", LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1).toString());
        }
        Map<String, Object> created = postJson("/api/v1/conversations/" + conversation.get("id") + "/agreements",
                body, seller.accessToken());
        assertEquals("PENDING_RESPONSE", created.get("stage"), String.valueOf(created));
        long id = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + id + "/accept",
                Map.of("revision", created.get("agreementRevision")), buyer.accessToken()));
        return id;
    }

    /** 历史线下款项只作为台账输入；当前订单 API 不再创建或确认 fund_record。 */
    FundRecord legacyFund(long orderId, FundType type, long payer, long payee, long amount, String note) {
        FundRecord fund = new FundRecord();
        fund.setOrderId(orderId);
        fund.setFundType(type);
        fund.setPayerId(payer);
        fund.setPayeeId(payee);
        fund.setAmountCents(amount);
        fund.setNote(note);
        funds.insert(fund);
        return fund;
    }

    void legacyConfirmation(long fundId, long userId, FundConfirmState state) {
        FundConfirmation row = new FundConfirmation();
        row.setFundId(fundId);
        row.setUserId(userId);
        row.setState(state);
        confirmations.insert(row);
    }

    String orderStage(long orderId) {
        return String.valueOf(getJson("/api/v1/orders/" + orderId, admin().accessToken()).get("stage"));
    }

    @SuppressWarnings("unchecked")
    long handoverId(long orderId, String token, String kind) {
        List<Map<String, Object>> list = rest.exchange(url("/api/v1/orders/" + orderId + "/handovers"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(token)),
                new org.springframework.core.ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody();
        for (Map<String, Object> h : list) {
            if (kind.equals(h.get("kind"))) {
                return Long.parseLong(String.valueOf(h.get("id")));
            }
        }
        throw new IllegalStateException("订单 " + orderId + " 无 " + kind + " 交接单");
    }

    /** 走通出售订单到 COMPLETED。 */
    long completeSaleOrder(TokenPair seller, TokenPair buyer) {
        long itemId = Long.parseLong(publishItem(seller, "台账教材" + System.nanoTime() % 100000, false, 0, 0, 0));
        long orderId = acceptedOrder(seller, buyer, itemId, "SALE");
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "SALE");
        ho.put("settlementSummary", Map.of("offlineSettled", true));
        ho.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long handoverId = handoverId(orderId, seller.accessToken(), "SALE");
        assertEquals(200, postStatus("/api/v1/handovers/" + handoverId + "/confirm", Map.of(), buyer.accessToken()));
        assertEquals("COMPLETED", orderStage(orderId));
        return orderId;
    }

    String today() {
        return LocalDate.now(ZoneId.of("Asia/Shanghai")).toString();
    }

    // ---------- 用例 ----------

    @Test
    @Order(1)
    void expenseValidation() {
        TokenPair student = verifiedStudent("ledger_provider");
        // 学生无权限
        int status = postStatus("/api/v1/admin/ledger/service",
                Map.of("itemName", "清洁耗材", "amountCents", 800L,
                        "providerId", String.valueOf(student.userId()),
                        "payeeId", "1", "note", "x"),
                student.accessToken());
        assertEquals(403, status);
        // 无凭证且无说明
        int noEvidence = postStatus("/api/v1/admin/ledger/service",
                Map.of("itemName", "清洁耗材", "amountCents", 800L,
                        "providerId", String.valueOf(student.userId()), "payeeId", "1"),
                admin().accessToken());
        assertEquals(400, noEvidence);
        // 负金额
        status = postStatus("/api/v1/admin/ledger/service",
                Map.of("itemName", "清洁耗材", "amountCents", -1L,
                        "providerId", String.valueOf(student.userId()),
                        "payeeId", "1", "note", "x"),
                admin().accessToken());
        assertEquals(400, status);
        // 提供者不存在
        status = postStatus("/api/v1/admin/ledger/service",
                Map.of("itemName", "清洁耗材", "amountCents", 800L,
                        "providerId", "999999", "payeeId", "1", "note", "x"),
                admin().accessToken());
        assertEquals(404, status);
    }

    @Test
    @Order(2)
    void expenseRecordAndQuery() {
        TokenPair provider = verifiedStudent("ledger_vendor");
        Map<String, Object> created = postJson("/api/v1/admin/ledger/service",
                Map.of("itemName", "清洁耗材", "amountCents", 800L,
                        "providerId", String.valueOf(provider.userId()),
                        "payeeId", "1", "note", "十月清洁耗材采购"),
                admin().accessToken());
        assertEquals("EXPENSE", created.get("direction"));
        assertEquals(800L, ((Number) created.get("amountCents")).longValue());
        assertNotNull(created.get("id"));

        Map<String, Object> page = getJson(
                "/api/v1/admin/ledger/service?from=" + today() + "&to=" + today(), admin().accessToken());
        boolean found = false;
        for (Object o : (List<?>) page.get("items")) {
            Map<?, ?> row = (Map<?, ?>) o;
            if ("清洁耗材".equals(row.get("itemName"))) {
                found = true;
                assertEquals("EXPENSE", row.get("direction"));
                assertEquals("管理员", row.get("confirmedByNickname"));
            }
        }
        assertTrue(found, "服务台账未查录入成本行");

        // 审计留痕
        Map<String, Object> audit = getJson(
                "/api/v1/admin/audit-logs?action=LEDGER_EXPENSE_RECORD&page=0&size=10",
                admin().accessToken());
        assertTrue(audit.get("total") != null && Long.parseLong(String.valueOf(audit.get("total"))) >= 1);
    }

    @Test
    @Order(3)
    void fundsLedgerReflectsConfirmation() {
        TokenPair seller = verifiedStudent("ledger_seller1");
        TokenPair buyer = verifiedStudent("ledger_buyer1");
        long orderId = completeSaleOrder(seller, buyer);
        FundRecord sale = legacyFund(orderId, FundType.SALE_PAYMENT, buyer.userId(), seller.userId(), 10000L, "");
        legacyConfirmation(sale.getId(), buyer.userId(), FundConfirmState.DECLARED);
        legacyConfirmation(sale.getId(), seller.userId(), FundConfirmState.CONFIRMED);

        Map<String, Object> page = getJson(
                "/api/v1/admin/ledger/funds?from=" + today() + "&to=" + today() + "&orderNo="
                        + getJson("/api/v1/orders/" + orderId, admin().accessToken()).get("orderNo"),
                admin().accessToken());
        assertEquals(1, ((Number) page.get("total")).longValue());
        Map<?, ?> row = (Map<?, ?>) ((List<?>) page.get("items")).get(0);
        assertEquals("SALE_PAYMENT", row.get("type"));
        assertEquals(10000L, ((Number) row.get("amountCents")).longValue());
        assertEquals("u_ledger_buyer1", row.get("payerNickname"));
        assertNotNull(row.get("payerDeclaredAt"), "声明时间缺失");
        assertNotNull(row.get("payeeConfirmedAt"), "确认时间缺失");

        // confirmed=true 仅双方已确认
        Map<String, Object> confirmedPage = getJson(
                "/api/v1/admin/ledger/funds?from=" + today() + "&to=" + today() + "&confirmed=true"
                        + "&fundType=SALE_PAYMENT", admin().accessToken());
        assertTrue(((Number) confirmedPage.get("total")).longValue() >= 1);

        // fundType 过滤
        Map<String, Object> rentOnly = getJson(
                "/api/v1/admin/ledger/funds?from=" + today() + "&to=" + today() + "&fundType=RENT",
                admin().accessToken());
        for (Object o : (List<?>) rentOnly.get("items")) {
            assertEquals("RENT", ((Map<?, ?>) o).get("type"));
        }
    }

    @Test
    @Order(4)
    void serviceFeeSettledWritesIncome() {
        TokenPair seller = verifiedStudent("ledger_seller2");
        TokenPair buyer = verifiedStudent("ledger_buyer2");
        TokenPair platform = login("platform_op", "platform12345");
        long itemId = Long.parseLong(publishItem(seller, "台账租赁教材", true, 2000, 20000, 1500));
        long orderId = acceptedOrder(seller, buyer, itemId, "RENTAL");

        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "RENT_OUT");
        ho.put("settlementSummary", Map.of("offlineSettled", true));
        ho.put("checklist", List.of(Map.of("label", "配件齐全", "result", "OK")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long hoId = handoverId(orderId, seller.accessToken(), "RENT_OUT");
        assertEquals(200, postStatus("/api/v1/handovers/" + hoId + "/confirm", Map.of(), buyer.accessToken()));

        assertEquals("RENTING", orderStage(orderId));

        // 归还交接
        Map<String, Object> ret = new HashMap<>();
        ret.put("kind", "RETURN");
        ret.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        ret.put("itemState", "AVAILABLE");
        ret.put("settlementSummary", Map.of("offlineSettled", true, "depositRefundCents", 20000L, "depositDeductionCents", 0L));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ret, seller.accessToken()));
        long retHoId = handoverId(orderId, buyer.accessToken(), "RETURN");
        assertEquals(200, postStatus("/api/v1/handovers/" + retHoId + "/confirm", Map.of(), buyer.accessToken()));

        assertEquals("COMPLETED", orderStage(orderId));

        // 旧款项表仍被台账读取，但当前交接不自动触发入账。直接验证历史服务费的入账与幂等契约。
        FundRecord fee = legacyFund(orderId, FundType.SERVICE_FEE, buyer.userId(), platform.userId(), 1500L, "清洁服务费");
        long feeFund = fee.getId();
        legacyConfirmation(feeFund, buyer.userId(), FundConfirmState.DECLARED);
        ledger.recordServiceFeeOnCompletion(orderId);
        assertTrue(ledgerRowsForFund(feeFund).isEmpty(), "仅付款方声明不应入账");
        legacyConfirmation(feeFund, platform.userId(), FundConfirmState.CONFIRMED);
        ledger.recordServiceFeeOnCompletion(orderId);
        ledger.recordServiceFeeOnCompletion(orderId);

        Map<String, Object> income = getJson(
                "/api/v1/admin/ledger/service?from=" + today() + "&to=" + today() + "&direction=INCOME",
                admin().accessToken());
        boolean found = false;
        for (Object o : (List<?>) income.get("items")) {
            Map<?, ?> row = (Map<?, ?>) o;
            if (String.valueOf(feeFund).equals(String.valueOf(row.get("fundId")))) {
                found = true;
                assertEquals("INCOME", row.get("direction"));
                assertEquals(1500L, ((Number) row.get("amountCents")).longValue());
                assertEquals("平台运营", row.get("payeeNickname"));
                assertEquals("清洁服务费", row.get("itemName"));
            }
        }
        assertTrue(found, "服务费结清未入账平台收入");

        assertEquals(1, ledgerRowsForFund(feeFund).size(), "同一笔历史服务费只能入账一次");
    }

    private List<?> ledgerRowsForFund(long fundId) {
        var page = getJson("/api/v1/admin/ledger/service?from=" + today() + "&to=" + today() + "&direction=INCOME",
                admin().accessToken());
        return ((List<?>) page.get("items")).stream()
                .filter(row -> String.valueOf(fundId).equals(String.valueOf(((Map<?, ?>) row).get("fundId"))))
                .toList();
    }

    @Test
    @Order(5)
    void csvExportRules() {
        // 录入一条含公式字符的成本
        TokenPair provider = verifiedStudent("ledger_vendor2");
        postJson("/api/v1/admin/ledger/service",
                Map.of("itemName", "打印物料", "amountCents", 300L,
                        "providerId", String.valueOf(provider.userId()),
                        "payeeId", "1", "note", "=SUM(A1:A2)"),
                admin().accessToken());

        ResponseEntity<byte[]> resp = rest.exchange(url("/api/v1/admin/ledger/export?type=SERVICE"
                        + "&from=" + today() + "&to=" + today()),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(admin().accessToken())), byte[].class);
        assertEquals(200, resp.getStatusCode().value());
        String disposition = String.valueOf(resp.getHeaders().getFirst("Content-Disposition"));
        assertTrue(disposition.contains("educycle-SERVICE-" + today()), disposition);
        String body = new String(resp.getBody(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(body.startsWith("\uFEFF"), "缺少 BOM");
        assertTrue(body.contains("\r\n"), "缺少 CRLF 换行");
        assertTrue(body.contains("'=SUM(A1:A2)"), "公式注入未转义");
        assertTrue(body.contains("打印物料"), "缺少服务项目行");
        // 脱敏：昵称中间字符置 *
        assertTrue(!body.contains("u_ledger_vendor2"), "昵称未脱敏");

        // ORDERS 导出：演示账号行带演示标记
        TokenPair demoSeller = verifiedStudent("ledger_demo_seller");
        TokenPair buyer = verifiedStudent("ledger_buyer3");
        AppUser demoUser = userRepository.findByUsername("ledger_demo_seller").orElseThrow();
        demoUser.setIsDemo(true);
        userRepository.save(demoUser);
        long orderId = completeSaleOrder(demoSeller, buyer);

        ResponseEntity<byte[]> orders = rest.exchange(url("/api/v1/admin/ledger/export?type=ORDERS"
                        + "&from=" + today() + "&to=" + today()),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(admin().accessToken())), byte[].class);
        String ordersBody = new String(orders.getBody(), java.nio.charset.StandardCharsets.UTF_8);
        String orderNo = String.valueOf(
                getJson("/api/v1/orders/" + orderId, admin().accessToken()).get("orderNo"));
        String line = null;
        for (String l : ordersBody.split("\r\n")) {
            if (l.contains(orderNo)) {
                line = l;
                break;
            }
        }
        assertNotNull(line, "ORDERS 导出缺少订单行: " + orderNo);
        assertTrue(line.endsWith(",yes"), "演示账号行缺少演示标记: " + line);

        // 未知 type
        ResponseEntity<Map> bad = rest.exchange(url("/api/v1/admin/ledger/export?type=FOO"
                        + "&from=" + today() + "&to=" + today()),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(admin().accessToken())), Map.class);
        assertEquals(400, bad.getStatusCode().value());
    }

}
