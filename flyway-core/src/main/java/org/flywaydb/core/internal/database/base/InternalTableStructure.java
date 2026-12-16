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

import static org.flywaydb.core.internal.database.base.InternalTableDefinition.ROW_VERSION;

import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.internal.exception.FlywaySqlException;

@CustomLog
final class InternalTableStructure {
    private final InternalTable internalTable;
    private final Database<?> database;
    private final InternalTableDialect dialect;
    private final Table<?, ?> table;
    private final InternalTableDefinition definition;

    InternalTableStructure(final InternalTable internalTable,
        final Database<?> database,
        final InternalTableDialect dialect,
        final Table<?, ?> table,
        final InternalTableDefinition definition) {
        this.internalTable = internalTable;
        this.database = database;
        this.dialect = dialect;
        this.table = table;
        this.definition = definition;
    }

    void ensureCreated() {
        if (!table.exists()) {
            createTable();
            return;
        }
        if (matches(shape())) {
            return;
        }
        internalTable.lock(() -> {
            createOrUpgrade();
            return null;
        });
    }

    boolean isEmpty() {
        try {
            return database.getMainConnection().getJdbcTemplate().queryForInt("SELECT COUNT(*) FROM " + table) == 0;
        } catch (final SQLException e) {
            throw new FlywaySqlException("Unable to read internal table " + table, e);
        }
    }

    private void createTable() {
        executeDdl(dialect.getInternalTableCreateSql(table,
            internalTable.storedColumns().stream().map(this::columnDefinition).collect(Collectors.joining(", ")),
            internalTable.quotedNames(internalTable.keyColumns())), table::exists);
    }

    private void createOrUpgrade() {
        if (!table.exists()) {
            createTable();
            return;
        }
        final Shape shape = shape();
        if (matches(shape)) {
            return;
        }
        if (!shape.columns().containsKey(ROW_VERSION.name())) {
            checkCreatedByFlyway();
        } else if (isEmpty()) {
            table.drop();
            createTable();
            return;
        }
        upgrade(shape);
    }

    private void checkCreatedByFlyway() {
        if (definition.firstVersion().version() != 0) {
            throw new FlywayException("Table "
                + table
                + " already exists but was not created by Flyway as internal table '"
                + definition.name()
                + "', as it has no '"
                + ROW_VERSION.name()
                + "' column; rename or move that table so Flyway can create its own");
        }
    }

    private void upgrade(final Shape shape) {
        if (!hasDefinedKey(shape)) {
            throw new FlywayException("Internal table "
                + table
                + " cannot be upgraded because its primary key "
                + shape.keyColumns()
                + " does not match the primary key "
                + definition.primaryKeyColumns()
                + " of version "
                + definition.latestVersion().version());
        }
        firstIncompatibleColumn(shape).ifPresent(column -> {
            throw new FlywayException("Internal table "
                + table
                + " cannot be upgraded because the type of its column '"
                + column.name()
                + "' is not compatible with "
                + column.type()
                + " in version "
                + definition.latestVersion().version());
        });
        for (final InternalTableColumn column : internalTable.storedColumns()) {
            if (!shape.columns().containsKey(column.name())) {
                executeDdl("ALTER TABLE " + table + " ADD " + columnDefinition(column),
                    () -> shape().columns().containsKey(column.name()));
            }
        }
        for (final InternalTableColumn column : columnsToWiden(shape)) {
            widen(shape, column);
        }
    }

    private void widen(final Shape shape, final InternalTableColumn column) {
        final List<String> statements = dialect.getInternalTableWidenColumnStatements(table, column);
        if (statements.isEmpty()) {
            LOG.warn("Unable to widen column '"
                + column.name()
                + "' of internal table "
                + table
                + " from "
                + shape.columns().get(column.name()).typeName()
                + " to "
                + column.type()
                + " on this database; values that need "
                + column.type()
                + " will be rejected");
            return;
        }
        for (final String sql : statements) {
            if (!executeDdl(sql, () -> isWidened(column))) {
                return;
            }
        }
    }

    private boolean isWidened(final InternalTableColumn column) {
        return storedTypes(shape(), column).anyMatch(column.type()::canWidenTo);
    }

    private boolean matches(final Shape shape) {
        return hasDefinedKey(shape) && internalTable.storedColumns().stream()
            .allMatch(column -> storedTypes(shape, column).anyMatch(column.type()::canWidenTo));
    }

    private boolean hasDefinedKey(final Shape shape) {
        return shape.keyColumns().equals(Set.copyOf(definition.primaryKeyColumns()));
    }

    private Optional<InternalTableColumn> firstIncompatibleColumn(final Shape shape) {
        return internalTable.storedColumns().stream()
            .filter(column -> shape.columns().containsKey(column.name())
                && storedTypes(shape, column).noneMatch(
                    type -> column.type().canWidenTo(type) || type.canWidenTo(column.type())))
            .findFirst();
    }

    private List<InternalTableColumn> columnsToWiden(final Shape shape) {
        return definition.columns()
            .stream()
            .filter(column -> shape.columns().containsKey(column.name())
                && storedTypes(shape, column).noneMatch(column.type()::canWidenTo))
            .toList();
    }

    private Stream<InternalTableColumnType> storedTypes(final Shape shape, final InternalTableColumn column) {
        return Optional.ofNullable(shape.columns().get(column.name()))
            .stream()
            .flatMap(stored -> dialect.getInternalTableStoredColumnTypes(stored.dataType(),
                stored.typeName(),
                stored.columnSize()).stream());
    }

    private Shape shape() {
        try {
            final DatabaseMetaData metaData = internalTable.jdbcConnection().getMetaData();
            final String schema = table.getSchema().getName();
            final String catalog = database.catalogIsSchema() ? schema : null;
            final String schemaPattern = database.catalogIsSchema() ? null : schema;
            final Map<String, StoredColumn> columns = new HashMap<>();
            try (final ResultSet rows = metaData.getColumns(catalog, schemaPattern, table.getName(), null)) {
                while (rows.next()) {
                    if (isThisTable(rows)) {
                        columns.put(rows.getString("COLUMN_NAME"),
                            new StoredColumn(rows.getInt("DATA_TYPE"),
                                rows.getString("TYPE_NAME"),
                                rows.getInt("COLUMN_SIZE")));
                    }
                }
            }
            final Set<String> keyColumns = new HashSet<>();
            try (final ResultSet primaryKeys = metaData.getPrimaryKeys(catalog, schemaPattern, table.getName())) {
                while (primaryKeys.next()) {
                    if (isThisTable(primaryKeys)) {
                        keyColumns.add(primaryKeys.getString("COLUMN_NAME"));
                    }
                }
            }
            return new Shape(columns, keyColumns);
        } catch (final SQLException e) {
            throw new FlywaySqlException("Unable to read the shape of internal table " + table, e);
        }
    }

    private boolean isThisTable(final ResultSet row) throws SQLException {
        final String owner = row.getString(database.catalogIsSchema() ? "TABLE_CAT" : "TABLE_SCHEM");
        return table.getName().equals(row.getString("TABLE_NAME"))
            && (owner == null || owner.equals(table.getSchema().getName()));
    }

    private String columnDefinition(final InternalTableColumn column) {
        return database.quote(column.name())
            + " "
            + dialect.getInternalTableColumnType(column.type())
            + (definition.isPrimaryKey(column) ? " NOT NULL" : "");
    }

    private boolean executeDdl(final String sql, final BooleanSupplier alreadyDone) {
        final java.sql.Connection connection = internalTable.jdbcConnection();
        final Optional<Savepoint> savepoint = savepointInTransaction(connection);
        try {
            internalTable.executeUpdate(sql, List.of());
            return true;
        } catch (final FlywaySqlException e) {
            savepoint.ifPresent(point -> rollBack(connection, point, e));
            if (!alreadyDone.getAsBoolean()) {
                throw e;
            }
            return false;
        }
    }

    private Optional<Savepoint> savepointInTransaction(final java.sql.Connection connection) {
        try {
            if (!database.supportsDdlTransactions() || connection.getAutoCommit()) {
                return Optional.empty();
            }
            return Optional.of(connection.setSavepoint());
        } catch (final SQLException e) {
            throw new FlywaySqlException("Unable to set a savepoint before changing internal table " + table, e);
        }
    }

    private static void rollBack(final java.sql.Connection connection,
        final Savepoint savepoint,
        final FlywaySqlException failure) {
        try {
            connection.rollback(savepoint);
        } catch (final SQLException e) {
            failure.addSuppressed(e);
            throw failure;
        }
    }

    private record StoredColumn(int dataType, String typeName, int columnSize) {}

    private record Shape(Map<String, StoredColumn> columns, Set<String> keyColumns) {
        private Shape {
            columns = Map.copyOf(columns);
            keyColumns = Set.copyOf(keyColumns);
        }
    }
}
