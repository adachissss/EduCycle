package com.educycle.infrastructure.persistence;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.*;
import java.time.Instant;
import java.util.Calendar;
import java.util.TimeZone;

/** MySQL DATETIME(6) 存储 UTC；不得由运行 JVM 的默认时区解释成另一时刻。 */
public final class UtcInstantHandler extends BaseTypeHandler<Instant> {
    private static Calendar utc() {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC"));
    }

    public void setNonNullParameter(PreparedStatement ps, int i, Instant value, JdbcType type) throws SQLException {
        ps.setTimestamp(i, Timestamp.from(value), utc());
    }

    public Instant getNullableResult(ResultSet rs, String column) throws SQLException {
        return instant(rs.getTimestamp(column, utc()));
    }

    public Instant getNullableResult(ResultSet rs, int pos) throws SQLException {
        return instant(rs.getTimestamp(pos, utc()));
    }

    public Instant getNullableResult(CallableStatement cs, int pos) throws SQLException {
        return instant(cs.getTimestamp(pos, utc()));
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
