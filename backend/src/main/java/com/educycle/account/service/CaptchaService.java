package com.educycle.account.service;

import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 4 位数字图片验证码（08 §8）：本地生成 PNG，短期内存缓存，校验后一次性消费；
 * 答案仅保存在服务端（SecureRandom 生成），不出现在 JSON/日志。
 */
@Service
public class CaptchaService {

    public enum Scene { REGISTER, LOGIN }

    public record Generated(String captchaId, String imageDataUrl, Instant expiresAt) {
    }

    private record Entry(String answer, Scene scene, String username, Instant createdAt) {
    }

    private final EduCycleProperties props;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Entry> store = new ConcurrentHashMap<>();

    public CaptchaService(EduCycleProperties props) {
        this.props = props;
    }

    /** 生成验证码：scene 为 LOGIN 时绑定用户名（username 必填语义由调用方保证）。 */
    public Generated generate(Scene scene, String username) {
        evictExpired();
        String answer = String.valueOf(1000 + random.nextInt(9000));
        String id = UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();
        store.put(id, new Entry(answer, scene, username, now));
        return new Generated(id, "data:image/png;base64," + Base64.getEncoder().encodeToString(renderPng(answer)),
                now.plus(props.getCaptcha().getTtl()));
    }

    /** 校验并原子消费；缺失 CAPTCHA_REQUIRED，过期/已用 CAPTCHA_EXPIRED，场景不符或答案错误 CAPTCHA_INVALID。 */
    public void consume(String captchaId, String answer, Scene scene, String username) {
        if (captchaId == null || captchaId.isBlank() || answer == null || answer.isBlank()) {
            throw new BizException(ErrorCode.CAPTCHA_REQUIRED, "请输入验证码");
        }
        Entry entry = store.remove(captchaId);
        if (entry == null || Instant.now().isAfter(entry.createdAt().plus(props.getCaptcha().getTtl()))) {
            throw new BizException(ErrorCode.CAPTCHA_EXPIRED, "验证码已失效，请换一张");
        }
        if (entry.scene() != scene || !Objects.equals(entry.username(), username)) {
            throw new BizException(ErrorCode.CAPTCHA_INVALID, "验证码无效，请换一张");
        }
        if (!entry.answer().equals(answer.trim())) {
            throw new BizException(ErrorCode.CAPTCHA_INVALID, "验证码错误，请重新输入");
        }
    }

    private void evictExpired() {
        Instant now = Instant.now();
        store.entrySet().removeIf(e -> now.isAfter(e.getValue().createdAt().plus(props.getCaptcha().getTtl())));
    }

    /** JDK 图像能力渲染 120x44 PNG：底色 + 干扰线 + 噪点 + 带随机旋转的 4 位数字。 */
    private byte[] renderPng(String answer) {
        final int w = 120;
        final int h = 44;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(245, 247, 250));
            g.fillRect(0, 0, w, h);
            for (int i = 0; i < 5; i++) {
                g.setColor(new Color(150 + random.nextInt(80), 160 + random.nextInt(70), 170 + random.nextInt(60)));
                g.setStroke(new BasicStroke(1f));
                g.drawLine(random.nextInt(w), random.nextInt(h), random.nextInt(w), random.nextInt(h));
            }
            for (int i = 0; i < 40; i++) {
                g.setColor(new Color(random.nextInt(180), random.nextInt(180), random.nextInt(180)));
                g.fillRect(random.nextInt(w), random.nextInt(h), 1, 1);
            }
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 26));
            for (int i = 0; i < answer.length(); i++) {
                g.setColor(new Color(30 + random.nextInt(80), 40 + random.nextInt(80), 90 + random.nextInt(120)));
                int x = 12 + i * 26 + random.nextInt(5);
                int y = 30 + random.nextInt(8);
                double angle = (random.nextDouble() - 0.5) * 0.5;
                g.rotate(angle, x, y);
                g.drawString(String.valueOf(answer.charAt(i)), x, y);
                g.rotate(-angle, x, y);
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(img, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException("验证码图片渲染失败", e);
        }
        return out.toByteArray();
    }
}
