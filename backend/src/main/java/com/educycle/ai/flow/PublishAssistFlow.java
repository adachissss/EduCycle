package com.educycle.ai.flow;

import com.educycle.ai.domain.AiFlowType;
import com.educycle.ai.domain.AiRefType;
import com.educycle.ai.dto.AiFlowOutput;
import com.educycle.catalog.domain.Category;
import com.educycle.catalog.domain.ConditionGrade;
import com.educycle.catalog.repository.CategoryRepository;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FilePurpose;
import com.educycle.infrastructure.file.FileService;
import com.educycle.infrastructure.web.CurrentUser;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 4.1 发布助手：图片（≤3 张，归属与用途校验）+ 品类提示 + 补充说明 → 发布草稿。
 * 输出为草稿，用户核实后自行发布；图片不能判断的内容标为未知。
 */
@Component
public class PublishAssistFlow implements AiFlow {

    private final FileService fileService;
    private final CategoryRepository categoryRepository;
    private final EduCycleProperties props;

    public PublishAssistFlow(FileService fileService, CategoryRepository categoryRepository,
                             EduCycleProperties props) {
        this.fileService = fileService;
        this.categoryRepository = categoryRepository;
        this.props = props;
    }

    @Override
    public AiFlowType type() {
        return AiFlowType.PUBLISH_ASSIST;
    }

    @Override
    public AiFlowContext prepare(CurrentUser user, JsonNode input) {
        List<Long> imageFileIds = AiInput.idList(input, "imageFileIds", 3);
        String categoryHint = AiInput.text(input, "categoryHint", false, 32);
        String supplement = AiInput.text(input, "supplement", false, 500);

        List<String> dataUrls = new java.util.ArrayList<>();
        for (Long fileId : imageFileIds) {
            FileService.AiImage image = fileService.openImageForAi(fileId, user);
            if (!FilePurpose.ITEM_IMAGE.allowedMimeTypes().contains(image.mimeType())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "发布助手仅支持图片文件");
            }
            dataUrls.add("data:" + image.mimeType() + ";base64,"
                    + Base64.getEncoder().encodeToString(image.bytes()));
        }

        String hintCode = null;
        if (categoryHint != null) {
            Category hint = categoryRepository.findByCode(categoryHint.toUpperCase(Locale.ROOT))
                    .orElseThrow(() -> new BizException(ErrorCode.VALIDATION_ERROR, "品类提示不存在"));
            hintCode = hint.getCode();
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("categories", categoryRepository.findAllByOrderBySortAsc().stream()
                .map(c -> Map.of("code", c.getCode(), "name", c.getName()))
                .toList());
        if (hintCode != null) {
            payload.put("categoryHint", hintCode);
        }
        if (supplement != null) {
            payload.put("supplement", supplement);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("imageFileIds", imageFileIds);
        if (hintCode != null) {
            summary.put("categoryHint", hintCode);
        }
        if (supplement != null) {
            summary.put("supplement", supplement.length() > 200 ? supplement.substring(0, 200) : supplement);
        }

        return new AiFlowContext(type().promptKey(), Json.stringify(payload), dataUrls,
                type().maxTokens(), null, null, summary);
    }

    @Override
    public Map<String, Object> validateOutput(ObjectNode root, AiFlowContext ctx) {
        AiFlowOutput.PublishAssist out = AiOutput.toValue(root, AiFlowOutput.PublishAssist.class);
        String title = AiOutput.trimmed(out.title(), 80, true);
        String description = AiOutput.trimmed(out.description(), 2000, true);
        if (out.categoryCode() == null) {
            throw AiOutput.invalid();
        }
        Category category = categoryRepository.findByCode(out.categoryCode().trim().toUpperCase(Locale.ROOT))
                .orElseThrow(AiOutput::invalid);
        ConditionGrade grade = AiOutput.enumValue(out.conditionGrade(), ConditionGrade.class);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("title", title);
        result.put("description", description);
        result.put("categoryCode", category.getCode());
        result.put("conditionGrade", grade.name());
        result.put("conditionClues", AiOutput.stringsOrEmpty(out.conditionClues(), 10, 100));
        result.put("unknownFields", AiOutput.stringsOrEmpty(out.unknownFields(), 10, 100));
        result.put("questions", AiOutput.stringsOrEmpty(out.questions(), 10, 100));
        return result;
    }
}
