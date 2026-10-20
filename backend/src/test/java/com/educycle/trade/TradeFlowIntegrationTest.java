package com.educycle.trade;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.trade.repository.TradeOrderRepository;
import com.educycle.trade.service.OrderTimeoutTask;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage D 验收（05 §5）：试算与创建（幂等/并发占用/上限）、接受/拒绝/撤回与超时、
 * 交接修订冻结、款项声明/确认/异议、变更、完成流转（SALE→SOLD、RENTAL→归还状态）、
 * 异常关单与后台查询。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.file.dir=./target/test-files-trade",
        "spring.jpa.hibernate.ddl-auto=validate",
        
        "educycle.rate-limit.login-per-minute=200",
        "educycle.rate-limit.register-per-hour=200",
        "educycle.rate-limit.verification-per-day=100"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TradeFlowIntegrationTest {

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
    }

    @LocalServerPort
    int port;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    ItemRepository itemRepository;

    @Autowired
    TradeOrderRepository orderRepository;

    @Autowired
    OrderTimeoutTask orderTimeoutTask;

    final RestTemplate rest;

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
                Map.of("username", username, "password", "password123", "nickname", "u_" + username), Map.class);
    }

    TokenPair admin;

    TokenPair admin() {
        if (admin != null) {
            return admin;
        }
        AppUser u = new AppUser();
        u.setUsername("admin_trade");
        u.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("admin12345"));
        u.setNickname("管理员");
        u.setRole(Role.ADMIN);
        u.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(u);
        admin = login("admin_trade", "admin12345");
        return admin;
    }

    /** 注册并完成校园认证（提交 → 后台审核通过）。 */
    TokenPair verifiedStudent(String username) {
        registerStudent(username);
        TokenPair t = login(username, "password123");
        String proof = uploadPng(t.accessToken(), "proof_" + username + ".png", "verification_proof");
        postJson("/api/v1/verifications",
                Map.of("fullName", "同学" + username, "studentNo", String.valueOf(90000000 + Math.abs(username.hashCode() % 1000000)),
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

    @SuppressWarnings("unchecked")
    Map<String, Object> getJson(String path, String token) {
        HttpHeaders headers = token == null ? new HttpHeaders() : jsonHeaders(token);
        return rest.exchange(url(path), HttpMethod.GET, new HttpEntity<>(headers), Map.class).getBody();
    }

    int postStatus(String path, Object body, String token) {
        return rest.exchange(url(path), HttpMethod.POST,
                new HttpEntity<>(body, jsonHeaders(token)), Map.class).getStatusCode().value();
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> postExpect(String path, Object body, String token, int status) {
        ResponseEntity<Map> resp = rest.exchange(url(path), HttpMethod.POST,
                new HttpEntity<>(body, jsonHeaders(token)), Map.class);
        assertEquals(status, resp.getStatusCode().value(), path + " 期望 " + status);
        return resp.getBody() == null ? Map.of() : resp.getBody();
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

    // ---------- 商品辅助 ----------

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

    void adminApproveItem(String itemId) {
        rest.exchange(url("/api/v1/admin/items/" + itemId + "/approve"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(admin().accessToken())), String.class);
    }

    /** 发布并审核通过；rental=true 时配置日租/押金/租期。返回 itemId。 */
    String publishItem(TokenPair seller, String title, boolean rental, long dailyRent, long deposit) {
        long categoryId = categoryCodeId("TEXTBOOK", seller.accessToken());
        Map<String, Object> body = basePublish(categoryId, title, !rental);
        if (rental) {
            body.put("forSale", false);
            body.put("forRent", true);
            body.put("dailyRentCents", dailyRent);
            body.put("depositCents", deposit);
            body.put("minRentDays", 1);
            body.put("maxRentDays", 30);
        }
        int status = postStatus("/api/v1/items", body, seller.accessToken());
        assertEquals(201, status, "发布失败: " + title);
        Map<String, Object> mine = getJson("/api/v1/items/mine", seller.accessToken());
        for (Object o : (List<?>) mine.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (title.equals(m.get("title"))) {
                String id = String.valueOf(m.get("id"));
                adminApproveItem(id);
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
        assertTrue(places != null && !places.isEmpty(), "面交点未初始化");
        return Long.parseLong(String.valueOf(places.get(0).get("id")));
    }

    // ---------- 订单辅助 ----------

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

    @SuppressWarnings("unchecked")
    Map<String, Object> orderDetail(String token, long orderId) {
        return getJson("/api/v1/orders/" + orderId, token);
    }

    String orderStage(long orderId) {
        return orderRepository.findById(orderId).map(o -> o.getStage().name()).orElse("MISSING");
    }

    String itemAvailability(long itemId) {
        return itemRepository.findById(itemId).map(i -> i.getAvailability().name()).orElse("MISSING");
    }

    long fundIdByType(long orderId, String type) {
        Map<String, Object> detail = orderDetail(admin().accessToken(), orderId);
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
                new ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody();
        for (Map<String, Object> h : list) {
            if (kind.equals(h.get("kind"))) {
                return Long.parseLong(String.valueOf(h.get("id")));
            }
        }
        throw new IllegalStateException("订单 " + orderId + " 无 " + kind + " 交接单");
    }

    // ---------- 用例 ----------

    @Test
    @Order(1)
    void quoteAndCreateSaleOrder() {
        TokenPair seller = verifiedStudent("t_seller1");
        TokenPair buyer = verifiedStudent("t_buyer1");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "交易教材甲", false, 0, 0));

        // 未认证买家不能下单
        registerStudent("t_unverified");
        TokenPair uv = login("t_unverified", "password123");
        Map<String, Object> uvBody = new HashMap<>();
        uvBody.put("itemId", itemId);
        uvBody.put("orderType", "SALE");
        uvBody.put("meetingPlaceId", place);
        uvBody.put("idempotencyKey", "uv-" + System.nanoTime());
        assertEquals(403, postStatus("/api/v1/orders", uvBody, uv.accessToken()));

        Map<String, Object> q = quote(buyer.accessToken(), itemId, "SALE", null, null, place);
        assertEquals(10000L, ((Number) q.get("unitPriceCents")).longValue());
        assertEquals(10000L, ((Number) q.get("dueAtHandoverCents")).longValue());
        assertEquals(0L, ((Number) q.get("dueAtReturnCents")).longValue());

        // 金额不符 → QUOTE_CHANGED
        Map<String, Object> bad = createOrder(buyer.accessToken(), itemId, "SALE", null, null,
                place, "tc-" + System.nanoTime(), 99999L, null, null);
        assertEquals("QUOTE_CHANGED", bad.get("code"));

        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "SALE", null, null,
                place, "sale-key-1", 10000L, null, null);
        long saleOrderId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals("PENDING_RESPONSE", created.get("stage"));
        assertTrue(Boolean.TRUE.equals(created.get("created")));
        assertNotNull(created.get("orderNo"));
        assertEquals("OCCUPIED", itemAvailability(itemId));

        // 幂等：同 key 同内容 → 原订单 created=false
        Map<String, Object> again = createOrder(buyer.accessToken(), itemId, "SALE", null, null,
                place, "sale-key-1", 10000L, null, null);
        assertEquals(saleOrderId, Long.parseLong(String.valueOf(again.get("id"))));
        assertEquals(false, again.get("created"));

        // 列表与详情
        Map<String, Object> bought = getJson("/api/v1/orders?tab=bought", buyer.accessToken());
        boolean listed = false;
        for (Object o : (List<?>) bought.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (String.valueOf(saleOrderId).equals(m.get("id"))) {
                listed = true;
                assertEquals("PENDING_RESPONSE", m.get("stage"));
            }
        }
        assertTrue(listed, "订单列表缺少订单");
        Map<String, Object> detail = orderDetail(buyer.accessToken(), saleOrderId);
        assertEquals("PENDING_RESPONSE", detail.get("stage"));
        assertTrue(((List<?>) detail.get("allowedActions")).contains("withdraw"));
        assertTrue(((List<?>) orderDetail(seller.accessToken(), saleOrderId).get("allowedActions")).contains("accept"));

        // 非参与者不能查看
        TokenPair stranger = verifiedStudent("t_stranger1");
        ResponseEntity<Map> notFound = rest.exchange(url("/api/v1/orders/" + saleOrderId),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(stranger.accessToken())), Map.class);
        assertEquals(404, notFound.getStatusCode().value());
    }

    @Test
    @Order(2)
    void idempotencyDifferentContent() {
        TokenPair seller = verifiedStudent("t_seller2");
        TokenPair buyer = verifiedStudent("t_buyer2");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "交易教材乙", false, 0, 0));
        Map<String, Object> first = createOrder(buyer.accessToken(), itemId, "SALE", null, null,
                place, "dup-key", 10000L, null, null);
        assertNotNull(first.get("id"));
        Map<String, Object> dup = createOrder(buyer.accessToken(), itemId, "SALE", null, null,
                place, "dup-key", 20000L, null, null);
        assertEquals("DUPLICATE_CLIENT_KEY", dup.get("code"));
        // 撤回释放占用
        assertEquals(200, postStatus("/api/v1/orders/" + first.get("id") + "/withdraw", Map.of(), buyer.accessToken()));
        assertEquals("AVAILABLE", itemAvailability(itemId));
    }

    @Test
    @Order(3)
    void saleFullFlowCompletesAndMarksSold() {
        TokenPair seller = verifiedStudent("t_seller1b");
        TokenPair buyer = verifiedStudent("t_buyer1b");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "交易教材丙", false, 0, 0));
        Map<String, Object> q = quote(buyer.accessToken(), itemId, "SALE", null, null, place);
        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "SALE", null, null, place,
                "sale2-" + System.nanoTime(), ((Number) q.get("dueAtHandoverCents")).longValue(), null, null);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));

        // 物主接受
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));
        assertEquals("AWAITING_HANDOVER", orderStage(orderId));

        // 物主提交出售交接（提交人自动确认）
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "SALE");
        ho.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        ho.put("flaws", "书角轻微磨损");
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));

        // 买家确认 → CONFIRMED → AWAITING_SETTLEMENT
        long handoverId = handoverId(orderId, seller.accessToken(), "SALE");
        assertEquals(200, postStatus("/api/v1/handovers/" + handoverId + "/confirm", Map.of(), buyer.accessToken()));
        assertEquals("AWAITING_SETTLEMENT", orderStage(orderId));

        // 货款：买家声明 → 物主确认 → COMPLETED + SOLD
        long fundId = fundIdByType(orderId, "SALE_PAYMENT");
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/declare", Map.of("note", "当面支付"), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/confirm", Map.of(), seller.accessToken()));
        assertEquals("COMPLETED", orderStage(orderId));
        assertEquals("SOLD", itemAvailability(itemId));

        // ORDER 会话对双方可见
        Map<String, Object> convs = getJson("/api/v1/conversations", buyer.accessToken());
        boolean hasOrderConv = false;
        for (Object o : (List<?>) convs.get("items")) {
            Map<?, ?> c = (Map<?, ?>) o;
            Object ref = c.get("order");
            if ("ORDER".equals(c.get("kind")) && ref instanceof Map<?, ?> om
                    && String.valueOf(orderId).equals(String.valueOf(om.get("id")))) {
                hasOrderConv = true;
            }
        }
        assertTrue(hasOrderConv, "ORDER 会话未创建");

        // 已售出商品不能再下单
        TokenPair buyer2 = verifiedStudent("t_buyer1c");
        Map<String, Object> q2 = new HashMap<>(quote(buyer2.accessToken(), itemId, "SALE", null, null, place));
        Map<String, Object> sold = createOrder(buyer2.accessToken(), itemId, "SALE", null, null, place,
                "sold-" + System.nanoTime(), 10000L, null, null);
        assertEquals("ITEM_NOT_AVAILABLE", sold.get("code"));
    }

    @Test
    @Order(4)
    void rejectAndWithdraw() {
        TokenPair seller = verifiedStudent("t_seller3");
        TokenPair buyer = verifiedStudent("t_buyer3");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "交易教材丁", false, 0, 0));
        Map<String, Object> q = quote(buyer.accessToken(), itemId, "SALE", null, null, place);
        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "SALE", null, null, place,
                "rej-" + System.nanoTime(), ((Number) q.get("dueAtHandoverCents")).longValue(), null, null);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        postExpect("/api/v1/orders/" + orderId + "/reject",
                Map.of("reason", "已私下成交"), seller.accessToken(), 200);
        assertEquals("CANCELLED", orderStage(orderId));
        assertEquals("AVAILABLE", itemAvailability(itemId));

        // 撤回
        long itemId2 = Long.parseLong(publishItem(seller, "交易教材戊", false, 0, 0));
        Map<String, Object> q2 = quote(buyer.accessToken(), itemId2, "SALE", null, null, place);
        Map<String, Object> created2 = createOrder(buyer.accessToken(), itemId2, "SALE", null, null, place,
                "wd-" + System.nanoTime(), ((Number) q2.get("dueAtHandoverCents")).longValue(), null, null);
        long orderId2 = Long.parseLong(String.valueOf(created2.get("id")));
        // 买家不能接受
        assertEquals(403, postStatus("/api/v1/orders/" + orderId2 + "/accept", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId2 + "/withdraw", Map.of(), buyer.accessToken()));
        assertEquals("CANCELLED", orderStage(orderId2));
        assertEquals("AVAILABLE", itemAvailability(itemId2));
    }

    @Test
    @Order(5)
    void concurrentOccupancy() throws Exception {
        TokenPair seller = verifiedStudent("t_seller4");
        TokenPair b1 = verifiedStudent("t_buyer4a");
        TokenPair b2 = verifiedStudent("t_buyer4b");
        long place = meetingPlaceId(b1);
        long itemId = Long.parseLong(publishItem(seller, "并发教材", false, 0, 0));
        Map<String, Object> q = quote(b1.accessToken(), itemId, "SALE", null, null, place);
        long due = ((Number) q.get("dueAtHandoverCents")).longValue();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<Map> f1 = pool.submit(() -> createOrder(b1.accessToken(), itemId, "SALE", null, null,
                place, "cc1-" + System.nanoTime(), due, null, null));
        Future<Map> f2 = pool.submit(() -> createOrder(b2.accessToken(), itemId, "SALE", null, null,
                place, "cc2-" + System.nanoTime(), due, null, null));
        pool.shutdown();
        Map m1 = f1.get();
        Map m2 = f2.get();
        boolean created1 = m1.containsKey("id");
        boolean created2 = m2.containsKey("id");
        assertTrue(created1 ^ created2, "并发创建应一成一败: " + m1 + " / " + m2);
        assertEquals("ITEM_OCCUPIED",
                created1 ? m2.get("code") : m1.get("code"));
        assertEquals("OCCUPIED", itemAvailability(itemId));
    }

    @Test
    @Order(6)
    void pendingOrderLimit() {
        TokenPair seller = verifiedStudent("t_seller5");
        TokenPair buyer = verifiedStudent("t_buyer5");
        long place = meetingPlaceId(buyer);
        List<Long> itemIds = new java.util.ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            itemIds.add(Long.parseLong(publishItem(seller, "限额教材" + i, false, 0, 0)));
        }
        for (int i = 0; i < 3; i++) {
            Map<String, Object> q = quote(buyer.accessToken(), itemIds.get(i), "SALE", null, null, place);
            Map<String, Object> c = createOrder(buyer.accessToken(), itemIds.get(i), "SALE", null, null, place,
                    "pl" + i + "-" + System.nanoTime(), ((Number) q.get("dueAtHandoverCents")).longValue(), null, null);
            assertTrue(c.containsKey("id"), "第 " + (i + 1) + " 单应成功: " + c);
        }
        Map<String, Object> q4 = quote(buyer.accessToken(), itemIds.get(3), "SALE", null, null, place);
        Map<String, Object> fourth = createOrder(buyer.accessToken(), itemIds.get(3), "SALE", null, null, place,
                "pl4-" + System.nanoTime(), ((Number) q4.get("dueAtHandoverCents")).longValue(), null, null);
        assertEquals("PENDING_ORDER_LIMIT", fourth.get("code"));
    }

    @Test
    @Order(7)
    void rentalFullFlowWithDeposit() {
        TokenPair seller = verifiedStudent("t_seller6");
        TokenPair buyer = verifiedStudent("t_buyer6");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "租赁教材", true, 2000, 20000));
        LocalDate start = LocalDate.now().plusDays(1);
        Map<String, Object> q = quote(buyer.accessToken(), itemId, "RENTAL", start, 3, place);
        assertEquals(2000L, ((Number) q.get("unitPriceCents")).longValue());
        assertEquals(6000L, ((Number) q.get("baseRentCents")).longValue());
        assertEquals(20000L, ((Number) q.get("depositCents")).longValue());
        assertEquals(26000L, ((Number) q.get("dueAtHandoverCents")).longValue());

        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "RENTAL", start, 3, place,
                "rent-" + System.nanoTime(), 26000L, null, 20000L);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));

        // 租出交接：物主提交 → 买家确认（款项未结清 → 停留 AWAITING_HANDOVER）
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "RENT_OUT");
        ho.put("checklist", List.of(Map.of("label", "配件齐全", "result", "OK")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long handoverId = handoverId(orderId, seller.accessToken(), "RENT_OUT");
        assertEquals(200, postStatus("/api/v1/handovers/" + handoverId + "/confirm", Map.of(), buyer.accessToken()));
        assertEquals("AWAITING_HANDOVER", orderStage(orderId));

        // 租金与押金：买家声明 → 物主确认 → RENTING + RENTING_OUT
        long rentFund = fundIdByType(orderId, "RENT");
        long depositFund = fundIdByType(orderId, "DEPOSIT");
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/declare", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/confirm", Map.of(), seller.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + depositFund + "/declare", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + depositFund + "/confirm", Map.of(), seller.accessToken()));
        assertEquals("RENTING", orderStage(orderId));
        assertEquals("RENTING_OUT", itemAvailability(itemId));

        // 归还交接：物主提交（itemState 必填）→ 买家确认 → AWAITING_SETTLEMENT
        Map<String, Object> ret = new HashMap<>();
        ret.put("kind", "RETURN");
        ret.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        ret.put("itemState", "AVAILABLE");
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ret, seller.accessToken()));
        long retHoId = handoverId(orderId, buyer.accessToken(), "RETURN");
        assertEquals(200, postStatus("/api/v1/handovers/" + retHoId + "/confirm", Map.of(), buyer.accessToken()));
        assertEquals("AWAITING_SETTLEMENT", orderStage(orderId));

        // 押金退还：物主声明 → 买家确认 → 押金等式成立 → COMPLETED + AVAILABLE
        Map<String, Object> dr = new HashMap<>();
        dr.put("fundType", "DEPOSIT_RETURN");
        dr.put("amountCents", 20000L);
        dr.put("payerId", String.valueOf(seller.userId()));
        dr.put("payeeId", String.valueOf(buyer.userId()));
        long drFund = Long.parseLong(String.valueOf(
                postJson("/api/v1/orders/" + orderId + "/funds", dr, seller.accessToken()).get("id")));
        assertEquals(200, postStatus("/api/v1/funds/" + drFund + "/declare", Map.of(), seller.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + drFund + "/confirm", Map.of(), buyer.accessToken()));
        assertEquals("COMPLETED", orderStage(orderId));
        assertEquals("AVAILABLE", itemAvailability(itemId));
    }

    @Test
    @Order(8)
    void handoverRevisionAndFreeze() {
        TokenPair seller = verifiedStudent("t_seller7");
        TokenPair buyer = verifiedStudent("t_buyer7");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "修订教材", true, 1000, 5000));
        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "RENTAL",
                LocalDate.now().plusDays(1), 1, place,
                "rev-" + System.nanoTime(), 6000L, null, 5000L);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));

        // 物主提交 rev1，再提交 rev2 → rev1 SUPERSEDED
        Map<String, Object> ho1 = new HashMap<>();
        ho1.put("kind", "RENT_OUT");
        ho1.put("checklist", List.of());
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho1, seller.accessToken()));
        Map<String, Object> ho2 = new HashMap<>(ho1);
        ho2.put("flaws", "补充：封面有笔记");
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho2, seller.accessToken()));
        List<Map<String, Object>> list = rest.exchange(url("/api/v1/orders/" + orderId + "/handovers"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(seller.accessToken())),
                new ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody();
        long rev1 = 0, rev2 = 0;
        for (Map<String, Object> h : list) {
            if (1 == ((Number) h.get("revision")).intValue()) {
                rev1 = Long.parseLong(String.valueOf(h.get("id")));
                assertEquals("SUPERSEDED", h.get("status"));
            } else {
                rev2 = Long.parseLong(String.valueOf(h.get("id")));
                assertEquals("SUBMITTED", h.get("status"));
            }
        }
        // 买家确认 rev2 → CONFIRMED（冻结）
        assertEquals(200, postStatus("/api/v1/handovers/" + rev2 + "/confirm", Map.of(), buyer.accessToken()));
        // 冻结后修订 → 冲突
        Map<String, Object> ho3 = new HashMap<>(ho1);
        Map<String, Object> c3 = postExpect("/api/v1/orders/" + orderId + "/handovers", ho3, seller.accessToken(), 409);
        assertEquals("ORDER_STATE_CONFLICT", c3.get("code"));
        // 对已取代修订确认 → HANDOVER_REVISION_CHANGED
        Map<String, Object> c1 = postExpect("/api/v1/handovers/" + rev1 + "/confirm", Map.of(), buyer.accessToken(), 409);
        assertEquals("HANDOVER_REVISION_CHANGED", c1.get("code"));
    }

    @Test
    @Order(9)
    void fundDisputePausesCompletion() {
        TokenPair seller = verifiedStudent("t_seller8");
        TokenPair buyer = verifiedStudent("t_buyer8");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "争议教材", true, 1000, 8000));
        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "RENTAL",
                LocalDate.now().plusDays(1), 1, place,
                "dsp-" + System.nanoTime(), 9000L, null, 8000L);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "RENT_OUT");
        ho.put("checklist", List.of());
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long hoId = handoverId(orderId, seller.accessToken(), "RENT_OUT");
        assertEquals(200, postStatus("/api/v1/handovers/" + hoId + "/confirm", Map.of(), buyer.accessToken()));
        long rentFund = fundIdByType(orderId, "RENT");
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/declare", Map.of(), buyer.accessToken()));
        // 买家声明后发起异议 → 确认行清空 + 订单争议标记
        postExpect("/api/v1/funds/" + rentFund + "/dispute",
                Map.of("note", "金额有误"), buyer.accessToken(), 200);
        assertEquals("true", String.valueOf(orderDetail(seller.accessToken(), orderId).get("disputeFlag")));
        // 争议中不能确认
        assertEquals(409, postStatus("/api/v1/funds/" + rentFund + "/confirm", Map.of(), seller.accessToken()));
        // 解决后恢复：重新声明 + 确认
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/resolve", Map.of(), buyer.accessToken()));
        assertEquals("false", String.valueOf(orderDetail(seller.accessToken(), orderId).get("disputeFlag")));
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/declare", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/confirm", Map.of(), seller.accessToken()));
        long depositFund = fundIdByType(orderId, "DEPOSIT");
        assertEquals(200, postStatus("/api/v1/funds/" + depositFund + "/declare", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + depositFund + "/confirm", Map.of(), seller.accessToken()));
        assertEquals("RENTING", orderStage(orderId));
        // 押金结算超额：退还 9000 > 实收 8000
        Map<String, Object> dr = new HashMap<>();
        dr.put("fundType", "DEPOSIT_RETURN");
        dr.put("amountCents", 9000L);
        dr.put("payerId", String.valueOf(seller.userId()));
        dr.put("payeeId", String.valueOf(buyer.userId()));
        Map<String, Object> over = postExpect("/api/v1/orders/" + orderId + "/funds", dr, seller.accessToken(), 409);
        assertEquals("FUND_SETTLEMENT_IMBALANCED", over.get("code"));
    }

    @Test
    @Order(10)
    void changesRescheduleAndCancel() {
        TokenPair seller = verifiedStudent("t_seller9");
        TokenPair buyer = verifiedStudent("t_buyer9");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "变更教材", false, 0, 0));
        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "SALE", null, null, place,
                "chg-" + System.nanoTime(), 10000L, null, null);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));

        // 同类型 PENDING 唯一
        Map<String, Object> rs1 = new HashMap<>();
        rs1.put("orderId", orderId);
        rs1.put("changeType", "RESCHEDULE");
        rs1.put("proposal", Map.of("meetingPlaceId", place,
                "meetingTime", Instant.now().plusSeconds(3600).toString()));
        assertEquals(200, postStatus("/api/v1/orders/changes", rs1, buyer.accessToken()));
        Map<String, Object> rs2 = new HashMap<>(rs1);
        Map<String, Object> c2 = postExpect("/api/v1/orders/changes", rs2, buyer.accessToken(), 409);
        assertEquals("ORDER_STATE_CONFLICT", c2.get("code"));

        // 对方接受 → 改约生效
        Map<String, Object> detail0 = orderDetail(seller.accessToken(), orderId);
        long changeId = 0;
        for (Object o : (List<?>) detail0.get("changes")) {
            changeId = Long.parseLong(String.valueOf(((Map<?, ?>) o).get("id")));
        }
        assertEquals(200, postStatus("/api/v1/orders/changes/" + changeId + "/accept", Map.of(), seller.accessToken()));
        Map<String, Object> detail = orderDetail(seller.accessToken(), orderId);
        assertNotNull(((Map<?, ?>) detail.get("schedule")).get("meetingTime"));

        // 已确认交接后不能取消
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "SALE");
        ho.put("checklist", List.of());
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long hoId = handoverId(orderId, buyer.accessToken(), "SALE");
        assertEquals(200, postStatus("/api/v1/handovers/" + hoId + "/confirm", Map.of(), buyer.accessToken()));
        Map<String, Object> cancel = new HashMap<>();
        cancel.put("orderId", orderId);
        cancel.put("changeType", "CANCEL");
        cancel.put("proposal", Map.of("reason", "卖不掉了"));
        Map<String, Object> cc = postExpect("/api/v1/orders/changes", cancel, buyer.accessToken(), 409);
        assertEquals("ORDER_STATE_CONFLICT", cc.get("code"));

        // 无已确认交接的新订单可正常取消
        TokenPair seller2 = verifiedStudent("t_seller9b");
        long itemId2 = Long.parseLong(publishItem(seller2, "变更教材2", false, 0, 0));
        Map<String, Object> q2 = quote(buyer.accessToken(), itemId2, "SALE", null, null, place);
        Map<String, Object> c3 = createOrder(buyer.accessToken(), itemId2, "SALE", null, null, place,
                "chg2-" + System.nanoTime(), ((Number) q2.get("dueAtHandoverCents")).longValue(), null, null);
        long orderId2 = Long.parseLong(String.valueOf(c3.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId2 + "/accept", Map.of(), seller2.accessToken()));
        Map<String, Object> cancel2 = new HashMap<>();
        cancel2.put("orderId", orderId2);
        cancel2.put("changeType", "CANCEL");
        cancel2.put("proposal", Map.of("reason", "不卖了"));
        assertEquals(200, postStatus("/api/v1/orders/changes", cancel2, buyer.accessToken()));
        Map<String, Object> detail2 = orderDetail(seller2.accessToken(), orderId2);
        long changeId2 = 0;
        for (Object o : (List<?>) detail2.get("changes")) {
            changeId2 = Long.parseLong(String.valueOf(((Map<?, ?>) o).get("id")));
        }
        assertEquals(200, postStatus("/api/v1/orders/changes/" + changeId2 + "/accept", Map.of(), seller2.accessToken()));
        assertEquals("CANCELLED", orderStage(orderId2));
        assertEquals("AVAILABLE", itemAvailability(itemId2));
    }

    @Test
    @Order(11)
    void timeoutAutoCancel() {
        TokenPair seller = verifiedStudent("t_seller10");
        TokenPair buyer = verifiedStudent("t_buyer10");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "超时教材", false, 0, 0));
        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "SALE", null, null, place,
                "to-" + System.nanoTime(), 10000L, null, null);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        // 手动把截止时间拨到过去，跑一次超时扫描
        var order = orderRepository.findById(orderId).orElseThrow();
        order.setResponseDeadlineAt(Instant.now().minusSeconds(60));
        orderRepository.save(order);
        orderTimeoutTask.processExpiredResponses();
        assertEquals("CANCELLED", orderStage(orderId));
        assertEquals("AVAILABLE", itemAvailability(itemId));
    }

    @Test
    @Order(12)
    void adminListDetailAndAbnormalClose() {
        TokenPair seller = verifiedStudent("t_seller11");
        TokenPair buyer = verifiedStudent("t_buyer11");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "异常教材", true, 1000, 3000));
        Map<String, Object> created = createOrder(buyer.accessToken(), itemId, "RENTAL",
                LocalDate.now().plusDays(1), 1, place,
                "abn-" + System.nanoTime(), 4000L, null, 3000L);
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "RENT_OUT");
        ho.put("checklist", List.of());
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long hoId = handoverId(orderId, seller.accessToken(), "RENT_OUT");
        assertEquals(200, postStatus("/api/v1/handovers/" + hoId + "/confirm", Map.of(), buyer.accessToken()));
        long rentFund = fundIdByType(orderId, "RENT");
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/declare", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + rentFund + "/confirm", Map.of(), seller.accessToken()));
        long depositFund = fundIdByType(orderId, "DEPOSIT");
        assertEquals(200, postStatus("/api/v1/funds/" + depositFund + "/declare", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/funds/" + depositFund + "/confirm", Map.of(), seller.accessToken()));
        assertEquals("RENTING", orderStage(orderId));

        // 后台列表与详情
        Map<String, Object> page = getJson("/api/v1/admin/orders?stage=RENTING", admin().accessToken());
        boolean found = false;
        for (Object o : (List<?>) page.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (String.valueOf(orderId).equals(m.get("id"))) {
                found = true;
            }
        }
        assertTrue(found, "后台列表缺少该订单");
        Map<String, Object> detail = getJson("/api/v1/admin/orders/" + orderId, admin().accessToken());
        assertEquals("RENTING", detail.get("stage"));

        // 异常关单：商品下落 + 状态 + 资金摘要
        Map<String, Object> body = new HashMap<>();
        body.put("reason", "买家失联，平台介入");
        body.put("itemWhereabouts", "已退回卖家");
        body.put("itemAvailability", "OFF_SHELF");
        body.put("fundSummary", "租金已付，押金 30.00 元待处理");
        assertEquals(200, postStatus("/api/v1/admin/orders/" + orderId + "/abnormal-close", body, admin().accessToken()));
        assertEquals("ABNORMAL_CLOSED", orderStage(orderId));
        assertEquals("OFF_SHELF", itemAvailability(itemId));
    }
}
