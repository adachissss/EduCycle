package com.educycle.messaging;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.common.UserNotifier;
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
 * Stage C 验收（04 §4）：会话创建（幂等/边界）、消息收发（幂等键/限流/图片）、
 * 未读与补读（游标翻页）、通知去重、后台隐藏与恢复。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.captcha.enabled=false",
        "educycle.file.dir=./target/test-files-messaging",
        "spring.jpa.hibernate.ddl-auto=validate",
        "educycle.rate-limit.login-per-minute=100",
        "educycle.rate-limit.register-per-hour=100",
        "educycle.rate-limit.verification-per-day=50"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MessagingFlowIntegrationTest {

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
    UserNotifier userNotifier;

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

    synchronized TokenPair admin() {
        if (admin != null) {
            return admin;
        }
        AppUser u = new AppUser();
        u.setUsername("admin_messaging");
        u.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("admin12345"));
        u.setNickname("管理员");
        u.setRole(Role.ADMIN);
        u.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(u);
        admin = login("admin_messaging", "admin12345");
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

    int postStatus(String path, Map<String, Object> body, String token) {
        return rest.exchange(url(path), HttpMethod.POST,
                new HttpEntity<>(body, jsonHeaders(token)), Map.class).getStatusCode().value();
    }

    long categoryCodeId(String code, String token) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> categories = rest.exchange(url("/api/v1/categories"), HttpMethod.GET,
                new HttpEntity<>(jsonHeaders(token)), List.class).getBody();
        for (Map<String, Object> m : categories) {
            if (code.equals(m.get("code"))) {
                return Long.parseLong(String.valueOf(m.get("id")));
            }
        }
        throw new IllegalStateException("品类不存在: " + code);
    }

    /** 发布并审核通过一个出售商品，返回 itemId。 */
    String publishApprovedItem(String ownerToken, String title) {
        long textbookId = categoryCodeId("TEXTBOOK", ownerToken);
        Map<String, Object> req = new HashMap<>();
        req.put("categoryId", textbookId);
        req.put("title", title);
        req.put("conditionGrade", "LIKE_NEW");
        req.put("forSale", true);
        req.put("salePriceCents", 5000L);
        req.put("forRent", false);
        req.put("attrs", Map.of("title", "测试书名"));
        req.put("submit", true);
        String itemId = String.valueOf(postJson("/api/v1/items", req, ownerToken).get("id"));
        rest.exchange(url("/api/v1/admin/items/" + itemId + "/approve"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(admin().accessToken())), String.class);
        return itemId;
    }

    @SuppressWarnings("unchecked")
    List<Map<String, Object>> messagesOf(String token, String conversationId, String query) {
        String path = "/api/v1/conversations/" + conversationId + "/messages" + query;
        Map<String, Object> resp = getJson(path, token);
        return (List<Map<String, Object>>) resp.get("messages");
    }

    // ---------- 用例 ----------

    @Test
    @Order(1)
    void conversationRequiresVerified() {
        registerStudent("unverified_msg");
        TokenPair t = login("unverified_msg", "password123");
        ResponseEntity<Map> resp = rest.exchange(url("/api/v1/conversations"), HttpMethod.POST,
                new HttpEntity<>(Map.of("kind", "ITEM", "orderId", 1L), jsonHeaders(t.accessToken())),
                Map.class);
        assertEquals(403, resp.getStatusCode().value());
        assertEquals("VERIFICATION_REQUIRED", resp.getBody().get("code"));
    }

    @Test
    @Order(2)
    void createConversationRules() {
        TokenPair a = verifiedStudent("owner_a");
        TokenPair b = verifiedStudent("buyer_b");
        String itemId = publishApprovedItem(a.accessToken(), "消息商品A");
        // 草稿商品（非 APPROVED）
        Map<String, Object> draftReq = basePublish(a.accessToken(), "消息商品B（草稿）");
        draftReq.put("submit", false);
        String draftItemId = String.valueOf(postJson("/api/v1/items", draftReq, a.accessToken()).get("id"));

        // 创建会话（幂等）
        Map<String, Object> created = postJson("/api/v1/conversations",
                Map.of("kind", "ITEM", "itemId", Long.valueOf(itemId)), b.accessToken());
        String convId = String.valueOf(created.get("id"));
        assertNotNull(created.get("partner"));
        Map<?, ?> partner = (Map<?, ?>) created.get("partner");
        assertEquals(String.valueOf(userIdOf(a)), String.valueOf(partner.get("id")));
        assertEquals(0L, ((Number) created.get("unreadCount")).longValue());

        // 幂等：同一人重复创建返回原会话
        Map<String, Object> again = postJson("/api/v1/conversations",
                Map.of("kind", "ITEM", "itemId", Long.valueOf(itemId)), b.accessToken());
        assertEquals(convId, String.valueOf(again.get("id")));
        // 另一参与者创建也返回原会话
        Map<String, Object> fromA = postJson("/api/v1/conversations",
                Map.of("kind", "ITEM", "itemId", Long.valueOf(itemId)), a.accessToken());
        assertEquals(convId, String.valueOf(fromA.get("id")));

        // kind 与引用不匹配 / 双引用 / 缺引用
        assertEquals(400, postStatus("/api/v1/conversations",
                Map.of("kind", "ORDER", "itemId", Long.valueOf(itemId)), b.accessToken()));
        assertEquals(400, postStatus("/api/v1/conversations",
                Map.of("kind", "ITEM", "orderId", 9L), b.accessToken()));
        assertEquals(400, postStatus("/api/v1/conversations",
                Map.of("kind", "ITEM", "itemId", Long.valueOf(itemId), "orderId", 9L), b.accessToken()));
        assertEquals(400, postStatus("/api/v1/conversations", Map.of("kind", "ITEM"), b.accessToken()));

        // 非 APPROVED 商品 404
        assertEquals(404, postStatus("/api/v1/conversations",
                Map.of("kind", "ITEM", "itemId", Long.valueOf(draftItemId)), b.accessToken()));

        // 物主对自己无会话商品 409（已有会话时幂等返回原会话，见上）
        String noConvItemId = publishApprovedItem(a.accessToken(), "消息商品D");
        assertEquals(409, postStatus("/api/v1/conversations",
                Map.of("kind", "ITEM", "itemId", Long.valueOf(noConvItemId)), a.accessToken()));

        // ORDER 会话：05 前端口为空 → 404
        assertEquals(404, postStatus("/api/v1/conversations",
                Map.of("kind", "ORDER", "orderId", 123L), b.accessToken()));

        // 已售出商品 409 ITEM_NOT_AVAILABLE
        String soldItemId = publishApprovedItem(a.accessToken(), "消息商品C（已售）");
        itemRepository.findById(Long.valueOf(soldItemId)).ifPresent(it -> {
            it.setAvailability(Availability.SOLD);
            itemRepository.save(it);
        });
        Map<String, Object> soldResp = rest.exchange(url("/api/v1/conversations"), HttpMethod.POST,
                new HttpEntity<>(Map.of("kind", "ITEM", "itemId", Long.valueOf(soldItemId)),
                        jsonHeaders(b.accessToken())), Map.class).getBody();
        assertEquals("ITEM_NOT_AVAILABLE", soldResp.get("code"));
    }

    @Test
    @Order(3)
    void sendAndReplay() {
        TokenPair a = login("owner_a", "password123");
        TokenPair b = login("buyer_b", "password123");
        TokenPair c = verifiedStudent("outsider_c");
        String convId = conversationOf(b.accessToken(), "ITEM", itemIdOf("消息商品A", a.accessToken()));

        // 文本消息 201
        Map<String, Object> sent = postJson("/api/v1/conversations/" + convId + "/messages",
                Map.of("text", "在吗？", "clientMsgId", "m1"), b.accessToken());
        String msgId = String.valueOf(sent.get("id"));
        assertEquals("TEXT", sent.get("type"));

        // 幂等重发：200 原消息
        ResponseEntity<Map> replay = rest.exchange(url("/api/v1/conversations/" + convId + "/messages"),
                HttpMethod.POST, new HttpEntity<>(Map.of("text", "在吗？", "clientMsgId", "m1"),
                        jsonHeaders(b.accessToken())), Map.class);
        assertEquals(200, replay.getStatusCode().value());
        assertEquals(msgId, String.valueOf(replay.getBody().get("id")));

        // 同 key 不同内容 409
        ResponseEntity<Map> conflict = rest.exchange(url("/api/v1/conversations/" + convId + "/messages"),
                HttpMethod.POST, new HttpEntity<>(Map.of("text", "不同内容", "clientMsgId", "m1"),
                        jsonHeaders(b.accessToken())), Map.class);
        assertEquals(409, conflict.getStatusCode().value());
        assertEquals("DUPLICATE_CLIENT_KEY", conflict.getBody().get("code"));

        // text 与 fileId 二选一
        String chatImg = uploadPng(b.accessToken(), "chat1.png", "chat_image");
        assertEquals(400, postStatus("/api/v1/conversations/" + convId + "/messages",
                Map.of("text", "两者都有", "fileId", Long.valueOf(chatImg), "clientMsgId", "m2"), b.accessToken()));
        assertEquals(400, postStatus("/api/v1/conversations/" + convId + "/messages",
                Map.of("clientMsgId", "m3"), b.accessToken()));
        assertEquals(400, postStatus("/api/v1/conversations/" + convId + "/messages",
                Map.of("text", "   ", "clientMsgId", "m4"), b.accessToken()));

        // 非参与者查询/发送 404
        ResponseEntity<String> cGet = rest.exchange(
                url("/api/v1/conversations/" + convId + "/messages"), HttpMethod.GET,
                new HttpEntity<>(jsonHeaders(c.accessToken())), String.class);
        assertEquals(404, cGet.getStatusCode().value());
        assertEquals(404, postStatus("/api/v1/conversations/" + convId + "/messages",
                Map.of("text", "插话", "clientMsgId", "cm1"), c.accessToken()));

        // 图片消息：参与者可读，非参与者 404
        Map<String, Object> imgMsg = postJson("/api/v1/conversations/" + convId + "/messages",
                Map.of("fileId", Long.valueOf(chatImg), "clientMsgId", "m5"), b.accessToken());
        assertEquals("IMAGE", imgMsg.get("type"));
        assertEquals(chatImg, String.valueOf(imgMsg.get("fileId")));

        ResponseEntity<byte[]> aRead = rest.exchange(url("/api/v1/files/" + chatImg + "/content"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(a.accessToken())), byte[].class);
        assertEquals(200, aRead.getStatusCode().value());
        ResponseEntity<String> cRead = rest.exchange(url("/api/v1/files/" + chatImg + "/content"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(c.accessToken())), String.class);
        assertEquals(404, cRead.getStatusCode().value());

        // 图片用途/归属校验
        String avatar = uploadPng(b.accessToken(), "ava.png", "avatar");
        assertEquals(400, postStatus("/api/v1/conversations/" + convId + "/messages",
                Map.of("fileId", Long.valueOf(avatar), "clientMsgId", "m6"), b.accessToken()));
        String aChatImg = uploadPng(a.accessToken(), "chat_a.png", "chat_image");
        assertEquals(400, postStatus("/api/v1/conversations/" + convId + "/messages",
                Map.of("fileId", Long.valueOf(aChatImg), "clientMsgId", "m7"), b.accessToken()));
    }

    @Test
    @Order(4)
    void unreadAndRead() {
        TokenPair a = login("owner_a", "password123");
        TokenPair b = login("buyer_b", "password123");
        String convId = conversationOf(b.accessToken(), "ITEM", itemIdOf("消息商品A", a.accessToken()));

        // B 已发 2 条（m1 文本 + m5 图片），A 未读 → unreadCount=2
        Map<String, Object> aList = getJson("/api/v1/conversations", a.accessToken());
        Map<?, ?> conv = findConversation((List<?>) aList.get("items"), convId);
        assertNotNull(conv, "A 的会话列表应包含该会话");
        assertEquals(2L, ((Number) conv.get("unreadCount")).longValue());
        Map<?, ?> lastMessage = (Map<?, ?>) conv.get("lastMessage");
        assertEquals("IMAGE", lastMessage.get("type"));
        assertFalse((Boolean) lastMessage.get("hidden"));

        // A 已读最新消息 → unreadCount 归零
        String lastId = String.valueOf(lastMessage.get("id"));
        assertEquals(204, postStatus("/api/v1/conversations/" + convId + "/read",
                Map.of("messageId", Long.valueOf(lastId)), a.accessToken()));
        aList = getJson("/api/v1/conversations", a.accessToken());
        conv = findConversation((List<?>) aList.get("items"), convId);
        assertEquals(0L, ((Number) conv.get("unreadCount")).longValue());

        // B 再发一条 → A 未读 1
        postJson("/api/v1/conversations/" + convId + "/messages",
                Map.of("text", "又来啦", "clientMsgId", "m8"), b.accessToken());
        aList = getJson("/api/v1/conversations", a.accessToken());
        conv = findConversation((List<?>) aList.get("items"), convId);
        assertEquals(1L, ((Number) conv.get("unreadCount")).longValue());
        assertEquals("TEXT", ((Map<?, ?>) conv.get("lastMessage")).get("type"));
        assertEquals("又来啦", ((Map<?, ?>) conv.get("lastMessage")).get("text"));

        // B 侧：partner 是 A
        Map<String, Object> bList = getJson("/api/v1/conversations", b.accessToken());
        Map<?, ?> bConv = findConversation((List<?>) bList.get("items"), convId);
        assertEquals(String.valueOf(userIdOf(a)),
                String.valueOf(((Map<?, ?>) bConv.get("partner")).get("id")));
    }

    @Test
    @Order(5)
    void cursorPagination() {
        TokenPair d = verifiedStudent("owner_d");
        TokenPair e = verifiedStudent("buyer_e");
        String itemId = publishApprovedItem(d.accessToken(), "翻页商品D");
        String convId = conversationOf(e.accessToken(), "ITEM", itemId);

        // E 发 25 条、D 发 1 条（共 26 条）
        for (int i = 1; i <= 25; i++) {
            postJson("/api/v1/conversations/" + convId + "/messages",
                    Map.of("text", "e" + i, "clientMsgId", "e" + i), e.accessToken());
        }
        postJson("/api/v1/conversations/" + convId + "/messages",
                Map.of("text", "d1", "clientMsgId", "d1"), d.accessToken());

        // 缺省：最新 20 条（ID 正序），还有更早
        Map<String, Object> page1 = getJson("/api/v1/conversations/" + convId + "/messages", e.accessToken());
        List<?> m1 = (List<?>) page1.get("messages");
        assertEquals(20, m1.size());
        assertTrue((Boolean) page1.get("hasMoreOlder"));
        String oldestInPage = String.valueOf(((Map<?, ?>) m1.get(0)).get("id"));
        String newestInPage = String.valueOf(((Map<?, ?>) m1.get(m1.size() - 1)).get("id"));

        // beforeId 翻历史：取更早的 6 条
        Map<String, Object> page2 = getJson(
                "/api/v1/conversations/" + convId + "/messages?beforeId=" + oldestInPage, e.accessToken());
        List<?> m2 = (List<?>) page2.get("messages");
        assertEquals(6, m2.size());
        assertFalse((Boolean) page2.get("hasMoreOlder"));
        assertEquals("e1", ((Map<?, ?>) m2.get(0)).get("text"));

        // afterId 拉新（正序）
        Map<String, Object> page3 = getJson(
                "/api/v1/conversations/" + convId + "/messages?afterId=" + newestInPage, e.accessToken());
        List<?> m3 = (List<?>) page3.get("messages");
        assertEquals(0, m3.size());
        // 新发一条后 afterId 可拉到
        postJson("/api/v1/conversations/" + convId + "/messages",
                Map.of("text", "e26", "clientMsgId", "e26"), e.accessToken());
        Map<String, Object> page4 = getJson(
                "/api/v1/conversations/" + convId + "/messages?afterId=" + newestInPage, e.accessToken());
        List<?> m4 = (List<?>) page4.get("messages");
        assertEquals(1, m4.size());
        assertEquals("e26", ((Map<?, ?>) m4.get(0)).get("text"));

        // 互斥 / limit 边界
        ResponseEntity<String> both = rest.exchange(
                url("/api/v1/conversations/" + convId + "/messages?beforeId=" + oldestInPage + "&afterId=1"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(e.accessToken())), String.class);
        assertEquals(400, both.getStatusCode().value());
        ResponseEntity<String> bigLimit = rest.exchange(
                url("/api/v1/conversations/" + convId + "/messages?limit=99"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(e.accessToken())), String.class);
        assertEquals(400, bigLimit.getStatusCode().value());
        ResponseEntity<String> zeroLimit = rest.exchange(
                url("/api/v1/conversations/" + convId + "/messages?limit=0"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(e.accessToken())), String.class);
        assertEquals(400, zeroLimit.getStatusCode().value());
    }

    @Test
    @Order(6)
    void notificationDedupAndRead() {
        TokenPair f = verifiedStudent("notif_f");
        long fId = userIdOf(f);
        // 同一事件实例（eventKey）两次通知 → 仅 1 条
        userNotifier.notify(new NotificationEvent(fId, "TEST_EVENT",
                "TEST_EVENT:inst1:1000", "测试通知", "内容一", null, null));
        userNotifier.notify(new NotificationEvent(fId, "TEST_EVENT",
                "TEST_EVENT:inst1:1000", "测试通知", "内容二", null, null));
        // 同一类型不同实例 → 第 2 条
        userNotifier.notify(new NotificationEvent(fId, "TEST_EVENT",
                "TEST_EVENT:inst2:1000", "测试通知", "内容三", null, null));
        // F 共 3 条通知：认证通过 1 条 + TEST_EVENT 两实例 2 条（同实例去重生效）
        Map<String, Object> list = getJson("/api/v1/notifications", f.accessToken());
        assertEquals(3, ((Number) list.get("total")).intValue());

        // 未读数
        Map<String, Object> count = getJson("/api/v1/notifications/unread-count", f.accessToken());
        assertEquals(3L, ((Number) count.get("count")).longValue());

        // 标记一条已读
        String firstId = String.valueOf(((Map<?, ?>) ((List<?>) list.get("items")).get(0)).get("id"));
        assertEquals(204, postStatus("/api/v1/notifications/" + firstId + "/read", Map.of(), f.accessToken()));
        count = getJson("/api/v1/notifications/unread-count", f.accessToken());
        assertEquals(2L, ((Number) count.get("count")).longValue());

        // unreadOnly 仅未读
        Map<String, Object> unreadOnly = getJson("/api/v1/notifications?unreadOnly=true", f.accessToken());
        assertEquals(2, ((Number) unreadOnly.get("total")).intValue());

        // 他人通知不可读（404）
        TokenPair b = login("buyer_b", "password123");
        Map<String, Object> bNotifs = getJson("/api/v1/notifications", b.accessToken());
        assertTrue(((Number) bNotifs.get("total")).intValue() >= 1, "B 应有通知（认证/商品）");
        String bNotifId = String.valueOf(((Map<?, ?>) ((List<?>) bNotifs.get("items")).get(0)).get("id"));
        assertEquals(404, postStatus("/api/v1/notifications/" + bNotifId + "/read", Map.of(), f.accessToken()));

        // 全部已读
        assertEquals(204, postStatus("/api/v1/notifications/read-all", Map.of(), f.accessToken()));
        count = getJson("/api/v1/notifications/unread-count", f.accessToken());
        assertEquals(0L, ((Number) count.get("count")).longValue());
    }

    @Test
    @Order(7)
    void adminHideAndShow() {
        TokenPair a = login("owner_a", "password123");
        TokenPair b = login("buyer_b", "password123");
        String convId = conversationOf(b.accessToken(), "ITEM", itemIdOf("消息商品A", a.accessToken()));
        List<Map<String, Object>> msgs = messagesOf(b.accessToken(), convId, "");
        Map<String, Object> hello = null;
        for (Map<String, Object> m : msgs) {
            if ("在吗？".equals(m.get("text"))) {
                hello = m;
            }
        }
        assertNotNull(hello, "应找到目标消息");
        String msgId = String.valueOf(hello.get("id"));

        // 后台会话列表（kind 过滤 + 双参与者）
        Map<String, Object> adminConvs = getJson("/api/v1/admin/conversations?kind=ITEM", admin().accessToken());
        Map<?, ?> adminConv = findConversation((List<?>) adminConvs.get("items"), convId);
        assertNotNull(adminConv, "后台会话列表应包含该会话");
        assertNotNull(((Map<?, ?>) adminConv.get("participant1")).get("nickname"));
        assertNotNull(((Map<?, ?>) adminConv.get("participant2")).get("nickname"));

        // 后台消息原文可见
        Map<String, Object> adminMsgs = getJson("/api/v1/admin/conversations/" + convId + "/messages", admin().accessToken());
        assertTrue(((List<?>) adminMsgs.get("messages")).size() >= 1);

        // 隐藏
        assertEquals(204, rest.exchange(url("/api/v1/admin/messages/" + msgId + "/hide"),
                HttpMethod.POST, new HttpEntity<>(Map.of("reason", "含联系方式"),
                        jsonHeaders(admin().accessToken())), String.class).getStatusCode().value());
        // 重复隐藏 409
        assertEquals(409, rest.exchange(url("/api/v1/admin/messages/" + msgId + "/hide"),
                HttpMethod.POST, new HttpEntity<>(Map.of("reason", "再隐"),
                        jsonHeaders(admin().accessToken())), String.class).getStatusCode().value());

        // 学生端：原文不可见（hidden 占位）
        List<Map<String, Object>> bMsgs = messagesOf(b.accessToken(), convId, "");
        Map<String, Object> hiddenView = null;
        for (Map<String, Object> m : bMsgs) {
            if (msgId.equals(String.valueOf(m.get("id")))) {
                hiddenView = m;
            }
        }
        assertEquals(true, hiddenView.get("hidden"));
        assertNull(hiddenView.get("text"));

        // 后台仍可见原文
        adminMsgs = getJson("/api/v1/admin/conversations/" + convId + "/messages", admin().accessToken());
        boolean adminSees = false;
        for (Object o : (List<?>) adminMsgs.get("messages")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (msgId.equals(String.valueOf(m.get("id")))) {
                adminSees = "在吗？".equals(m.get("text")) && Boolean.TRUE.equals(m.get("hidden"));
            }
        }
        assertTrue(adminSees, "后台应看到被隐藏消息的原文");

        // 恢复显示
        assertEquals(204, rest.exchange(url("/api/v1/admin/messages/" + msgId + "/show"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(admin().accessToken())),
                String.class).getStatusCode().value());
        assertEquals(409, rest.exchange(url("/api/v1/admin/messages/" + msgId + "/show"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(admin().accessToken())),
                String.class).getStatusCode().value());
        bMsgs = messagesOf(b.accessToken(), convId, "");
        for (Map<String, Object> m : bMsgs) {
            if (msgId.equals(String.valueOf(m.get("id")))) {
                assertEquals(false, m.get("hidden"));
                assertEquals("在吗？", m.get("text"));
            }
        }

        // 审计可查
        Map<String, Object> audit = getJson("/api/v1/admin/audit-logs?action=MESSAGE_HIDE", admin().accessToken());
        assertTrue(((Number) audit.get("total")).intValue() >= 1);

        // 隐藏图片消息：原图对两名参与者（含发送者）不可读，后台可读
        String chatImg = uploadPng(a.accessToken(), "chat.png", "chat_image");
        postJson("/api/v1/conversations/" + convId + "/messages",
                Map.of("fileId", Long.valueOf(chatImg), "clientMsgId", "hide-img-1"), a.accessToken());
        Map<String, Object> allMsgs = getJson("/api/v1/admin/conversations/" + convId + "/messages", admin().accessToken());
        String imgMsgId = null;
        for (Object o : (List<?>) allMsgs.get("messages")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (chatImg.equals(String.valueOf(m.get("fileId")))) {
                imgMsgId = String.valueOf(m.get("id"));
            }
        }
        assertNotNull(imgMsgId, "应找到图片消息");
        assertEquals(204, rest.exchange(url("/api/v1/admin/messages/" + imgMsgId + "/hide"),
                HttpMethod.POST, new HttpEntity<>(Map.of("reason", "图片被隐藏"),
                        jsonHeaders(admin().accessToken())), String.class).getStatusCode().value());

        assertEquals(404, rest.exchange(url("/api/v1/files/" + chatImg + "/content"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(a.accessToken())), byte[].class).getStatusCode().value());
        assertEquals(404, rest.exchange(url("/api/v1/files/" + chatImg + "/content"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(b.accessToken())), byte[].class).getStatusCode().value());
        assertEquals(200, rest.exchange(url("/api/v1/files/" + chatImg + "/content"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(admin().accessToken())), byte[].class).getStatusCode().value());

        // 恢复显示后参与者可读
        assertEquals(204, rest.exchange(url("/api/v1/admin/messages/" + imgMsgId + "/show"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(admin().accessToken())),
                String.class).getStatusCode().value());
        assertEquals(200, rest.exchange(url("/api/v1/files/" + chatImg + "/content"),
                HttpMethod.GET, new HttpEntity<>(jsonHeaders(a.accessToken())), byte[].class).getStatusCode().value());
    }

    @Test
    @Order(8)
    void rateLimitMessageSend() {
        TokenPair g = verifiedStudent("owner_g");
        TokenPair h = verifiedStudent("buyer_h");
        String itemId = publishApprovedItem(g.accessToken(), "限流商品G");
        String convId = conversationOf(h.accessToken(), "ITEM", itemId);

        int status = 201;
        for (int i = 1; i <= 30; i++) {
            status = postStatus("/api/v1/conversations/" + convId + "/messages",
                    Map.of("text", "r" + i, "clientMsgId", "r" + i), h.accessToken());
        }
        assertEquals(201, status);
        // 第 31 条触发限流
        ResponseEntity<Map> limited = rest.exchange(url("/api/v1/conversations/" + convId + "/messages"),
                HttpMethod.POST, new HttpEntity<>(Map.of("text", "r31", "clientMsgId", "r31"),
                        jsonHeaders(h.accessToken())), Map.class);
        assertEquals(429, limited.getStatusCode().value());
        assertEquals("RATE_LIMITED", limited.getBody().get("code"));
    }

    @Test
    @Order(9)
    void conversationListIsolation() {
        TokenPair c = login("outsider_c", "password123");
        Map<String, Object> cList = getJson("/api/v1/conversations", c.accessToken());
        String convId = conversationOf(login("buyer_b", "password123").accessToken(),
                "ITEM", itemIdOf("消息商品A", login("owner_a", "password123").accessToken()));
        assertNull(findConversation((List<?>) cList.get("items"), convId), "非参与者不应看到他人会话");
    }

    // ---------- 业务辅助 ----------

    Map<String, Object> basePublish(String ownerToken, String title) {
        long textbookId = categoryCodeId("TEXTBOOK", ownerToken);
        Map<String, Object> req = new HashMap<>();
        req.put("categoryId", textbookId);
        req.put("title", title);
        req.put("conditionGrade", "LIKE_NEW");
        req.put("forSale", true);
        req.put("salePriceCents", 5000L);
        req.put("forRent", false);
        req.put("attrs", Map.of("title", "测试书名"));
        req.put("submit", true);
        return req;
    }

    /** 获取（或创建）会话，返回会话 ID。 */
    String conversationOf(String token, String kind, String itemId) {
        Map<String, Object> body = new HashMap<>();
        body.put("kind", kind);
        body.put("itemId", Long.valueOf(itemId));
        return String.valueOf(postJson("/api/v1/conversations", body, token).get("id"));
    }

    /** 按标题找商品（物主视角）。 */
    String itemIdOf(String title, String ownerToken) {
        Map<String, Object> mine = getJson("/api/v1/items/mine", ownerToken);
        for (Object o : (List<?>) mine.get("items")) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (title.equals(m.get("title"))) {
                return String.valueOf(m.get("id"));
            }
        }
        throw new IllegalStateException("未找到商品: " + title);
    }

    /** 会话列表中找指定会话。 */
    Map<?, ?> findConversation(List<?> items, String convId) {
        for (Object o : items) {
            Map<?, ?> m = (Map<?, ?>) o;
            if (convId.equals(String.valueOf(m.get("id")))) {
                return m;
            }
        }
        return null;
    }

    /** 用户 ID（经 /me）。 */
    long userIdOf(TokenPair t) {
        Map<String, Object> me = getJson("/api/v1/me", t.accessToken());
        return Long.parseLong(String.valueOf(me.get("id")));
    }

    int restStatus(String path, Map<String, Object> body, String token) {
        return rest.exchange(url(path), HttpMethod.POST,
                new HttpEntity<>(body, jsonHeaders(token)), Map.class).getStatusCode().value();
    }
}
