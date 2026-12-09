package com.educycle.support;

import com.educycle.testing.MySqlTestDatabase;
import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.account.service.JwtService;
import com.educycle.infrastructure.common.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.mysql.MySQLContainer;

import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "educycle.file.dir=./target/test-files-support", "educycle.rate-limit.enabled=true"})
class TicketFlowIntegrationTest {
    static MySQLContainer mysql = MySqlTestDatabase.create();
    static { mysql.start(); }
    @DynamicPropertySource static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", mysql::getJdbcUrl);
        r.add("spring.datasource.username", mysql::getUsername);
        r.add("spring.datasource.password", mysql::getPassword);
    }
    @LocalServerPort int port;
    @Autowired AppUserRepository users;
    @Autowired JwtService jwt;
    private final RestTemplate rest = new RestTemplate();
    TicketFlowIntegrationTest() {
        rest.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override public boolean hasError(org.springframework.http.client.ClientHttpResponse response) { return false; }
        });
    }
    String token(Role role) {
        AppUser u = new AppUser(); u.setUsername("ticket_" + UUID.randomUUID().toString().substring(0, 8));
        u.setNickname("反馈测试用户"); u.setPasswordHash("test-only"); u.setRole(role); users.save(u);
        return jwt.issueAccess(u.getId(), u.getUsername(), role).token();
    }
    String url(String path) { return "http://127.0.0.1:" + port + "/api/v1" + path; }
    ResponseEntity<Map> call(HttpMethod method, String path, Object body, String token) {
        HttpHeaders h = new HttpHeaders(); h.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) h.setBearerAuth(token);
        return rest.exchange(url(path), method, new HttpEntity<>(body, h), Map.class);
    }
    Map<String, Object> createBody() {
        return new HashMap<>(Map.of("clientRequestId", UUID.randomUUID().toString(), "category", "BUG",
                "title", "按钮点击异常", "content", "点击后没有出现预期内容", "fileIds", List.of()));
    }
    Map create(String token, Map body) {
        var r = call(HttpMethod.POST, "/tickets", body, token); assertEquals(200, r.getStatusCode().value(), r.toString()); return r.getBody();
    }
    Map reply(String token, String path, Map body, int expected) {
        var r = call(HttpMethod.POST, path, body, token); assertEquals(expected, r.getStatusCode().value(), r.toString()); return r.getBody();
    }
    String image(String token, String purpose) {
        HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); h.setContentType(MediaType.MULTIPART_FORM_DATA);
        var builder = new MultipartBodyBuilder();
        byte[] png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");
        builder.part("file", new ByteArrayResource(png) { @Override public String getFilename() { return "screen.png"; } }).contentType(MediaType.IMAGE_PNG);
        builder.part("purpose", purpose);
        var r = rest.postForEntity(url("/files"), new HttpEntity<>(builder.build(), h), Map.class);
        assertTrue(r.getStatusCode().is2xxSuccessful(), r.toString()); return String.valueOf(r.getBody().get("fileId"));
    }
    int imageStatus(String token, String file) {
        HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token);
        return rest.exchange(url("/files/" + file + "/content"), HttpMethod.GET, new HttpEntity<>(h), byte[].class).getStatusCode().value();
    }

    @Test void userAdminLifecycleAndNotifications() {
        String user = token(Role.STUDENT), admin = token(Role.ADMIN), other = token(Role.STUDENT), reviewer = token(Role.REVIEWER);
        Map request = createBody(); request.put("fileIds", List.of(image(user, "support_image")));
        Map ticket = create(user, request); String id = (String) ticket.get("id");
        assertEquals("OPEN", ticket.get("status")); assertEquals(id, create(user, request).get("id"));
        assertEquals(401, call(HttpMethod.GET, "/tickets", null, null).getStatusCode().value());
        assertEquals(404, call(HttpMethod.GET, "/tickets/" + id, null, other).getStatusCode().value());
        assertEquals(404, call(HttpMethod.GET, "/tickets/" + id + "/messages", null, other).getStatusCode().value());
        assertEquals(403, call(HttpMethod.GET, "/admin/tickets", null, reviewer).getStatusCode().value());
        assertEquals(403, call(HttpMethod.GET, "/admin/tickets/" + id, null, reviewer).getStatusCode().value());
        String originalFile = (String) ((List) request.get("fileIds")).getFirst();
        // 消息页经 Mapper 返回 JSON 数组；验证其内容是原附件 ID，不只是分页行数。
        Map firstPage = call(HttpMethod.GET, "/tickets/" + id + "/messages?size=1", null, user).getBody();
        Map firstMessage = (Map) ((List) firstPage.get("items")).getFirst();
        assertEquals(List.of(originalFile), firstMessage.get("fileIds"));
        assertEquals(404, imageStatus(other, originalFile)); assertEquals(404, imageStatus(reviewer, originalFile));
        assertEquals(200, imageStatus(admin, originalFile));
        String adminFile = image(admin, "support_image");
        ticket = reply(admin, "/admin/tickets/" + id + "/replies", Map.of("content", "已修复，请确认", "status", "RESOLVED", "fileIds", List.of(adminFile), "version", ticket.get("version")), 200);
        assertEquals(200, imageStatus(user, adminFile)); assertEquals(404, imageStatus(other, adminFile));
        Map notification = call(HttpMethod.GET, "/notifications", null, user).getBody();
        assertTrue(((List<Map>) notification.get("items")).stream().anyMatch(n -> "TICKET".equals(n.get("refType")) && id.equals(n.get("refId"))));
        reply(user, "/tickets/" + id + "/replies", Map.of("content", "越权变更", "status", "CLOSED", "version", ticket.get("version")), 403);
        ticket = reply(user, "/tickets/" + id + "/replies", Map.of("content", "仍然有问题", "version", ticket.get("version")), 200);
        assertEquals("IN_PROGRESS", ticket.get("status"));
        reply(admin, "/admin/tickets/" + id + "/replies", Map.of("content", "过期操作", "version", 1), 409);
        reply(other, "/tickets/" + id + "/close", Map.of("version", ticket.get("version")), 404);
        ticket = reply(user, "/tickets/" + id + "/close", Map.of("version", ticket.get("version")), 200);
        assertEquals("CLOSED", ticket.get("status"));
        reply(admin, "/admin/tickets/" + id + "/replies", Map.of("content", "关闭后回复", "version", ticket.get("version")), 409);
        var history = call(HttpMethod.GET, "/tickets/" + id + "/messages?size=2&page=1", null, user).getBody();
        assertEquals(4, ((Number) history.get("total")).intValue()); assertEquals(2, ((List) history.get("items")).size());
        var filtered = call(HttpMethod.GET, "/admin/tickets?status=CLOSED&category=BUG&keyword=按钮", null, admin).getBody();
        assertTrue(((List<Map>) filtered.get("items")).stream().anyMatch(t -> id.equals(t.get("id"))));
    }

    @Test void validationAttachmentOwnershipAndLimits() {
        String user = token(Role.STUDENT), other = token(Role.STUDENT);
        Map body = createBody(); body.put("title", "   "); assertEquals(400, call(HttpMethod.POST, "/tickets", body, user).getStatusCode().value());
        body = createBody(); body.put("pagePath", "/items?token=private"); assertEquals(400, call(HttpMethod.POST, "/tickets", body, user).getStatusCode().value());
        body = createBody(); body.put("fileIds", List.of(image(other, "support_image"))); assertEquals(400, call(HttpMethod.POST, "/tickets", body, user).getStatusCode().value());
        body = createBody(); body.put("fileIds", List.of(image(user, "avatar"))); assertEquals(400, call(HttpMethod.POST, "/tickets", body, user).getStatusCode().value());
        String file = image(user, "support_image"); body = createBody(); body.put("fileIds", List.of(file)); create(user, body);
        body = createBody(); body.put("fileIds", List.of(file)); assertEquals(400, call(HttpMethod.POST, "/tickets", body, user).getStatusCode().value());
        String limited = token(Role.STUDENT);
        for (int i=0; i<5; i++) create(limited, createBody());
        assertEquals(429, call(HttpMethod.POST, "/tickets", createBody(), limited).getStatusCode().value());
    }

    @Test void concurrentCreationAndRepliesDoNotDuplicateOrOverwrite() throws Exception {
        String user = token(Role.STUDENT), admin = token(Role.ADMIN); Map body = createBody();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> create(user, body)); var b = executor.submit(() -> create(user, body));
            Map ticket = a.get(20, TimeUnit.SECONDS); assertEquals(ticket.get("id"), b.get(20, TimeUnit.SECONDS).get("id"));
            String path = "/admin/tickets/" + ticket.get("id") + "/replies";
            Map response = Map.of("content", "正在处理", "version", ticket.get("version"), "status", "IN_PROGRESS");
            var r1 = executor.submit(() -> call(HttpMethod.POST, path, response, admin).getStatusCode().value());
            var r2 = executor.submit(() -> call(HttpMethod.POST, path, response, admin).getStatusCode().value());
            assertEquals(Set.of(200, 409), Set.of(r1.get(20, TimeUnit.SECONDS), r2.get(20, TimeUnit.SECONDS)));
        }
    }
}
