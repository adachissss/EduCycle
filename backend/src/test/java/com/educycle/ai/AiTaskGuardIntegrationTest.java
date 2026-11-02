package com.educycle.ai;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * AI 未配置（api-key 为空）与每日限额（10 §2.1/§3.2）。
 * 独立上下文：educycle.ai.api-key 置空、ai-per-day=1。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "educycle.captcha.enabled=false",
        "educycle.file.dir=./target/test-files-ai-guard",
        "spring.jpa.hibernate.ddl-auto=validate",
        "educycle.ai.base-url=http://127.0.0.1:1",
        "educycle.ai.api-key=",
        "educycle.ai.model=deepseek-flash",
        "educycle.ai.timeout=5s",
        "educycle.rate-limit.ai-per-day=1"
})
@Testcontainers
class AiTaskGuardIntegrationTest {

    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18")
            .withDatabaseName("educycle")
            .withUsername("educycle")
            .withPassword("educycle");

    static {
        postgres.start();
    }

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @LocalServerPort
    int port;

    @Autowired
    AppUserRepository userRepository;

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

    private HttpHeaders jsonHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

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
        return rest.exchange(url(path), HttpMethod.GET,
                new HttpEntity<>(jsonHeaders(token)), Map.class).getBody();
    }

    @Test
    @SuppressWarnings("unchecked")
    void notConfigured_thenDailyLimit() throws Exception {
        AppUser user = new AppUser();
        user.setUsername("ai_guard");
        user.setPasswordHash(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode("password123"));
        user.setNickname("限额测试");
        user.setRole(Role.STUDENT);
        user.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(user);

        Map<String, Object> login = postJson("/api/v1/auth/login",
                Map.of("username", "ai_guard", "password", "password123"), null);
        String token = String.valueOf(login.get("accessToken"));

        // 1) 未配置 api-key：任务创建成功，执行失败 AI_NOT_CONFIGURED
        Map<String, Object> created = postJson("/api/v1/ai/tasks",
                Map.of("flowType", "PUBLISH_ASSIST", "input", Map.of()), token);
        assertEquals(202, created.get("httpStatus"), String.valueOf(created));
        long taskId = Long.parseLong(String.valueOf(created.get("taskId")));

        Map<String, Object> task = null;
        for (int i = 0; i < 60; i++) {
            task = getJson("/api/v1/ai/tasks/" + taskId, token);
            assertNotNull(task);
            if (!"PENDING".equals(task.get("status")) && !"PROCESSING".equals(task.get("status"))) {
                break;
            }
            Thread.sleep(200);
        }
        assertEquals("FAILED", task.get("status"), String.valueOf(task));
        assertEquals("AI_NOT_CONFIGURED", task.get("error"));

        // 2) 同一用户同一流程当日第 2 次：AI_TASK_LIMIT(429)
        Map<String, Object> second = postJson("/api/v1/ai/tasks",
                Map.of("flowType", "PUBLISH_ASSIST", "input", Map.of()), token);
        assertEquals(429, second.get("httpStatus"), String.valueOf(second));
        assertEquals("AI_TASK_LIMIT", second.get("code"));
    }
}
