/*-
 * ========================LICENSE_START=================================
 * flyway-core
 * ========================================================================
 * Copyright (C) 2010 - 2026 Red Gate Software Ltd
 * ========================================================================
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *      http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * =========================LICENSE_END==================================
 */
package org.flywaydb.core.internal.database.base;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.TimeZone;
import java.util.UUID;
import org.flywaydb.core.api.FlywayException;

public enum InternalTableColumnType {
    STRING(String.class, Types.VARCHAR),
    INTEGER(Integer.class, Types.INTEGER),
    LONG(Long.class, Types.BIGINT),
    BOOLEAN(Boolean.class, Types.BOOLEAN),
    TIMESTAMP(Instant.class, Types.TIMESTAMP),
    TEXT(String.class, Types.CLOB),
    BINARY(byte[].class, Types.BLOB),
    GUID(UUID.class, Types.CHAR);

    private final Class<?> javaType;
    private final int sqlType;

    InternalTableColumnType(final Class<?> javaType, final int sqlType) {
        this.javaType = javaType;
        this.sqlType = sqlType;
    }

    int sqlType() {
        return sqlType;
    }

    boolean canWidenTo(final InternalTableColumnType wider) {
        return this == wider || this == INTEGER && wider == LONG || this == STRING && wider == TEXT;
    }

    void bind(final PreparedStatement statement,
        final int index,
        final InternalTableColumn column,
        final Object value,
        final int nullSqlType) throws SQLException {
        if (value == null) {
            statement.setNull(index, nullSqlType);
            return;
        }
        if (!javaType.isInstance(value)) {
            throw new FlywayException("Internal table column '"
                + column.name()
                + "' expects "
                + javaType.getSimpleName()
                + " but was given "
                + value.getClass().getSimpleName());
        }
        switch (this) {
            case STRING, TEXT -> statement.setString(index, (String) value);
            case INTEGER -> statement.setInt(index, (Integer) value);
            case LONG -> statement.setLong(index, (Long) value);
            case BOOLEAN -> statement.setBoolean(index, (Boolean) value);
            case TIMESTAMP -> statement.setTimestamp(index, Timestamp.from((Instant) value), utc());
            case BINARY -> statement.setBytes(index, (byte[]) value);
            case GUID -> statement.setString(index, value.toString());
        }
    }

    Object read(final ResultSet resultSet, final int index, final InternalTableColumn column) throws SQLException {
        final Object value = switch (this) {
            case STRING, TEXT -> resultSet.getString(index);
            case INTEGER -> {
                final long stored = resultSet.getLong(index);
                if (stored != (int) stored) {
                    throw new FlywayException("Internal table column '"
                        + column.name()
                        + "' holds "
                        + stored
                        + ", which does not fit in Integer; upgrade Flyway to read it");
                }
                yield (int) stored;
            }
            case LONG -> resultSet.getLong(index);
            case BOOLEAN -> resultSet.getBoolean(index);
            case TIMESTAMP -> {
                final Timestamp timestamp = resultSet.getTimestamp(index, utc());
                yield timestamp == null ? null : timestamp.toInstant();
            }
            case BINARY -> resultSet.getBytes(index);
            case GUID -> {
                final String uuid = resultSet.getString(index);
                yield uuid == null ? null : UUID.fromString(uuid);
            }
        };
        return resultSet.wasNull() ? null : value;
    }

    private static Calendar utc() {
        return Calendar.getInstance(TimeZone.getTimeZone(ZoneOffset.UTC));
    }
}
