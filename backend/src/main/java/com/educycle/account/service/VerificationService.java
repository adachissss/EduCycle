package com.educycle.account.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.domain.CampusVerification;
import com.educycle.account.dto.MeResponse;
import com.educycle.account.dto.VerificationMeResponse;
import com.educycle.account.dto.VerificationSubmitRequest;
import com.educycle.account.dto.VerificationSubmitResponse;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.account.repository.CampusVerificationRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.UserNotifier;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileObject;
import com.educycle.infrastructure.file.FileObjectRepository;
import com.educycle.infrastructure.file.FileService;
import com.educycle.infrastructure.ratelimit.RateLimitScenario;
import com.educycle.infrastructure.ratelimit.RateLimiter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** 校园认证：学生提交 + 后台审核（02 §2.3/§2.4）。 */
@Service
public class VerificationService {

    private final AppUserRepository userRepository;
    private final CampusVerificationRepository verificationRepository;
    private final FileObjectRepository fileRepository;
    private final FileService fileService;
    private final AuditService auditService;
    private final UserNotifier notifier;
    private final RateLimiter rateLimiter;
    private final EduCycleProperties props;

    public VerificationService(AppUserRepository userRepository,
                               CampusVerificationRepository verificationRepository,
                               FileObjectRepository fileRepository, FileService fileService,
                               AuditService auditService, UserNotifier notifier,
                               RateLimiter rateLimiter, EduCycleProperties props) {
        this.userRepository = userRepository;
        this.verificationRepository = verificationRepository;
        this.fileRepository = fileRepository;
        this.fileService = fileService;
        this.auditService = auditService;
        this.notifier = notifier;
        this.rateLimiter = rateLimiter;
        this.props = props;
    }

    /** 学生提交认证：每用户一条记录；VERIFIED/PENDING 再提交 CONFLICT；限流 3 次/天。 */
    @Transactional
    public VerificationSubmitResponse submit(Long userId, VerificationSubmitRequest request) {
        rateLimiter.check(RateLimitScenario.VERIFICATION_SUBMIT, String.valueOf(userId));
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        if (user.getAuthStatus() == AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.CONFLICT, "已通过认证，无需重复提交");
        }
        CampusVerification existing = verificationRepository.findByUserId(userId).orElse(null);
        if (existing != null && existing.getStatus() == CampusVerification.Status.PENDING) {
            throw new BizException(ErrorCode.CONFLICT, "认证审核中，请勿重复提交");
        }
        FileObject proof = fileRepository.findById(request.proofFileId())
                .orElseThrow(() -> new BizException(ErrorCode.VALIDATION_ERROR, "证明材料文件不存在"));
        if (!java.util.Objects.equals(proof.getUploaderId(), userId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "证明材料必须是本人上传的文件");
        }
        if (!com.educycle.infrastructure.file.FilePurpose.VERIFICATION_PROOF.name().equals(proof.getPurpose())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "证明材料必须为 verification_proof 用途上传");
        }

        // 先记录旧证明图：record 与 existing 是同一对象，setProofFileId 后旧值即丢失
        Long oldProofFileId = existing == null ? null : existing.getProofFileId();
        CampusVerification record = existing != null ? existing : new CampusVerification();
        if (record.getId() == null) {
            record.setUserId(userId);
        }
        record.setSchool(props.getSchoolName());
        record.setFullName(request.fullName().trim());
        record.setStudentNo(request.studentNo().trim());
        record.setProofFileId(request.proofFileId());
        record.setStatus(CampusVerification.Status.PENDING);
        record.setReason(null);
        record.setSubmittedAt(Instant.now());
        record.setReviewedBy(null);
        record.setReviewedAt(null);
        verificationRepository.saveAndFlush(record);
        // 换证明图时旧图解绑（若无其他绑定进入待清理）；同图重提幂等
        if (oldProofFileId != null && !oldProofFileId.equals(record.getProofFileId())) {
            fileService.unbind(oldProofFileId, "verification_proof", record.getId());
        }
        fileService.bind(request.proofFileId(), "verification_proof", record.getId(), 0, record.getUserId());
        return new VerificationSubmitResponse(record.getId(), record.getStatus().name(), record.getSubmittedAt());
    }

    /** GET /verifications/me。 */
    @Transactional(readOnly = true)
    public VerificationMeResponse me(Long userId) {
        return verificationRepository.findByUserId(userId)
                .map(this::toMeResponse)
                .orElseGet(VerificationMeResponse::unsubmitted);
    }

    /** /me 内嵌的认证视图（status 面向用户，用 AuthStatus 语义：APPROVED→VERIFIED）。 */
    public MeResponse.VerificationView meView(AppUser user) {
        return verificationRepository.findByUserId(user.getId())
                .map(v -> new MeResponse.VerificationView(authStatusOf(v.getStatus()), v.getReason(),
                        v.getSubmittedAt(), v.getReviewedAt()))
                .orElseGet(() -> new MeResponse.VerificationView("UNVERIFIED", null, null, null));
    }

    /** 后台通过：同事务更新记录 + app_user.authStatus + 通知 + 审计。 */
    @Transactional
    public void approve(Long verificationId, Long adminId) {
        CampusVerification record = get(verificationId);
        if (record.getStatus() != CampusVerification.Status.PENDING) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "该认证记录已处理");
        }
        record.setStatus(CampusVerification.Status.APPROVED);
        record.setReviewedBy(adminId);
        record.setReviewedAt(Instant.now());
        record.setReason(null);
        try {
            // 立即 flush：(school, student_no) APPROVED 唯一索引冲突在此显现
            verificationRepository.saveAndFlush(record);
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.CONFLICT, "该学号已被其他账号认证");
        }

        AppUser user = userRepository.findById(record.getUserId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        user.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(user);

        notifier.notify(new com.educycle.infrastructure.common.NotificationEvent(user.getId(), "VERIFICATION_APPROVED",
                "VERIFICATION_APPROVED:" + verificationId + ":" + record.getReviewedAt(),
                "校园认证已通过", "你的校园身份认证已通过，现在可以发布商品、下单与咨询。",
                "VERIFICATION", verificationId));
        auditService.record(adminId, AuditActions.VERIFICATION_APPROVE, "campus_verification", verificationId);
    }

    /** 后台驳回：reason 必填。 */
    @Transactional
    public void reject(Long verificationId, String reason, Long adminId) {
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "驳回原因必填");
        }
        CampusVerification record = get(verificationId);
        if (record.getStatus() != CampusVerification.Status.PENDING) {
            throw new BizException(ErrorCode.ORDER_STATE_CONFLICT, "该认证记录已处理");
        }
        record.setStatus(CampusVerification.Status.REJECTED);
        record.setReason(reason.trim());
        record.setReviewedBy(adminId);
        record.setReviewedAt(Instant.now());
        verificationRepository.save(record);

        AppUser user = userRepository.findById(record.getUserId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        user.setAuthStatus(AuthStatus.REJECTED);
        userRepository.save(user);

        notifier.notify(new com.educycle.infrastructure.common.NotificationEvent(user.getId(), "VERIFICATION_REJECTED",
                "VERIFICATION_REJECTED:" + verificationId + ":" + record.getReviewedAt(),
                "校园认证未通过", "原因：" + reason.trim(), "VERIFICATION", verificationId));
        auditService.record(adminId, AuditActions.VERIFICATION_REJECT, "campus_verification", verificationId,
                reason, null);
    }

    private CampusVerification get(Long id) {
        return verificationRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "认证记录不存在"));
    }

    private VerificationMeResponse toMeResponse(CampusVerification v) {
        return new VerificationMeResponse(authStatusOf(v.getStatus()), v.getFullName(), maskStudentNo(v.getStudentNo()),
                v.getReason(), v.getSubmittedAt(), v.getReviewedAt(), v.getProofFileId());
    }

    /** 认证记录状态 → 用户认证状态（02 §2.3：面向用户一律 AuthStatus 语义）。 */
    public static String authStatusOf(CampusVerification.Status status) {
        return switch (status) {
            case PENDING -> "PENDING";
            case APPROVED -> "VERIFIED";
            case REJECTED -> "REJECTED";
        };
    }

    /** 学号脱敏：保留前 4 位与后 2 位，中间以 * 代替；短号保留首尾、过短全遮掩（02 §2.3）。 */
    public static String maskStudentNo(String studentNo) {
        if (studentNo == null) {
            return null;
        }
        int n = studentNo.length();
        if (n <= 2) {
            return "*".repeat(n);
        }
        if (n <= 6) {
            return studentNo.charAt(0) + "*".repeat(n - 2) + studentNo.charAt(n - 1);
        }
        return studentNo.substring(0, 4) + "*".repeat(n - 6) + studentNo.substring(n - 2);
    }
}
