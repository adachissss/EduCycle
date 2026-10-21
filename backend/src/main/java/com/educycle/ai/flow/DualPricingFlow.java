package com.educycle.ai.flow;

import com.educycle.ai.domain.AiFlowType;
import com.educycle.ai.domain.AiRefType;
import com.educycle.ai.dto.AiFlowOutput;
import com.educycle.catalog.domain.Category;
import com.educycle.catalog.domain.ConditionGrade;
import com.educycle.catalog.domain.Item;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.catalog.repository.ItemRepository;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.CurrentUser;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 4.2 双轨定价：站内样本（同品类审核通过商品 ≤20 条）+ 品类参考价 → 出售/日租参考区间（分）。
 * 样本不足时提示并参考品类 reference_price；展示「参考建议」，用户定最终价格。
 */
@Component
public class DualPricingFlow implements AiFlow {

    static final int SAMPLE_LIMIT = 20;

    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;

    public DualPricingFlow(ItemRepository itemRepository, CategoryRepository categoryRepository) {
        this.itemRepository = itemRepository;
        this.categoryRepository = categoryRepository;
    }

    @Override
    public AiFlowType type() {
        return AiFlowType.DUAL_PRICING;
    }

    @Override
    public AiFlowContext prepare(CurrentUser user, JsonNode input) {
        long itemId = AiInput.id(input, "itemId", false);
        long categoryId = AiInput.id(input, "categoryId", false);
        boolean byItem = itemId > 0;
        boolean byCategory = categoryId > 0;
        if (byItem == byCategory) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "itemId 或 categoryId 必须指定其一");
        }

        Item item = null;
        long catId;
        if (byItem) {
            item = itemRepository.findById(itemId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "商品不存在"));
            if (!item.getOwnerId().equals(user.id()) && !user.isBackend()) {
                throw new BizException(ErrorCode.FORBIDDEN, "仅商品物主可请求双轨定价");
            }
            catId = item.getCategoryId();
        } else {
            catId = categoryId;
        }
        Category category = categoryRepository.findById(catId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "品类不存在"));

        Map<String, String> attrs;
        String conditionGrade;
        String title;
        if (byItem) {
            attrs = stringAttrs(item.getAttrs());
            conditionGrade = item.getConditionGrade().name();
            title = item.getTitle();
        } else {
            attrs = AiInput.stringMap(input, "attrs", 20);
            validateAttrsAgainstSchema(category, attrs);
            String grade = AiInput.text(input, "conditionGrade", false, 16);
            conditionGrade = grade == null ? null : AiOutput.enumValue(grade, ConditionGrade.class).name();
            title = AiInput.text(input, "title", false, 80);
        }

        List<Item> samples = itemRepository.pricingSamples(catId, byItem ? itemId : null,
                PageRequest.of(0, SAMPLE_LIMIT));
        List<Map<String, Object>> sampleRows = new ArrayList<>();
        for (Item sample : samples) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("title", sample.getTitle());
            row.put("conditionGrade", sample.getConditionGrade().name());
            row.put("attrs", stringAttrs(sample.getAttrs()));
            row.put("salePriceCents", sample.getForSale() ? sample.getSalePriceCents() : null);
            row.put("dailyRentCents", sample.getForRent() ? sample.getDailyRentCents() : null);
            sampleRows.add(row);
        }

        Map<String, Object> itemInfo = new LinkedHashMap<>();
        if (title != null) {
            itemInfo.put("title", title);
        }
        if (conditionGrade != null) {
            itemInfo.put("conditionGrade", conditionGrade);
        }
        itemInfo.put("attrs", attrs);
        if (byItem) {
            itemInfo.put("forSale", item.getForSale());
            itemInfo.put("forRent", item.getForRent());
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("category", Map.of("code", category.getCode(), "name", category.getName()));
        payload.put("item", itemInfo);
        payload.put("samples", sampleRows);
        payload.put("sampleCount", sampleRows.size());
        if (category.getReferencePrice() != null && !category.getReferencePrice().isEmpty()) {
            payload.put("referencePrice", category.getReferencePrice());
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        if (byItem) {
            summary.put("itemId", itemId);
        } else {
            summary.put("categoryId", catId);
        }
        summary.put("sampleCount", sampleRows.size());

        AiRefType refType = byItem ? AiRefType.ITEM : AiRefType.CATEGORY;
        Long refId = byItem ? itemId : catId;
        return new AiFlowContext(type().promptKey(), Json.stringify(payload), List.of(),
                type().maxTokens(), refType, refId, summary);
    }

    @Override
    public Map<String, Object> validateOutput(ObjectNode root, AiFlowContext ctx) {
        AiFlowOutput.DualPricing out = AiOutput.toValue(root, AiFlowOutput.DualPricing.class);
        long[] sale = AiOutput.priceRange(out.saleRange());
        long[] rent = AiOutput.priceRange(out.dailyRentRange());
        String basis = AiOutput.trimmed(out.basis(), 300, true);
        int provided = ((Number) ctx.inputSummary().get("sampleCount")).intValue();
        if (AiOutput.intValue(out.sampleCount()) != provided) {
            throw AiOutput.invalid();
        }
        List<String> caveats = AiOutput.stringsOrEmpty(out.caveats(), 5, 200);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("saleRange", List.of(sale[0], sale[1]));
        result.put("dailyRentRange", List.of(rent[0], rent[1]));
        result.put("basis", basis);
        result.put("sampleCount", out.sampleCount());
        result.put("caveats", caveats);
        return result;
    }

    /** 品类属性定义校验（03 约定）：key 必须属于品类属性，select 取值须合法。 */
    private static void validateAttrsAgainstSchema(Category category, Map<String, String> attrs) {
        Map<String, Map<String, Object>> byKey = new LinkedHashMap<>();
        for (Map<String, Object> def : category.getAttributeSchema()) {
            byKey.put(String.valueOf(def.get("key")), def);
        }
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            Map<String, Object> def = byKey.get(e.getKey());
            if (def == null) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "品类未定义属性：" + e.getKey());
            }
            if (e.getValue() == null || e.getValue().isBlank() || "select".equals(String.valueOf(def.get("type")))) {
                if ("select".equals(String.valueOf(def.get("type"))) && e.getValue() != null && !e.getValue().isBlank()) {
                    Object options = def.get("options");
                    boolean ok = options instanceof List<?> list
                            && list.stream().anyMatch(o -> String.valueOf(o).equals(e.getValue()));
                    if (!ok) {
                        throw new BizException(ErrorCode.VALIDATION_ERROR,
                                "属性「" + def.get("label") + "」取值无效");
                    }
                }
            }
        }
    }

    private static Map<String, String> stringAttrs(Map<String, ?> attrs) {
        Map<String, String> result = new LinkedHashMap<>();
        if (attrs == null) {
            return result;
        }
        for (Map.Entry<String, ?> e : attrs.entrySet()) {
            if (e.getValue() != null) {
                result.put(e.getKey(), String.valueOf(e.getValue()));
            }
        }
        return result;
    }
}
