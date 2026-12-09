package com.educycle.feedback;

import com.educycle.feedback.domain.FeedbackCategory;
import com.educycle.feedback.dto.FeedbackDto.FeedbackView;
import com.educycle.feedback.service.FeedbackService;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.testing.MySqlTestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@Testcontainers
class FeedbackQueryIntegrationTest {

    @Container
    static final MySQLContainer mysql = MySqlTestDatabase.create();

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
    }

    @Autowired FeedbackService feedback;
    @Autowired JdbcTemplate jdbc;

    @Test
    @Transactional
    void literalSearchKeepsShanghaiDayBoundsAndBothSortOrders() {
        String sql = "INSERT INTO user_feedback (category, content, created_at) VALUES (?, ?, ?)";
        jdbc.update(sql, "BUG", "A!%_ first", "2005-03-03 16:00:00");
        jdbc.update(sql, "BUG", "a!%_ second", "2005-03-04 15:59:59");
        jdbc.update(sql, "BUG", "a!ZZ wrong wildcard", "2005-03-04 01:00:00");
        jdbc.update(sql, "OTHER", "a!%_ wrong category", "2005-03-04 01:00:00");
        jdbc.update(sql, "BUG", "a!%_ next day", "2005-03-04 16:00:00");

        var day = LocalDate.of(2005, 3, 4);
        var admin = new CurrentUser(1L, "admin", Role.ADMIN, AuthStatus.VERIFIED);
        var page = feedback.list(admin, FeedbackCategory.BUG, " A!%_ ", day, day, new PageQuery(0, 1));
        assertEquals(2, page.total());
        assertEquals(List.of("a!%_ second"), page.items().stream().map(FeedbackView::content).toList());
        var export = feedback.rows(admin, FeedbackCategory.BUG, " A!%_ ", day, day, 2);
        assertEquals(List.of("A!%_ first", "a!%_ second"), export.stream().map(FeedbackView::content).toList());
    }
}
