package com.educycle.catalog;

import com.educycle.testing.MySqlTestDatabase;
import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.repository.ItemRepository;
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

import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage B 验收（03 §4）：品类与商品全流程——发布校验、审核（通过/驳回/重审）、
 * 上下架、交易中约束、品类配置维护。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.captcha.enabled=false",
        "educycle.file.dir=./target/test-files-catalog",
        "educycle.rate-limit.login-per-minute=100",
        "educycle.rate-limit.register-per-hour=100",
        "educycle.rate-limit.verification-per-day=50"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CatalogFlowIntegrationTest {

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
    com.educycle.governance.repository.SanctionRepository sanctionRepository;

    final RestTemplate rest;
    final AtomicInteger studentNo = new AtomicInteger(60000001);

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

    record TokenPair(String accessToken, String refreshToken) {
    }

    // ---------- 基础辅助 ----------

    @SuppressWarnings("unchecked")
    TokenPair login(String username, String password) {
        Map<?, ?> body = rest.postForObject(url("/api/v1/auth/login"),
                Map.of("username", username, "password", password), Map.class);
        assertTrue(body != null, "登录响应为空");
        return new TokenPair((String) body.get("accessToken"), (String) body.get("refreshToken"));
    }

    void registerStudent(String username) {
        rest.postForObject(url("/api/v1/auth/register"),
                Map.of("username", username, "password", "password123", "nickname", "u_" + username), Map.class);
    }

    TokenPair admin;

    /** 后台管理员（惰性创建并缓存）。 */
    synchronized TokenPair admin() {
        if (admin != null) {
            return admin;
        }
        AppUser u = new AppUser();
        u.setUsername("admin_catalog");
        u.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("admin12345"));
        u.setNickname("管理员");
        u.setRole(Role.ADMIN);
        u.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(u);
        admin = login("admin_catalog", "admin12345");
        return admin;
    }

    /** 注册并完成校园认证（提交 → 后台审核通过）。 */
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

    @SuppressWarnings("unchecked")
    Map<String, Object> getJson(String path, String token) {
        HttpHeaders headers = token == null ? new HttpHeaders() : jsonHeaders(token);
        return rest.exchange(url(path), HttpMethod.GET, new HttpEntity<>(headers), Map.class).getBody();
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> patchJson(String path, Object body, String token) {
        return rest.exchange(url(path), HttpMethod.PATCH, new HttpEntity<>(body, jsonHeaders(token)), Map.class).getBody();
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

    // ---------- 用例 ----------

    @Test
    @Order(1)
    void categoriesSeeded() {
        registerStudent("cat_student");
        TokenPair t = login("cat_student", "password123");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> categories =
                rest.exchange(url("/api/v1/categories"), HttpMethod.GET,
                        new HttpEntity<>(jsonHeaders(t.accessToken())), List.class).getBody();
        assertEquals(3, categories.size());
        Map<String, Map<String, Object>> byCode = new HashMap<>();
        for (Map<String, Object> m : categories) {
            byCode.put((String) m.get("code"), m);
        }
        assertTrue(byCode.containsKey("TEXTBOOK"));
        assertTrue(byCode.containsKey("FORMAL_WEAR"));
        assertTrue(byCode.containsKey("DIGITAL_ACCESSORY"));
        assertTrue(((List<?>) byCode.get("TEXTBOOK").get("attributeSchema")).size() > 0);
        assertEquals(true, byCode.get("TEXTBOOK").get("saleEnabled"));
    }

    @Test
    @Order(2)
    void publishRequiresVerified() {
        registerStudent("unverified_seller");
        TokenPair t = login("unverified_seller", "password123");
        long textbookId = categoryCodeId("TEXTBOOK", t.accessToken());
        ResponseEntity<Map> resp = rest.exchange(url("/api/v1/items"), HttpMethod.POST,
                new HttpEntity<>(basePublish(textbookId, "高等数学"), jsonHeaders(t.accessToken())), Map.class);
        assertEquals(403, resp.getStatusCode().value());
        assertEquals("VERIFICATION_REQUIRED", resp.getBody().get("code"));
    }

    @Test
    @Order(3)
    void publishValidation() {
        TokenPair a = verifiedStudent("seller_a");
        TokenPair b = verifiedStudent("buyer_b");
        String imgA = uploadPng(a.accessToken(), "a1.png", "item_image");
        String avatarA = uploadPng(a.accessToken(), "ava.png", "avatar");
        String imgB = uploadPng(b.accessToken(), "b1.png", "item_image");
        long textbookId = categoryCodeId("TEXTBOOK", a.accessToken());
        long wearId = categoryCodeId("FORMAL_WEAR", a.accessToken());

        // 至少一种交易方式
        Map<String, Object> none = basePublish(textbookId, "教材1");
        none.put("forSale", false);
        none.put("forRent", false);
        assertEquals(400, postStatus("/api/v1/items", none, a.accessToken()));

        // 出售需价格
        Map<String, Object> noPrice = basePublish(textbookId, "教材1");
        noPrice.put("salePriceCents", null);
        assertEquals(400, postStatus("/api/v1/items", noPrice, a.accessToken()));

        // 出租需日租金
        Map<String, Object> noRent = basePublish(textbookId, "教材1");
        noRent.put("forSale", false);
        noRent.put("forRent", true);
        assertEquals(400, postStatus("/api/v1/items", noRent, a.accessToken()));

        // 缺少必填属性（TEXTBOOK 书名必填）
        Map<String, Object> noRequired = basePublish(textbookId, "教材1");
        noRequired.put("attrs", null);
        assertEquals(400, postStatus("/api/v1/items", noRequired, a.accessToken()));

        // 纯出售商品负押金 400（非出租也校验）
        Map<String, Object> negDeposit = basePublish(textbookId, "教材1");
        negDeposit.put("depositCents", -1L);
        assertEquals(400, postStatus("/api/v1/items", negDeposit, a.accessToken()));

        // 未知品类属性
        Map<String, Object> unknown = basePublish(textbookId, "教材1");
        unknown.put("attrs", Map.of("notAKey", "x"));
        assertEquals(400, postStatus("/api/v1/items", unknown, a.accessToken()));

        // select 取值越界
        Map<String, Object> badSelect = basePublish(wearId, "西装1");
        badSelect.put("attrs", Map.of("size", "9XL"));
        assertEquals(400, postStatus("/api/v1/items", badSelect, a.accessToken()));

        // 图片必须本人
        Map<String, Object> otherFile = basePublish(textbookId, "教材1");
        otherFile.put("imageFileIds", List.of(Long.valueOf(imgB)));
        assertEquals(400, postStatus("/api/v1/items", otherFile, a.accessToken()));

        // 图片必须 item_image 用途
        Map<String, Object> avatarFile = basePublish(textbookId, "教材1");
        avatarFile.put("imageFileIds", List.of(Long.valueOf(avatarA)));
        assertEquals(400, postStatus("/api/v1/items", avatarFile, a.accessToken()));

        // 图片数量 ≤ 9
        List<Long> ten = new java.util.ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            ten.add(Long.valueOf(uploadPng(a.accessToken(), "t" + i + ".png", "item_image")));
        }
        Map<String, Object> tooMany = basePublish(textbookId, "教材1");
        tooMany.put("imageFileIds", ten);
        assertEquals(400, postStatus("/api/v1/items", tooMany, a.accessToken()));
    }

    @Test
    @Order(4)
    void publishApproveFlow() {
        TokenPair a = login("seller_a", "password123");
        TokenPair b = login("buyer_b", "password123");
        String imgA = uploadPng(a.accessToken(), "book1.png", "item_image");
        long textbookId = categoryCodeId("TEXTBOOK", a.accessToken());

        Map<String, Object> req = basePublish(textbookId, "高等数学 第七版");
        req.put("description", "九成新，无笔记");
        req.put("imageFileIds", List.of(Long.valueOf(imgA)));
        req.put("attrs", Map.of("title", "高等数学"));
        ResponseEntity<Map> created = rest.exchange(url("/api/v1/items"), HttpMethod.POST,
                new HttpEntity<>(req, jsonHeaders(a.accessToken())), Map.class);
        assertEquals(201, created.getStatusCode().value());
        assertEquals("PENDING", created.getBody().get("reviewStatus"));
        String itemId = String.valueOf(created.getBody().get("id"));

        // 未通过审核不公开
        Map<String, Object> search = getJson("/api/v1/items?keyword=高等数学", a.accessToken());
        assertEquals(0, ((Number) search.get("total")).intValue());

        // 我的商品：PENDING
        Map<String, Object> mine = getJson("/api/v1/items/mine?status=pending", a.accessToken());
        assertEquals(1, ((Number) mine.get("total")).intValue());

        // 物主详情含审核状态；他人 404
        Map<String, Object> detail = getJson("/api/v1/items/" + itemId, a.accessToken());
        assertEquals("PENDING", detail.get("reviewStatus"));
        ResponseEntity<String> other = rest.exchange(url("/api/v1/items/" + itemId),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(b.accessToken())), String.class);
        assertEquals(404, other.getStatusCode().value());

        // 待审期间非物主不可读商品图
        ResponseEntity<String> imgDenied = rest.exchange(url("/api/v1/files/" + imgA + "/content"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(b.accessToken())), String.class);
        assertEquals(404, imgDenied.getStatusCode().value());

        // 后台：待审列表 + 详情
        Map<String, Object> pending = getJson("/api/v1/admin/items?reviewStatus=PENDING&keyword=高等数学", admin().accessToken());
        assertEquals(1, ((Number) pending.get("total")).intValue());
        // 小写参数归一化后同样生效
        Map<String, Object> pendingLower = getJson("/api/v1/admin/items?reviewStatus=pending&keyword=高等数学", admin().accessToken());
        assertEquals(1, ((Number) pendingLower.get("total")).intValue());
        Map<?, ?> adminRow = (Map<?, ?>) ((List<?>) pending.get("items")).get(0);
        assertEquals("seller_a", ((Map<?, ?>) adminRow.get("owner")).get("username"));
        Map<String, Object> adminDetail = getJson("/api/v1/admin/items/" + itemId, admin().accessToken());
        assertEquals(0L, ((Number) adminDetail.get("relatedOrderCount")).longValue());
        assertEquals("seller_a", adminDetail.get("ownerUsername"));

        // 审核通过
        ResponseEntity<String> approved = rest.exchange(url("/api/v1/admin/items/" + itemId + "/approve"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(admin().accessToken())), String.class);
        assertEquals(200, approved.getStatusCode().value());

        // 公开可见
        search = getJson("/api/v1/items?keyword=高等数学", b.accessToken());
        assertEquals(1, ((Number) search.get("total")).intValue());
        Map<?, ?> listItem = (Map<?, ?>) ((List<?>) search.get("items")).get(0);
        assertEquals(List.of(imgA), ((List<?>) listItem.get("images")).stream().map(String::valueOf).toList());

        // 他人详情可见（无审核字段）
        Map<String, Object> publicDetail = getJson("/api/v1/items/" + itemId, b.accessToken());
        assertEquals("高等数学 第七版", publicDetail.get("title"));
        assertFalse(publicDetail.containsKey("reviewStatus"));

        // 通过后非物主可读商品图
        ResponseEntity<byte[]> imgOk = rest.exchange(url("/api/v1/files/" + imgA + "/content"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(b.accessToken())), byte[].class);
        assertEquals(200, imgOk.getStatusCode().value());

        // 物主收到 ITEM_APPROVED 通知
        Map<String, Object> notifications = getJson("/api/v1/notifications", a.accessToken());
        boolean found = false;
        for (Object o : (List<?>) notifications.get("items")) {
            Map<?, ?> n = (Map<?, ?>) o;
            if ("ITEM_APPROVED".equals(n.get("eventType")) && itemId.equals(String.valueOf(n.get("refId")))) {
                found = true;
            }
        }
        assertTrue(found, "物主应收到 ITEM_APPROVED 通知");
    }

    @Test
    @Order(5)
    void priceEditNoRereviewContentEditRereview() {
        TokenPair a = login("seller_a", "password123");
        String itemId = approvedItemId("高等数学 第七版", a.accessToken());

        // 仅改价格：不触发重审
        Map<String, Object> priceEdit = patchJson("/api/v1/items/" + itemId,
                Map.of("salePriceCents", 95000L), a.accessToken());
        assertEquals("APPROVED", priceEdit.get("reviewStatus"));

        // 空标题 400
        assertEquals(400, patchStatus("/api/v1/items/" + itemId, Map.of("title", ""), a.accessToken()));
        assertEquals(400, patchStatus("/api/v1/items/" + itemId, Map.of("title", "   "), a.accessToken()));

        // 改标题：回 PENDING 重审
        Map<String, Object> titleEdit = patchJson("/api/v1/items/" + itemId,
                Map.of("title", "高等数学 第七版（修订）"), a.accessToken());
        assertEquals("PENDING", titleEdit.get("reviewStatus"));
        // 重新读取数据库，防止仅在内存中清除了上次审核信息。
        var pending = itemRepository.findById(Long.valueOf(itemId)).orElseThrow();
        assertNull(pending.getReviewedBy());
        assertNull(pending.getReviewedAt());


        // 空标题（含纯空白）400
        assertEquals(400, patchStatus("/api/v1/items/" + itemId, Map.of("title", ""), a.accessToken()));
        assertEquals(400, patchStatus("/api/v1/items/" + itemId, Map.of("title", "   "), a.accessToken()));
    }

    @Test
    @Order(6)
    void draftPublishAndShelf() {
        TokenPair a = login("seller_a", "password123");
        long textbookId = categoryCodeId("TEXTBOOK", a.accessToken());

        // 草稿发布
        Map<String, Object> req = basePublish(textbookId, "线性代数");
        req.put("submit", false);
        Map<String, Object> draft = postJson("/api/v1/items", req, a.accessToken());
        assertEquals("DRAFT", draft.get("reviewStatus"));
        String draftId = String.valueOf(draft.get("id"));

        // 草稿期间品类关闭出售 → 提交重新校验 400
        assertEquals(200, putStatus("/api/v1/admin/categories/" + textbookId,
                Map.of("saleEnabled", false, "rentalEnabled", true)));
        assertEquals(400, postStatus("/api/v1/items/" + draftId + "/publish", Map.of(), a.accessToken()));
        assertEquals(200, putStatus("/api/v1/admin/categories/" + textbookId,
                Map.of("saleEnabled", true, "rentalEnabled", true)));

        // 草稿提交审核
        Map<String, Object> submitted = postJson("/api/v1/items/" + draftId + "/publish", Map.of(), a.accessToken());
        assertEquals("PENDING", submitted.get("reviewStatus"));
        // 非草稿不可重复提交
        assertEquals(409, postStatus("/api/v1/items/" + draftId + "/publish", Map.of(), a.accessToken()));
        adminApproveItem(draftId);

        // 主商品：重新审核通过后走上下架
        String mainItemId = approvedItemId("高等数学 第七版（修订）", a.accessToken());
        adminApproveItem(mainItemId);

        // 在售中重复上架 409
        assertEquals(409, postStatus("/api/v1/items/" + mainItemId + "/shelf", Map.of("on", true), a.accessToken()));
        // 下架
        Map<String, Object> shelfOff = postJson("/api/v1/items/" + mainItemId + "/shelf", Map.of("on", false), a.accessToken());
        assertEquals("OFF_SHELF", shelfOff.get("availability"));
        // 下架期间公开列表不可见
        Map<String, Object> search = getJson("/api/v1/items?keyword=高等数学", a.accessToken());
        assertEquals(0, ((Number) search.get("total")).intValue());
        // 重复下架 409
        assertEquals(409, postStatus("/api/v1/items/" + mainItemId + "/shelf", Map.of("on", false), a.accessToken()));
        // 重新上架（需 APPROVED 且 OFF_SHELF）
        Map<String, Object> shelfOn = postJson("/api/v1/items/" + mainItemId + "/shelf", Map.of("on", true), a.accessToken());
        assertEquals("AVAILABLE", shelfOn.get("availability"));

        // 草稿经审核通过后可下架
        Map<String, Object> shelfDraft = postJson("/api/v1/items/" + draftId + "/shelf", Map.of("on", false), a.accessToken());
        assertEquals("OFF_SHELF", shelfDraft.get("availability"));
    }

    @Test
    @Order(7)
    void rejectFlow() {
        TokenPair b = login("buyer_b", "password123");
        long textbookId = categoryCodeId("TEXTBOOK", b.accessToken());
        Map<String, Object> req = basePublish(textbookId, "概率论与数理统计");
        Map<String, Object> created = postJson("/api/v1/items", req, b.accessToken());
        String itemId = String.valueOf(created.get("id"));

        // 驳回需 reason
        assertEquals(400, restStatus("/api/v1/admin/items/" + itemId + "/reject", Map.of("reason", "")));
        // 驳回
        rest.exchange(url("/api/v1/admin/items/" + itemId + "/reject"),
                HttpMethod.POST, new HttpEntity<>(Map.of("reason", "图片模糊"), jsonHeaders(admin().accessToken())), String.class);

        Map<String, Object> mine = getJson("/api/v1/items/mine?status=rejected", b.accessToken());
        assertEquals(1, ((Number) mine.get("total")).intValue());
        Map<?, ?> row = (Map<?, ?>) ((List<?>) mine.get("items")).get(0);
        assertEquals("REJECTED", row.get("reviewStatus"));
        assertEquals("OFF_SHELF", row.get("availability"));
        assertEquals("图片模糊", row.get("reviewReason"));

        // 他人不可见
        TokenPair a = login("seller_a", "password123");
        ResponseEntity<String> other = rest.exchange(url("/api/v1/items/" + itemId),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(a.accessToken())), String.class);
        assertEquals(404, other.getStatusCode().value());

        // 物主收到 ITEM_REJECTED 通知
        Map<String, Object> notifications = getJson("/api/v1/notifications", b.accessToken());
        boolean found = false;
        for (Object o : (List<?>) notifications.get("items")) {
            Map<?, ?> n = (Map<?, ?>) o;
            if ("ITEM_REJECTED".equals(n.get("eventType"))) {
                found = true;
            }
        }
        assertTrue(found, "物主应收到 ITEM_REJECTED 通知");

        // 编辑内容 → 重新进入 PENDING，再次通过
        Map<String, Object> edit = patchJson("/api/v1/items/" + itemId,
                Map.of("title", "概率论与数理统计（第二版）"), b.accessToken());
        assertEquals("PENDING", edit.get("reviewStatus"));
        adminApproveItem(itemId);
        // 通过后 availability 仍为 OFF_SHELF（驳回时已下架），需手动上架
        Map<String, Object> detail = getJson("/api/v1/items/" + itemId, b.accessToken());
        assertEquals("OFF_SHELF", detail.get("availability"));
        Map<String, Object> shelf = postJson("/api/v1/items/" + itemId + "/shelf", Map.of("on", true), b.accessToken());
        assertEquals("AVAILABLE", shelf.get("availability"));
    }

    @Test
    @Order(8)
    void inTradeBlocksEditShelfTakedown() {
        TokenPair a = login("seller_a", "password123");
        String itemId = approvedItemId("高等数学 第七版（修订）", a.accessToken());
        itemRepository.findById(Long.valueOf(itemId)).ifPresent(it -> {
            it.setAvailability(Availability.OCCUPIED);
            itemRepository.save(it);
        });

        // 交易中：编辑/下架/违规下架均 409
        assertEquals(409, patchStatus("/api/v1/items/" + itemId, Map.of("title", "改不动了"), a.accessToken()));
        assertEquals(409, postStatus("/api/v1/items/" + itemId + "/shelf", Map.of("on", false), a.accessToken()));
        ResponseEntity<Map> takedown = rest.exchange(url("/api/v1/admin/items/" + itemId + "/takedown"),
                HttpMethod.POST, new HttpEntity<>(Map.of("reason", "违规"), jsonHeaders(admin().accessToken())), Map.class);
        assertEquals(409, takedown.getStatusCode().value());

        itemRepository.findById(Long.valueOf(itemId)).ifPresent(it -> {
            it.setAvailability(Availability.AVAILABLE);
            itemRepository.save(it);
        });
    }

    @Test
    @Order(9)
    void takedownFlow() {
        TokenPair a = login("seller_a", "password123");
        String itemId = approvedItemId("高等数学 第七版（修订）", a.accessToken());

        // 违规下架（AVAILABLE）
        ResponseEntity<String> ok = rest.exchange(url("/api/v1/admin/items/" + itemId + "/takedown"),
                HttpMethod.POST, new HttpEntity<>(Map.of("reason", "描述不符"), jsonHeaders(admin().accessToken())), String.class);
        assertEquals(200, ok.getStatusCode().value());
        Map<String, Object> detail = getJson("/api/v1/items/" + itemId, a.accessToken());
        assertEquals("OFF_SHELF", detail.get("availability"));

        // 重复下架 409
        ResponseEntity<Map> again = rest.exchange(url("/api/v1/admin/items/" + itemId + "/takedown"),
                HttpMethod.POST, new HttpEntity<>(Map.of("reason", "再来一次"), jsonHeaders(admin().accessToken())), Map.class);
        assertEquals(409, again.getStatusCode().value());

        // 物主重新上架
        Map<String, Object> shelf = postJson("/api/v1/items/" + itemId + "/shelf", Map.of("on", true), a.accessToken());
        assertEquals("AVAILABLE", shelf.get("availability"));

        // 审计可查
        Map<String, Object> audit = getJson("/api/v1/admin/audit-logs?action=ITEM_TAKE_DOWN", admin().accessToken());
        assertTrue(((Number) audit.get("total")).intValue() >= 1);
    }

    @Test
    @Order(10)
    void categoryUpdate() {
        long textbookId = categoryCodeId("TEXTBOOK", admin().accessToken());
        TokenPair c = verifiedStudent("buyer_c");

        // 属性 key 重复
        Map<String, Object> dupKey = new HashMap<>();
        dupKey.put("attributeSchema", List.of(
                Map.of("key", "k", "label", "K", "type", "text"),
                Map.of("key", "k", "label", "K2", "type", "text")));
        assertEquals(400, putStatus("/api/v1/admin/categories/" + textbookId, dupKey));

        // select 无 options
        Map<String, Object> noOptions = new HashMap<>();
        noOptions.put("attributeSchema", List.of(Map.of("key", "k", "label", "K", "type", "select")));
        assertEquals(400, putStatus("/api/v1/admin/categories/" + textbookId, noOptions));

        // 参考参数 min > max
        Map<String, Object> badRange = new HashMap<>();
        badRange.put("referencePrice", Map.of("saleRange", List.of(100L, 50L)));
        assertEquals(400, putStatus("/api/v1/admin/categories/" + textbookId, badRange));

        // 至少保留一种交易方式
        Map<String, Object> none = new HashMap<>();
        none.put("saleEnabled", false);
        none.put("rentalEnabled", false);
        assertEquals(400, putStatus("/api/v1/admin/categories/" + textbookId, none));

        // 关闭出租 → forRent 发布被拒；再恢复
        Map<String, Object> offRental = new HashMap<>();
        offRental.put("rentalEnabled", false);
        assertEquals(200, putStatus("/api/v1/admin/categories/" + textbookId, offRental));
        Map<String, Object> rentReq = basePublish(textbookId, "教材出租");
        rentReq.put("forSale", false);
        rentReq.put("forRent", true);
        rentReq.put("dailyRentCents", 300L);
        assertEquals(400, postStatus("/api/v1/items", rentReq, c.accessToken()));

        Map<String, Object> onRental = new HashMap<>();
        onRental.put("rentalEnabled", true);
        assertEquals(200, putStatus("/api/v1/admin/categories/" + textbookId, onRental));

        // 审计可查
        Map<String, Object> audit = getJson("/api/v1/admin/audit-logs?action=CATEGORY_UPDATE", admin().accessToken());
        assertTrue(((Number) audit.get("total")).intValue() >= 1);
    }

    @Test
    @Order(11)
    void searchFilters() {
        TokenPair c = login("buyer_c", "password123");
        long textbookId = categoryCodeId("TEXTBOOK", c.accessToken());

        // 纯出租商品上架
        Map<String, Object> rentReq = basePublish(textbookId, "离散数学 出租");
        rentReq.put("forSale", false);
        rentReq.put("forRent", true);
        rentReq.put("dailyRentCents", 300L);
        rentReq.put("minRentDays", 1);
        rentReq.put("maxRentDays", 7);
        String rentItemId = String.valueOf(postJson("/api/v1/items", rentReq, c.accessToken()).get("id"));
        adminApproveItem(rentItemId);

        // mode 非法 / 价格为负
        ResponseEntity<String> badMode = rest.exchange(url("/api/v1/items?mode=borrow"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(c.accessToken())), String.class);
        assertEquals(400, badMode.getStatusCode().value());
        ResponseEntity<String> negPrice = rest.exchange(url("/api/v1/items?priceMin=-1"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(c.accessToken())), String.class);
        assertEquals(400, negPrice.getStatusCode().value());

        // mode=rent 包含出租商品
        Map<String, Object> rentList = getJson("/api/v1/items?mode=rent", c.accessToken());
        boolean rentFound = false;
        for (Object o : (List<?>) rentList.get("items")) {
            if (rentItemId.equals(String.valueOf(((Map<?, ?>) o).get("id")))) {
                rentFound = true;
            }
        }
        assertTrue(rentFound, "mode=rent 应包含出租商品");

        // mode=sale 不含纯出租商品
        Map<String, Object> saleList = getJson("/api/v1/items?mode=sale", c.accessToken());
        for (Object o : (List<?>) saleList.get("items")) {
            assertFalse(rentItemId.equals(String.valueOf(((Map<?, ?>) o).get("id"))),
                    "mode=sale 不应包含纯出租商品");
        }

        // 价格过滤（出租按日租金 300 分）
        Map<String, Object> above = getJson("/api/v1/items?mode=rent&priceMin=1000", c.accessToken());
        for (Object o : (List<?>) above.get("items")) {
            assertFalse(rentItemId.equals(String.valueOf(((Map<?, ?>) o).get("id"))));
        }
        Map<String, Object> below = getJson("/api/v1/items?mode=rent&priceMax=500", c.accessToken());
        boolean found = false;
        for (Object o : (List<?>) below.get("items")) {
            if (rentItemId.equals(String.valueOf(((Map<?, ?>) o).get("id")))) {
                found = true;
            }
        }
        assertTrue(found, "priceMax=500 应包含日租金 300 的商品");

        // 关键词检索
        Map<String, Object> byKeyword = getJson("/api/v1/items?keyword=离散数学", c.accessToken());
        assertTrue(((Number) byKeyword.get("total")).intValue() >= 1);
    }


    @Test
    @Order(12)
    void listPaginationByItem() {
        TokenPair a = login("seller_a", "password123");
        long textbookId = categoryCodeId("TEXTBOOK", a.accessToken());

        // 23 个商品 × 3 图（旧实现按图片行分页会错乱）
        for (int i = 1; i <= 23; i++) {
            List<Long> imgs = new java.util.ArrayList<>();
            for (int k = 1; k <= 3; k++) {
                imgs.add(Long.valueOf(uploadPng(a.accessToken(), "pg" + i + "_" + k + ".png", "item_image")));
            }
            Map<String, Object> req = basePublish(textbookId, String.format("分页商品 %02d", i));
            req.put("imageFileIds", imgs);
            String id = String.valueOf(postJson("/api/v1/items", req, a.accessToken()).get("id"));
            adminApproveItem(id);
        }

        Map<String, Object> page1 = getJson("/api/v1/items?keyword=分页商品&size=20&page=0", a.accessToken());
        assertEquals(23, ((Number) page1.get("total")).intValue());
        List<?> items1 = (List<?>) page1.get("items");
        assertEquals(20, items1.size());
        Set<String> seen1 = new HashSet<>();
        for (Object o : items1) {
            Map<?, ?> m = (Map<?, ?>) o;
            seen1.add(String.valueOf(m.get("id")));
            assertEquals(3, ((List<?>) m.get("images")).size());
        }

        Map<String, Object> page2 = getJson("/api/v1/items?keyword=分页商品&size=20&page=1", a.accessToken());
        List<?> items2 = (List<?>) page2.get("items");
        assertEquals(3, items2.size());
        for (Object o : items2) {
            Map<?, ?> m = (Map<?, ?>) o;
            assertFalse(seen1.contains(String.valueOf(m.get("id"))), "同一商品出现在两页");
            assertEquals(3, ((List<?>) m.get("images")).size());
        }
    }

    // ---------- 业务辅助 ----------

    /** 基础发布体：出售 + 100 元 + TEXTBOOK 必填属性，submit=true。 */
    Map<String, Object> basePublish(long categoryId, String title) {
        Map<String, Object> m = new HashMap<>();
        m.put("categoryId", categoryId);
        m.put("title", title);
        m.put("conditionGrade", "LIKE_NEW");
        m.put("forSale", true);
        m.put("salePriceCents", 10000L);
        m.put("forRent", false);
        m.put("attrs", Map.of("title", "测试书名"));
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

    @Test
    @Order(13)
    void shelfRequiresPublishCapability() {
        TokenPair owner = verifiedStudent("shelf_guard");
        long categoryId = categoryCodeId("TEXTBOOK", owner.accessToken());
        String itemId = String.valueOf(postJson("/api/v1/items",
                basePublish(categoryId, "上架权限检查"), owner.accessToken()).get("id"));
        adminApproveItem(itemId);
        assertEquals(200, postStatus("/api/v1/items/" + itemId + "/shelf", Map.of("on", false), owner.accessToken()));
        AppUser user = userRepository.findByUsername("shelf_guard").orElseThrow();

        user.setAccountStatus(com.educycle.infrastructure.common.AccountStatus.SUSPENDED);
        userRepository.save(user);
        assertEquals(403, postStatus("/api/v1/items/" + itemId + "/shelf", Map.of("on", true), owner.accessToken()));
        user.setAccountStatus(com.educycle.infrastructure.common.AccountStatus.ACTIVE);
        user.setAuthStatus(AuthStatus.UNVERIFIED);
        userRepository.save(user);
        assertEquals(403, postStatus("/api/v1/items/" + itemId + "/shelf", Map.of("on", true), owner.accessToken()));

        user.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(user);
        var ban = new com.educycle.governance.domain.Sanction();
        ban.setUserId(user.getId());
        ban.setCreatedBy(userRepository.findByUsername("admin_catalog").orElseThrow().getId());
        ban.setLevel(com.educycle.governance.domain.SanctionLevel.L2);
        ban.setSanctionType(com.educycle.infrastructure.common.SanctionCodes.PUBLISH_BAN);
        ban.setReason("发布限制");
        ban = sanctionRepository.save(ban);
        assertEquals(403, postStatus("/api/v1/items/" + itemId + "/shelf", Map.of("on", true), owner.accessToken()));
        assertEquals(Availability.OFF_SHELF, itemRepository.findById(Long.valueOf(itemId)).orElseThrow().getAvailability());

        ban.setStatus(com.educycle.governance.domain.SanctionStatus.LIFTED);
        sanctionRepository.save(ban);
        assertEquals(200, postStatus("/api/v1/items/" + itemId + "/shelf", Map.of("on", true), owner.accessToken()));
        // 限制期间仍可主动下架，避免阻止用户收回商品。
        user.setAccountStatus(com.educycle.infrastructure.common.AccountStatus.SUSPENDED);
        userRepository.save(user);
        assertEquals(200, postStatus("/api/v1/items/" + itemId + "/shelf", Map.of("on", false), owner.accessToken()));
    }

    void adminApproveItem(String itemId) {
        rest.exchange(url("/api/v1/admin/items/" + itemId + "/approve"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(admin().accessToken())), String.class);
    }

    /** 按标题在我的商品中定位。 */
    String approvedItemId(String title, String token) {
        Map<String, Object> mine = getJson("/api/v1/items/mine", token);
        for (Object o : (List<?>) mine.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (title.equals(m.get("title"))) {
                return String.valueOf(m.get("id"));
            }
        }
        throw new IllegalStateException("未找到商品: " + title);
    }

    int postStatus(String path, Map<String, Object> body, String token) {
        return rest.exchange(url(path), HttpMethod.POST,
                new HttpEntity<>(body, jsonHeaders(token)), Map.class).getStatusCode().value();
    }

    int patchStatus(String path, Map<String, Object> body, String token) {
        return rest.exchange(url(path), HttpMethod.PATCH,
                new HttpEntity<>(body, jsonHeaders(token)), Map.class).getStatusCode().value();
    }

    int putStatus(String path, Map<String, Object> body) {
        return rest.exchange(url(path), HttpMethod.PUT,
                new HttpEntity<>(body, jsonHeaders(admin().accessToken())), Map.class).getStatusCode().value();
    }

    /** 后台接口状态码（管理员令牌）。 */
    int restStatus(String path, Map<String, Object> body) {
        return rest.exchange(url(path), HttpMethod.POST,
                new HttpEntity<>(body, jsonHeaders(admin().accessToken())), Map.class).getStatusCode().value();
    }
}
