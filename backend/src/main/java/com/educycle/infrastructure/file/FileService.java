package com.educycle.infrastructure.file;

import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.AvatarAccessPort;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.dto.FileUploadResponse;
import com.educycle.infrastructure.web.CurrentUser;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 文件服务（01 §2.1）：上传（魔数校验）、鉴权读取、业务绑定、清理。 */
@Service
public class FileService {

    private static final int HEAD_BYTES = 12;
    private static final Duration UNBOUND_RETENTION = Duration.ofDays(7);

    private final EduCycleProperties props;
    private final FileObjectRepository fileRepository;
    private final FileAttachmentRepository attachmentRepository;
    private final AuditService auditService;
    private final AvatarAccessPort avatarAccessPort;
    private final Map<String, FileAccessRule> accessRules;

    public FileService(EduCycleProperties props, FileObjectRepository fileRepository,
                       FileAttachmentRepository attachmentRepository, AuditService auditService,
                       AvatarAccessPort avatarAccessPort, List<FileAccessRule> rules) {
        this.props = props;
        this.fileRepository = fileRepository;
        this.attachmentRepository = attachmentRepository;
        this.auditService = auditService;
        this.avatarAccessPort = avatarAccessPort;
        this.accessRules = new HashMap<>();
        for (FileAccessRule rule : rules) {
            accessRules.put(rule.businessType(), rule);
        }
    }

    /** 鉴权读取的结果：文件流 + 真实 MIME + 大小。 */
    public record OpenFile(Resource resource, String mimeType, long sizeBytes) {
    }

    /** AI 发布助手读取的结果（10 §2.3）：文件归属与用途校验通过后在内存中取回。 */
    public record AiImage(String mimeType, byte[] bytes) {
    }

    /** 上传文件（登录）：魔数校验真实类型，存储路径服务端生成。 */
    @Transactional
    public FileUploadResponse upload(MultipartFile file, String purposeValue, CurrentUser user) {
        FilePurpose purpose = FilePurpose.from(purposeValue);
        if (purpose == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "不支持的上传用途");
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "文件不能为空");
        }
        long maxBytes = maxBytesOf(purpose);
        if (file.getSize() > maxBytes) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "文件大小超出上限");
        }
        MagicNumberDetector.Detected detected = MagicNumberDetector.detect(readHead(file));
        if (detected == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "文件类型不支持");
        }
        if (!purpose.allowedMimeTypes().contains(detected.mimeType())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "该用途不支持此文件类型");
        }
        String originalName = file.getOriginalFilename();
        if (!MagicNumberDetector.extensionMatches(originalName, detected)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "文件扩展名与真实类型不符");
        }

        YearMonth month = YearMonth.now(ZoneId.of("Asia/Shanghai"));
        String storageKey = month + "/" + user.id() + "/" + UUID.randomUUID() + "." + detected.extension();
        Path target = props.getFile().getDir().resolve(storageKey).normalize();
        Path root = props.getFile().getDir().normalize();
        if (!target.startsWith(root)) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "存储路径异常");
        }
        try {
            Files.createDirectories(target.getParent());
            file.transferTo(target);
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件保存失败，请重试");
        }

        FileObject obj = new FileObject();
        obj.setUploaderId(user.id());
        obj.setPurpose(purpose.name());
        obj.setStorageKey(storageKey);
        obj.setMimeType(detected.mimeType());
        obj.setSizeBytes(file.getSize());
        obj.setVisibility("PRIVATE");
        obj.setRetentionUntil(Instant.now().plus(UNBOUND_RETENTION));
        try {
            return new FileUploadResponse(fileRepository.save(obj).getId(), detected.mimeType(), file.getSize());
        } catch (org.springframework.dao.DataAccessException e) {
            // 入库失败补偿删除磁盘文件，避免孤儿文件
            try {
                Files.deleteIfExists(target);
            } catch (IOException ignored) {
            }
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件保存失败，请重试");
        }
    }

    /** 鉴权读取文件（01 §2.1）；不可见一律 404，不暴露存在性。敏感文件读取记审计。 */
    @Transactional
    public OpenFile open(Long fileId, CurrentUser user) {
        FileObject obj = fileRepository.findById(fileId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "文件不存在"));
        if (!canRead(obj, user)) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        FilePurpose purpose = purposeOf(obj);
        if (purpose != null && purpose.sensitive()) {
            Map<String, Object> details = new HashMap<>();
            details.put("fileId", String.valueOf(obj.getId()));
            details.put("purpose", purpose.name());
            auditService.record(user.id(), AuditActions.FILE_SENSITIVE_VIEW, "file", obj.getId(), null, details);
        }
        Path path = props.getFile().getDir().resolve(obj.getStorageKey()).normalize();
        if (!Files.exists(path)) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        try {
            InputStream in = Files.newInputStream(path);
            return new OpenFile(new InputStreamResource(in), obj.getMimeType(), obj.getSizeBytes());
        } catch (IOException e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件读取失败");
        }
    }

    /**
     * AI 发布助手读图（10 §2.3）：校验文件归属、用途（商品图）与大小后在内存中读取，
     * 不向模型发送本地路径或公开 URL。不可见一律 404，不暴露存在性。
     */
    @Transactional(readOnly = true)
    public AiImage openImageForAi(Long fileId, CurrentUser user) {
        FileObject obj = fileRepository.findById(fileId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "文件不存在"));
        if (!canRead(obj, user)) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
        if (!FilePurpose.ITEM_IMAGE.name().equals(obj.getPurpose())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "发布助手仅支持商品图片文件");
        }
        if (obj.getSizeBytes() > props.getFile().getItemImageMax().toBytes()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "图片大小超出上限");
        }
        Path path = props.getFile().getDir().resolve(obj.getStorageKey()).normalize();
        try {
            return new AiImage(obj.getMimeType(), Files.readAllBytes(path));
        } catch (IOException e) {
            throw new BizException(ErrorCode.NOT_FOUND, "文件不存在");
        }
    }

    /** 业务类型 ↔ 允许的上传用途（01 §2.1）：防止敏感材料用途混用。 */
    private static final Map<String, Set<FilePurpose>> BIND_PURPOSES = Map.of(
            "support_ticket", Set.of(FilePurpose.SUPPORT_IMAGE),
            "item_image", Set.of(FilePurpose.ITEM_IMAGE),
            "verification_proof", Set.of(FilePurpose.VERIFICATION_PROOF),
            "avatar", Set.of(FilePurpose.AVATAR),
            "chat_image", Set.of(FilePurpose.CHAT_IMAGE),
            "handover_photo", Set.of(FilePurpose.HANDOVER_PHOTO),
            "handover_video", Set.of(FilePurpose.HANDOVER_VIDEO),
            "case_evidence", Set.of(FilePurpose.EVIDENCE));

    /**
     * 业务绑定：业务模块在创建业务对象时同事务调用（01 §1 说明）。
     * 校验操作人即上传者、用途与业务类型匹配；幂等：同三元组重复绑定不重复插入。
     */
    @Transactional
    public void bind(Long fileId, String businessType, Long businessId, int sort, long operatorId) {
        FileObject obj = fileRepository.findById(fileId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "文件不存在"));
        if (!java.util.Objects.equals(obj.getUploaderId(), operatorId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "仅可绑定本人上传的文件");
        }
        Set<FilePurpose> allowed = BIND_PURPOSES.get(businessType);
        if (allowed == null || !allowed.contains(purposeOf(obj))) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "文件用途与业务类型不符");
        }
        if (purposeOf(obj) == FilePurpose.SUPPORT_IMAGE) {
            // 同一个截图不能跨工单共享，锁定文件行避免并发绑定绕过检查。
            obj = fileRepository.lockById(fileId).orElseThrow();
            if (attachmentRepository.findByFileId(fileId).stream().anyMatch(a ->
                    !businessType.equals(a.getBusinessType()) || !businessId.equals(a.getBusinessId()))) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "截图已用于其他工单，请重新上传");
            }
        }
        if (!attachmentRepository.existsByFileIdAndBusinessTypeAndBusinessId(fileId, businessType, businessId)) {
            FileAttachment attachment = new FileAttachment();
            attachment.setFile(obj);
            attachment.setBusinessType(businessType);
            attachment.setBusinessId(businessId);
            attachment.setSort(sort);
            attachmentRepository.save(attachment);
        }
        // 绑定后进入业务保留策略：清理任务只处理无绑定的到期文件
        obj.setRetentionUntil(null);
    }

    /** 解绑（如更换头像、重新提交认证）；解绑后若无其他绑定，重新进入清理窗口。 */
    @Transactional
    public void unbind(Long fileId, String businessType, Long businessId) {
        attachmentRepository.deleteByFileIdAndBusinessTypeAndBusinessId(fileId, businessType, businessId);
        releaseIfUnreferenced(fileId);
    }

    /** 解绑后若无其他绑定，重新进入清理窗口。 */
    @Transactional
    public void releaseIfUnreferenced(Long fileId) {
        if (attachmentRepository.countByFileId(fileId) == 0) {
            fileRepository.findById(fileId)
                    .ifPresent(obj -> obj.setRetentionUntil(Instant.now()));
        }
    }

    /** 清理任务专用：单文件独立事务删除到期记录（返回是否删除）。 */
    @Transactional
    public boolean removeExpired(FileObject file) {
        if (attachmentRepository.countByFileId(file.getId()) > 0) {
            return false;
        }
        fileRepository.delete(file);
        return true;
    }

    private boolean canRead(FileObject obj, CurrentUser user) {
        List<FileAttachment> attachments = attachmentRepository.findByFileId(obj.getId());
        if (purposeOf(obj) == FilePurpose.SUPPORT_IMAGE) {
            if (java.util.Objects.equals(obj.getUploaderId(), user.id())) return true;
            if (attachments.isEmpty()) return false;
            if (user.role() == com.educycle.infrastructure.common.Role.ADMIN) return true;
            FileAccessRule rule = accessRules.get("support_ticket");
            return rule != null && rule.canRead(obj.getId(), user.id());
        }
        // 聊天图片：隐藏后连发送者也不可见，须由规则独占判定（04 §2），先于上传者捷径
        for (FileAttachment attachment : attachments) {
            if ("chat_image".equals(attachment.getBusinessType())) {
                FileAccessRule rule = accessRules.get(attachment.getBusinessType());
                return rule != null && rule.canRead(obj.getId(), user.id());
            }
        }
        if (obj.getUploaderId() != null && obj.getUploaderId().equals(user.id())) {
            return true;
        }
        // 头像：上传者当前使用的头像对所有登录用户可见
        Long uploaderId = obj.getUploaderId();
        if (uploaderId != null) {
            Long avatarFileId = avatarAccessPort.currentAvatarFileId(uploaderId);
            if (avatarFileId != null && avatarFileId.equals(obj.getId())) {
                return true;
            }
        }
        // 后台账号：认证审核/案件处理/订单查询等职责
        if (user.isBackend()) {
            return true;
        }
        // 绑定业务的参与者
        for (FileAttachment attachment : attachments) {
            FileAccessRule rule = accessRules.get(attachment.getBusinessType());
            if (rule != null && rule.canRead(obj.getId(), user.id())) {
                return true;
            }
        }
        return false;
    }

    /** 文件上传时声明的用途（落库，参与绑定校验与敏感审计）。 */
    private FilePurpose purposeOf(FileObject obj) {
        return FilePurpose.from(obj.getPurpose());
    }

    private long maxBytesOf(FilePurpose purpose) {
        return switch (purpose) {
            case AVATAR -> 2L * 1024 * 1024;
            case HANDOVER_VIDEO, EVIDENCE -> props.getFile().getVideoMax().toBytes();
            default -> props.getFile().getItemImageMax().toBytes();
        };
    }

    private byte[] readHead(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(HEAD_BYTES);
        } catch (IOException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "文件读取失败");
        }
    }
}
