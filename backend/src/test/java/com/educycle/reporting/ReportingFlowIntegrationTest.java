package com.educycle.reporting;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.repository.ItemRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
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
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.DriverManager;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 09 验收（09 §4）：评价规则（未完成不可评/每人每单一次/对象只能是对方/权限）、
 * 公开评价与后台隐藏恢复、概览、漏斗（同批次口径）、
 * 汇总统计（金额口径/演示剔除/评价分布/AI 指标）、单件资产周转。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.captcha.enabled=false",
        "educycle.file.dir=./target/test-files-reporting",
        "spring.jpa.hibernate.ddl-auto=validate",
        "educycle.rate-limit.login-per-minute=200",
        "educycle.rate-limit.register-per-hour=200",
        "educycle.rate-limit.verification-per-day=100"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ReportingFlowIntegrationTest {

    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18")
            .withDatabaseName("educycle")
            .withUsername("educycle")
            .withPassword("educycle");

    static {
        postgres.start();
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        // 平台运营账号固定为 1 号用户（服务费结清入账的收款人）
        registry.add("educycle.platform.service-uid", () -> "1");
    }

    @LocalServerPort
    int port;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    ItemRepository itemRepository;

    @Autowired
    com.educycle.trade.repository.TradeOrderRepository orderRepository;

    @PersistenceContext
    EntityManager em;

    @Autowired
    org.springframework.transaction.PlatformTransactionManager transactionManager;

    /** 测试线程无活动事务，native 写操作包一层独立事务。 */
    void inTx(Runnable action) {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(s -> action.run());
    }

    final RestTemplate rest;
    final AtomicInteger studentNo = new AtomicInteger(90000001);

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

    @org.junit.jupiter.api.BeforeAll
    void setupPlatformUser() throws java.sql.SQLException {
        String hash = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("platform12345");
        try (java.sql.Connection conn = DriverManager.getConnection(postgres.getJdbcUrl(),
                postgres.getUsername(), postgres.getPassword());
             var st = conn.createStatement()) {
            try (var rs = st.executeQuery("select id from app_user where username = 'platform_op'")) {
                if (rs.next()) {
                    return;
                }
            }
            st.execute("insert into app_user (id, username, password_hash, nickname, auth_status, role) "
                    + "OVERRIDING SYSTEM VALUE "
                    + "values (1, 'platform_op', '" + hash + "', '平台运营', 'VERIFIED', 'STUDENT')");
            st.execute("alter sequence app_user_id_seq restart with 2");
        }
    }

    @SuppressWarnings("unchecked")
    TokenPair login(String username, String password) {
        Map<?, ?> body = rest.postForObject(url("/api/v1/auth/login"),
                Map.of("username", username, "password", password), Map.class);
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
        u.setUsername("admin_report");
        u.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("admin12345"));
        u.setNickname("统计管理员");
        u.setRole(com.educycle.infrastructure.common.Role.ADMIN);
        u.setAuthStatus(com.educycle.infrastructure.common.AuthStatus.VERIFIED);
        userRepository.save(u);
        admin = login("admin_report", "admin12345");
        return admin;
    }

    TokenPair platform() {
        return login("platform_op", "platform12345");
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

    int getStatus(String path, String token) {
        HttpHeaders headers = token == null ? new HttpHeaders() : jsonHeaders(token);
        return rest.exchange(url(path), HttpMethod.GET, new HttpEntity<>(headers), Map.class)
                .getStatusCode().value();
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

    /** 发布并审核通过；sale/rental 双轨可选。返回 itemId。 */
    String publishItem(TokenPair seller, String title, boolean sale, long salePrice,
                       boolean rental, long dailyRent, long deposit, long serviceFee) {
        long categoryId = categoryCodeId("TEXTBOOK", seller.accessToken());
        Map<String, Object> body = new HashMap<>();
        body.put("categoryId", categoryId);
        body.put("title", title);
        body.put("conditionGrade", "LIKE_NEW");
        body.put("forSale", sale);
        if (sale) {
            body.put("salePriceCents", salePrice);
        }
        body.put("forRent", rental);
        if (rental) {
            body.put("dailyRentCents", dailyRent);
            body.put("depositCents", deposit);
            body.put("minRentDays", 1);
            body.put("maxRentDays", 30);
            body.put("serviceFeeCents", serviceFee);
            if (serviceFee > 0) {
                body.put("serviceFeeNote", "归还清洁费");
            }
        }
        body.put("attrs", Map.of("title", "测试书名" + title));
        body.put("submit", true);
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

    /** 发布但不审核（PENDING）。 */
    void publishItemPending(TokenPair seller, String title) {
        long categoryId = categoryCodeId("TEXTBOOK", seller.accessToken());
        Map<String, Object> body = new HashMap<>();
        body.put("categoryId", categoryId);
        body.put("title", title);
        body.put("conditionGrade", "GOOD");
        body.put("forSale", true);
        body.put("salePriceCents", 2000L);
        body.put("forRent", false);
        body.put("attrs", Map.of("title", "待审教材"));
        body.put("submit", true);
        assertEquals(201, postStatus("/api/v1/items", body, seller.accessToken()));
    }

    /** 从订单详情取指定类型最新 PENDING 变更的 id。 */
    long changeIdOf(long orderId) {
        Map<String, Object> detail = orderById(orderId);
        for (Object o : (List<?>) detail.get("changes")) {
            Map<?, ?> c = (Map<?, ?>) o;
            if ("PENDING".equals(c.get("status"))) {
                return Long.parseLong(String.valueOf(c.get("id")));
            }
        }
        throw new IllegalStateException("未找到 PENDING 变更: " + orderId);
    }

    long meetingPlaceId(TokenPair user) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> places =
                rest.exchange(url("/api/v1/meeting-places"), HttpMethod.GET,
                        new HttpEntity<>(jsonHeaders(user.accessToken())), List.class).getBody();
        return Long.parseLong(String.valueOf(places.get(0).get("id")));
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> quote(String token, long itemId, String orderType, LocalDate startDate,
                              Integer rentDays, long meetingPlaceId) {
        Map<String, Object> body = new HashMap<>();
        body.put("itemId", itemId);
        body.put("orderType", orderType);
        if (startDate != null) {
            body.put("startDate", startDate);
        }
        if (rentDays != null) {
            body.put("rentDays", rentDays);
        }
        body.put("meetingPlaceId", meetingPlaceId);
        return postJson("/api/v1/orders/quote", body, token);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> createOrder(String token, long itemId, String orderType, LocalDate startDate,
                                    Integer rentDays, long meetingPlaceId, String idempotencyKey,
                                    Long dueAtHandover, Long dueAtReturn, Long deposit) {
        Map<String, Object> body = new HashMap<>();
        body.put("itemId", itemId);
        body.put("orderType", orderType);
        if (startDate != null) {
            body.put("startDate", startDate);
        }
        if (rentDays != null) {
            body.put("rentDays", rentDays);
        }
        body.put("meetingPlaceId", meetingPlaceId);
        body.put("idempotencyKey", idempotencyKey);
        Map<String, Object> totals = new HashMap<>();
        if (dueAtHandover != null) {
            totals.put("dueAtHandoverCents", dueAtHandover);
        }
        if (dueAtReturn != null) {
            totals.put("dueAtReturnCents", dueAtReturn);
        }
        if (deposit != null) {
            totals.put("depositCents", deposit);
        }
        body.put("expectedTotals", totals);
        return postJson("/api/v1/orders", body, token);
    }

    String orderStage(long orderId) {
        return orderRepository.findById(orderId).map(o -> o.getStage().name()).orElse("MISSING");
    }

    long fundIdByType(long orderId, String type) {
        Map<String, Object> detail = getJson("/api/v1/orders/" + orderId, admin().accessToken());
        for (Object o : (List<?>) detail.get("funds")) {
            Map<?, ?> f = (Map<?, ?>) o;
            if (type.equals(f.get("type"))) {
                return Long.parseLong(String.valueOf(f.get("id")));
            }
        }
        throw new IllegalStateException("订单 " + orderId + " 无 " + type + " 款项");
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

    /** 完成出售订单：接受 → 交接双方确认 → 货款声明+确认 → COMPLETED。 */
    long completeSaleOrder(TokenPair seller, TokenPair buyer, long itemId, String idemKey) {
        long place = meetingPlaceId(buyer);
        Map<String, Object> q = quote(buyer.accessToken(), itemId, "SALE", null, null, place);
        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "SALE", null, null, place,
                idemKey, ((Number) q.get("dueAtHandoverCents")).longValue(), null, null);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "SALE");
        ho.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long handoverId = handoverId(orderId, seller.accessToken(), "SALE");
        assertEquals(200, postStatus("/api/v1/handovers/" + handoverId + "/confirm", Map.of(), buyer.accessToken()));
        long fundId = fundIdByType(orderId, "SALE_PAYMENT");
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/declare", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/confirm", Map.of(), seller.accessToken()));
        assertCompleted(orderId);
        return orderId;
    }

    void assertCompleted(long orderId) {
        Map<String, Object> detail = getJson("/api/v1/orders/" + orderId, admin().accessToken());
        assertEquals("COMPLETED", detail.get("stage"));
    }

    /** 完成租赁订单（0 押金、无服务费）：接受 → 租出交接+租金结清 → 归还交接 → COMPLETED。 */
    long completeRentalOrder(TokenPair seller, TokenPair buyer, long itemId, String idemKey, int rentDays) {
        long place = meetingPlaceId(buyer);
        LocalDate start = LocalDate.now().plusDays(1);
        Map<String, Object> q = quote(buyer.accessToken(), itemId, "RENTAL", start, rentDays, place);
        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "RENTAL", start, rentDays, place,
                idemKey, ((Number) q.get("dueAtHandoverCents")).longValue(),
                ((Number) q.get("dueAtReturnCents")).longValue(), null);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "RENT_OUT");
        ho.put("checklist", List.of(Map.of("label", "配件齐全", "result", "OK")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long rentOutId = handoverId(orderId, seller.accessToken(), "RENT_OUT");
        assertEquals(200, postStatus("/api/v1/handovers/" + rentOutId + "/confirm", Map.of(), buyer.accessToken()));
        long rentFund = fundIdByType(orderId, "RENT");
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/declare", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/confirm", Map.of(), seller.accessToken()));
        assertEquals("RENTING", orderStage(orderId));
        Map<String, Object> ret = new HashMap<>();
        ret.put("kind", "RETURN");
        ret.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        ret.put("itemState", "AVAILABLE");
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ret, seller.accessToken()));
        long retId = handoverId(orderId, buyer.accessToken(), "RETURN");
        assertEquals(200, postStatus("/api/v1/handovers/" + retId + "/confirm", Map.of(), buyer.accessToken()));
        assertCompleted(orderId);
        return orderId;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> orderById(long orderId) {
        return getJson("/api/v1/orders/" + orderId, admin().accessToken());
    }

    /** 付款方声明 + 收款方确认，结清指定类型款项。 */
    void settleFund(long orderId, String type, TokenPair payer, TokenPair payee) {
        long fundId = fundIdByType(orderId, type);
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/declare", Map.of(), payer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/confirm", Map.of(), payee.accessToken()));
    }

    // ---------- 用例 ----------

    @Test
    @Order(1)
    void reviewRules() {
        TokenPair s1 = verifiedStudent("r_seller1");
        TokenPair b1 = verifiedStudent("r_buyer1");
        TokenPair stranger = verifiedStudent("r_stranger");
        long itemId1 = Long.parseLong(publishItem(s1, "评价教材甲", true, 10000, false, 0, 0, 0));
        long itemId2 = Long.parseLong(publishItem(s1, "评价教材乙", true, 3000, false, 0, 0, 0));
        long place = meetingPlaceId(b1);

        Map<String, Object> q1 = quote(b1.accessToken(), itemId1, "SALE", null, null, place);
        Map<String, Object> o1 = createOrder(b1.accessToken(), itemId1, "SALE", null, null, place,
                "rep-o1", ((Number) q1.get("dueAtHandoverCents")).longValue(), null, null);
        long orderId1 = Long.parseLong(String.valueOf(o1.get("id")));
        Map<String, Object> q2 = quote(b1.accessToken(), itemId2, "SALE", null, null, place);
        Map<String, Object> o2 = createOrder(b1.accessToken(), itemId2, "SALE", null, null, place,
                "rep-o2", ((Number) q2.get("dueAtHandoverCents")).longValue(), null, null);
        long orderId2 = Long.parseLong(String.valueOf(o2.get("id")));
        o2Pending = orderId2;
        o1Completed = orderId1;
        s1UserId = s1.userId();
        b1UserId = b1.userId();
        b1Token = b1;

        // 未完成订单不能评价
        assertEquals(409, postStatus("/api/v1/orders/" + orderId2 + "/reviews",
                Map.of("score", 5, "content", "太早了"), b1.accessToken()));

        // 完成订单一（出售）
        long place2 = meetingPlaceId(b1);
        assertEquals(200, postStatus("/api/v1/orders/" + orderId1 + "/accept", Map.of(), s1.accessToken()));
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "SALE");
        ho.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId1 + "/handovers", ho, s1.accessToken()));
        long handoverId = handoverId(orderId1, s1.accessToken(), "SALE");
        assertEquals(200, postStatus("/api/v1/handovers/" + handoverId + "/confirm", Map.of(), b1.accessToken()));
        long fundId = fundIdByType(orderId1, "SALE_PAYMENT");
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/declare", Map.of(), b1.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/confirm", Map.of(), s1.accessToken()));
        assertEquals("COMPLETED", orderStage(orderId1));

        // 评价校验
        assertEquals(201, postStatus("/api/v1/orders/" + orderId1 + "/reviews",
                Map.of("score", 5, "content", "卖家很靠谱"), b1.accessToken()));
        assertEquals(409, postStatus("/api/v1/orders/" + orderId1 + "/reviews",
                Map.of("score", 5, "content", "再评一次"), b1.accessToken()));
        assertEquals(400, postStatus("/api/v1/orders/" + orderId1 + "/reviews",
                Map.of("score", 6), b1.accessToken()));
        StringBuilder longContent = new StringBuilder();
        for (int i = 0; i < 201; i++) {
            longContent.append("长");
        }
        assertEquals(400, postStatus("/api/v1/orders/" + orderId1 + "/reviews",
                Map.of("score", 5, "content", longContent.toString()), b1.accessToken()));
        // 非参与者不能评价
        assertEquals(403, postStatus("/api/v1/orders/" + orderId1 + "/reviews",
                Map.of("score", 5), stranger.accessToken()));
        // 对方评价
        assertEquals(201, postStatus("/api/v1/orders/" + orderId1 + "/reviews",
                Map.of("score", 4, "content", "买家守时"), s1.accessToken()));

        // 列表权限：参与者与后台可见，无关用户 404
        Map<String, Object> list = getJson("/api/v1/orders/" + orderId1 + "/reviews", b1.accessToken());
        assertEquals(2, ((List<?>) list.get("items")).size());
        assertEquals(404, getStatus("/api/v1/orders/" + orderId1 + "/reviews", stranger.accessToken()));
        Map<String, Object> adminList = getJson("/api/v1/orders/" + orderId1 + "/reviews", admin().accessToken());
        assertEquals(2, ((List<?>) adminList.get("items")).size());
    }

    @Test
    @Order(2)
    void publicReviewsAndAdminGovernance() {
        // 公开评价：仅 VISIBLE，含 orderType
        Map<String, Object> sellerReviews = getJson("/api/v1/users/" + s1UserId + "/reviews",
                admin().accessToken());
        assertEquals(1, ((Number) sellerReviews.get("count")).longValue());
        assertEquals(5.0, ((Number) sellerReviews.get("avgScore")).doubleValue(), 1e-9);
        assertEquals(1, ((List<?>) sellerReviews.get("items")).size());
        Map<?, ?> first = (Map<?, ?>) ((List<?>) sellerReviews.get("items")).get(0);
        assertEquals(5, ((Number) first.get("score")).intValue());
        assertEquals("SALE", first.get("orderType"));

        Map<String, Object> buyerReviews = getJson("/api/v1/users/" + b1UserId + "/reviews",
                admin().accessToken());
        assertEquals(1, ((Number) buyerReviews.get("count")).longValue());
        assertEquals(4.0, ((Number) buyerReviews.get("avgScore")).doubleValue(), 1e-9);

        assertEquals(404, getStatus("/api/v1/users/999999/reviews", admin().accessToken()));

        // 后台列表 + 隐藏/恢复 + 审计
        Map<String, Object> adminReviews = getJson("/api/v1/admin/reviews", admin().accessToken());
        assertEquals(2, ((Number) adminReviews.get("total")).longValue());
        // 隐藏前：订单参与者可见全部评价
        Map<String, Object> b1ReviewsBefore = getJson(
                "/api/v1/orders/" + o1Completed + "/reviews", b1Token.accessToken());
        assertEquals(2, ((List<?>) b1ReviewsBefore.get("items")).size());
        // 5 分评价为 b1→s1 那条（本类中唯一 5 分）
        String fiveId = null;
        for (Object o : (List<?>) adminReviews.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (Integer.valueOf(5).equals(((Number) m.get("score")).intValue())) {
                fiveId = String.valueOf(m.get("id"));
            }
        }
        assertNotNull(fiveId);
        assertEquals(200, postStatus("/api/v1/admin/reviews/" + fiveId + "/hide",
                Map.of("reason", "措辞不当"), admin().accessToken()));
        assertEquals(0, ((Number) getJson("/api/v1/users/" + s1UserId + "/reviews", admin().accessToken())
                .get("count")).longValue());
        // 隐藏后学生端不可见：订单参与者只剩 VISIBLE 的一条，后台仍可见
        Map<String, Object> b1AfterHide = getJson(
                "/api/v1/orders/" + o1Completed + "/reviews", b1Token.accessToken());
        assertEquals(1, ((List<?>) b1AfterHide.get("items")).size());
        assertEquals(2, ((Number) getJson("/api/v1/admin/reviews", admin().accessToken()).get("total")).longValue());
        Map<String, Object> hiddenList = getJson("/api/v1/admin/reviews?status=HIDDEN", admin().accessToken());
        assertEquals(1, ((Number) hiddenList.get("total")).longValue());
        // 已隐藏再隐藏 → 冲突
        assertEquals(409, postStatus("/api/v1/admin/reviews/" + fiveId + "/hide",
                Map.of("reason", "again"), admin().accessToken()));
        assertEquals(200, postStatus("/api/v1/admin/reviews/" + fiveId + "/show",
                Map.of(), admin().accessToken()));
        assertEquals(1, ((Number) getJson("/api/v1/users/" + s1UserId + "/reviews", admin().accessToken())
                .get("count")).longValue());
        // 恢复后参与者重新可见
        assertEquals(2, ((List<?>) getJson("/api/v1/orders/" + o1Completed + "/reviews",
                b1Token.accessToken()).get("items")).size());

        // 审计留痕
        Map<String, Object> audits = getJson(
                "/api/v1/admin/audit-logs?action=REVIEW_HIDE&page=0&size=10", admin().accessToken());
        assertTrue(((List<?>) audits.get("items")).stream().anyMatch(
                m -> "REVIEW_HIDE".equals(((Map<?, ?>) m).get("action"))));
    }

    @Test
    @Order(3)
    void overviewAndFunnel() {
        TokenPair s2 = verifiedStudent("r_seller2");
        TokenPair b2 = verifiedStudent("r_buyer2");
        // 双轨商品（出售 5000 + 日租 500），审核通过
        long itemId3 = Long.parseLong(publishItem(s2, "漏斗教材", true, 5000, true, 500, 0, 0));

        // 咨询：买家对商品发送首条有效消息 → 会话计入 consultations
        Map<String, Object> conv = postJson("/api/v1/conversations",
                Map.of("kind", "ITEM", "itemId", String.valueOf(itemId3)), b2.accessToken());
        long convId = Long.parseLong(String.valueOf(conv.get("id")));
        int msgStatus = postStatus("/api/v1/conversations/" + convId + "/messages",
                Map.of("text", "这本书还在吗？", "clientMsgId", "rep-conv-1"), b2.accessToken());
        assertTrue(msgStatus == 201 || msgStatus == 200, "消息发送失败: " + msgStatus);

        // 订单三：留 PENDING（漏斗 ordersCreated 口径）
        long place = meetingPlaceId(b2);
        Map<String, Object> q3 = quote(b2.accessToken(), itemId3, "SALE", null, null, place);
        createOrder(b2.accessToken(), itemId3, "SALE", null, null, place,
                "rep-o3", ((Number) q3.get("dueAtHandoverCents")).longValue(), null, null);

        // 待办数据：待审商品 / 待审认证 / 待审求租
        TokenPair s4 = verifiedStudent("r_seller4");
        publishItemPending(s4, "待审教材");
        TokenPair vUser = loginNewStudent("r_newverify");
        vUserPending = vUser.userId();
        String proof = uploadPng(vUser.accessToken(), "proof_newverify.png", "verification_proof");
        postJson("/api/v1/verifications",
                Map.of("fullName", "新同学", "studentNo", String.valueOf(studentNo.getAndIncrement()),
                        "proofFileId", Long.valueOf(proof)),
                vUser.accessToken());
        TokenPair dUser = verifiedStudent("r_demand1");
        long wearId = categoryCodeId("FORMAL_WEAR", dUser.accessToken());
        Map<String, Object> demand = new HashMap<>();
        demand.put("categoryId", wearId);
        demand.put("title", "概览用求租");
        demand.put("purpose", "面试用");
        demand.put("startDate", LocalDate.now().plusDays(1).toString());
        demand.put("returnDate", LocalDate.now().plusDays(3).toString());
        demand.put("maxDailyRentCents", 1000L);
        demand.put("requiredAttrs", Map.of("size", "M"));
        demand.put("submit", true);
        assertEquals(201, postStatus("/api/v1/demands", demand, dUser.accessToken()));

        // 概览
        Map<String, Object> overview = getJson("/api/v1/admin/overview", admin().accessToken());
        assertTrue(((Number) overview.get("pendingVerifications")).longValue() >= 1);
        assertTrue(((Number) overview.get("pendingItems")).longValue() >= 1);
        assertTrue(((Number) overview.get("pendingDemands")).longValue() >= 1);
        assertTrue(((Number) overview.get("newOrders24h")).longValue() >= 3);
        assertTrue(((Number) overview.get("activeItems")).longValue() >= 1);
        assertTrue(((Number) overview.get("openCases")).longValue() >= 0);
        assertTrue(((Number) overview.get("pendingAppeals")).longValue() >= 0);
        assertTrue(((Number) overview.get("overduePendingOrders")).longValue() >= 0);

        // 漏斗：同一发布批次 + 当前观察截止
        LocalDate today = LocalDate.now(com.educycle.reporting.service.StatsService.ZONE);
        Map<String, Object> funnel = getJson("/api/v1/admin/reports/funnel?from="
                + today.minusDays(3) + "&to=" + today, admin().accessToken());
        assertEquals(4, ((Number) ((Map<?, ?>) funnel.get("batch")).get("itemsInBatch")).longValue());
        assertEquals(4, ((Number) funnel.get("itemsPublished")).longValue());
        assertEquals(3, ((Number) funnel.get("itemsApproved")).longValue());
        assertEquals(1, ((Number) funnel.get("consultations")).longValue());
        assertEquals(3, ((Number) funnel.get("ordersCreated")).longValue());
        assertEquals(1, ((Number) funnel.get("ordersAccepted")).longValue());
        assertEquals(1, ((Number) funnel.get("handoversDone")).longValue());
        Map<?, ?> completed = (Map<?, ?>) funnel.get("completed");
        assertEquals(1L, ((Number) completed.get("sale")).longValue());
        assertEquals(0L, ((Number) completed.get("rental")).longValue());
    }

    @Test
    @Order(4)
    void summaryMetricsAndDemoExclusion() {
        TokenPair s3 = verifiedStudent("r_seller3");
        TokenPair b3 = verifiedStudent("r_buyer3");
        // 租赁商品：2000/天、0 押金、服务费 300（归还时付，结清后计入平台收入）
        long itemId4 = Long.parseLong(publishItem(s3, "汇总租赁教材", false, 0, true, 2000, 0, 300));
        long place = meetingPlaceId(b3);
        LocalDate start = LocalDate.now().plusDays(1);
        Map<String, Object> q = quote(b3.accessToken(), itemId4, "RENTAL", start, 2, place);
        Map<String, Object> created = createOrder(b3.accessToken(), itemId4, "RENTAL", start, 2, place,
                "rep-o4", ((Number) q.get("dueAtHandoverCents")).longValue(),
                ((Number) q.get("dueAtReturnCents")).longValue(), null);
        long orderId4 = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId4 + "/accept", Map.of(), s3.accessToken()));

        // 双方确认调整：+100（租金口径 = 约定租金 + 调整）
        Map<String, Object> change = postJson("/api/v1/orders/changes", Map.of(
                "orderId", String.valueOf(orderId4),
                "changeType", "AMOUNT_ADJUST",
                "proposal", Map.of("fundType", "ADJUSTMENT", "amountCents", 100L,
                        "payerId", String.valueOf(b3.userId()), "payeeId", String.valueOf(s3.userId()),
                        "settlement", "CASH", "note", "迟延取件补偿")),
                b3.accessToken());
        assertFalse(change.containsKey("code"), "变更提议失败: " + change);
        long changeId = changeIdOf(orderId4);
        assertEquals(200, postStatus("/api/v1/orders/changes/" + changeId + "/accept", Map.of(),
                s3.accessToken()));

        // 租出交接 → 结清 AT_HANDOVER（RENT + ADJUSTMENT）→ RENTING
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "RENT_OUT");
        ho.put("checklist", List.of(Map.of("label", "配件齐全", "result", "OK")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId4 + "/handovers", ho, s3.accessToken()));
        long rentOutId = handoverId(orderId4, s3.accessToken(), "RENT_OUT");
        assertEquals(200, postStatus("/api/v1/handovers/" + rentOutId + "/confirm", Map.of(), b3.accessToken()));
        settleFund(orderId4, "RENT", b3, s3);
        settleFund(orderId4, "ADJUSTMENT", b3, s3);
        assertEquals("RENTING", orderStage(orderId4));

        // 归还交接 → 服务费结清（平台入账）→ COMPLETED
        Map<String, Object> ret = new HashMap<>();
        ret.put("kind", "RETURN");
        ret.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        ret.put("itemState", "AVAILABLE");
        assertEquals(200, postStatus("/api/v1/orders/" + orderId4 + "/handovers", ret, s3.accessToken()));
        long retId = handoverId(orderId4, b3.accessToken(), "RETURN");
        assertEquals(200, postStatus("/api/v1/handovers/" + retId + "/confirm", Map.of(), b3.accessToken()));
        settleFund(orderId4, "SERVICE_FEE", b3, platform());
        assertEquals("COMPLETED", orderStage(orderId4));
        o4Completed = orderId4;
        i4ItemId = itemId4;

        // 平台成本：手工录入 500 分
        TokenPair a = admin();
        assertEquals(201, postStatus("/api/v1/admin/ledger/service", Map.of(
                "itemName", "运营物料",
                "amountCents", 500L,
                "providerId", String.valueOf(a.userId()),
                "payeeId", String.valueOf(a.userId()),
                "note", "测试成本"), a.accessToken()));

        // AI 调用指标：SUCCEEDED 1 / FAILED 1 / PENDING 1
        inTx(() -> em.createNativeQuery("insert into ai_task (flow_type, initiator_id, prompt_config_key, "
                        + "model_id, status, duration_ms) values "
                        + "('PUBLISH_ASSIST', :uid, 'publish-assist.md', 'test-model', 'SUCCEEDED', 1000), "
                        + "('DUAL_PRICING', :uid, 'dual-pricing.md', 'test-model', 'FAILED', null), "
                        + "('DEMAND_MATCHING', :uid, 'demand-matching.md', 'test-model', 'PENDING', null)")
                .setParameter("uid", s1UserId).executeUpdate());

        // 汇总（默认剔除演示账号）
        LocalDate today = LocalDate.now(com.educycle.reporting.service.StatsService.ZONE);
        Map<String, Object> summary = getJson("/api/v1/admin/reports/summary?from="
                + today.minusDays(3) + "&to=" + today, admin().accessToken());
        Map<?, ?> orders = (Map<?, ?>) summary.get("orders");
        assertEquals(4, ((Number) orders.get("created")).longValue());
        assertEquals(1, ((Number) orders.get("completedSale")).longValue());
        assertEquals(1, ((Number) orders.get("completedRental")).longValue());
        Map<?, ?> amounts = (Map<?, ?>) summary.get("amounts");
        assertEquals(10000L, ((Number) amounts.get("saleAmountCents")).longValue());
        assertEquals(4100L, ((Number) amounts.get("rentAmountCents")).longValue());
        assertEquals(2050L, ((Number) amounts.get("avgDailyRentCents")).longValue());
        Map<?, ?> cycle = (Map<?, ?>) summary.get("avgCycleHours");
        assertEquals(0L, ((Number) cycle.get("sale")).longValue());
        assertEquals(0L, ((Number) cycle.get("firstRental")).longValue());
        Map<?, ?> platform = (Map<?, ?>) summary.get("platform");
        assertEquals(300L, ((Number) platform.get("serviceIncomeCents")).longValue());
        assertEquals(500L, ((Number) platform.get("serviceCostCents")).longValue());
        assertEquals(-200L, ((Number) platform.get("serviceNetCents")).longValue());
        Map<?, ?> disputes = (Map<?, ?>) summary.get("disputes");
        assertEquals(0L, ((Number) disputes.get("count")).longValue());
        assertEquals(0.0, ((Number) disputes.get("rate")).doubleValue(), 1e-9);
        Map<?, ?> reviews = (Map<?, ?>) summary.get("reviews");
        assertEquals(2L, ((Number) reviews.get("count")).longValue());
        assertEquals(4.5, ((Number) reviews.get("avgScore")).doubleValue(), 1e-9);
        Map<?, ?> dist = (Map<?, ?>) reviews.get("distribution");
        assertEquals(1L, ((Number) dist.get("4")).longValue());
        assertEquals(1L, ((Number) dist.get("5")).longValue());
        Map<?, ?> ai = (Map<?, ?>) summary.get("ai");
        assertEquals(3L, ((Number) ai.get("calls")).longValue());
        assertEquals(0.5, ((Number) ai.get("successRate")).doubleValue(), 1e-9);
        assertEquals(1000L, ((Number) ai.get("avgDurationMs")).longValue());
        assertEquals(0L, ((Number) ai.get("adoptions")).longValue());

        // 演示账号剔除：B1（订单一买方）标记 is_demo
        AppUser b1 = userRepository.findById(b1UserId).orElseThrow();
        b1.setIsDemo(true);
        userRepository.save(b1);
        Map<String, Object> noDemo = getJson("/api/v1/admin/reports/summary?from="
                + today.minusDays(3) + "&to=" + today, admin().accessToken());
        // B1 的订单（订单一、订单二）均被剔除，剩订单三、订单四
        assertEquals(2, ((Number) ((Map<?, ?>) noDemo.get("orders")).get("created")).longValue());
        assertEquals(0, ((Number) ((Map<?, ?>) noDemo.get("orders")).get("completedSale")).longValue());
        assertEquals(0L, ((Number) ((Map<?, ?>) noDemo.get("amounts")).get("saleAmountCents")).longValue());
        assertEquals(4100L, ((Number) ((Map<?, ?>) noDemo.get("amounts")).get("rentAmountCents")).longValue());
        assertEquals(0L, ((Number) ((Map<?, ?>) noDemo.get("reviews")).get("count")).longValue());
        assertNull(((Map<?, ?>) noDemo.get("reviews")).get("avgScore"));
        // 显式 includeDemo=true 恢复计入
        Map<String, Object> withDemo = getJson("/api/v1/admin/reports/summary?from="
                + today.minusDays(3) + "&to=" + today + "&includeDemo=true", admin().accessToken());
        assertEquals(4, ((Number) ((Map<?, ?>) withDemo.get("orders")).get("created")).longValue());
        assertEquals(10000L, ((Number) ((Map<?, ?>) withDemo.get("amounts")).get("saleAmountCents")).longValue());
        assertEquals(2L, ((Number) ((Map<?, ?>) withDemo.get("reviews")).get("count")).longValue());
        b1.setIsDemo(false);
        userRepository.save(b1);
    }

    @Test
    @Order(5)
    void itemLifecycle() {
        TokenPair s4 = verifiedStudent("r_seller5");
        TokenPair b4 = verifiedStudent("r_buyer5");
        // 先租后售商品：1000/天 + 售价 8000
        long itemId5 = Long.parseLong(publishItem(s4, "周转教材", true, 8000, true, 1000, 0, 0));
        long rentalOrderId = completeRentalOrder(s4, b4, itemId5, "rep-o5", 1);
        assertCompleted(rentalOrderId);
        completeSaleOrder(s4, b4, itemId5, "rep-o6");

        Map<String, Object> lifecycle = getJson("/api/v1/admin/reports/item-lifecycle?itemId=" + itemId5,
                admin().accessToken());
        List<?> rentals = (List<?>) lifecycle.get("rentals");
        assertEquals(1, rentals.size());
        Map<?, ?> r = (Map<?, ?>) rentals.get(0);
        assertEquals(1L, ((Number) r.get("rentDays")).longValue());
        assertEquals(1000L, ((Number) r.get("rentCents")).longValue());
        Map<?, ?> sale = (Map<?, ?>) lifecycle.get("sale");
        assertNotNull(sale);
        assertEquals(8000L, ((Number) sale.get("amountCents")).longValue());
        assertEquals(1L, ((Number) lifecycle.get("totalRentDays")).longValue());
        assertEquals(1000L, ((Number) lifecycle.get("totalRentCents")).longValue());
        assertEquals(9000L, ((Number) lifecycle.get("lifecycleTotalCents")).longValue());

        // 仅售商品：lifecycle 仅含货款
        Map<String, Object> saleOnly = getJson("/api/v1/admin/reports/item-lifecycle?itemId=1",
                admin().accessToken());
        assertEquals(0, ((List<?>) saleOnly.get("rentals")).size());
        assertNotNull(saleOnly.get("sale"));
        // 仅租商品（订单四）：无出售
        Map<String, Object> rentOnly = getJson(
                "/api/v1/admin/reports/item-lifecycle?itemId=" + i4ItemId, admin().accessToken());
        assertNull(rentOnly.get("sale"));
        assertEquals(4100L, ((Number) rentOnly.get("totalRentCents")).longValue());
        assertEquals(4100L, ((Number) rentOnly.get("lifecycleTotalCents")).longValue());

        // 商品不存在 → 404
        assertEquals(404, getStatus("/api/v1/admin/reports/item-lifecycle?itemId=999999",
                admin().accessToken()));
    }

    // ---------- 跨用例状态 ----------

    long o2Pending;
    long o1Completed;
    long o4Completed;
    long i4ItemId;
    long s1UserId;
    long b1UserId;
    long vUserPending;
    TokenPair b1Token;

    TokenPair loginNewStudent(String username) {
        registerStudent(username);
        return login(username, "password123");
    }
}
