package com.educycle.account;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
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
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage A 验收（02 §4）：注册 → 登录 → 认证提交 → 后台审核 → 已认证；
 * refresh 轮换与重用吊销；文件魔数上传与鉴权读取。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.captcha.enabled=false",
        "educycle.file.dir=./target/test-files",
        "spring.jpa.hibernate.ddl-auto=validate",
        // 单进程内多次登录，放宽限流避免测试互相干扰
        "educycle.rate-limit.login-per-minute=100",
        "educycle.rate-limit.register-per-hour=100",
        "educycle.rate-limit.verification-per-day=10"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AuthFlowIntegrationTest {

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
    com.educycle.account.repository.RefreshTokenRepository refreshTokenRepository;

    @Autowired
    com.educycle.account.service.AuthService authService;

    @Autowired
    com.educycle.infrastructure.file.FileAttachmentRepository attachmentRepository;

    /** 宽松错误处理：4xx/5xx 不抛异常，由测试断言状态码。 */
    final RestTemplate rest;

    {
        // Apache HttpClient 5：JDK HttpURLConnection 不支持 PATCH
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

    /** 注册一个学生账号（独立测试用，避免相互依赖）。 */
    void registerStudent(String username) {
        rest.postForObject(url("/api/v1/auth/register"),
                Map.of("username", username, "password", "password123", "nickname", "u_" + username), Map.class);
    }

    /** 直接建库一个 ADMIN 并登录。 */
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
        assertTrue(body != null, "登录响应为空");
        return new TokenPair((String) body.get("accessToken"), (String) body.get("refreshToken"));
    }

    private HttpHeaders jsonHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> postJson(String path, Object body, String token) {
        return rest.postForObject(url(path),
                new HttpEntity<>(body, jsonHeaders(token)), Map.class);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> getJson(String path, String token) {
        HttpHeaders headers = token == null ? new HttpHeaders() : jsonHeaders(token);
        return rest.exchange(url(path), HttpMethod.GET, new HttpEntity<>(headers), Map.class).getBody();
    }

    /** 以 multipart 上传 PNG，返回 fileId。 */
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
        assertTrue(up.getStatusCode().is2xxSuccessful(),
                "上传失败 status=" + up.getStatusCode());
        Map<?, ?> resp = up.getBody();
        return String.valueOf(resp.get("fileId"));
    }

    @Test
    @Order(1)
    void registerAndLogin() {
        org.springframework.http.ResponseEntity<Map> reg = rest.exchange(url("/api/v1/auth/register"),
                HttpMethod.POST,
                new HttpEntity<>(Map.of("username", "student_a", "password", "password123", "nickname", "同学A"), jsonHeaders(null)),
                Map.class);
        assertEquals(201, reg.getStatusCode().value());
        assertEquals("UNVERIFIED", reg.getBody().get("authStatus"));
        assertTrue(String.valueOf(reg.getBody().get("id")).matches("\\d+"));

        TokenPair pair = login("student_a", "password123");
        assertTrue(pair.accessToken() != null);
        assertTrue(pair.refreshToken() != null);

        // 错误密码统一 401
        org.springframework.http.ResponseEntity<Map> bad = rest.exchange(url("/api/v1/auth/login"),
                HttpMethod.POST,
                new HttpEntity<>(Map.of("username", "student_a", "password", "wrongpass99"), jsonHeaders(null)),
                Map.class);
        assertEquals(401, bad.getStatusCode().value());
    }

    @Test
    @Order(2)
    void meRequiresAuth() {
        org.springframework.http.ResponseEntity<String> anon =
                rest.exchange(url("/api/v1/me"), HttpMethod.GET, new HttpEntity<>(new HttpHeaders()), String.class);
        assertEquals(401, anon.getStatusCode().value());
        assertTrue(anon.getBody().contains("UNAUTHENTICATED"));
    }

    @Test
    @Order(3)
    void refreshRotationAndReuseRevokes() {
        TokenPair pair = login("student_a", "password123");
        Map<String, Object> refreshed = postJson("/api/v1/auth/refresh",
                Map.of("refreshToken", pair.refreshToken()), null);
        String newRefresh = (String) refreshed.get("refreshToken");
        assertNotEquals(pair.refreshToken(), newRefresh);

        var rotated = refreshTokenRepository.findByTokenHash(
                com.educycle.account.service.JwtService.sha256Hex(pair.refreshToken())).orElseThrow();
        var firstRotation = rotated.getRotatedAt();
        assertTrue(firstRotation != null);
        // 其他标签页在固定宽限内仍可刷新，首次轮换时间保持不变。
        org.springframework.http.ResponseEntity<Map> reuse = rest.exchange(url("/api/v1/auth/refresh"),
                HttpMethod.POST, new HttpEntity<>(Map.of("refreshToken", pair.refreshToken()), jsonHeaders(null)),
                Map.class);
        assertEquals(200, reuse.getStatusCode().value());
        rotated = refreshTokenRepository.findById(rotated.getId()).orElseThrow();
        assertEquals(firstRotation, rotated.getRotatedAt());

        // 直接设置宽限起点，无需等待；超出宽限重用会撤销全部后继令牌。
        rotated.setRotatedAt(java.time.Instant.now().minusSeconds(61));
        refreshTokenRepository.save(rotated);
        assertEquals(401, refreshStatus(pair.refreshToken()));
        assertEquals(401, refreshStatus(newRefresh));
        assertEquals(401, refreshStatus((String) reuse.getBody().get("refreshToken")));
    }

    private int refreshStatus(String token) {
        return rest.exchange(url("/api/v1/auth/refresh"), HttpMethod.POST,
                new HttpEntity<>(Map.of("refreshToken", token), jsonHeaders(null)), Map.class)
                .getStatusCode().value();
    }

    @Test
    @Order(13)
    void logoutRevokesCurrentAndRotatedTokensImmediately() {
        registerStudent("logout_user");
        TokenPair pair = login("logout_user", "password123");
        Map<String, Object> refreshed = postJson("/api/v1/auth/refresh",
                Map.of("refreshToken", pair.refreshToken()), null);
        assertEquals(204, rest.exchange(url("/api/v1/auth/logout"), HttpMethod.POST,
                new HttpEntity<>(Map.of("refreshToken", refreshed.get("refreshToken")),
                        jsonHeaders((String) refreshed.get("accessToken"))), String.class)
                .getStatusCode().value());
        assertEquals(401, refreshStatus((String) refreshed.get("refreshToken")));
        assertEquals(401, refreshStatus(pair.refreshToken()));
    }

    @Test
    @Order(14)
    void passwordRecoveryRevokesCurrentAndRotatedTokensImmediately() {
        registerStudent("recovery_user");
        TokenPair pair = login("recovery_user", "password123");
        Map<String, Object> refreshed = postJson("/api/v1/auth/refresh",
                Map.of("refreshToken", pair.refreshToken()), null);
        long userId = userRepository.findByUsername("recovery_user").orElseThrow().getId();
        createAdmin("admin_recovery");
        var credential = authService.issueRecovery(userId,
                userRepository.findByUsername("admin_recovery").orElseThrow().getId());
        assertEquals(204, rest.exchange(url("/api/v1/auth/recovery/apply"), HttpMethod.POST,
                new HttpEntity<>(Map.of("credential", credential.credential(), "newPassword", "newPassword123"),
                        jsonHeaders(null)), String.class).getStatusCode().value());
        assertEquals(401, refreshStatus(pair.refreshToken()));
        assertEquals(401, refreshStatus((String) refreshed.get("refreshToken")));
        assertTrue(login("recovery_user", "newPassword123").accessToken() != null);
    }

    @Test
    @Order(4)
    void uploadFileAndReadBack() {
        TokenPair a = login("student_a", "password123");
        String fileId = uploadPng(a.accessToken(), "test.png", "verification_proof");

        // 本人可读
        HttpHeaders headers = jsonHeaders(a.accessToken());
        byte[] content = rest.exchange(url("/api/v1/files/" + fileId + "/content"),
                HttpMethod.GET, new HttpEntity<>(headers), byte[].class).getBody();
        assertEquals(TINY_PNG.length, content.length);

        // 其他用户不可读（404）
        rest.postForObject(url("/api/v1/auth/register"),
                Map.of("username", "student_b", "password", "password123", "nickname", "同学B"), Map.class);
        TokenPair b = login("student_b", "password123");
        org.springframework.http.ResponseEntity<String> denied = rest.exchange(
                url("/api/v1/files/" + fileId + "/content"), HttpMethod.GET,
                new HttpEntity<>(jsonHeaders(b.accessToken())), String.class);
        assertEquals(404, denied.getStatusCode().value());
    }

    @Test
    @Order(5)
    void verificationSubmitAndAdminApprove() {
        // 准备管理员账号
        AppUser admin = new AppUser();
        admin.setUsername("admin_test");
        admin.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("admin12345"));
        admin.setNickname("管理员");
        admin.setRole(Role.ADMIN);
        admin.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(admin);

        TokenPair a = login("student_a", "password123");
        String proofFileId = uploadPng(a.accessToken(), "proof.png", "verification_proof");

        Map<String, Object> submitted = postJson("/api/v1/verifications",
                Map.of("fullName", "张三", "studentNo", "20230001", "proofFileId", Long.valueOf(proofFileId)),
                a.accessToken());
        assertEquals("PENDING", submitted.get("status"));
        assertTrue(String.valueOf(submitted.get("id")).matches("\\d+"));

        // 完整状态（含学号脱敏）经 GET /verifications/me 查询
        Map<String, Object> mine = getJson("/api/v1/verifications/me", a.accessToken());
        assertEquals("2023**01", mine.get("studentNoMasked"));

        TokenPair adminTokens = login("admin_test", "admin12345");
        Map<String, Object> pending = getJson("/api/v1/admin/verifications", adminTokens.accessToken());
        List<?> items = (List<?>) pending.get("items");
        assertTrue(items.size() >= 1);
        String verificationId = String.valueOf(((Map<?, ?>) items.get(0)).get("id"));

        org.springframework.http.ResponseEntity<String> approved = rest.exchange(
                url("/api/v1/admin/verifications/" + verificationId + "/approve"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(adminTokens.accessToken())), String.class);
        assertEquals(200, approved.getStatusCode().value());

        // 学生侧已认证
        Map<String, Object> me = getJson("/api/v1/me", a.accessToken());
        assertEquals("VERIFIED", me.get("authStatus"));

        // 审计日志可查
        Map<String, Object> audit = getJson("/api/v1/admin/audit-logs?action=VERIFICATION_APPROVE",
                adminTokens.accessToken());
        assertTrue(((List<?>) audit.get("items")).size() >= 1);
    }

    @Test
    @Order(6)
    void paginationParamsBind() {
        registerStudent("page_user_1");
        registerStudent("page_user_2");
        registerStudent("page_user_3");
        TokenPair admin = createAdmin("admin_page");

        Map<String, Object> first = getJson("/api/v1/admin/users?page=0&size=1", admin.accessToken());
        List<?> items0 = (List<?>) first.get("items");
        assertEquals(1, items0.size());
        assertTrue(((Number) first.get("total")).intValue() >= 3);

        Map<String, Object> second = getJson("/api/v1/admin/users?page=1&size=1", admin.accessToken());
        List<?> items1 = (List<?>) second.get("items");
        assertEquals(1, items1.size());
        assertNotEquals(((Map<?, ?>) items0.get(0)).get("id"), ((Map<?, ?>) items1.get(0)).get("id"));
    }

    @Test
    @Order(7)
    void purposeValidation() {
        registerStudent("purpose_user");
        TokenPair s = login("purpose_user", "password123");
        String proofFile = uploadPng(s.accessToken(), "proof.png", "verification_proof");
        String avatarFile = uploadPng(s.accessToken(), "avatar.png", "avatar");

        // verification_proof 文件不能当头像
        org.springframework.http.ResponseEntity<Map> wrongAvatar = rest.exchange(url("/api/v1/me"),
                HttpMethod.PATCH,
                new HttpEntity<>(Map.of("avatarFileId", Long.valueOf(proofFile)), jsonHeaders(s.accessToken())),
                Map.class);
        assertEquals(400, wrongAvatar.getStatusCode().value());

        // avatar 文件可用；换绑后旧头像不再占用
        org.springframework.http.ResponseEntity<Map> okAvatar = rest.exchange(url("/api/v1/me"),
                HttpMethod.PATCH,
                new HttpEntity<>(Map.of("avatarFileId", Long.valueOf(avatarFile)), jsonHeaders(s.accessToken())),
                Map.class);
        assertEquals(200, okAvatar.getStatusCode().value());
        assertEquals(avatarFile, String.valueOf(getJson("/api/v1/me", s.accessToken()).get("avatarFileId")));

        // avatar 文件不能当证明材料
        org.springframework.http.ResponseEntity<Map> wrongProof = rest.exchange(url("/api/v1/verifications"),
                HttpMethod.POST,
                new HttpEntity<>(Map.of("fullName", "甲", "studentNo", "90000001", "proofFileId", Long.valueOf(avatarFile)),
                        jsonHeaders(s.accessToken())),
                Map.class);
        assertEquals(400, wrongProof.getStatusCode().value());
    }

    @Test
    @Order(8)
    void pendingResubmitConflicts() {
        registerStudent("pending_user");
        TokenPair s = login("pending_user", "password123");
        String proof = uploadPng(s.accessToken(), "proof.png", "verification_proof");
        Map<String, Object> first = postJson("/api/v1/verifications",
                Map.of("fullName", "甲", "studentNo", "90000002", "proofFileId", Long.valueOf(proof)),
                s.accessToken());
        assertEquals("PENDING", first.get("status"));

        org.springframework.http.ResponseEntity<Map> second = rest.exchange(url("/api/v1/verifications"),
                HttpMethod.POST,
                new HttpEntity<>(Map.of("fullName", "甲", "studentNo", "90000002", "proofFileId", Long.valueOf(proof)),
                        jsonHeaders(s.accessToken())),
                Map.class);
        assertEquals(409, second.getStatusCode().value());
    }

    @Test
    @Order(9)
    void rejectedResubmitWithSameFile() {
        registerStudent("resubmit_user");
        TokenPair s = login("resubmit_user", "password123");
        String proof = uploadPng(s.accessToken(), "proof.png", "verification_proof");
        postJson("/api/v1/verifications",
                Map.of("fullName", "甲", "studentNo", "90000003", "proofFileId", Long.valueOf(proof)),
                s.accessToken());

        TokenPair admin = createAdmin("admin_resubmit");
        Map<String, Object> pending = getJson("/api/v1/admin/verifications", admin.accessToken());
        String verificationId = null;
        for (Object o : (List<?>) pending.get("items")) {
            Map<?, ?> item = (Map<?, ?>) o;
            if ("resubmit_user".equals(item.get("username"))) {
                verificationId = String.valueOf(item.get("id"));
            }
        }
        assertTrue(verificationId != null, "未找到 resubmit_user 的待审记录");
        org.springframework.http.ResponseEntity<Map> rejected = rest.exchange(
                url("/api/v1/admin/verifications/" + verificationId + "/reject"),
                HttpMethod.POST,
                new HttpEntity<>(Map.of("reason", "图片不清晰"), jsonHeaders(admin.accessToken())), Map.class);
        assertEquals(200, rejected.getStatusCode().value());

        // 驳回后用同一张证明图重提：绑定幂等，不再撞唯一约束
        Map<String, Object> resubmitted = postJson("/api/v1/verifications",
                Map.of("fullName", "甲", "studentNo", "90000003", "proofFileId", Long.valueOf(proof)),
                s.accessToken());
        assertEquals("PENDING", resubmitted.get("status"));
        assertEquals(verificationId, String.valueOf(resubmitted.get("id")));
    }

    @Test
    @Order(10)
    void sensitiveFileViewAudited() {
        registerStudent("audit_user");
        TokenPair s = login("audit_user", "password123");
        String proof = uploadPng(s.accessToken(), "proof.png", "verification_proof");
        postJson("/api/v1/verifications",
                Map.of("fullName", "甲", "studentNo", "90000004", "proofFileId", Long.valueOf(proof)),
                s.accessToken());

        TokenPair admin = createAdmin("admin_audit");
        // 后台读取敏感文件（200）
        org.springframework.http.ResponseEntity<byte[]> content = rest.exchange(
                url("/api/v1/files/" + proof + "/content"), HttpMethod.GET,
                new HttpEntity<>(jsonHeaders(admin.accessToken())), byte[].class);
        assertEquals(200, content.getStatusCode().value());

        // 审计可查（写审计不在只读事务中丢失）
        Map<String, Object> audit = getJson("/api/v1/admin/audit-logs?action=FILE_SENSITIVE_VIEW", admin.accessToken());
        assertTrue(((Number) audit.get("total")).intValue() >= 1);
    }

    @Test
    @Order(11)
    void malformedJsonReturns400() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        org.springframework.http.ResponseEntity<String> resp = rest.exchange(url("/api/v1/auth/login"),
                HttpMethod.POST, new HttpEntity<>("{\"username\": \"x\", ", headers), String.class);
        assertEquals(400, resp.getStatusCode().value());
    }

    @Test
    @Order(12)
    void rejectedResubmitNewFileUnbindsOld() {
        registerStudent("reupload_user");
        TokenPair s = login("reupload_user", "password123");
        String proofOld = uploadPng(s.accessToken(), "old.png", "verification_proof");
        String proofNew = uploadPng(s.accessToken(), "new.png", "verification_proof");
        Map<String, Object> first = postJson("/api/v1/verifications",
                Map.of("fullName", "甲", "studentNo", "90000005", "proofFileId", Long.valueOf(proofOld)),
                s.accessToken());
        String verificationId = String.valueOf(first.get("id"));

        TokenPair admin = createAdmin("admin_reupload");
        Map<String, Object> pending = getJson("/api/v1/admin/verifications", admin.accessToken());
        for (Object o : (List<?>) pending.get("items")) {
            Map<?, ?> item = (Map<?, ?>) o;
            if ("reupload_user".equals(item.get("username"))) {
                assertEquals(200, rest.exchange(
                        url("/api/v1/admin/verifications/" + item.get("id") + "/reject"),
                        HttpMethod.POST,
                        new HttpEntity<>(Map.of("reason", "图片模糊"), jsonHeaders(admin.accessToken())),
                        Map.class).getStatusCode().value());
            }
        }
        // 驳回后旧证明图仍绑定
        assertTrue(attachmentRepository.existsByFileIdAndBusinessTypeAndBusinessId(
                Long.valueOf(proofOld), "verification_proof", Long.valueOf(verificationId)));

        // 换图重提：旧绑定解除、新绑定生效
        Map<String, Object> resubmitted = postJson("/api/v1/verifications",
                Map.of("fullName", "甲", "studentNo", "90000005", "proofFileId", Long.valueOf(proofNew)),
                s.accessToken());
        assertEquals("PENDING", resubmitted.get("status"));
        assertFalse(attachmentRepository.existsByFileIdAndBusinessTypeAndBusinessId(
                Long.valueOf(proofOld), "verification_proof", Long.valueOf(verificationId)));
        assertTrue(attachmentRepository.existsByFileIdAndBusinessTypeAndBusinessId(
                Long.valueOf(proofNew), "verification_proof", Long.valueOf(verificationId)));
    }
}
