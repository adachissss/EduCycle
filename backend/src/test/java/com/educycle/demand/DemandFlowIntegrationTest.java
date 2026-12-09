package com.educycle.demand;

import com.educycle.testing.MySqlTestDatabase;
import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.demand.service.DemandExpiryTask;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage F 验收（08 §4）：发布校验与限流、审核（通过/驳回→修改→重提）、
 * 列表过滤、规则匹配（硬条件/未知属性不满足/软条件提示）、
 * 关闭与解决、下单来源留痕、到期任务。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.captcha.enabled=false",
        "educycle.file.dir=./target/test-files-demand",
        "educycle.rate-limit.login-per-minute=200",
        "educycle.rate-limit.register-per-hour=200",
        "educycle.rate-limit.verification-per-day=100",
        "educycle.rate-limit.demand-per-day=5"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DemandFlowIntegrationTest {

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
    RentalDemandRepository demandRepository;

    @Autowired
    DemandExpiryTask demandExpiryTask;

    final RestTemplate rest;
    final AtomicInteger studentNo = new AtomicInteger(80000001);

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
        u.setUsername("admin_demand");
        u.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("admin12345"));
        u.setNickname("管理员");
        u.setRole(Role.ADMIN);
        u.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(u);
        admin = login("admin_demand", "admin12345");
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

    // ---------- 商品/需求辅助 ----------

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

    /** 发布并审核通过的正装商品。attrs 按品类必填。 */
    String publishWearItem(TokenPair seller, String title, Map<String, String> attrs,
                           long dailyRent, long deposit) {
        long categoryId = categoryCodeId("FORMAL_WEAR", seller.accessToken());
        Map<String, Object> body = new HashMap<>();
        body.put("categoryId", categoryId);
        body.put("title", title);
        body.put("conditionGrade", "LIKE_NEW");
        body.put("forSale", false);
        body.put("forRent", true);
        body.put("dailyRentCents", dailyRent);
        body.put("depositCents", deposit);
        body.put("minRentDays", 1);
        body.put("maxRentDays", 30);
        body.put("attrs", attrs);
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

    long meetingPlaceId(TokenPair user) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> places =
                rest.exchange(url("/api/v1/meeting-places"), HttpMethod.GET,
                        new HttpEntity<>(jsonHeaders(user.accessToken())), List.class).getBody();
        return Long.parseLong(String.valueOf(places.get(0).get("id")));
    }

    Map<String, Object> baseDemand(TokenPair user, long categoryId) {
        Map<String, Object> m = new HashMap<>();
        m.put("categoryId", categoryId);
        m.put("title", "求租需求" + System.nanoTime() % 100000);
        m.put("purpose", "面试用");
        m.put("startDate", LocalDate.now().plusDays(1).toString());
        m.put("returnDate", LocalDate.now().plusDays(3).toString());
        m.put("maxDailyRentCents", 1000L);
        m.put("requiredAttrs", Map.of("size", "M"));
        m.put("submit", false);
        return m;
    }

    @SuppressWarnings("unchecked")
    long demandIdByTitle(String token, String title) {
        Map<String, Object> mine = getJson("/api/v1/demands/mine?status=all", token);
        for (Object o : (List<?>) mine.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (title.equals(m.get("title"))) {
                return Long.parseLong(String.valueOf(m.get("id")));
            }
        }
        throw new IllegalStateException("未找到需求 " + title);
    }

    // ---------- 用例 ----------

    @Test
    @Order(1)
    void publishRequiresVerifiedAndValidates() {
        registerStudent("d_unverified");
        TokenPair uv = login("d_unverified", "password123");
        Map<String, Object> body = baseDemand(uv, categoryCodeId("FORMAL_WEAR", uv.accessToken()));
        assertEquals(403, postStatus("/api/v1/demands", body, uv.accessToken()));

        TokenPair user = verifiedStudent("d_seller1");
        long wearId = categoryCodeId("FORMAL_WEAR", user.accessToken());

        // 品类未启用出租（临时用教材品类也启用，故直接校验其他规则）
        Map<String, Object> bad1 = baseDemand(user, wearId);
        bad1.put("startDate", LocalDate.now().minusDays(1).toString());
        assertEquals(400, postStatus("/api/v1/demands", bad1, user.accessToken()));

        Map<String, Object> bad2 = baseDemand(user, wearId);
        bad2.put("returnDate", LocalDate.now().plusDays(1).toString());
        assertEquals(400, postStatus("/api/v1/demands", bad2, user.accessToken()));

        // 未知属性 key
        Map<String, Object> bad3 = baseDemand(user, wearId);
        bad3.put("requiredAttrs", Map.of("notAKey", "x"));
        assertEquals(400, postStatus("/api/v1/demands", bad3, user.accessToken()));

        // select 取值越界
        Map<String, Object> bad4 = baseDemand(user, wearId);
        bad4.put("requiredAttrs", Map.of("size", "9XL"));
        assertEquals(400, postStatus("/api/v1/demands", bad4, user.accessToken()));

        // 负预算
        Map<String, Object> bad5 = baseDemand(user, wearId);
        bad5.put("depositBudgetCents", -1L);
        assertEquals(400, postStatus("/api/v1/demands", bad5, user.accessToken()));

        // 限流（独立用户）：demand-per-day=5，前 5 次成功，第 6 次 429
        TokenPair rateUser = verifiedStudent("d_rate_user");
        for (int i = 0; i < 5; i++) {
            Map<String, Object> ok = baseDemand(rateUser, wearId);
            ok.put("title", "限流需求" + i);
            assertEquals(201, postStatus("/api/v1/demands", ok, rateUser.accessToken()),
                    "第 " + (i + 1) + " 次发布应成功");
        }
        Map<String, Object> sixth = baseDemand(rateUser, wearId);
        sixth.put("title", "限流需求X");
        assertEquals(429, postStatus("/api/v1/demands", sixth, rateUser.accessToken()));
    }

    @Test
    @Order(2)
    void reviewFlowRejectModifyResubmit() {
        TokenPair user = verifiedStudent("d_seller2");
        long wearId = categoryCodeId("FORMAL_WEAR", user.accessToken());
        Map<String, Object> body = baseDemand(user, wearId);
        String title = (String) body.get("title");
        body.put("submit", true);
        Map<String, Object> created = postJson("/api/v1/demands", body, user.accessToken());
        assertEquals("PENDING", created.get("status"));
        long demandId = Long.parseLong(String.valueOf(created.get("id")));

        // 学生端列表只含 ACTIVE：草稿/待审不出现
        Map<String, Object> list = getJson("/api/v1/demands", user.accessToken());
        for (Object o : (List<?>) list.get("items")) {
            assertEquals(String.valueOf(demandId), String.valueOf(((Map<?, ?>) o).get("id")), "非 ACTIVE 需求不应出现在列表");
        }

        // 后台驳回 → DRAFT + 原因可见
        assertEquals(200, postStatus("/api/v1/admin/demands/" + demandId + "/reject",
                Map.of("reason", "标题不够清晰"), admin().accessToken()));
        Map<String, Object> mine = getJson("/api/v1/demands/mine?status=draft", user.accessToken());
        boolean found = false;
        for (Object o : (List<?>) mine.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (String.valueOf(demandId).equals(m.get("id"))) {
                found = true;
                assertEquals("DRAFT", m.get("status"));
                assertEquals("标题不够清晰", m.get("reviewReason"));
            }
        }
        assertTrue(found, "驳回后应退回草稿且原因可见");

        // 修改后重新提交 → PENDING
        Map<String, Object> patch = baseDemand(user, wearId);
        patch.put("title", "修改后的求租标题");
        Map<String, Object> patched = patchJson("/api/v1/demands/" + demandId, patch, user.accessToken());
        assertEquals("DRAFT", patched.get("status"));
        assertEquals(200, postStatus("/api/v1/demands/" + demandId + "/submit", Map.of(), user.accessToken()));

        RentalDemand submitted = demandRepository.findById(demandId).orElseThrow();
        assertNull(submitted.getReviewReason());
        assertNull(submitted.getReviewedBy());
        assertNull(submitted.getReviewedAt());

        // 通过 → ACTIVE，学生端列表可见
        assertEquals(200, postStatus("/api/v1/admin/demands/" + demandId + "/approve",
                Map.of(), admin().accessToken()));
        Map<String, Object> listAfter = getJson("/api/v1/demands?keyword=修改后的求租标题", user.accessToken());
        boolean visible = false;
        for (Object o : (List<?>) listAfter.get("items")) {
            if (String.valueOf(demandId).equals(String.valueOf(((Map<?, ?>) o).get("id")))) {
                visible = true;
            }
        }
        assertTrue(visible, "通过后应出现在学生端列表");

        // 发布者修改 ACTIVE 需求 → 回到 PENDING 重新审核
        patchJson("/api/v1/demands/" + demandId, patch, user.accessToken());
        Map<String, Object> adminList = getJson("/api/v1/admin/demands?status=pending", admin().accessToken());
        boolean backToPending = false;
        for (Object o : (List<?>) adminList.get("items")) {
            if (String.valueOf(demandId).equals(String.valueOf(((Map<?, ?>) o).get("id")))) {
                backToPending = true;
            }
        }
        assertTrue(backToPending, "修改 ACTIVE 需求应回到 PENDING");
    }

    @Test
    @Order(3)
    void matchesHardRulesAndSoftHints() {
        TokenPair user = verifiedStudent("d_match_user");
        TokenPair seller = verifiedStudent("d_match_seller");
        long wearId = categoryCodeId("FORMAL_WEAR", user.accessToken());

        // 候选商品：M 码 6 元/天 押金 10 元（满足）；L 码（不满足规格）；M 码 20 元/天（超预算）
        publishWearItem(seller, "匹配西装M", Map.of("size", "M", "color", "黑"), 600, 1000);
        publishWearItem(seller, "匹配西装L", Map.of("size", "L"), 500, 800);
        publishWearItem(seller, "匹配西装贵", Map.of("size", "M"), 2000, 500);
        // 已占用商品（直接改库存）：不应出现
        Map<String, Object> mine = getJson("/api/v1/items/mine", seller.accessToken());
        for (Object o : (List<?>) mine.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if ("匹配西装M".equals(m.get("title"))) {
                // 保留 M 商品可用；把“匹配西装贵”置为占用
            }
        }
        itemRepository.findAll().stream()
                .filter(i -> i.getTitle().equals("匹配西装贵"))
                .findFirst().ifPresent(i -> {
                    i.setAvailability(Availability.OCCUPIED);
                    itemRepository.save(i);
                });

        // 需求：size=M，日租预算 1000（10 元），押金预算 900 → 满足项押金超预算进 unmet
        Map<String, Object> body = baseDemand(user, wearId);
        String title = (String) body.get("title");
        body.put("maxDailyRentCents", 1000L);
        body.put("depositBudgetCents", 900L);
        body.put("requiredAttrs", Map.of("size", "M"));
        body.put("submit", true);
        Map<String, Object> created = postJson("/api/v1/demands", body, user.accessToken());
        long demandId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/admin/demands/" + demandId + "/approve",
                Map.of(), admin().accessToken()));

        Map<String, Object> matches = getJson("/api/v1/demands/" + demandId + "/matches", user.accessToken());
        List<?> candidates = (List<?>) matches.get("candidates");
        assertEquals(1, candidates.size(), "硬条件应只命中 1 件: " + candidates);
        Map<?, ?> c = (Map<?, ?>) candidates.get(0);
        assertEquals("匹配西装M", c.get("title"));
        assertEquals(600L, ((Number) c.get("dailyRentCents")).longValue());
        @SuppressWarnings("unchecked")
        List<String> reasons = (List<String>) c.get("matchReasons");
        assertTrue(reasons.stream().anyMatch(r -> r.contains("尺码 M 满足要求")), String.valueOf(reasons));
        @SuppressWarnings("unchecked")
        List<String> unmet = (List<String>) c.get("unmet");
        assertTrue(unmet.stream().anyMatch(r -> r.contains("高于预算")), String.valueOf(unmet));

        // 在 mapper 边界隔离 JSON 路径语义：带点和引号的键是完整的属性名，不是嵌套路径。
        long candidateId = Long.parseLong(String.valueOf(c.get("itemId")));
        var candidate = itemRepository.findById(candidateId).orElseThrow();
        var attrs = new HashMap<>(candidate.getAttrs());
        String literalKey = "fit.size\"label";
        attrs.put(literalKey, "细码");
        attrs.put("fit", Map.of("size\"label", "nested"));
        candidate.setAttrs(attrs);
        itemRepository.save(candidate);
        assertEquals(List.of(candidateId), demandRepository.matchCandidateIds(demandId, 2,
                Map.of("size", "M", literalKey, "细码"), 50));
        assertTrue(demandRepository.matchCandidateIds(demandId, 2,
                Map.of(literalKey, "nested"), 50).isEmpty());

        // 需求状态不变（点击候选不解决）
        assertEquals("ACTIVE", demandRepository.findById(demandId).orElseThrow().getStatus().name());

        // 无匹配：预算 1 分 → 空列表
        Map<String, Object> body2 = baseDemand(user, wearId);
        body2.put("title", "预算极低需求");
        body2.put("maxDailyRentCents", 1L);
        body2.put("submit", true);
        Map<String, Object> created2 = postJson("/api/v1/demands", body2, user.accessToken());
        long demandId2 = Long.parseLong(String.valueOf(created2.get("id")));
        assertEquals(200, postStatus("/api/v1/admin/demands/" + demandId2 + "/approve",
                Map.of(), admin().accessToken()));
        Map<String, Object> empty = getJson("/api/v1/demands/" + demandId2 + "/matches", user.accessToken());
        assertEquals(0, ((Number) empty.get("count")).intValue());
    }

    @Test
    @Order(4)
    void orderFromDemandAndTrace() {
        TokenPair buyer = verifiedStudent("d_order_buyer");
        TokenPair seller = verifiedStudent("d_order_seller");
        long wearId = categoryCodeId("FORMAL_WEAR", buyer.accessToken());

        Map<String, Object> body = baseDemand(buyer, wearId);
        String title = (String) body.get("title");
        body.put("maxDailyRentCents", 1000L);
        body.put("requiredAttrs", Map.of("size", "M"));
        body.put("submit", true);
        Map<String, Object> created = postJson("/api/v1/demands", body, buyer.accessToken());
        long demandId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/admin/demands/" + demandId + "/approve",
                Map.of(), admin().accessToken()));

        long itemId = Long.parseLong(publishWearItem(seller, "订单西装M", Map.of("size", "M"), 600, 1000));
        // 现行入口：求租发布者从匹配建立 DEMAND 会话，物主在会话内发起租赁约定。
        var conversation = postJson("/api/v1/conversations",
                Map.of("kind", "DEMAND", "sourceDemandId", demandId, "itemId", itemId), buyer.accessToken());
        assertNotNull(conversation.get("id"), conversation::toString);
        String conversationId = String.valueOf(conversation.get("id"));
        Map<String, Object> agreement = new HashMap<>();
        agreement.put("orderType", "RENTAL");
        agreement.put("itemId", itemId);
        agreement.put("startDate", LocalDate.now().plusDays(1).toString());
        agreement.put("rentDays", 2);
        agreement.put("meetingPlaceId", meetingPlaceId(buyer));
        agreement.put("meetingTime", Instant.now().plusSeconds(7200).toString());
        agreement.put("idempotencyKey", "demand-trace-" + System.nanoTime());
        var order = postJson("/api/v1/conversations/" + conversationId + "/agreements", agreement, seller.accessToken());
        assertNotNull(order.get("id"), order::toString);
        var detail = getJson("/api/v1/orders/" + order.get("id"), buyer.accessToken());
        assertEquals(String.valueOf(demandId), detail.get("sourceDemandId"));
        assertEquals(conversationId, detail.get("sourceConversationId"));
        assertEquals(title, ((Map<?, ?>) detail.get("sourceDemand")).get("title"));

        // 他人不能以该草稿建立求租会话；即使是发布者，未审核的需求也不可交易。
        TokenPair other = verifiedStudent("d_order_other");
        Map<String, Object> draft = baseDemand(other, wearId);
        draft.put("submit", false);
        var otherDraft = postJson("/api/v1/demands", draft, other.accessToken());
        assertNotNull(otherDraft.get("id"), otherDraft::toString);
        var foreign = Map.of("kind", "DEMAND", "sourceDemandId", otherDraft.get("id"), "itemId", itemId);
        assertEquals(403, postStatus("/api/v1/conversations", foreign, buyer.accessToken()));
        assertEquals(409, postStatus("/api/v1/conversations", foreign, other.accessToken()));

        // 普通商品会话也不能用请求体指定他人的草稿来发起约定。
        var itemConversation = postJson("/api/v1/conversations", Map.of("kind", "ITEM", "itemId", itemId),
                buyer.accessToken());
        assertNotNull(itemConversation.get("id"), itemConversation::toString);
        agreement.put("sourceDemandId", otherDraft.get("id"));
        agreement.put("idempotencyKey", "demand-foreign-" + System.nanoTime());
        var denied = rest.exchange(url("/api/v1/conversations/" + itemConversation.get("id") + "/agreements"),
                HttpMethod.POST, new HttpEntity<>(agreement, jsonHeaders(buyer.accessToken())), Map.class);
        assertEquals(409, denied.getStatusCode().value());
        assertEquals("DEMAND_NOT_ACTIVE", denied.getBody().get("code"));
    }

    @Test
    @Order(5)
    void closeAndResolve() {
        TokenPair user = verifiedStudent("d_close_user");
        long wearId = categoryCodeId("FORMAL_WEAR", user.accessToken());
        Map<String, Object> body = baseDemand(user, wearId);
        body.put("submit", true);
        Map<String, Object> created = postJson("/api/v1/demands", body, user.accessToken());
        long demandId = Long.parseLong(String.valueOf(created.get("id")));
        assertEquals(200, postStatus("/api/v1/admin/demands/" + demandId + "/approve",
                Map.of(), admin().accessToken()));

        // resolved → RESOLVED
        assertEquals(200, postStatus("/api/v1/demands/" + demandId + "/close",
                Map.of("resolved", true), user.accessToken()));
        RentalDemand d = demandRepository.findById(demandId).orElseThrow();
        assertEquals(DemandStatus.RESOLVED, d.getStatus());
        assertNotNull(d.getResolvedAt());

        // 终态再关闭 → 409
        assertEquals(409, postStatus("/api/v1/demands/" + demandId + "/close",
                Map.of("resolved", false), user.accessToken()));

        // 普通关闭
        Map<String, Object> body2 = baseDemand(user, wearId);
        body2.put("submit", true);
        Map<String, Object> created2 = postJson("/api/v1/demands", body2, user.accessToken());
        long demandId2 = Long.parseLong(String.valueOf(created2.get("id")));
        assertEquals(200, postStatus("/api/v1/admin/demands/" + demandId2 + "/approve",
                Map.of(), admin().accessToken()));
        assertEquals(200, postStatus("/api/v1/demands/" + demandId2 + "/close", Map.of(), user.accessToken()));
        assertEquals(DemandStatus.CLOSED, demandRepository.findById(demandId2).orElseThrow().getStatus());
    }

    @Test
    @Order(6)
    void expiryTask() {
        // 直接造一条已过期的 ACTIVE 需求
        RentalDemand d = new RentalDemand();
        d.setPublisherId(userRepository.findByUsername("d_seller2").orElseThrow().getId());
        d.setCategoryId(categoryCodeId("FORMAL_WEAR", admin().accessToken()));
        d.setTitle("过期需求");
        d.setStartDate(LocalDate.now().minusDays(30));
        d.setReturnDate(LocalDate.now().minusDays(28));
        d.setMaxDailyRentCents(1000L);
        d.setStatus(DemandStatus.ACTIVE);
        d.setExpiresAt(Instant.now().minusSeconds(60));
        demandRepository.save(d);

        demandExpiryTask.expireDemands();
        assertEquals(DemandStatus.EXPIRED,
                demandRepository.findById(d.getId()).orElseThrow().getStatus());
    }
}
