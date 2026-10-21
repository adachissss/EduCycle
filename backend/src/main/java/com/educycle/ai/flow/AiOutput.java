package com.educycle.ai.flow;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 流程级输出校验工具（10 §2.4）：枚举、文本长度、金额区间、候选边界。
 * 任何字段缺失、类型错误、越界都抛 AI_INVALID_OUTPUT。
 */
final class AiOutput {

    /** 金额上限：100 万元（分），防止模型输出异常金额。 */
    static final long PRICE_CAP_CENTS = 100_000_000L;
    static final JsonMapper MAPPER = JsonMapper.builder().build();

    private AiOutput() {
    }

    static BizException invalid() {
        return new BizException(ErrorCode.AI_INVALID_OUTPUT, "AI 结果无效，请重试");
    }

    /** 模型 JSON 对象 → 流程输出记录；结构不匹配即无效。 */
    static <T> T toValue(ObjectNode root, Class<T> type) {
        try {
            return MAPPER.convertValue(root, type);
        } catch (RuntimeException e) {
            throw invalid();
        }
    }

    static String trimmed(String value, int maxLen, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw invalid();
            }
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLen) {
            throw invalid();
        }
        return trimmed;
    }

    static List<String> strings(List<String> values, int maxCount, int maxLen) {
        if (values == null || values.size() > maxCount) {
            throw invalid();
        }
        List<String> result = new ArrayList<>();
        for (String v : values) {
            if (v == null || v.isBlank() || v.trim().length() > maxLen) {
                throw invalid();
            }
            result.add(v.trim());
        }
        return result;
    }

    static List<String> stringsOrEmpty(List<String> values, int maxCount, int maxLen) {
        if (values == null) {
            return List.of();
        }
        return strings(values, maxCount, maxLen);
    }

    static long[] priceRange(List<Long> range) {
        if (range == null || range.size() != 2) {
            throw invalid();
        }
        long min = range.get(0);
        long max = range.get(1);
        if (min < 0 || min > max || max > PRICE_CAP_CENTS) {
            throw invalid();
        }
        return new long[]{min, max};
    }

    static <E extends Enum<E>> E enumValue(String value, Class<E> type) {
        if (value == null) {
            throw invalid();
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    static int intValue(Integer value) {
        if (value == null) {
            throw invalid();
        }
        return value;
    }

    static double doubleValue(Double value) {
        if (value == null) {
            throw invalid();
        }
        return value;
    }
}
