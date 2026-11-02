package com.educycle.ai;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.catalog.domain.Availability;
import com.educycle.catalog.domain.ConditionGrade;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.domain.ReviewStatus;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.demand.domain.DemandStatus;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.sun.net.httpserver.HttpServer;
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
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage G 验收（10 §6）：五类流程走通（stub 模型服务）、输出校验、
 * 供应商错误归一化与重试、任务归属与后台监控。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.captcha.enabled=false",
        "educycle.file.dir=./target/test-files-ai",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AiFlowIntegrationTest {

    static final JsonMapper MAPPER = JsonMapper.builder().build();

    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18")
            .withDatabaseName("educycle")
            .withUsername("educycle")
            .withPassword("educycle");

    static {
        postgres.start();
        try {
            startModelServer();
        } catch (IOException e) {
            throw new RuntimeException("stub 模型服务启动失败", e);
        }
    }

    static final AtomicReference<String> MODE = new AtomicReference<>("NORMAL");
    static final AtomicInteger MODEL_CALLS = new AtomicInteger();
    static int modelPort;

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("educycle.ai.base-url", () -> "http://127.0.0.1:" + modelPort);
        registry.add("educycle.ai.api-key", () -> "test-key");
        registry.add("educycle.ai.model", () -> "deepseek-flash");
        registry.add("educycle.ai.timeout", () -> "10s");
        registry.add("educycle.rate-limit.ai-per-day", () -> "20");
        registry.add("educycle.rate-limit.login-per-minute", () -> "100");
    }

    // ---------- stub 模型服务 ----------

    static void startModelServer() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            try {
                byte[] reqBytes = exchange.getRequestBody().readAllBytes();
                JsonNode req = MAPPER.readTree(reqBytes);
                String system = req.path("messages").get(0).path("content").asText("");
                int callNo = MODEL_CALLS.incrementAndGet();
                String mode = MODE.get();
                int status = switch (mode) {
                    case "AUTH_401" -> 401;
                    case "ALWAYS_503" -> 503;
                    case "RETRY_503" -> callNo % 2 == 1 ? 503 : 200;
                    case "RETRY_429" -> callNo % 2 == 1 ? 429 : 200;
                    default -> 200;
                };
                JsonNode resp = status == 200
                        ? normalResponse(system, req, mode)
                        : MAPPER.createObjectNode().put("error", "stub provider error");
                byte[] body = resp.toString().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(body);
                }
            } catch (IOException e) {
                exchange.close();
            }
        });
        server.start();
        modelPort = server.getAddress().getPort();
    }

    static JsonNode normalResponse(String system, JsonNode req, String mode) {
        String userText = extractUserText(req);
        String content;
        if (system.contains("发布助手")) {
            content = "{\"title\":\"高级数学 第七版（轻微使用痕迹）\","
                    + "\"description\":\"高等教育出版社，书脊轻微折痕，页面完整无缺页。\","
                    + "\"categoryCode\":\"TEXTBOOK\",\"conditionGrade\":\"GOOD\","
                    + "\"conditionClues\":[\"封面有轻微磨损\"],"
                    + "\"unknownFields\":[\"未见版权页，印次无法确认\"],"
                    + "\"questions\":[\"请确认书名与版次\"]}";
        } else if (system.contains("定价顾问")) {
            int samples = 0;
            try {
                samples = MAPPER.readTree(userText).path("samples").size();
            } catch (Exception ignore) {
                // 输入异常时按 0 处理，输出校验会判失败
            }
            content = "{\"saleRange\":[500,3000],\"dailyRentRange\":[100,300],"
                    + "\"basis\":\"依据站内样本与品类参考价\","
                    + "\"sampleCount\":" + samples + ",\"caveats\":[]}";
        } else if (system.contains("求租撮合")) {
            content = matchingContent(userText);
        } else if (system.contains("内容审核")) {
            content = "{\"riskTypes\":[\"OFFSITE\"],"
                    + "\"hits\":[{\"content\":\"加微信\",\"type\":\"OFFSITE\"}],"
                    + "\"suggestedAction\":\"REVIEW\",\"confidence\":0.8}";
        } else if (system.contains("交接助手")) {
            content = "{\"extraItems\":[\"检查电源线有无破损\",\"核对配件清单\"],"
                    + "\"shootHints\":[\"商品整体正面与背面各拍一张\"]}";
        } else {
            content = "{}";
        }
        if ("BAD_JSON".equals(mode)) {
            content = "not-a-json";
        }
        return completion(content, "FINISH_LENGTH".equals(mode) ? "length" : "stop");
    }

    /** 撮合：把候选倒序并给分，模拟模型重排。 */
    static String matchingContent(String userText) {
        try {
            JsonNode candidates = MAPPER.readTree(userText).path("candidates");
            ArrayNode arr = MAPPER.createArrayNode();
            int score = 100;
            for (int i = candidates.size() - 1; i >= 0; i--) {
                ObjectNode o = MAPPER.createObjectNode();
                o.put("itemId", candidates.get(i).path("id").asText());
                o.put("score", score);
                o.put("reason", "价格与预算匹配，成色良好");
                o.putArray("unmet");
                arr.add(o);
                score -= 5;
            }
            return "{\"candidates\":" + arr + "}";
        } catch (Exception e) {
            return "{\"candidates\":[]}";
        }
    }

    static JsonNode completion(String content, String finishReason) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("id", "stub-" + System.nanoTime());
        ObjectNode choice = root.putArray("choices").addObject();
        choice.put("index", 0);
        choice.put("finish_reason", finishReason);
        choice.putObject("message").put("role", "assistant").put("content", content);
        root.putObject("usage").put("prompt_tokens", 10)
                .put("completion_tokens", 10).put("total_tokens", 20);
        return root;
    }

    static String extractUserText(JsonNode req) {
        JsonNode content = req.path("messages").get(1).path("content");
        return content.isTextual() ? content.asText() : content.toString();
    }

    // ---------- HTTP 辅助 ----------

    @LocalServerPort
    int port;

    @Autowired
    AppUserRepository userRepository;
    @Autowired
    ItemRepository itemRepository;
    @Autowired
    RentalDemandRepository demandRepository;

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

    record TokenPair(String accessToken, String refreshToken) {
    }

    /** 直接建库一个已认证学生并登录。 */
    TokenPair createStudent(String username) {
        AppUser user = new AppUser();
        user.setUsername(username);
        user.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("password123"));
        user.setNickname("同学" + username);
        user.setRole(Role.STUDENT);
        user.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(user);
        return login(username, "password123");
    }

    TokenPair createAdmin(String username) {
        AppUser admin = new AppUser();
        admin.setUsername(username);
        admin.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("admin12345"));
        admin.setNickname("管理员");
        admin.setRole(Role.ADMIN);
        admin.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(admin);
        return login(username, "admin12345");
    }

    @SuppressWarnings("unchecked")
    TokenPair login(String username, String password) {
        Map<?, ?> body = rest.postForObject(url("/api/v1/auth/login"),
                Map.of("username", username, "password", password), Map.class);
        assertNotNull(body, "登录响应为空");
        return new TokenPair((String) body.get("accessToken"), (String) body.get("refreshToken"));
    }

    private HttpHeaders jsonHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    /** POST JSON；响应恒含 httpStatus，2xx 时合并响应体。 */
    @SuppressWarnings("unchecked")
    Map<String, Object> postJson(String path, Object body, String token) {
        org.springframework.http.ResponseEntity<Map> resp = rest.exchange(url(path), HttpMethod.POST,
                new HttpEntity<>(body, jsonHeaders(token)), Map.class);
        Map<String, Object> result = new HashMap<>();
        result.put("httpStatus", resp.getStatusCode().value());
        if (resp.getBody() != null) {
            result.putAll(resp.getBody());
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> getJson(String path, String token) {
        HttpHeaders headers = token == null ? new HttpHeaders() : jsonHeaders(token);
        return rest.exchange(url(path), HttpMethod.GET, new HttpEntity<>(headers), Map.class).getBody();
    }

    int getStatus(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(url(path), HttpMethod.GET, new HttpEntity<>(headers), Map.class)
                .getStatusCode().value();
    }

    private static final byte[] TINY_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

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
        org.springframework.http.ResponseEntity<Map> up = rest.exchange(url("/api/v1/files"),
                HttpMethod.POST, new HttpEntity<>(builder.build(), headers), Map.class);
        assertTrue(up.getStatusCode().is2xxSuccessful(), "上传失败 status=" + up.getStatusCode());
        return String.valueOf(up.getBody().get("fileId"));
    }

    Map<String, Object> createTask(String token, String flowType, Map<String, Object> input) {
        return postJson("/api/v1/ai/tasks", Map.of("flowType", flowType, "input", input), token);
    }

    long taskIdOf(Map<String, Object> created) {
        assertEquals(202, created.get("httpStatus"), "创建任务应返回 202: " + created);
        return Long.parseLong(String.valueOf(created.get("taskId")));
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> pollTask(String token, long taskId) {
        for (int i = 0; i < 120; i++) {
            Map<String, Object> task = getJson("/api/v1/ai/tasks/" + taskId, token);
            assertNotNull(task, "任务不存在: " + taskId);
            String status = String.valueOf(task.get("status"));
            if (!"PENDING".equals(status) && !"PROCESSING".equals(status)) {
                return task;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        throw new AssertionError("AI 任务 30s 内未完成: " + taskId);
    }

    long userIdOf(TokenPair token) {
        Map<String, Object> me = getJson("/api/v1/me", token.accessToken());
        return Long.parseLong(String.valueOf(me.get("id")));
    }

    // ---------- 业务数据辅助 ----------

    long createItem(long ownerId, long categoryId, boolean forSale, Long salePriceCents,
                    boolean forRent, Long dailyRentCents, long depositCents,
                    String title, String description, String flaws) {
        Item item = new Item();
        item.setOwnerId(ownerId);
        item.setCategoryId(categoryId);
        item.setTitle(title);
        item.setDescription(description);
        item.setConditionGrade(ConditionGrade.GOOD);
        item.setFlaws(flaws);
        item.setAccessories(List.of());
        item.setForSale(forSale);
        item.setSalePriceCents(salePriceCents);
        item.setForRent(forRent);
        item.setDailyRentCents(dailyRentCents);
        item.setDepositCents(depositCents);
        item.setServiceFeeCents(0L);
        item.setReviewStatus(ReviewStatus.APPROVED);
        item.setAvailability(Availability.AVAILABLE);
        item.setPublishedAt(Instant.now());
        return itemRepository.saveAndFlush(item).getId();
    }

    long createDemand(long publisherId, long categoryId, long maxDailyRentCents) {
        RentalDemand demand = new RentalDemand();
        demand.setPublisherId(publisherId);
        demand.setCategoryId(categoryId);
        demand.setTitle("租用教材一周");
        demand.setPurpose("期末复习用");
        demand.setStartDate(LocalDate.now().plusDays(1));
        demand.setReturnDate(LocalDate.now().plusDays(4));
        demand.setMaxDailyRentCents(maxDailyRentCents);
        demand.setRequiredAttrs(Map.of());
        demand.setStatus(DemandStatus.ACTIVE);
        demand.setExpiresAt(Instant.now().plus(10, java.time.temporal.ChronoUnit.DAYS));
        return demandRepository.saveAndFlush(demand).getId();
    }

    // ---------- 用例 ----------

    @Test
    @Order(1)
    @SuppressWarnings("unchecked")
    void publishAssist_success() {
        MODE.set("NORMAL");
        MODEL_CALLS.set(0);
        TokenPair owner = createStudent("ai_owner");
        String fileId = uploadPng(owner.accessToken(), "book.png", "ITEM_IMAGE");

        long taskId = taskIdOf(createTask(owner.accessToken(), "PUBLISH_ASSIST",
                Map.of("imageFileIds", List.of(Long.valueOf(fileId)), "supplement", "教材，七成新左右")));

        Map<String, Object> task = pollTask(owner.accessToken(), taskId);
        assertEquals("SUCCEEDED", task.get("status"));
        Map<String, Object> output = (Map<String, Object>) task.get("output");
        assertEquals("高级数学 第七版（轻微使用痕迹）", output.get("title"));
        assertEquals("TEXTBOOK", output.get("categoryCode"));
        assertEquals("GOOD", output.get("conditionGrade"));
        assertNotNull(task.get("durationMs"));
    }

    @Test
    @Order(2)
    @SuppressWarnings("unchecked")
    void dualPricing_success() {
        MODE.set("NORMAL");
        MODEL_CALLS.set(0);
        TokenPair owner = createStudent("ai_pricing");
        long ownerId = userIdOf(owner);
        long categoryId = 1L; // data.sql 种子：TEXTBOOK
        long sample = createItem(ownerId, categoryId, true, 8000L, false, null, 0L,
                "线性代数 教材", "成色良好", "");
        long target = createItem(ownerId, categoryId, true, 12000L, false, null, 0L,
                "概率论与数理统计", "轻微笔记", "");

        long taskId = taskIdOf(createTask(owner.accessToken(), "DUAL_PRICING",
                Map.of("itemId", target)));
        Map<String, Object> task = pollTask(owner.accessToken(), taskId);
        assertEquals("SUCCEEDED", task.get("status"), String.valueOf(task));
        Map<String, Object> output = (Map<String, Object>) task.get("output");
        assertEquals(1, output.get("sampleCount"));
        List<Number> saleRange = (List<Number>) output.get("saleRange");
        assertEquals(500L, saleRange.get(0).longValue());
        assertNotNull(sample);
    }

    @Test
    @Order(3)
    @SuppressWarnings("unchecked")
    void demandMatching_success() {
        MODE.set("NORMAL");
        MODEL_CALLS.set(0);
        TokenPair buyer = createStudent("ai_match_buyer");
        TokenPair owner = createStudent("ai_match_owner");
        long buyerId = userIdOf(buyer);
        long ownerId = userIdOf(owner);
        long categoryId = 1L; // TEXTBOOK
        long candidate = createItem(ownerId, categoryId, false, null, true, 300L, 500L,
                "高等数学教材 日租", "九成新", "");
        long demandId = createDemand(buyerId, categoryId, 500L);

        long taskId = taskIdOf(createTask(buyer.accessToken(), "DEMAND_MATCHING",
                Map.of("demandId", demandId)));
        Map<String, Object> task = pollTask(buyer.accessToken(), taskId);
        assertEquals("SUCCEEDED", task.get("status"), String.valueOf(task));
        Map<String, Object> output = (Map<String, Object>) task.get("output");
        List<Map<String, Object>> candidates = (List<Map<String, Object>>) output.get("candidates");
        assertEquals(1, candidates.size());
        assertEquals(String.valueOf(candidate), candidates.get(0).get("itemId"));
    }

    @Test
    @Order(4)
    @SuppressWarnings("unchecked")
    void contentReview_success() {
        MODE.set("NORMAL");
        MODEL_CALLS.set(0);
        TokenPair owner = createStudent("ai_review");
        long ownerId = userIdOf(owner);
        long categoryId = 1L;
        long itemId = createItem(ownerId, categoryId, true, 3000L, false, null, 0L,
                "教材转让", "诚心出，加微信详聊，可小刀", "");

        long taskId = taskIdOf(createTask(owner.accessToken(), "CONTENT_REVIEW",
                Map.of("targetType", "ITEM", "targetId", itemId)));
        Map<String, Object> task = pollTask(owner.accessToken(), taskId);
        assertEquals("SUCCEEDED", task.get("status"), String.valueOf(task));
        Map<String, Object> output = (Map<String, Object>) task.get("output");
        assertEquals("REVIEW", output.get("suggestedAction"));
        List<String> riskTypes = (List<String>) output.get("riskTypes");
        assertTrue(riskTypes.contains("OFFSITE"));
        List<Map<String, Object>> hits = (List<Map<String, Object>>) output.get("hits");
        assertTrue(hits.stream().anyMatch(h -> "加微信".equals(h.get("content"))), "规则命中应并入");
    }

    @Test
    @Order(5)
    @SuppressWarnings("unchecked")
    void handoverChecklist_template() {
        MODE.set("NORMAL");
        MODEL_CALLS.set(0);
        TokenPair buyer = createStudent("ai_ho_buyer");
        TokenPair owner = createStudent("ai_ho_owner");
        long ownerId = userIdOf(owner);
        long categoryId = 1L;
        long itemId = createItem(ownerId, categoryId, false, null, true, 200L, 1000L,
                "教材日租", "轻微笔记", "封面有折痕");

        // 面交点（data.sql 种子）
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> places = (List<Map<String, Object>>) (List<?>)
                rest.exchange(url("/api/v1/meeting-places"), HttpMethod.GET,
                        new HttpEntity<>(jsonHeaders(buyer.accessToken())), List.class).getBody();
        assertTrue(places != null && !places.isEmpty(), "面交点未初始化");
        long placeId = Long.parseLong(String.valueOf(places.get(0).get("id")));

        // 报价 → 创建 RENTAL 订单 → 物主接受
        Map<String, Object> quote = postJson("/api/v1/orders/quote", Map.of(
                "itemId", itemId, "orderType", "RENTAL",
                "startDate", LocalDate.now().plusDays(1).toString(),
                "rentDays", 3, "meetingPlaceId", placeId), buyer.accessToken());
        assertEquals(200, quote.get("httpStatus"), String.valueOf(quote));
        Map<String, Object> created = postJson("/api/v1/orders", Map.of(
                "itemId", itemId, "orderType", "RENTAL",
                "startDate", LocalDate.now().plusDays(1).toString(),
                "rentDays", 3, "meetingPlaceId", placeId,
                "idempotencyKey", "ai-ho-order-1",
                "expectedTotals", Map.of(
                        "dueAtHandoverCents", ((Number) quote.get("dueAtHandoverCents")).longValue(),
                        "dueAtReturnCents", ((Number) quote.get("dueAtReturnCents")).longValue(),
                        "depositCents", ((Number) quote.get("depositCents")).longValue())),
                buyer.accessToken());
        assertEquals(200, created.get("httpStatus"), String.valueOf(created));
        assertEquals(Boolean.TRUE, created.get("created"));
        long orderId = Long.parseLong(String.valueOf(created.get("id")));
        Map<String, Object> accepted = postJson("/api/v1/orders/" + orderId + "/accept",
                Map.of(), owner.accessToken());
        assertEquals(200, accepted.get("httpStatus"), String.valueOf(accepted));

        // 物主生成交接清单建议
        long taskId = taskIdOf(createTask(owner.accessToken(), "HANDOVER_CHECKLIST",
                Map.of("itemId", itemId, "handoverKind", "RENT_OUT")));
        Map<String, Object> task = pollTask(owner.accessToken(), taskId);
        assertEquals("SUCCEEDED", task.get("status"), String.valueOf(task));

        // 模板接口：基础项 + AI 追加项
        Map<String, Object> template = getJson(
                "/api/v1/handovers/template?orderId=" + orderId + "&kind=RENT_OUT", buyer.accessToken());
        assertNotNull(template);
        List<String> baseChecklist = (List<String>) template.get("baseChecklist");
        assertTrue(!baseChecklist.isEmpty(), "品类基础项保留");
        List<String> aiExtra = (List<String>) template.get("aiExtraItems");
        assertTrue(aiExtra.contains("检查电源线有无破损"), "AI 建议项应追加到模板");
        List<String> hints = (List<String>) template.get("shootHints");
        assertTrue(hints.contains("商品整体正面与背面各拍一张"));
    }

    @Test
    @Order(6)
    void invalidOutput_badJson() {
        MODE.set("BAD_JSON");
        MODEL_CALLS.set(0);
        TokenPair owner = createStudent("ai_badjson");
        long taskId = taskIdOf(createTask(owner.accessToken(), "PUBLISH_ASSIST", Map.of()));
        Map<String, Object> task = pollTask(owner.accessToken(), taskId);
        assertEquals("FAILED", task.get("status"));
        assertEquals("AI_INVALID_OUTPUT", task.get("error"));
    }

    @Test
    @Order(7)
    void invalidOutput_finishLength() {
        MODE.set("FINISH_LENGTH");
        MODEL_CALLS.set(0);
        TokenPair owner = createStudent("ai_finishlen");
        long taskId = taskIdOf(createTask(owner.accessToken(), "PUBLISH_ASSIST", Map.of()));
        Map<String, Object> task = pollTask(owner.accessToken(), taskId);
        assertEquals("FAILED", task.get("status"));
        assertEquals("AI_INVALID_OUTPUT", task.get("error"));
    }

    @Test
    @Order(8)
    void providerError_401() {
        MODE.set("AUTH_401");
        MODEL_CALLS.set(0);
        TokenPair owner = createStudent("ai_auth401");
        long taskId = taskIdOf(createTask(owner.accessToken(), "PUBLISH_ASSIST", Map.of()));
        Map<String, Object> task = pollTask(owner.accessToken(), taskId);
        assertEquals("FAILED", task.get("status"));
        assertEquals("AI_PROVIDER_AUTH_ERROR", task.get("error"));
    }

    @Test
    @Order(9)
    void providerError_retry429_succeeds() {
        MODE.set("RETRY_429");
        MODEL_CALLS.set(0);
        TokenPair owner = createStudent("ai_retry429");
        long taskId = taskIdOf(createTask(owner.accessToken(), "PUBLISH_ASSIST", Map.of()));
        Map<String, Object> task = pollTask(owner.accessToken(), taskId);
        assertEquals("SUCCEEDED", task.get("status"), String.valueOf(task));
    }

    @Test
    @Order(10)
    void providerError_always503() {
        MODE.set("ALWAYS_503");
        MODEL_CALLS.set(0);
        TokenPair owner = createStudent("ai_503");
        long taskId = taskIdOf(createTask(owner.accessToken(), "PUBLISH_ASSIST", Map.of()));
        Map<String, Object> task = pollTask(owner.accessToken(), taskId);
        assertEquals("FAILED", task.get("status"));
        assertEquals("AI_PROVIDER_UNAVAILABLE", task.get("error"));
    }

    @Test
    @Order(11)
    void taskOwnership_andNotFound() {
        MODE.set("NORMAL");
        MODEL_CALLS.set(0);
        TokenPair owner = createStudent("ai_own_a");
        TokenPair stranger = createStudent("ai_own_b");
        long taskId = taskIdOf(createTask(owner.accessToken(), "PUBLISH_ASSIST", Map.of()));
        pollTask(owner.accessToken(), taskId);

        assertEquals(200, getStatus("/api/v1/ai/tasks/" + taskId, owner.accessToken()));
        assertEquals(404, getStatus("/api/v1/ai/tasks/" + taskId, stranger.accessToken()));
        assertEquals(404, getStatus("/api/v1/ai/tasks/999999", owner.accessToken()));
    }

    @Test
    @Order(12)
    @SuppressWarnings("unchecked")
    void adminList() {
        MODE.set("NORMAL");
        MODEL_CALLS.set(0);
        TokenPair admin = createAdmin("ai_admin");
        TokenPair student = createStudent("ai_admin_check");
        assertEquals(403, getStatus("/api/v1/admin/ai/tasks", student.accessToken()));

        Map<String, Object> page = getJson(
                "/api/v1/admin/ai/tasks?flowType=PUBLISH_ASSIST&status=SUCCEEDED", admin.accessToken());
        assertNotNull(page);
        List<Map<String, Object>> items = (List<Map<String, Object>>) page.get("items");
        assertTrue(items.size() >= 2, "后台应看到多个 PUBLISH_ASSIST 成功任务");
        Map<String, Object> first = items.get(0);
        assertEquals("PUBLISH_ASSIST", first.get("flowType"));
        assertEquals("SUCCEEDED", first.get("status"));
        assertEquals("publish-assist.md", first.get("promptConfigKey"));
        assertEquals("deepseek-flash", first.get("modelId"));
    }
}
