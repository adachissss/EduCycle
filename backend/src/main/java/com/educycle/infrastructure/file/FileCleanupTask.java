package com.educycle.infrastructure.file;

import com.educycle.infrastructure.config.EduCycleProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/**
 * 文件清理任务（01 §4）：每日 03:00（上海时区）删除到期且未被业务引用的文件。
 * 每个文件独立事务：先删记录并提交，再删磁盘文件；单个失败不阻塞其他文件。
 */
@Component
public class FileCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(FileCleanupTask.class);

    private final EduCycleProperties props;
    private final FileObjectRepository fileRepository;
    private final FileService fileService;

    public FileCleanupTask(EduCycleProperties props, FileObjectRepository fileRepository,
                           FileService fileService) {
        this.props = props;
        this.fileRepository = fileRepository;
        this.fileService = fileService;
    }

    @Scheduled(cron = "0 0 3 * * *")
    public void cleanup() {
        List<FileObject> due = fileRepository.findExpiredUnreferenced(Instant.now());
        if (due.isEmpty()) {
            return;
        }
        int removed = 0;
        for (FileObject file : due) {
            try {
                if (fileService.removeExpired(file)) {
                    Path path = props.getFile().getDir().resolve(file.getStorageKey()).normalize();
                    Files.deleteIfExists(path);
                    removed++;
                }
            } catch (Exception e) {
                log.warn("文件清理失败 fileId={} storageKey={}", file.getId(), file.getStorageKey(), e);
            }
        }
        log.info("文件清理完成：到期 {} 个，删除 {} 个", due.size(), removed);
    }
}
