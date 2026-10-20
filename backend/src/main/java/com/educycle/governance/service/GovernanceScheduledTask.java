package com.educycle.governance.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 治理定时任务（01 §4）：sanction-expire 1min / appeal-reminder 1h，单实例，单轮失败不阻塞。 */
@Component
public class GovernanceScheduledTask {

    private static final Logger log = LoggerFactory.getLogger(GovernanceScheduledTask.class);

    private final SanctionService sanctionService;
    private final AppealService appealService;

    public GovernanceScheduledTask(SanctionService sanctionService, AppealService appealService) {
        this.sanctionService = sanctionService;
        this.appealService = appealService;
    }

    /** 到期处罚置 EXPIRED 并重算账号状态。 */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void expireSanctions() {
        try {
            int n = sanctionService.expireNow();
            if (n > 0) {
                log.info("sanction-expire: {} 条处罚到期", n);
            }
        } catch (Exception ex) {
            log.warn("sanction-expire 本轮失败", ex);
        }
    }

    /** 申诉截止 24h 内未提交 → 提醒（通知按事件键去重）。 */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    public void appealDeadlineReminder() {
        try {
            int n = appealService.remindDeadlines();
            if (n > 0) {
                log.info("appeal-reminder: 提醒 {} 条", n);
            }
        } catch (Exception ex) {
            log.warn("appeal-reminder 本轮失败", ex);
        }
    }
}
