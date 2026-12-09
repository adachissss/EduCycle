package com.educycle.infrastructure.persistence;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.*;
import java.util.List;
import java.util.Map;

/** 按字段指定具体 JSON 类型，避免小整数被反序列化成 Integer 后误作文件 ID Long 使用。 */
public abstract class JsonColumn<T> extends BaseTypeHandler<T> {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final TypeReference<T> type;

    protected JsonColumn(TypeReference<T> type) {
        this.type = type;
    }

    public void setNonNullParameter(PreparedStatement ps, int i, T value, JdbcType jdbcType) throws SQLException {
        ps.setString(i, JSON.writeValueAsString(value));
    }

    public T getNullableResult(ResultSet rs, String column) throws SQLException {
        return read(rs.getString(column));
    }

    public T getNullableResult(ResultSet rs, int pos) throws SQLException {
        return read(rs.getString(pos));
    }

    public T getNullableResult(CallableStatement cs, int pos) throws SQLException {
        return read(cs.getString(pos));
    }

    private T read(String value) {
        return value == null ? null : JSON.readValue(value, type);
    }

    public static final class Longs extends JsonColumn<List<Long>> {
        public Longs() { super(new TypeReference<>() {}); }
    }
    public static final class Strings extends JsonColumn<List<String>> {
        public Strings() { super(new TypeReference<>() {}); }
    }
    public static final class Objects extends JsonColumn<List<Map<String, Object>>> {
        public Objects() { super(new TypeReference<>() {}); }
    }
    public static final class ObjectMap extends JsonColumn<Map<String, Object>> {
        public ObjectMap() { super(new TypeReference<>() {}); }
    }
    public static final class StringMap extends JsonColumn<Map<String, String>> {
        public StringMap() { super(new TypeReference<>() {}); }
    }
}
