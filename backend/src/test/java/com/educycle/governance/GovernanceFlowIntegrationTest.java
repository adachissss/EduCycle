package com.educycle.governance;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.governance.domain.Sanction;
import com.educycle.governance.domain.SanctionStatus;
import com.educycle.governance.repository.SanctionRepository;
import com.educycle.governance.service.GovernanceScheduledTask;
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
import org.springframework.http.HttpStatus;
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
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 06 验收（§4）：举报/纠纷与订单争议标记联动、能力矩阵（发布/新单/消息/履约）、
 * 处罚叠加与到期恢复、ITEM_TAKEDOWN 批量下架、72h 申诉窗口与复核三态。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.captcha.enabled=false",
        "educycle.file.dir=./target/test-files-governance",
        "spring.jpa.hibernate.ddl-auto=validate",
        "educycle.rate-limit.login-per-minute=200",
        "educycle.rate-limit.register-per-hour=200",
        "educycle.rate-limit.verification-per-day=100",
        "educycle.rate-limit.case-per-day=200"

})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class GovernanceFlowIntegrationTest {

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
    SanctionRepository sanctionRepository;

    @Autowired
    GovernanceScheduledTask governanceScheduledTask;

    final RestTemplate rest = new RestTemplate(new org.springframework.http.client.HttpComponentsClientHttpRequestFactory());

    {
        rest.setErrorHandler(new org.springframework.web.client.DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(org.springframework.http.client.ClientHttpResponse response) {
                return false;
            }
        });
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
        u.setUsername("admin_gov");
        u.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("admin12345"));
        u.setNickname("管理员");
        u.setRole(Role.ADMIN);
        u.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(u);
        admin = login("admin_gov", "admin12345");
        return admin;
    }

    TokenPair verifiedStudent(String username) {
        registerStudent(username);
        TokenPair t = login(username, "password123");
        String proof = uploadPng(t.accessToken(), "proof_" + username + ".png", "verification_proof");
        postJson("/api/v1/verifications",
                Map.of("fullName", "同学" + username, "studentNo", String.valueOf(91000000 + Math.abs(username.hashCode() % 1000000)),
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
        assertEquals(status, resp.getStatusCode().value(), path + " 期望 " + status + " 实际 " + resp.getStatusCode() + " 响应=" + resp.getBody());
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

    // ---------- 商品 / 订单辅助 ----------

    Map<String, Object> basePublish(long categoryId, String title) {
        return basePublish(categoryId, title, true);
    }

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

    @SuppressWarnings("unchecked")
    long categoryCodeId(String code, String token) {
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

    @SuppressWarnings("unchecked")
    String publishItem(TokenPair seller, String title) {
        long categoryId = categoryCodeId("TEXTBOOK", seller.accessToken());
        int status = postStatus("/api/v1/items", basePublish(categoryId, title, true), seller.accessToken());
        assertEquals(201, status, "发布失败: " + title);
        Map<String, Object> mine = getJson("/api/v1/items/mine", seller.accessToken());
        for (Object o : (List<?>) mine.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (title.equals(m.get("title"))) {
                String id = String.valueOf(m.get("id"));
                rest.exchange(url("/api/v1/admin/items/" + id + "/approve"),
                        HttpMethod.POST, new HttpEntity<>(jsonHeaders(admin().accessToken())), String.class);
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

    @SuppressWarnings("unchecked")
    Map<String, Object> quote(String token, long itemId, long meetingPlaceId) {
        return postJson("/api/v1/orders/quote",
                Map.of("itemId", itemId, "orderType", "SALE", "meetingPlaceId", meetingPlaceId), token);
    }

    @SuppressWarnings("unchecked")
    long createOrder(String token, long itemId, long meetingPlaceId, long due) {
        Map<String, Object> body = new HashMap<>();
        body.put("itemId", itemId);
        body.put("orderType", "SALE");
        body.put("meetingPlaceId", meetingPlaceId);
        body.put("idempotencyKey", "gov-" + System.nanoTime());
        body.put("expectedTotals", Map.of("dueAtHandoverCents", due));
        Map<String, Object> c = postJson("/api/v1/orders", body, token);
        assertTrue(c.containsKey("id"), "创建订单失败: " + c);
        return Long.parseLong(String.valueOf(c.get("id")));
    }

    @SuppressWarnings("unchecked")
    String orderStage(long orderId) {
        return String.valueOf(((Map<String, Object>) getJson("/api/v1/admin/orders/" + orderId, admin().accessToken())).get("stage"));
    }

    boolean orderDisputeFlag(long orderId) {
        return Boolean.TRUE.equals(
                ((Map<String, Object>) getJson("/api/v1/admin/orders/" + orderId, admin().accessToken())).get("disputeFlag"));
    }

    String accountStatus(long userId) {
        return userRepository.findById(userId).orElseThrow().getAccountStatus().name();
    }

    // ---------- 案件辅助 ----------

    @SuppressWarnings("unchecked")
    long createCase(String token, String kind, String targetType, long targetId, String reasonType,
                    List<Long> evidence) {
        Map<String, Object> body = new HashMap<>();
        body.put("kind", kind);
        body.put("targetType", targetType);
        body.put("targetId", targetId);
        body.put("reasonType", reasonType);
        body.put("description", "测试案件描述");
        if (evidence != null) {
            body.put("evidenceFileIds", evidence);
        }
        Map<String, Object> resp = postExpect("/api/v1/cases", body, token, 201);
        assertEquals("OPEN", resp.get("status"));
        return Long.parseLong(String.valueOf(resp.get("id")));
    }

    /** 对指定用户发处罚：先建内容举报案件再处置。 */
    @SuppressWarnings("unchecked")
    List<Long> sanctionUser(String adminToken, long userId, String level, List<String> types, Integer days) {
        long caseId = createCase(adminToken, "CONTENT_REPORT", "USER", userId, "OTHER", null);
        Map<String, Object> body = new HashMap<>();
        body.put("level", level);
        body.put("sanctionTypes", types);
        body.put("reason", "测试处罚");
        if (days != null) {
            body.put("durationDays", days);
        }
        Map<String, Object> resp = postExpect("/api/v1/admin/cases/" + caseId + "/sanction", body, adminToken, 200);
        return (List<Long>) ((List<?>) resp.get("sanctionIds")).stream().map(x -> Long.parseLong(String.valueOf(x))).toList();
    }

    // ---------- 用例 ----------

    @Test
    @Order(1)
    void contentReportFlow() {
        TokenPair reporter = verifiedStudent("g_reporter1");
        TokenPair target = verifiedStudent("g_target1");
        String itemId = publishItem(target, "治理教材甲");

        // 未认证用户不能举报
        registerStudent("g_unverified");
        TokenPair uv = login("g_unverified", "password123");
        Map<String, Object> uvBody = new HashMap<>();
        uvBody.put("kind", "CONTENT_REPORT");
        uvBody.put("targetType", "ITEM");
        uvBody.put("targetId", Long.parseLong(itemId));
        uvBody.put("reasonType", "SPAM");
        uvBody.put("description", "测试");
        assertEquals(403, postStatus("/api/v1/cases", uvBody, uv.accessToken()));

        // 举报（带证据）
        String ev = uploadPng(reporter.accessToken(), "ev1.png", "evidence");
        long caseId = createCase(reporter.accessToken(), "CONTENT_REPORT", "ITEM", Long.parseLong(itemId),
                "SPAM", List.of(Long.parseLong(ev)));

        // 我的案件：REPORTED / INVOLVED
        Map<String, Object> reported = getJson("/api/v1/cases/mine?tab=REPORTED", reporter.accessToken());
        boolean inReported = false;
        for (Object o : (List<?>) reported.get("items")) {
            if (String.valueOf(caseId).equals(((Map<?, ?>) o).get("id"))) {
                inReported = true;
            }
        }
        assertTrue(inReported, "REPORTED 列表缺少案件");
        Map<String, Object> involved = getJson("/api/v1/cases/mine?tab=INVOLVED", target.accessToken());
        boolean inInvolved = false;
        for (Object o : (List<?>) involved.get("items")) {
            inInvolved = String.valueOf(caseId).equals(((Map<?, ?>) o).get("id"));
        }
        assertTrue(inInvolved, "INVOLVED 列表缺少案件");

        // 详情：双方可见、第三方不可见
        Map<String, Object> detail = getJson("/api/v1/cases/" + caseId, reporter.accessToken());
        assertEquals("CONTENT_REPORT", detail.get("kind"));
        assertEquals(1, ((List<?>) detail.get("evidence")).size());
        TokenPair stranger = verifiedStudent("g_stranger1");
        ResponseEntity<Map> notFound = rest.exchange(url("/api/v1/cases/" + caseId),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(stranger.accessToken())), Map.class);
        assertEquals(404, notFound.getStatusCode().value());

        // 后台列表 + 详情（证据计数）
        Map<String, Object> adminPage = getJson("/api/v1/admin/cases?kind=CONTENT_REPORT", admin().accessToken());
        boolean listed = false;
        for (Object o : (List<?>) adminPage.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (String.valueOf(caseId).equals(m.get("id"))) {
                listed = true;
                assertEquals(1L, ((Number) m.get("evidenceCount")).longValue());
            }
        }
        assertTrue(listed, "后台案件列表缺少案件");
        Map<String, Object> adminDetail = getJson("/api/v1/admin/cases/" + caseId, admin().accessToken());
        assertEquals(1, ((List<?>) adminDetail.get("evidence")).size());

        // 处置：PROCESSING → RESOLVED（必填 result）
        assertEquals(200, postStatus("/api/v1/admin/cases/" + caseId + "/process",
                Map.of("status", "PROCESSING"), admin().accessToken()));
        assertEquals(400, postStatus("/api/v1/admin/cases/" + caseId + "/process",
                Map.of("status", "RESOLVED"), admin().accessToken()));
        postExpect("/api/v1/admin/cases/" + caseId + "/process",
                Map.of("status", "RESOLVED", "result", "核实为刷屏，提醒整改"), admin().accessToken(), 200);
        Map<String, Object> after = getJson("/api/v1/cases/" + caseId, reporter.accessToken());
        assertEquals("RESOLVED", after.get("status"));
        assertEquals("核实为刷屏，提醒整改", after.get("result"));
    }

    @Test
    @Order(2)
    void disputePausesCompletionAndRecovery() {
        TokenPair seller = verifiedStudent("g_seller1");
        TokenPair buyer = verifiedStudent("g_buyer1");
        long place = meetingPlaceId(buyer);
        long itemId = Long.parseLong(publishItem(seller, "争议教材"));
        Map<String, Object> q = quote(buyer.accessToken(), itemId, place);
        long orderId = createOrder(buyer.accessToken(), itemId, place,
                ((Number) q.get("dueAtHandoverCents")).longValue());
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));

        // 交接确认 → AWAITING_SETTLEMENT
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "SALE");
        ho.put("checklist", List.of(Map.of("label", "外观", "result", "OK")));
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));
        long hoId = 0;
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> hoItems =
                (List<Map<String, Object>>) rest.exchange(url("/api/v1/orders/" + orderId + "/handovers"),
                        HttpMethod.GET, new HttpEntity<>(jsonHeaders(seller.accessToken())), List.class).getBody();
        for (Map<String, Object> h : hoItems) {
            if ("SALE".equals(h.get("kind"))) {
                hoId = Long.parseLong(String.valueOf(h.get("id")));
            }
        }
        assertTrue(hoId > 0, "未找到 SALE 交接单");
        assertEquals(200, postStatus("/api/v1/handovers/" + hoId + "/confirm", Map.of(), buyer.accessToken()));
        assertEquals("AWAITING_SETTLEMENT", orderStage(orderId));

        // 买家声明货款（未确认 → 不完成）
        long fundId = fundIdByType(orderId, "SALE_PAYMENT");
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/declare", Map.of(), buyer.accessToken()));

        // 发起纠纷：dispute_flag = true + 事件
        Map<String, Object> caseBody = new HashMap<>();
        caseBody.put("kind", "DISPUTE");
        caseBody.put("targetType", "ORDER");
        caseBody.put("targetId", orderId);
        caseBody.put("reasonType", "MISMATCH");
        caseBody.put("description", "与描述不符");
        Map<String, Object> caseResp = postExpect("/api/v1/cases", caseBody, buyer.accessToken(), 201);
        long disputeCaseId = Long.parseLong(String.valueOf(caseResp.get("id")));
        assertTrue(orderDisputeFlag(orderId), "纠纷未置争议标记");

        // 非参与者不能对该订单发起纠纷
        TokenPair stranger = verifiedStudent("g_stranger2");
        Map<String, Object> sBody = new HashMap<>(caseBody);
        sBody.put("reasonType", "OTHER");
        assertEquals(403, postStatus("/api/v1/cases", sBody, stranger.accessToken()));

        // 争议中：物主确认货款 → 自动完成被暂停
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/confirm", Map.of(), seller.accessToken()));
        assertEquals("AWAITING_SETTLEMENT", orderStage(orderId));

        // 结案：dispute_flag 重算为 false
        postExpect("/api/v1/admin/cases/" + disputeCaseId + "/process",
                Map.of("status", "RESOLVED", "result", "双方协商一致"), admin().accessToken(), 200);
        assertTrue(!orderDisputeFlag(orderId), "结案后争议标记未清除");

        // 下一笔确认动作（重新声明）恢复自动完成 → COMPLETED + SOLD
        assertEquals(200, postStatus("/api/v1/funds/" + fundId + "/declare", Map.of(), buyer.accessToken()));
        assertEquals("COMPLETED", orderStage(orderId));
    }

    long fundIdByType(long orderId, String type) {
        Map<String, Object> detail = getJson("/api/v1/admin/orders/" + orderId, admin().accessToken());
        for (Object o : (List<?>) detail.get("funds")) {
            Map<?, ?> f = (Map<?, ?>) o;
            if (type.equals(f.get("type"))) {
                return Long.parseLong(String.valueOf(f.get("id")));
            }
        }
        throw new IllegalStateException("订单 " + orderId + " 无 " + type + " 款项");
    }

    @Test
    @Order(3)
    void sanctionCapabilityMatrix() {
        TokenPair user = verifiedStudent("g_sanction1");
        long place = meetingPlaceId(user);

        // L2 PUBLISH_BAN 2 天：发布被禁，下单不受限
        List<Long> ban = sanctionUser(admin().accessToken(), user.userId(), "L2",
                List.of("PUBLISH_BAN"), 2);
        assertEquals(1, ban.size());
        assertEquals(403, postStatus("/api/v1/items",
                basePublish(categoryCodeId("TEXTBOOK", user.accessToken()), "禁发教材"), user.accessToken()));
        Map<String, Object> me = getJson("/api/v1/sanctions/me", user.accessToken());
        assertEquals(1, ((List<?>) me.get("active")).size());
        // 撤销后恢复发布
        postExpect("/api/v1/admin/sanctions/" + ban.get(0) + "/lift",
                Map.of("reason", "复核误判"), admin().accessToken(), 200);
        assertEquals(201, postStatus("/api/v1/items",
                basePublish(categoryCodeId("TEXTBOOK", user.accessToken()), "恢复发布教材"), user.accessToken()));
        assertEquals("ACTIVE", accountStatus(user.userId()));

        // 先建订单（SUSPENDED 前，验证新单能力不受影响），再处罚
        TokenPair seller = verifiedStudent("g_seller2");
        String sellerItem = publishItem(seller, "履约教材");
        Map<String, Object> q = quote(user.accessToken(), Long.parseLong(sellerItem), place);
        long orderId = createOrder(user.accessToken(), Long.parseLong(sellerItem), place,
                ((Number) q.get("dueAtHandoverCents")).longValue());
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/accept", Map.of(), seller.accessToken()));
        Map<String, Object> ho = new HashMap<>();
        ho.put("kind", "SALE");
        ho.put("checklist", List.of());
        assertEquals(200, postStatus("/api/v1/orders/" + orderId + "/handovers", ho, seller.accessToken()));

        // L4 ACCOUNT_SUSPENDED：账号 SUSPENDED，新业务禁止、履约保留
        List<Long> suspend = sanctionUser(admin().accessToken(), user.userId(), "L4",
                List.of("ACCOUNT_SUSPENDED"), null);
        assertEquals("SUSPENDED", accountStatus(user.userId()));
        assertEquals(403, postStatus("/api/v1/items",
                basePublish(categoryCodeId("TEXTBOOK", user.accessToken()), "暂停发布教材"), user.accessToken()));
        // SUSPENDED 不能再下新单
        String sellerItem2 = publishItem(seller, "履约教材2");
        Map<String, Object> q2 = quote(user.accessToken(), Long.parseLong(sellerItem2), place);
        Map<String, Object> orderBody = new HashMap<>();
        orderBody.put("itemId", Long.parseLong(sellerItem2));
        orderBody.put("orderType", "SALE");
        orderBody.put("meetingPlaceId", place);
        orderBody.put("idempotencyKey", "gov-susp-" + System.nanoTime());
        orderBody.put("expectedTotals", Map.of("dueAtHandoverCents", q2.get("dueAtHandoverCents")));
        assertEquals(403, postStatus("/api/v1/orders", orderBody, user.accessToken()));
        // 订单会话内发消息：SUSPENDED 允许（履约沟通）
        Map<String, Object> convs = getJson("/api/v1/conversations", user.accessToken());
        long orderConvId = 0;
        for (Object o : (List<?>) convs.get("items")) {
            Map<?, ?> c = (Map<?, ?>) o;
            if ("ORDER".equals(c.get("kind")) && c.get("order") instanceof Map<?, ?> om
                    && String.valueOf(orderId).equals(String.valueOf(om.get("id")))) {
                orderConvId = Long.parseLong(String.valueOf(c.get("id")));
            }
        }
        assertTrue(orderConvId > 0, "ORDER 会话未找到");
        Map<String, Object> sendBody = new HashMap<>();
        sendBody.put("text", "东西还在吗");
        sendBody.put("clientMsgId", "gov-msg-1");
        assertEquals(201, postStatus("/api/v1/conversations/" + orderConvId + "/messages", sendBody, user.accessToken()));
        // 新商品咨询会话被禁
        Map<String, Object> itemConvBody = new HashMap<>();
        itemConvBody.put("kind", "ITEM");
        itemConvBody.put("itemId", Long.parseLong(sellerItem));
        assertEquals(200, postStatus("/api/v1/conversations", itemConvBody, user.accessToken()));
        Map<String, Object> itemConvs = getJson("/api/v1/conversations", user.accessToken());
        long itemConvId = 0;
        for (Object o : (List<?>) itemConvs.get("items")) {
            Map<?, ?> c = (Map<?, ?>) o;
            if ("ITEM".equals(c.get("kind"))) {
                itemConvId = Long.parseLong(String.valueOf(c.get("id")));
            }
        }
        Map<String, Object> itemSend = new HashMap<>(sendBody);
        itemSend.put("clientMsgId", "gov-msg-2");
        assertEquals(403, postStatus("/api/v1/conversations/" + itemConvId + "/messages", itemSend, user.accessToken()));

        // 撤销暂停 → 账号 ACTIVE
        postExpect("/api/v1/admin/sanctions/" + suspend.get(0) + "/lift",
                Map.of("reason", "申诉撤销"), admin().accessToken(), 200);
        assertEquals("ACTIVE", accountStatus(user.userId()));
    }

    @Test
    @Order(4)
    void stackedSanctionsRecoverIndependently() {
        TokenPair user = verifiedStudent("g_stacked1");
        // PUBLISH_BAN（3 天）+ ACCOUNT_SUSPENDED（L4）
        List<Long> ban = sanctionUser(admin().accessToken(), user.userId(), "L2",
                List.of("PUBLISH_BAN"), 3);
        List<Long> suspend = sanctionUser(admin().accessToken(), user.userId(), "L4",
                List.of("ACCOUNT_SUSPENDED"), null);
        assertEquals("SUSPENDED", accountStatus(user.userId()));
        assertEquals(2, ((List<?>) getJson("/api/v1/sanctions/me", user.accessToken()).get("active")).size());

        // 撤销暂停：发布仍被 PUBLISH_BAN 阻止
        postExpect("/api/v1/admin/sanctions/" + suspend.get(0) + "/lift",
                Map.of("reason", "暂停解除"), admin().accessToken(), 200);
        assertEquals("ACTIVE", accountStatus(user.userId()));
        assertEquals(403, postStatus("/api/v1/items",
                basePublish(categoryCodeId("TEXTBOOK", user.accessToken()), "叠加教材"), user.accessToken()));

        // 撤销发布限制：全部恢复
        postExpect("/api/v1/admin/sanctions/" + ban.get(0) + "/lift",
                Map.of("reason", "发布限制解除"), admin().accessToken(), 200);
        assertEquals(201, postStatus("/api/v1/items",
                basePublish(categoryCodeId("TEXTBOOK", user.accessToken()), "叠加教材2"), user.accessToken()));

        // recent 列表含已撤销处罚
        Map<String, Object> me = getJson("/api/v1/sanctions/me", user.accessToken());
        assertTrue(((List<?>) me.get("recent")).size() >= 2, "recent 缺少已撤销处罚");
    }

    @Test
    @Order(5)
    void sanctionExpiryRecovers() {
        TokenPair user = verifiedStudent("g_expire1");
        String itemId = publishItem(user, "到期教材");
        List<Long> ban = sanctionUser(admin().accessToken(), user.userId(), "L2",
                List.of("PUBLISH_BAN", "ITEM_TAKEDOWN"), 2);
        // 批量下架生效
        Map<String, Object> itemDetail = getJson("/api/v1/items/" + itemId, user.accessToken());
        assertEquals("OFF_SHELF", itemDetail.get("availability"), "ITEM_TAKEDOWN 应批量下架");
        // 把到期时间拨到过去 → 到期任务置 EXPIRED
        Instant past = Instant.now().minusSeconds(60);
        for (Long id : ban) {
            Sanction s = sanctionRepository.findById(id).orElseThrow();
            s.setExpiresAt(past);
            sanctionRepository.save(s);
        }
        governanceScheduledTask.expireSanctions();
        Map<String, Object> me = getJson("/api/v1/sanctions/me", user.accessToken());
        assertEquals(0, ((List<?>) me.get("active")).size(), "到期后 active 应为空");
        assertEquals(201, postStatus("/api/v1/items",
                basePublish(categoryCodeId("TEXTBOOK", user.accessToken()), "到期恢复教材"), user.accessToken()));
    }

    @Test
    @Order(6)
    void appealWindowAndReview() {
        TokenPair user = verifiedStudent("g_appeal1");

        // L4 处罚 → 申诉窗口内一次申诉 → 复核撤销 → 账号恢复
        List<Long> s1 = sanctionUser(admin().accessToken(), user.userId(), "L4",
                List.of("ACCOUNT_SUSPENDED"), null);
        assertEquals("SUSPENDED", accountStatus(user.userId()));
        Map<String, Object> appealBody = new HashMap<>();
        appealBody.put("content", "我是误操作，请求撤销");
        Map<String, Object> appeal = postExpect("/api/v1/sanctions/" + s1.get(0) + "/appeals",
                appealBody, user.accessToken(), 201);
        assertEquals("PENDING", appeal.get("status"));
        assertNotNull(appeal.get("reviewDueAt"));
        long appealId = Long.parseLong(String.valueOf(appeal.get("id")));
        // 每笔处罚仅一次
        Map<String, Object> dup = postExpect("/api/v1/sanctions/" + s1.get(0) + "/appeals",
                appealBody, user.accessToken(), 409);
        assertEquals("CONFLICT", dup.get("code"));
        // 他人不能替申诉
        TokenPair other = verifiedStudent("g_appeal_other");
        assertEquals(403, postStatus("/api/v1/sanctions/" + s1.get(0) + "/appeals", appealBody, other.accessToken()));
        // 后台列表 + 复核撤销
        Map<String, Object> appealsPage = getJson("/api/v1/admin/appeals?status=PENDING", admin().accessToken());
        boolean listed = false;
        for (Object o : (List<?>) appealsPage.get("items")) {
            if (String.valueOf(appealId).equals(((Map<?, ?>) o).get("id"))) {
                listed = true;
            }
        }
        assertTrue(listed, "申诉列表缺少记录");
        Map<String, Object> review = new HashMap<>();
        review.put("result", "REVERSED");
        review.put("note", "核实为误操作");
        postExpect("/api/v1/admin/appeals/" + appealId + "/review", review, admin().accessToken(), 200);
        assertEquals("ACTIVE", accountStatus(user.userId()));
        Sanction s = sanctionRepository.findById(s1.get(0)).orElseThrow();
        assertEquals(SanctionStatus.LIFTED, s.getStatus());

        // 超窗申诉被拒
        List<Long> s2 = sanctionUser(admin().accessToken(), user.userId(), "L2",
                List.of("PUBLISH_BAN"), 3);
        Sanction s2row = sanctionRepository.findById(s2.get(0)).orElseThrow();
        s2row.setEffectiveAt(Instant.now().minus(java.time.Duration.ofHours(80)));
        sanctionRepository.save(s2row);
        Map<String, Object> late = postExpect("/api/v1/sanctions/" + s2.get(0) + "/appeals",
                appealBody, user.accessToken(), 409);
        assertEquals("APPEAL_WINDOW_CLOSED", late.get("code"));

        // 减轻：新处罚 s3，期限改 1 天
        List<Long> s3 = sanctionUser(admin().accessToken(), user.userId(), "L2",
                List.of("PUBLISH_BAN"), 3);
        Map<String, Object> a2 = postExpect("/api/v1/sanctions/" + s3.get(0) + "/appeals",
                appealBody, user.accessToken(), 201);
        long appeal2Id = Long.parseLong(String.valueOf(a2.get("id")));
        Map<String, Object> reduced = new HashMap<>();
        reduced.put("result", "REDUCED");
        reduced.put("note", "情节较轻，减轻期限");
        reduced.put("reduced", Map.of("durationDays", 1));
        postExpect("/api/v1/admin/appeals/" + appeal2Id + "/review", reduced, admin().accessToken(), 200);
        Sanction s3after = sanctionRepository.findById(s3.get(0)).orElseThrow();
        assertNotNull(s3after.getExpiresAt());
        assertTrue(java.time.Duration.between(s3after.getEffectiveAt(), s3after.getExpiresAt())
                .compareTo(java.time.Duration.ofDays(1)) == 0, "REDUCED 期限应为 1 天");
        // 已复核的申诉不能重复复核
        assertEquals(409, postStatus("/api/v1/admin/appeals/" + appeal2Id + "/review", reduced, admin().accessToken()));
    }
}
