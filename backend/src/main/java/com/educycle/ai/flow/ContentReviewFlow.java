package com.educycle.ai.flow;

import com.educycle.ai.domain.AiFlowType;
import com.educycle.ai.domain.AiRefType;
import com.educycle.ai.dto.AiFlowOutput;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.demand.domain.RentalDemand;
import com.educycle.demand.repository.RentalDemandRepository;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.messaging.domain.ChatMessage;
import com.educycle.messaging.domain.Conversation;
import com.educycle.messaging.repository.ChatMessageRepository;
import com.educycle.messaging.repository.ConversationRepository;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 4.4 内容审核：明确黑名单先由规则命中处理，模型处理存疑文本；
 * AI 建议（ai_task.output）与人工最终结论分开保存，不自动冻结账号或自动过审。
 */
@Component
public class ContentReviewFlow implements AiFlow {

    /** 站外交易诱导关键词（规则命中，type=OFFSITE）。 */
    static final List<String> OFFSITE_KEYWORDS = List.of(
            "微信", "加V", "加v", "QQ", "vx", "VX", "淘宝", "闲鱼", "拼多多",
            "私下交易", "线下转账", "转账给我", "加我", "私聊");
    /** 违禁/疑似违规关键词（规则命中，type=PROHIBITED）。 */
    static final List<String> PROHIBITED_KEYWORDS = List.of(
            "回收", "贷款", "抵押", "理财", "投资", "刷单", "兼职", "赌博", "抽奖", "免费领", "中奖");

    static final List<String> RISK_TYPES = List.of("PROHIBITED", "OFFSITE", "AD", "OTHER");
    static final List<String> ACTIONS = List.of("PASS", "REVIEW", "HIDE");

    private final ItemRepository itemRepository;
    private final RentalDemandRepository demandRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ConversationRepository conversationRepository;

    public ContentReviewFlow(ItemRepository itemRepository, RentalDemandRepository demandRepository,
                             ChatMessageRepository chatMessageRepository,
                             ConversationRepository conversationRepository) {
        this.itemRepository = itemRepository;
        this.demandRepository = demandRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.conversationRepository = conversationRepository;
    }

    @Override
    public AiFlowType type() {
        return AiFlowType.CONTENT_REVIEW;
    }

    @Override
    public AiFlowContext prepare(CurrentUser user, JsonNode input) {
        String targetType = AiInput.text(input, "targetType", true, 16).toUpperCase(Locale.ROOT);
        long targetId = AiInput.id(input, "targetId", true);
        ResolvedTarget target = resolve(targetType, targetId, user);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("targetType", target.refType().name());
        payload.put("content", target.content());

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("targetType", target.refType().name());
        summary.put("targetId", targetId);
        summary.put("textLength", target.content().length());
        summary.put("text", target.content().length() > 200
                ? target.content().substring(0, 200) : target.content());

        return new AiFlowContext(type().promptKey(), Json.stringify(payload), List.of(),
                type().maxTokens(), target.refType(), targetId, summary);
    }

    record ResolvedTarget(AiRefType refType, String content) {
    }

    private ResolvedTarget resolve(String targetType, long targetId, CurrentUser user) {
        return switch (targetType) {
            case "ITEM" -> {
                Item item = itemRepository.findById(targetId)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
                if (!item.getOwnerId().equals(user.id()) && !user.isBackend()) {
                    throw new BizException(ErrorCode.FORBIDDEN, "仅商品物主可请求内容审核");
                }
                yield new ResolvedTarget(AiRefType.ITEM, itemContent(item));
            }
            case "DEMAND" -> {
                RentalDemand demand = demandRepository.findById(targetId)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "求租需求不存在"));
                if (!demand.getPublisherId().equals(user.id()) && !user.isBackend()) {
                    throw new BizException(ErrorCode.FORBIDDEN, "仅需求发布者可请求内容审核");
                }
                yield new ResolvedTarget(AiRefType.DEMAND, demandContent(demand));
            }
            case "MESSAGE" -> {
                ChatMessage message = chatMessageRepository.findById(targetId)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "聊天消息不存在"));
                Conversation conversation = conversationRepository.findById(message.getConversationId())
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "会话不存在"));
                if (!conversation.isParticipant(user.id()) && !user.isBackend()) {
                    throw new BizException(ErrorCode.FORBIDDEN, "仅会话参与者可请求内容审核");
                }
                if (message.getContentType() != ChatMessage.ContentType.TEXT) {
                    throw new BizException(ErrorCode.VALIDATION_ERROR, "暂不支持图片消息审核");
                }
                yield new ResolvedTarget(AiRefType.MESSAGE,
                        "聊天消息：" + (message.getText() == null ? "" : message.getText()));
            }
            default -> throw new BizException(ErrorCode.VALIDATION_ERROR, "targetType 应为 ITEM/DEMAND/MESSAGE");
        };
    }

    static String itemContent(Item item) {
        StringBuilder sb = new StringBuilder("商品标题：").append(item.getTitle()).append('\n');
        if (item.getDescription() != null && !item.getDescription().isBlank()) {
            sb.append("商品描述：").append(item.getDescription()).append('\n');
        }
        if (item.getFlaws() != null && !item.getFlaws().isBlank()) {
            sb.append("已声明瑕疵：").append(item.getFlaws());
        }
        return sb.toString().trim();
    }

    static String demandContent(RentalDemand demand) {
        StringBuilder sb = new StringBuilder("求租需求标题：").append(demand.getTitle()).append('\n');
        if (demand.getPurpose() != null && !demand.getPurpose().isBlank()) {
            sb.append("求租用途：").append(demand.getPurpose());
        }
        return sb.toString().trim();
    }

    @Override
    public Map<String, Object> validateOutput(ObjectNode root, AiFlowContext ctx) {
        AiFlowOutput.ContentReview out = AiOutput.toValue(root, AiFlowOutput.ContentReview.class);

        Set<String> riskTypes = new LinkedHashSet<>();
        for (String t : AiOutput.stringsOrEmpty(out.riskTypes(), 10, 32)) {
            String normalized = t.toUpperCase(Locale.ROOT);
            if (!RISK_TYPES.contains(normalized)) {
                throw AiOutput.invalid();
            }
            riskTypes.add(normalized);
        }
        List<Map<String, Object>> hits = new ArrayList<>();
        Set<String> hitKeys = new HashSet<>();
        if (out.hits() != null) {
            if (out.hits().size() > 10) {
                throw AiOutput.invalid();
            }
            for (AiFlowOutput.Hit h : out.hits()) {
                String content = AiOutput.trimmed(h.content(), 100, true);
                if (h.type() == null) {
                    throw AiOutput.invalid();
                }
                String type = h.type().trim().toUpperCase(Locale.ROOT);
                if (!riskTypes.contains(type)) {
                    throw AiOutput.invalid();
                }
                if (hitKeys.add(content + "|" + type)) {
                    hits.add(Map.of("content", content, "type", type));
                }
            }
        }
        if (out.suggestedAction() == null) {
            throw AiOutput.invalid();
        }
        String action = out.suggestedAction().trim().toUpperCase(Locale.ROOT);
        if (!ACTIONS.contains(action)) {
            throw AiOutput.invalid();
        }
        double confidence = AiOutput.doubleValue(out.confidence());
        if (confidence < 0 || confidence > 1) {
            throw AiOutput.invalid();
        }

        // 规则命中兜底（10 §4.4）：黑名单命中并入 hits；有规则命中时 AI 不得直接给出 PASS
        Map<String, Object> summary = ctx.inputSummary();
        String content = contentOf(AiRefType.valueOf((String) summary.get("targetType")),
                ((Number) summary.get("targetId")).longValue());
        boolean ruleHit = false;
        for (Map.Entry<String, String> rule : scan(content)) {
            if (hitKeys.add(rule.getValue() + "|" + rule.getKey())) {
                hits.add(Map.of("content", rule.getValue(), "type", rule.getKey()));
                riskTypes.add(rule.getKey());
            }
            ruleHit = true;
        }
        if (ruleHit && "PASS".equals(action)) {
            action = "REVIEW";
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("riskTypes", List.copyOf(riskTypes));
        result.put("hits", hits);
        result.put("suggestedAction", action);
        result.put("confidence", Math.round(confidence * 100) / 100.0);
        return result;
    }

    /** 重新解析目标文本（输出校验阶段；归属已在创建时校验）。 */
    private String contentOf(AiRefType refType, long targetId) {
        return switch (refType) {
            case ITEM -> itemRepository.findById(targetId).map(ContentReviewFlow::itemContent).orElse("");
            case DEMAND -> demandRepository.findById(targetId).map(ContentReviewFlow::demandContent).orElse("");
            case MESSAGE -> chatMessageRepository.findById(targetId)
                    .map(m -> m.getText() == null ? "" : m.getText())
                    .orElse("");
            default -> "";
        };
    }

    /** 黑名单扫描：返回 类型 → 命中词。 */
    static List<Map.Entry<String, String>> scan(String content) {
        List<Map.Entry<String, String>> hits = new ArrayList<>();
        for (String keyword : OFFSITE_KEYWORDS) {
            if (content.contains(keyword)) {
                hits.add(Map.entry("OFFSITE", keyword));
            }
        }
        for (String keyword : PROHIBITED_KEYWORDS) {
            if (content.contains(keyword)) {
                hits.add(Map.entry("PROHIBITED", keyword));
            }
        }
        return hits;
    }
}
