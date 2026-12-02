package com.educycle.messaging;

import com.educycle.EduCycleApplication;
import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.account.service.JwtService;
import com.educycle.catalog.domain.ConditionGrade;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.messaging.domain.Conversation;
import com.educycle.messaging.repository.ConversationRepository;
import com.educycle.testing.MySqlTestDatabase;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class SharedMessageRateLimitIntegrationTest {

    private static final String REDIS_PASSWORD = UUID.randomUUID().toString();

    @Container
    private static final MySQLContainer MYSQL = MySqlTestDatabase.create();

    @Container
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.4-alpine")
            .withExposedPorts(6379)
            .withCommand("redis-server", "--requirepass", REDIS_PASSWORD);

    @TempDir
    Path files;

    @ParameterizedTest(name = "{0} 令牌桶")
    @CsvSource({"memory,201,2", "redis,429,1"})
    void sendsFromTheSameAccountThroughTwoInstances(String store, int expectedSecondStatus, int expectedMessages)
            throws IOException, InterruptedException {
        try (var first = startBackend(store); var second = startBackend(store);
             var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            Conversation conversation = createConversation(first, store);
            AppUser sender = first.getBean(AppUserRepository.class).findById(conversation.getParticipant1Id())
                    .orElseThrow();
            String token = first.getBean(JwtService.class)
                    .issueAccess(sender.getId(), sender.getUsername(), sender.getRole()).token();

            var firstResponse = send(client, first, conversation.getId(), token, 1);
            var secondResponse = send(client, second, conversation.getId(), token, 2);
            var thirdResponse = send(client, first, conversation.getId(), token, 3);
            int stored = first.getBean(JdbcTemplate.class).queryForObject(
                    "select count(*) from chat_message where conversation_id = ?", Integer.class, conversation.getId());
            System.out.printf("%s | A=%d B=%d A=%d | MySQL messages=%d%n",
                    store, firstResponse.statusCode(), secondResponse.statusCode(), thirdResponse.statusCode(), stored);

            assertEquals(201, firstResponse.statusCode(), firstResponse.body());
            assertEquals(expectedSecondStatus, secondResponse.statusCode(), secondResponse.body());
            if (expectedSecondStatus == 429) {
                assertTrue(secondResponse.body().contains("\"code\":\"RATE_LIMITED\""), secondResponse.body());
            }
            assertEquals(429, thirdResponse.statusCode(), thirdResponse.body());
            assertTrue(thirdResponse.body().contains("\"code\":\"RATE_LIMITED\""), thirdResponse.body());
            assertEquals(expectedMessages, stored);
        }
    }

    private ConfigurableApplicationContext startBackend(String store) {
        return SpringApplication.run(EduCycleApplication.class,
                "--server.address=127.0.0.1", "--server.port=0",
                "--spring.datasource.url=" + MYSQL.getJdbcUrl(),
                "--spring.datasource.username=" + MYSQL.getUsername(),
                "--spring.datasource.password=" + MYSQL.getPassword(),
                "--spring.datasource.hikari.maximum-pool-size=3",
                "--spring.data.redis.host=" + REDIS.getHost(),
                "--spring.data.redis.port=" + REDIS.getMappedPort(6379),
                "--spring.data.redis.password=" + REDIS_PASSWORD,
                "--educycle.file.dir=" + files,
                "--educycle.rate-limit.message-per-minute=1",
                "--educycle.rate-limit.message-store=" + store);
    }

    private Conversation createConversation(ConfigurableApplicationContext backend, String store) {
        var users = backend.getBean(AppUserRepository.class);
        AppUser sender = users.save(student(store + "_sender"));
        AppUser owner = users.save(student(store + "_owner"));

        Item item = new Item();
        item.setOwnerId(owner.getId());
        item.setCategoryId(backend.getBean(CategoryRepository.class).findByCode("TEXTBOOK").orElseThrow().getId());
        item.setTitle("限流复现用商品");
        item.setForSale(true);
        item.setSalePriceCents(100L);
        item.setConditionGrade(ConditionGrade.LIKE_NEW);
        item = backend.getBean(ItemRepository.class).save(item);

        Conversation conversation = new Conversation();
        conversation.setKind(Conversation.Kind.ITEM);
        conversation.setItemId(item.getId());
        conversation.setParticipant1Id(sender.getId());
        conversation.setParticipant2Id(owner.getId());
        return backend.getBean(ConversationRepository.class).save(conversation);
    }

    private static AppUser student(String username) {
        AppUser user = new AppUser();
        user.setUsername(username);
        user.setNickname(username);
        user.setPasswordHash("unused-in-test");
        return user;
    }

    private static HttpResponse<String> send(HttpClient client, ConfigurableApplicationContext backend,
                                             long conversationId, String token, int sequence)
            throws IOException, InterruptedException {
        int port = ((WebServerApplicationContext) backend).getWebServer().getPort();
        var request = HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + port + "/api/v1/conversations/" + conversationId + "/messages"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"text\":\"test %d\",\"clientMsgId\":\"message-%d\"}".formatted(sequence, sequence)))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
