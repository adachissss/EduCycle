package com.educycle.trade;

import com.educycle.testing.MySqlTestDatabase;
import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.trade.repository.ItemOccupancyRepository;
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
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage D 验收（05 §5）：聊天交易约定（发送/修改/幂等）、双方确认与锁定（确认幂等/商品占用）、
 * 卡片历史态（事件时刻冻结展示，最新卡可操作）、拒绝/撤回、交接与线下款项声明、
 * 变更（CANCEL）、响应超时、异常关单与后台查询。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.file.dir=./target/test-files-trade",
        "educycle.captcha.enabled=false",

        "educycle.rate-limit.login-per-minute=200",
        "educycle.rate-limit.register-per-hour=200",
        "educycle.rate-limit.verification-per-day=100"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TradeFlowIntegrationTest {

    static MySQLContainer mysql = MySqlTestDatabase.create();

    static {
        mysql.start();
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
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
    ItemOccupancyRepository occupancyRepository;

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

    @SuppressWarnings("unchecked")
    Map<String, Object> patchJson(String path, Object body, String token) {
        return rest.exchange(url(path), HttpMethod.PATCH,
                new HttpEntity<>(body, jsonHeaders(token)), Map.class).getBody();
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

    // ---------- 会话 / 约定 / 订单辅助 ----------

    String createConversation(String token, long itemId) {
        Map<String, Object> created = postJson("/api/v1/conversations",
                Map.of("kind", "ITEM", "itemId", itemId), token);
        return String.valueOf(created.get("id"));
    }

    /** 约定发送基础请求体（面交时间 now+2h，未来时间必填）。 */
    Map<String, Object> baseSendBody(long place, String idempotencyKey) {
        Map<String, Object> b = new HashMap<>();
        b.put("orderType", "SALE");
        b.put("meetingPlaceId", place);
        // 使用数据库可精确往返的时间；幂等重试会逐字段比较原请求。
        b.put("meetingTime", Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(2, ChronoUnit.HOURS).toString());
        b.put("idempotencyKey", idempotencyKey);
        return b;
    }

    Map<String, Object> sendAgreement(String token, String convId, Map<String, Object> body) {
        return postJson("/api/v1/conversations/" + convId + "/agreements", body, token);
    }

    int sendAgreementStatus(String token, String convId, Map<String, Object> body) {
        return rest.exchange(url("/api/v1/conversations/" + convId + "/agreements"),
                HttpMethod.POST, new HttpEntity<>(body, jsonHeaders(token)), Map.class).getStatusCode().value();
    }

    /** 会话中 TRADE 消息的卡片视图（按消息正序；viewer 为查询方）。 */
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> tradeCards(String token, String convId) {
        Map<String, Object> resp = getJson("/api/v1/conversations/" + convId + "/messages?limit=50", token);
        List<Map<String, Object>> cards = new ArrayList<>();
        for (Object o : (List<?>) resp.get("messages")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if ("TRADE".equals(m.get("type")) && m.get("trade") instanceof Map<?, ?> t) {
                cards.add((Map<String, Object>) t);
            }
        }
        return cards;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> currentAgreement(String token, String convId) {
        Map<String, Object> resp = getJson("/api/v1/conversations/" + convId + "/agreements", token);
        return (Map<String, Object>) resp.get("currentPending");
    }

    int acceptOrder(String token, long orderId, int revision) {
        return postStatus("/api/v1/orders/" + orderId + "/accept", Map.of("revision", revision), token);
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

    long handoverId(long orderId, String token, String kind) {
        List<Map<String, Object>> list = rest.exchange(url("/api/v1/orders/" + orderId + "/handovers"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(token)),
                new ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody();
        long id = 0;
        int maxRev = 0;
        for (Map<String, Object> h : list) {
            if (kind.equals(h.get("kind"))) {
                int rev = ((Number) h.get("revision")).intValue();
                if (rev >= maxRev) {
                    maxRev = rev;
                    id = asLong(h.get("id"));
                }
            }
        }
        assertTrue(id > 0, "订单 " + orderId + " 无 " + kind + " 交接单");
        return id;
    }

    /** JSON 数值兼容（数字或字符串）。 */
    static long asLong(Object v) {
        return v instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(v));
    }

    // ---------- 用例 ----------

    @Test
    @Order(1)
    void sendAgreementRules() {
        TokenPair seller = verifiedStudent("t_seller1");
        TokenPair buyer = verifiedStudent("t_buyer1");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "约定教材甲", false, 0, 0));
        String convId = createConversation(buyer.accessToken(), itemId);

        // 未认证学生不能创建商品会话（发起约定的前置）
        registerStudent("t_unverified1");
        TokenPair uv = login("t_unverified1", "password123");
        ResponseEntity<Map> uvResp = rest.exchange(url("/api/v1/conversations"), HttpMethod.POST,
                new HttpEntity<>(Map.of("kind", "ITEM", "itemId", itemId), jsonHeaders(uv.accessToken())), Map.class);
        assertEquals(403, uvResp.getStatusCode().value());
        assertEquals("VERIFICATION_REQUIRED", uvResp.getBody().get("code"));

        // 买家（会话参与者）也可以发起：自动确认本人一份，卖家可确认/拒绝/修改
        Map<String, Object> byBuyer = baseSendBody(place, "bb-" + System.nanoTime());
        byBuyer.put("finalPriceCents", 9000L);
        Map<String, Object> buyerSent = postJson("/api/v1/conversations/" + convId + "/agreements",
                byBuyer, buyer.accessToken());
        long buyerOrderId = asLong(buyerSent.get("id"));
        assertEquals("BUYER", buyerSent.get("initiatedBy"));
        assertEquals(Boolean.TRUE, buyerSent.get("buyerConfirmed"));
        assertEquals(Boolean.FALSE, buyerSent.get("ownerConfirmed"));
        @SuppressWarnings("unchecked")
        List<String> buyerActions = (List<String>) buyerSent.get("allowedActions");
        assertTrue(buyerActions.contains("withdraw") && buyerActions.contains("edit"));
        assertFalse(buyerActions.contains("confirm"));
        @SuppressWarnings("unchecked")
        List<String> ownerActions = (List<String>) currentAgreement(seller.accessToken(), convId).get("allowedActions");
        assertTrue(ownerActions.contains("confirm") && ownerActions.contains("reject"));
        // 收回买家约定，继续校验物主发起
        assertEquals(200, postStatus("/api/v1/orders/" + buyerOrderId + "/withdraw", Map.of(), buyer.accessToken()));

        // 卖家发起（指定成交价 9000）
        Map<String, Object> sendBody = baseSendBody(place, "send-1-" + System.nanoTime());
        sendBody.put("finalPriceCents", 9000L);
        Map<String, Object> sent = sendAgreement(seller.accessToken(), convId, sendBody);
        long orderId = asLong(sent.get("id"));
        assertEquals("PENDING_RESPONSE", sent.get("stage"));
        assertEquals(1, ((Number) sent.get("agreementRevision")).intValue());
        @SuppressWarnings("unchecked")
        Map<String, Object> terms = (Map<String, Object>) sent.get("terms");
        assertEquals(9000L, asLong(terms.get("finalPriceCents")));
        assertEquals(9000L, asLong(terms.get("dueAtHandoverCents")));
        assertEquals("OWNER", sent.get("initiatedBy"));
        assertTrue(Boolean.TRUE.equals(sent.get("ownerConfirmed")));
        assertFalse(Boolean.TRUE.equals(sent.get("buyerConfirmed")));
        @SuppressWarnings("unchecked")
        List<String> actions = (List<String>) sent.get("allowedActions");
        assertTrue(actions.contains("withdraw") && actions.contains("edit"));
        assertFalse(actions.contains("confirm"));
        assertFalse(Boolean.TRUE.equals(sent.get("locked")));

        // 待确认约定不占用商品
        assertEquals("AVAILABLE", itemAvailability(itemId));

        // 幂等：同 key 同内容 → 原约定
        Map<String, Object> replay = sendAgreement(seller.accessToken(), convId, sendBody);
        assertEquals(orderId, asLong(replay.get("id")));

        // 同 key 不同内容 → DUPLICATE_CLIENT_KEY
        Map<String, Object> diff = baseSendBody(place, (String) sendBody.get("idempotencyKey"));
        diff.put("finalPriceCents", 8000L);
        diff.put("meetingTime", (String) sendBody.get("meetingTime"));
        Map<String, Object> dup = postExpect("/api/v1/conversations/" + convId + "/agreements",
                diff, seller.accessToken(), 409);
        assertEquals("DUPLICATE_CLIENT_KEY", dup.get("code"));

        // 同会话已存在待确认约定 → AGREEMENT_EXISTS
        Map<String, Object> second = baseSendBody(place, "send-2-" + System.nanoTime());
        Map<String, Object> exists = postExpect("/api/v1/conversations/" + convId + "/agreements",
                second, seller.accessToken(), 409);
        assertEquals("AGREEMENT_EXISTS", exists.get("code"));

        // 仅售商品不能发起租赁约定
        Map<String, Object> rentalBody = baseSendBody(place, "rent-" + System.nanoTime());
        rentalBody.put("orderType", "RENTAL");
        Map<String, Object> wrongType = postExpect("/api/v1/conversations/" + convId + "/agreements",
                rentalBody, seller.accessToken(), 409);
        assertEquals("ITEM_NOT_AVAILABLE", wrongType.get("code"));

        // 清理：撤回释放
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/withdraw", Map.of(), seller.accessToken()));
        assertEquals("CANCELLED", orderStage(orderId));
    }

    @Test
    @Order(2)
    void saleFullFlowWithCards() {
        TokenPair seller = verifiedStudent("t_seller2");
        TokenPair buyer = verifiedStudent("t_buyer2");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "约定教材乙", false, 0, 0));
        String convId = createConversation(buyer.accessToken(), itemId);

        // 1) 卖家发送约定 9000 → 卡片消息（买家视角）
        Map<String, Object> sendBody = baseSendBody(place, "flow-1-" + System.nanoTime());
        sendBody.put("finalPriceCents", 9000L);
        Map<String, Object> sent = sendAgreement(seller.accessToken(), convId, sendBody);
        long orderId = asLong(sent.get("id"));

        List<Map<String, Object>> cards = tradeCards(buyer.accessToken(), convId);
        assertEquals(1, cards.size());
        Map<String, Object> sentCard = cards.get(0);
        assertEquals(sent.get("id"), sentCard.get("orderId"));
        assertEquals(currentAgreement(buyer.accessToken(), convId).get("id"), sentCard.get("orderId"));
        assertEquals("AGREEMENT_SENT", sentCard.get("eventType"));
        assertEquals("PENDING_RESPONSE", sentCard.get("stage"));
        assertEquals("SALE", sentCard.get("orderType"));
        assertEquals(Boolean.TRUE, sentCard.get("live"));
        @SuppressWarnings("unchecked")
        Map<String, Object> sentAgreement = (Map<String, Object>) sentCard.get("agreement");
        assertEquals(9000L, asLong(sentAgreement.get("finalPriceCents")));
        assertEquals(1, (int) asLong(sentAgreement.get("revision")));
        assertTrue(((List<?>) sentCard.get("allowedActions")).contains("confirm"));

        // 2) 买家修改价格 9500（rev1→2）：修改方自动确认新修订，物主此前的确认失效
        Map<String, Object> editBody = new HashMap<>(sendBody);
        editBody.put("revision", 1);
        editBody.remove("idempotencyKey");
        editBody.put("finalPriceCents", 9500L);
        Map<String, Object> edited = patchJson("/api/v1/conversations/" + convId + "/agreements/" + orderId,
                editBody, buyer.accessToken());
        assertEquals(2, ((Number) edited.get("agreementRevision")).intValue());
        assertTrue(Boolean.TRUE.equals(edited.get("buyerConfirmed")));
        assertFalse(Boolean.TRUE.equals(edited.get("ownerConfirmed")));

        cards = tradeCards(buyer.accessToken(), convId);
        assertEquals(2, cards.size());
        assertEquals("AGREEMENT_UPDATED", cards.get(1).get("eventType"));
        assertEquals(Boolean.FALSE, cards.get(0).get("live"));
        assertEquals(Boolean.TRUE, cards.get(1).get("live"));
        // 买家（修改方）已确认 → 无 confirm；物主作为发起人未确认 → 可确认
        Map<String, Object> buyerPending = currentAgreement(buyer.accessToken(), convId);
        assertTrue(!((List<?>) buyerPending.get("allowedActions")).contains("confirm"));
        Map<String, Object> sellerPending = currentAgreement(seller.accessToken(), convId);
        assertTrue(((List<?>) sellerPending.get("allowedActions")).contains("confirm"));
        // 卡片历史态：发送卡保留事件时刻的 9000，修订卡为 9500
        @SuppressWarnings("unchecked")
        Map<String, Object> sentAgreement2 = (Map<String, Object>) cards.get(0).get("agreement");
        assertEquals(9000L, asLong(sentAgreement2.get("finalPriceCents")));
        @SuppressWarnings("unchecked")
        Map<String, Object> editAgreement = (Map<String, Object>) cards.get(1).get("agreement");
        assertEquals(9500L, asLong(editAgreement.get("finalPriceCents")));
        assertEquals(2, (int) asLong(editAgreement.get("revision")));

        // 旧修订号确认 → QUOTE_CHANGED
        Map<String, Object> stale = postExpect("/api/v1/orders/" + orderId + "/accept",
                Map.of("revision", 1), seller.accessToken(), 409);
        assertEquals("QUOTE_CHANGED", stale.get("code"));

        // 3) 物主确认 rev2 → 修改方已自动确认，双方齐全直接锁定 AWAITING_HANDOVER + 占用商品
        assertEquals(200, acceptOrder(seller.accessToken(), orderId, 2));
        // 已锁定后再确认（网络重试）幂等：不新增卡片
        assertEquals(200, acceptOrder(buyer.accessToken(), orderId, 2));
        assertEquals("AWAITING_HANDOVER", orderStage(orderId));
        assertEquals("OCCUPIED", itemAvailability(itemId));

        cards = tradeCards(buyer.accessToken(), convId);
        assertEquals(3, cards.size());
        assertEquals("AGREEMENT_LOCKED", cards.get(2).get("eventType"));
        assertEquals("AWAITING_HANDOVER", cards.get(2).get("stage"));
        // 历史卡冻结：前 2 张保持事件时刻阶段（PENDING_RESPONSE），仅最新卡 live
        for (int i = 0; i < 2; i++) {
            assertEquals("PENDING_RESPONSE", cards.get(i).get("stage"));
            assertEquals(Boolean.FALSE, cards.get(i).get("live"));
            assertTrue(((List<?>) cards.get(i).get("allowedActions")).isEmpty());
        }
        assertEquals(Boolean.TRUE, cards.get(2).get("live"));
        assertTrue(((List<?>) cards.get(2).get("allowedActions")).contains("proposeCancel"));
        @SuppressWarnings("unchecked")
        Map<String, Object> lockAgreement = (Map<String, Object>) cards.get(2).get("agreement");
        assertEquals(9500L, asLong(lockAgreement.get("finalPriceCents")));

        // 5) 出售交接（线下款项声明）→ 买家确认 → COMPLETED + SOLD
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "SALE");
        ho.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        ho.put("flaws", "书角轻微磨损");
        ho.put("settlementSummary", Map.of("offlineSettled", true));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long handoverId = handoverId(orderId, seller.accessToken(), "SALE");
        assertEquals(200, postStatus("/api/v1/handovers/" + handoverId + "/confirm", Map.of(), buyer.accessToken()));
        assertEquals("COMPLETED", orderStage(orderId));
        assertEquals("SOLD", itemAvailability(itemId));

        // 完成后：不新增卡片（交接/完成事件仅通知），live 卡跟随当前态 COMPLETED 且无动作，历史卡阶段不变
        cards = tradeCards(buyer.accessToken(), convId);
        assertEquals(3, cards.size());
        assertEquals("AGREEMENT_LOCKED", cards.get(2).get("eventType"));
        assertEquals("COMPLETED", cards.get(2).get("stage"));
        assertEquals(Boolean.TRUE, cards.get(2).get("live"));
        assertTrue(((List<?>) cards.get(2).get("allowedActions")).isEmpty());
        assertEquals("PENDING_RESPONSE", cards.get(0).get("stage"));

        // 已售出商品不能发起新约定（原会话仍可访问）
        Map<String, Object> soldBody = baseSendBody(place, "sold-" + System.nanoTime());
        Map<String, Object> sold = postExpect("/api/v1/conversations/" + convId + "/agreements",
                soldBody, seller.accessToken(), 409);
        assertEquals("ITEM_NOT_AVAILABLE", sold.get("code"));

        // 非参与者不能查看订单
        TokenPair stranger = verifiedStudent("t_stranger2");
        ResponseEntity<Map> notFound = rest.exchange(url("/api/v1/orders/" + orderId),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(stranger.accessToken())), Map.class);
        assertEquals(404, notFound.getStatusCode().value());
    }

    @Test
    @Order(3)
    void rejectAndWithdraw() {
        TokenPair seller = verifiedStudent("t_seller3");
        TokenPair buyer = verifiedStudent("t_buyer3");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "约定教材丙", false, 0, 0));
        String convId = createConversation(buyer.accessToken(), itemId);

        Map<String, Object> sendBody = baseSendBody(place, "rej-" + System.nanoTime());
        Map<String, Object> sent = sendAgreement(seller.accessToken(), convId, sendBody);
        long orderId = asLong(sent.get("id"));

        // 买家拒绝（reason 必填）→ CANCELLED + 释放
        Map<String, Object> noReason = postExpect("/api/v1/orders/" + orderId + "/reject",
                Map.of(), buyer.accessToken(), 400);
        assertEquals("VALIDATION_ERROR", noReason.get("code"));
        // 卖家不能拒绝
        assertEquals(403, postStatus("/api/v1/orders/" + orderId + "/reject",
                Map.of("reason", "卖家拒绝"), seller.accessToken()));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/reject",
                Map.of("reason", "已私下成交"), buyer.accessToken()));
        assertEquals("CANCELLED", orderStage(orderId));
        assertEquals("AVAILABLE", itemAvailability(itemId));

        // 买家不能撤回（仅卖家）
        long itemId2 = Long.parseLong(publishItem(seller, "约定教材丁", false, 0, 0));
        String conv2 = createConversation(buyer.accessToken(), itemId2);
        Map<String, Object> send2 = baseSendBody(place, "wd-" + System.nanoTime());
        Map<String, Object> sent2 = sendAgreement(seller.accessToken(), conv2, send2);
        long orderId2 = asLong(sent2.get("id"));
        assertEquals(403, postStatus("/api/v1/orders/" + orderId2 + "/withdraw", Map.of(), buyer.accessToken()));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId2 + "/withdraw", Map.of(), seller.accessToken()));
        assertEquals("CANCELLED", orderStage(orderId2));
        assertEquals("AVAILABLE", itemAvailability(itemId2));

        // 已结束订单不能再确认/撤回
        Map<String, Object> late = postExpect("/api/v1/orders/" + orderId2 + "/accept",
                Map.of("revision", 1), buyer.accessToken(), 409);
        assertEquals("ORDER_STATE_CONFLICT", late.get("code"));
    }

    @Test
    @Order(4)
    void rentalFullFlowWithDeposit() {
        TokenPair seller = verifiedStudent("t_seller4");
        TokenPair buyer = verifiedStudent("t_buyer4");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "租赁教材", true, 2000, 20000));
        String convId = createConversation(buyer.accessToken(), itemId);
        LocalDate start = LocalDate.now().plusDays(1);

        Map<String, Object> sendBody = baseSendBody(place, "rent-" + System.nanoTime());
        sendBody.put("orderType", "RENTAL");
        sendBody.put("rentDays", 3);
        sendBody.put("startDate", start.toString());
        Map<String, Object> sent = sendAgreement(seller.accessToken(), convId, sendBody);
        long orderId = asLong(sent.get("id"));
        @SuppressWarnings("unchecked")
        Map<String, Object> terms = (Map<String, Object>) sent.get("terms");
        assertEquals(6000L, asLong(terms.get("baseRentCents")));
        assertEquals(20000L, asLong(terms.get("depositCents")));
        assertEquals(26000L, asLong(terms.get("dueAtHandoverCents")));
        assertEquals(3, (int) asLong(terms.get("rentDays")));

        assertEquals(200, acceptOrder(buyer.accessToken(), orderId, 1));
        assertEquals(200, acceptOrder(seller.accessToken(), orderId, 1));
        assertEquals("AWAITING_HANDOVER", orderStage(orderId));

        // 租出交接（线下声明）→ 买家确认 → RENTING + RENTING_OUT
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "RENT_OUT");
        ho.put("checklist", List.of(Map.of("label", "配件齐全", "result", "OK")));
        ho.put("settlementSummary", Map.of("offlineSettled", true));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long hoId = handoverId(orderId, seller.accessToken(), "RENT_OUT");
        assertEquals(200, postStatus("/api/v1/handovers/" + hoId + "/confirm", Map.of(), buyer.accessToken()));
        assertEquals("RENTING", orderStage(orderId));
        assertEquals("RENTING_OUT", itemAvailability(itemId));

        // 归还交接：押金等式校验（退还+扣除=20000）
        Map<String, Object> bad1 = new HashMap<>();
        bad1.put("kind", "RETURN");
        bad1.put("itemState", "AVAILABLE");
        bad1.put("settlementSummary", Map.of("offlineSettled", true,
                "depositRefundCents", 10000L, "depositDeductionCents", 0L));
        Map<String, Object> e1 = postExpect("/api/v1/orders/" + orderId + "/handovers",
                bad1, seller.accessToken(), 400);
        assertEquals("VALIDATION_ERROR", e1.get("code"));
        Map<String, Object> bad2 = new HashMap<>();
        bad2.put("kind", "RETURN");
        bad2.put("itemState", "AVAILABLE");
        bad2.put("settlementSummary", Map.of("offlineSettled", true,
                "depositRefundCents", 15000L, "depositDeductionCents", 5000L));
        Map<String, Object> e2 = postExpect("/api/v1/orders/" + orderId + "/handovers",
                bad2, seller.accessToken(), 400);
        assertEquals("VALIDATION_ERROR", e2.get("code"));
        Map<String, Object> ret = new HashMap<>();
        ret.put("kind", "RETURN");
        ret.put("itemState", "AVAILABLE");
        ret.put("settlementSummary", Map.of("offlineSettled", true,
                "depositRefundCents", 15000L, "depositDeductionCents", 5000L,
                "deductionReason", "封面撕角"));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ret, seller.accessToken()));
        long retId = handoverId(orderId, seller.accessToken(), "RETURN");
        assertEquals(200, postStatus("/api/v1/handovers/" + retId + "/confirm", Map.of(), buyer.accessToken()));
        assertEquals("COMPLETED", orderStage(orderId));
        assertEquals("AVAILABLE", itemAvailability(itemId));
    }

    @Test
    @Order(5)
    void onlyOneOrderCanOccupyTheSameItem() throws Exception {
        TokenPair seller = verifiedStudent("t_race_seller");
        List<TokenPair> buyers = List.of(verifiedStudent("t_race_a"), verifiedStudent("t_race_b"));
        long itemId = Long.parseLong(publishItem(seller, "并发确认教材", false, 0, 0));
        long place = meetingPlaceId(seller);

        record Bid(TokenPair buyer, String conversationId, long orderId) {}
        record Attempt(Bid bid, int status, String code) {}
        List<Bid> bids = new ArrayList<>();
        for (var buyer : buyers) {
            String conversation = createConversation(buyer.accessToken(), itemId);
            var body = baseSendBody(place, "race-" + buyer.userId());
            long id = asLong(sendAgreement(seller.accessToken(), conversation, body).get("id"));
            bids.add(new Bid(buyer, conversation, id));
        }

        // 两个 HTTP 请求分别确认不同订单；不预设谁拿到同一商品的占用。
        var ready = new CountDownLatch(bids.size());
        var go = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(bids.size());
        List<Attempt> attempts = new ArrayList<>();
        try {
            List<Future<Attempt>> futures = new ArrayList<>();
            for (Bid bid : bids) {
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    assertTrue(go.await(10, TimeUnit.SECONDS));
                    var response = rest.exchange(url("/api/v1/orders/" + bid.orderId() + "/accept"),
                            HttpMethod.POST, new HttpEntity<>(Map.of("revision", 1), jsonHeaders(bid.buyer().accessToken())),
                            new ParameterizedTypeReference<Map<String, Object>>() {});
                    return new Attempt(bid, response.getStatusCode().value(), response.getBody() == null
                            ? null : (String) response.getBody().get("code"));
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            go.countDown();
            for (Future<Attempt> f : futures) {
                attempts.add(f.get(20, TimeUnit.SECONDS));
            }
        } finally {
            go.countDown();
            workers.shutdownNow();
        }

        assertEquals(List.of(200, 409), attempts.stream().map(Attempt::status).sorted().toList());
        Bid winner = attempts.stream().filter(a -> a.status() == 200).findFirst().orElseThrow().bid();
        Attempt conflict = attempts.stream().filter(a -> a.status() == 409).findFirst().orElseThrow();
        Bid loser = conflict.bid();
        assertEquals("ITEM_OCCUPIED", conflict.code());
        var claims = occupancyRepository.findByItemIdIn(List.of(itemId));
        assertEquals(1, claims.size());
        assertEquals(winner.orderId(), claims.getFirst().getOrderId().longValue());
        assertEquals("OCCUPIED", itemAvailability(itemId));
        assertEquals("AWAITING_HANDOVER", orderStage(winner.orderId()));
        assertEquals("PENDING_RESPONSE", orderStage(loser.orderId()));
        assertNull(orderRepository.findById(loser.orderId()).orElseThrow().getBuyerConfirmedAt());
        assertTrue(tradeCards(loser.buyer().accessToken(), loser.conversationId()).stream()
                .noneMatch(card -> "AGREEMENT_LOCKED".equals(card.get("eventType"))));
    }

}
