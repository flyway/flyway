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
package org.flywaydb.core.internal.database.sqlite;

import static org.flywaydb.core.internal.database.base.InternalTableColumnType.BINARY;
import static org.flywaydb.core.internal.database.base.InternalTableColumnType.BOOLEAN;
import static org.flywaydb.core.internal.database.base.InternalTableColumnType.GUID;
import static org.flywaydb.core.internal.database.base.InternalTableColumnType.INTEGER;
import static org.flywaydb.core.internal.database.base.InternalTableColumnType.LONG;
import static org.flywaydb.core.internal.database.base.InternalTableColumnType.STRING;
import static org.flywaydb.core.internal.database.base.InternalTableColumnType.TEXT;
import static org.flywaydb.core.internal.database.base.InternalTableColumnType.TIMESTAMP;

import java.sql.Types;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.flywaydb.core.internal.database.base.InternalTableColumn;
import org.flywaydb.core.internal.database.base.InternalTableColumnType;
import org.flywaydb.core.internal.database.base.InternalTableDialect;
import org.flywaydb.core.internal.database.base.Table;

public class SQLiteInternalTableDialect extends InternalTableDialect {
    SQLiteInternalTableDialect(final SQLiteDatabase database) {
        super(database);
    }

    @Override
    protected Set<InternalTableColumnType> getInternalTableStoredColumnTypes(final int dataType,
        final String typeName,
        final int columnSize) {
        return switch (dataType) {
            case Types.INTEGER -> EnumSet.of(INTEGER, LONG, BOOLEAN);
            case Types.VARCHAR -> EnumSet.of(STRING, TIMESTAMP, TEXT, BINARY, GUID);
            default -> EnumSet.noneOf(InternalTableColumnType.class);
        };
    }

    @Override
    protected String getInternalTablePagingClause(final int offset, final int limit) {
        return "LIMIT " + limit + " OFFSET " + offset;
    }

    @Override
    protected List<String> getInternalTableWidenColumnStatements(final Table<?, ?> table,
        final InternalTableColumn column) {
        return List.of();
    }
}
