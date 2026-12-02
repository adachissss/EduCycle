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
    private Captcha captcha = new Captcha();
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
        /** 待确认约定有效期（双方确认窗口）。 */
        private Duration responseTimeout = Duration.ofHours(24);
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

    /** 接口限流配置。 */
    @Getter
    @Setter
    public static class RateLimit {
        public enum MessageStore { MEMORY, REDIS }

        /** 各场景规则总开关：false 跳过应用频率限制与 AI 用户日次数限制（验证码独立开关，不受影响）。 */
        private boolean enabled = true;
        /** 0 = 不限次数；登录按“账号+客户端”隔离。 */
        private int loginPerMinute = 0;
        private int registerPerHour = 0;
        private int verificationPerDay = 0;
        /** 每用户独立令牌桶；0 可关闭。 */
        private int messagePerMinute = 300;
        private MessageStore messageStore = MessageStore.MEMORY;
        private int orderPerHour = 0;
        private int casePerDay = 0;
        private int demandPerDay = 0;
        /** 0 = 不限（跳过次数比较）。 */
        private int aiPerDay = 0;
    }

    /** 数字图片验证码（08 §8.1）：独立开关，关闭限流不关闭验证码。 */
    @Getter
    @Setter
    public static class Captcha {
        private boolean enabled = true;
        private Duration ttl = Duration.ofSeconds(120);
        private int loginFailureThreshold = 3;
        private Duration loginFailureWindow = Duration.ofMinutes(15);
    }

    @Getter
    @Setter
    public static class Platform {
        /** 平台服务费默认收款人（运营账号建立后设置） */
        private Long serviceUid;
    }
}
