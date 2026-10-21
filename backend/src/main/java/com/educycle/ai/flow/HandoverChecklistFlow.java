package com.educycle.ai.flow;

import com.educycle.ai.domain.AiFlowType;
import com.educycle.ai.domain.AiRefType;
import com.educycle.ai.dto.AiFlowOutput;
import com.educycle.catalog.domain.Category;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.CurrentUser;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 4.5 交接清单：品类 handover_template 基础项不可被模型删掉；
 * 输出仅追加建议项与拍摄角度建议；无 AI 结果时 05 模板接口只返回固定模板。
 */
@Component
public class HandoverChecklistFlow implements AiFlow {

    static final List<String> KINDS = List.of("SALE", "RENT_OUT", "RETURN");

    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;

    public HandoverChecklistFlow(ItemRepository itemRepository, CategoryRepository categoryRepository) {
        this.itemRepository = itemRepository;
        this.categoryRepository = categoryRepository;
    }

    @Override
    public AiFlowType type() {
        return AiFlowType.HANDOVER_CHECKLIST;
    }

    @Override
    public AiFlowContext prepare(CurrentUser user, JsonNode input) {
        long itemId = AiInput.id(input, "itemId", true);
        String kind = AiInput.text(input, "handoverKind", true, 16).toUpperCase(Locale.ROOT);
        if (!KINDS.contains(kind)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "handoverKind 应为 SALE/RENT_OUT/RETURN");
        }
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
        if (!item.getOwnerId().equals(user.id()) && !user.isBackend()) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅商品物主可请求交接清单");
        }
        Category category = categoryRepository.findById(item.getCategoryId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));

        Map<String, Object> itemInfo = new LinkedHashMap<>();
        itemInfo.put("title", item.getTitle());
        itemInfo.put("conditionGrade", item.getConditionGrade().name());
        itemInfo.put("flaws", item.getFlaws() == null ? "" : item.getFlaws());
        itemInfo.put("accessories", item.getAccessories());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("item", itemInfo);
        payload.put("baseItems", category.getHandoverTemplate());
        payload.put("handoverKind", kind);
        payload.put("handoverKindLabel", kindLabel(kind));

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("itemId", itemId);
        summary.put("handoverKind", kind);

        return new AiFlowContext(type().promptKey(), Json.stringify(payload), List.of(),
                type().maxTokens(), AiRefType.ITEM, itemId, summary);
    }

    @Override
    public Map<String, Object> validateOutput(ObjectNode root, AiFlowContext ctx) {
        AiFlowOutput.HandoverChecklist out = AiOutput.toValue(root, AiFlowOutput.HandoverChecklist.class);
        long itemId = ((Number) ctx.inputSummary().get("itemId")).longValue();
        Set<String> baseItems = baseItemsOf(itemId);

        List<String> extra = AiOutput.stringsOrEmpty(out.extraItems(), 10, 100).stream()
                .filter(s -> !baseItems.contains(s))
                .distinct()
                .toList();
        List<String> hints = AiOutput.stringsOrEmpty(out.shootHints(), 10, 100).stream()
                .distinct()
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("extraItems", extra);
        result.put("shootHints", hints);
        return result;
    }

    private Set<String> baseItemsOf(long itemId) {
        Set<String> base = new LinkedHashSet<>();
        itemRepository.findById(itemId)
                .flatMap(i -> categoryRepository.findById(i.getCategoryId()))
                .map(Category::getHandoverTemplate)
                .ifPresent(template -> template.stream()
                        .filter(t -> t != null && !t.isBlank())
                        .map(String::trim)
                        .forEach(base::add));
        return base;
    }

    private static String kindLabel(String kind) {
        return switch (kind) {
            case "SALE" -> "出售交接";
            case "RENT_OUT" -> "租出交接";
            case "RETURN" -> "归还交接";
            default -> kind;
        };
    }
}
