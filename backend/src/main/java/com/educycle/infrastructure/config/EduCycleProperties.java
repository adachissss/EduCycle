package com.educycle.infrastructure.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.nio.file.Path;

/** 应用配置（00-overview §7.1 / 01 §3）。 */
@Getter
@Setter
@ConfigurationProperties(prefix = "educycle")
public class EduCycleProperties {

    /** 学校名称：写入用户与认证记录 */
    private String schoolName = "校循环演示学校";

    private Jwt jwt = new Jwt();
    private Trade trade = new Trade();
    private File file = new File();
    private Ai ai = new Ai();
    private RateLimit rateLimit = new RateLimit();
    private Platform platform = new Platform();

    @Getter
    @Setter
    public static class Jwt {
        private String secret;
        private Duration accessTtl = Duration.ofHours(2);
        private Duration refreshTtl = Duration.ofDays(30);
    }

    @Getter
    @Setter
    public static class Trade {
        private Duration responseTimeout = Duration.ofMinutes(30);
        private int maxPendingOrders = 3;
        private Duration appealWindow = Duration.ofHours(72);
        private Duration reviewSla = Duration.ofHours(48);
    }

    @Getter
    @Setter
    public static class File {
        private Path dir = Path.of("./data/files");
        private DataSize itemImageMax = DataSize.ofMegabytes(5);
        private int itemImageCount = 9;
        private DataSize videoMax = DataSize.ofMegabytes(50);
    }

    @Getter
    @Setter
    public static class Ai {
        private String baseUrl;
        private String apiKey;
        private String model;
        private Duration timeout = Duration.ofSeconds(30);
        private int maxConcurrent = 4;
        private int queue = 16;
    }

    /** 内存限流（单实例，00-overview §5.3）。 */
    @Getter
    @Setter
    public static class RateLimit {
        private int loginPerMinute = 5;
        private int registerPerHour = 3;
        private int verificationPerDay = 3;
        private int messagePerMinute = 30;
        private int orderPerHour = 10;
        private int casePerDay = 5;
        private int demandPerDay = 5;
        private int aiPerDay = 20;
    }

    @Getter
    @Setter
    public static class Platform {
        /** 平台服务费默认收款人（运营账号建立后设置） */
        private Long serviceUid;
    }
}
