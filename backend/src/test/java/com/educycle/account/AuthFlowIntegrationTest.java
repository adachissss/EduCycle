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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage A 验收（02 §4）：注册 → 登录 → 认证提交 → 后台审核 → 已认证；
 * refresh 轮换与重用吊销；文件魔数上传与鉴权读取。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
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

    /** 宽松错误处理：4xx/5xx 不抛异常，由测试断言状态码。 */
    final RestTemplate rest = new RestTemplate();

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

    record TokenPair(String accessToken, String refreshToken) {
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

        // 重用旧令牌 → 401，且轮换后的新令牌也随之失效
        org.springframework.http.ResponseEntity<Map> reuse = rest.exchange(url("/api/v1/auth/refresh"),
                HttpMethod.POST, new HttpEntity<>(Map.of("refreshToken", pair.refreshToken()), jsonHeaders(null)),
                Map.class);
        assertEquals(401, reuse.getStatusCode().value());

        org.springframework.http.ResponseEntity<Map> afterReuse = rest.exchange(url("/api/v1/auth/refresh"),
                HttpMethod.POST, new HttpEntity<>(Map.of("refreshToken", newRefresh), jsonHeaders(null)),
                Map.class);
        assertEquals(401, afterReuse.getStatusCode().value());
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
        assertEquals("2023**01", submitted.get("studentNoMasked"));

        TokenPair adminTokens = login("admin_test", "admin12345");
        Map<String, Object> pending = getJson("/api/v1/admin/verifications", adminTokens.accessToken());
        List<?> items = (List<?>) pending.get("items");
        assertTrue(items.size() >= 1);
        String verificationId = String.valueOf(((Map<?, ?>) items.get(0)).get("id"));

        rest.exchange(url("/api/v1/admin/verifications/" + verificationId + "/approve"),
                HttpMethod.POST, new HttpEntity<>(jsonHeaders(adminTokens.accessToken())), String.class)
                .getStatusCode();

        // 学生侧已认证
        Map<String, Object> me = getJson("/api/v1/me", a.accessToken());
        assertEquals("VERIFIED", me.get("authStatus"));

        // 审计日志可查
        Map<String, Object> audit = getJson("/api/v1/admin/audit-logs?action=VERIFICATION_APPROVE",
                adminTokens.accessToken());
        assertTrue(((List<?>) audit.get("items")).size() >= 1);
    }
}
