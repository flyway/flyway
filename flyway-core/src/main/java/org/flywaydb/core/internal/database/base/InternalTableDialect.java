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

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public abstract class InternalTableDialect {
    private static final Pattern DECLARED_SIZE = Pattern.compile("\\((\\d+)");
    protected final Database<?> database;
    private final Map<String, InternalTable> tablesToDropWhenEmpty = new LinkedHashMap<>();

    protected InternalTableDialect(final Database<?> database) {
        this.database = database;
    }

    InternalTable getInternalTable(final Schema<?, ?> schema, final InternalTableDefinition definition) {
        final InternalTable internalTable = new InternalTable(database, this, schema, definition);
        if (definition.dropWhenEmpty()) {
            tablesToDropWhenEmpty.putIfAbsent(internalTable.toString(), internalTable);
        }
        return internalTable;
    }

    void dropEmptyTables() {
        tablesToDropWhenEmpty.values().forEach(InternalTable::dropIfEmpty);
    }

    protected String getInternalTableColumnType(final InternalTableColumnType type) {
        return switch (type) {
            case STRING -> "VARCHAR(255)";
            case INTEGER -> "INT";
            case LONG -> "BIGINT";
            case BOOLEAN -> "BOOLEAN";
            case TIMESTAMP -> "TIMESTAMP";
            case TEXT -> "CLOB";
            case BINARY -> "BLOB";
            case GUID -> "CHAR(36)";
        };
    }

    protected int getInternalTableColumnSqlType(final InternalTableColumnType type) {
        return type.sqlType();
    }

    protected Set<InternalTableColumnType> getInternalTableStoredColumnTypes(final int dataType,
        final String typeName,
        final int columnSize) {
        final Set<InternalTableColumnType> sameDataType = Stream.of(InternalTableColumnType.values())
            .filter(type -> getInternalTableColumnSqlType(type) == dataType)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(InternalTableColumnType.class)));
        if (sameDataType.size() > 1) {
            final OptionalInt largestDeclaredSize = sameDataType.stream()
                .map(this::getDeclaredSize)
                .flatMapToInt(OptionalInt::stream)
                .max();
            sameDataType.removeIf(type -> !fitsColumnSize(type, columnSize, largestDeclaredSize));
        }
        return sameDataType;
    }

    protected String getInternalTableCreateSql(final Table<?, ?> table,
        final String columnDefinitions,
        final String primaryKeyColumns) {
        return "CREATE TABLE " + table + " (" + columnDefinitions + ", PRIMARY KEY (" + primaryKeyColumns + "))";
    }

    protected String getInternalTablePagingClause(final int offset, final int limit) {
        return "OFFSET " + offset + " ROWS FETCH NEXT " + limit + " ROWS ONLY";
    }

    protected List<String> getInternalTableWidenColumnStatements(final Table<?, ?> table,
        final InternalTableColumn column) {
        return List.of("ALTER TABLE "
            + table
            + " ALTER COLUMN "
            + database.quote(column.name())
            + " SET DATA TYPE "
            + getInternalTableColumnType(column.type()));
    }

    private boolean fitsColumnSize(final InternalTableColumnType type,
        final int columnSize,
        final OptionalInt largestDeclaredSize) {
        final OptionalInt declaredSize = getDeclaredSize(type);
        if (declaredSize.isPresent()) {
            return declaredSize.getAsInt() <= columnSize;
        }
        return largestDeclaredSize.isEmpty() || columnSize > largestDeclaredSize.getAsInt();
    }

    private OptionalInt getDeclaredSize(final InternalTableColumnType type) {
        final Matcher matcher = DECLARED_SIZE.matcher(getInternalTableColumnType(type));
        return matcher.find() ? OptionalInt.of(Integer.parseInt(matcher.group(1))) : OptionalInt.empty();
    }
}
