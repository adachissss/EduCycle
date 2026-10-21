package com.educycle.ai.flow;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** AI 任务输入解析（10 §4）：统一校验错误码 VALIDATION_ERROR。 */
final class AiInput {

    private AiInput() {
    }

    static String text(JsonNode input, String field, boolean required, int maxLen) {
        JsonNode node = input.get(field);
        if (node == null || node.isNull()) {
            if (required) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 不能为空");
            }
            return null;
        }
        if (!node.isTextual()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 必须是字符串");
        }
        String value = node.asText().trim();
        if (value.isEmpty()) {
            if (required) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 不能为空");
            }
            return null;
        }
        if (value.length() > maxLen) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 不能超过 " + maxLen + " 字");
        }
        return value;
    }

    /** 返回 -1 表示未提供。接受整数或数字字符串（前端 ID 统一序列化为字符串）。 */
    static long id(JsonNode input, String field, boolean required) {
        JsonNode node = input.get(field);
        if (node == null || node.isNull()) {
            if (required) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 不能为空");
            }
            return -1L;
        }
        long value = parseId(node, field);
        if (value <= 0) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 无效");
        }
        return value;
    }

    static Long parseId(JsonNode node, String field) {
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isTextual()) {
            try {
                return Long.parseLong(node.asText().trim());
            } catch (NumberFormatException e) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 必须是整数 ID");
            }
        }
        throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 必须是整数 ID");
    }

    static List<Long> idList(JsonNode input, String field, int maxCount) {
        JsonNode node = input.get(field);
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray() || node.size() > maxCount) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 最多 " + maxCount + " 项");
        }
        Set<Long> seen = new LinkedHashSet<>();
        for (JsonNode n : node) {
            long value;
            try {
                value = parseId(n, field);
            } catch (BizException e) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 必须是整数 ID 列表");
            }
            if (value <= 0) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 必须是整数 ID 列表");
            }
            if (!seen.add(value)) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 存在重复 ID");
            }
        }
        return List.copyOf(seen);
    }

    static Map<String, String> stringMap(JsonNode input, String field, int maxCount) {
        JsonNode node = input.get(field);
        if (node == null || node.isNull()) {
            return Map.of();
        }
        if (!node.isObject() || node.size() > maxCount) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 必须是键值对象");
        }
        Map<String, String> result = new LinkedHashMap<>();
        node.properties().forEach(e -> {
            if (!e.getValue().isTextual()) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "属性 " + e.getKey() + " 的取值必须是字符串");
            }
            result.put(e.getKey(), e.getValue().asText());
        });
        return result;
    }

    static <E extends Enum<E>> E enumValue(JsonNode input, String field, boolean required,
                                            Class<E> type, String hint) {
        String value = text(input, field, required, 32);
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, field + " 应为 " + hint);
        }
    }
}
