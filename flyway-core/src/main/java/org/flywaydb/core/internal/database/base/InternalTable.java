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

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.internal.exception.FlywaySqlException;

@CustomLog
public class InternalTable {
    private final Database<?> database;
    private final InternalTableDialect dialect;
    private final Table<?, ?> table;
    private final InternalTableDefinition definition;
    private final InternalTableStructure structure;

    InternalTable(final Database<?> database,
        final InternalTableDialect dialect,
        final Schema<?, ?> schema,
        final InternalTableDefinition definition) {
        this.database = database;
        this.dialect = dialect;
        this.table = database.getMainConnection().getSchema(schema.getName()).getTable(definition.name());
        this.definition = definition;
        this.structure = new InternalTableStructure(this, database, dialect, table, definition);
    }

    public boolean exists() {
        return table.exists();
    }

    public void create() {
        if (!isMissingUntilInserted()) {
            structure.ensureCreated();
        }
    }

    public void drop() {
        if (!exists()) {
            return;
        }
        lock(() -> {
            if (exists()) {
                table.drop();
            }
            return null;
        });
    }

    public <T> T lock(final Callable<T> callable) {
        final Connection<?> connection = database.getMainConnection();
        connection.restoreOriginalState();
        return connection.lock(table, callable);
    }

    public void insert(final Map<String, ?> row) {
        checkKey(row);
        if (isMissingUntilInserted()) {
            structure.ensureCreated();
        }
        try {
            insertRow(row);
        } catch (final FlywaySqlException e) {
            if (exists()) {
                throw e;
            }
            structure.ensureCreated();
            try {
                insertRow(row);
            } catch (final FlywaySqlException retryFailure) {
                retryFailure.addSuppressed(e);
                throw retryFailure;
            }
        }
    }

    public Optional<Map<String, Object>> read(final Map<String, ?> key) {
        checkKey(key);
        return query(selectAll() + whereKey(), bindings(keyColumns(), key)).stream().findFirst();
    }

    public List<Map<String, Object>> readAll() {
        return query(selectAll() + " ORDER BY " + quotedNames(keyColumns()), List.of());
    }

    public List<Map<String, Object>> read(final String orderByColumn, final int offset, final int limit) {
        checkColumnsExist(List.of(orderByColumn));
        if (offset < 0) {
            throw new FlywayException("Offset for internal table " + table + " must not be negative but was " + offset);
        }
        if (limit <= 0) {
            throw new FlywayException("Limit for internal table " + table + " must be positive but was " + limit);
        }
        return query(selectAll()
            + " ORDER BY "
            + database.quote(orderByColumn)
            + ", "
            + quotedNames(keyColumns())
            + " "
            + dialect.getInternalTablePagingClause(offset, limit), List.of());
    }

    public int update(final Map<String, ?> row) {
        checkKey(row);
        final List<InternalTableColumn> columns = definition.columns()
            .stream()
            .filter(column -> !definition.isPrimaryKey(column) && row.containsKey(column.name()))
            .toList();
        if (columns.isEmpty()) {
            throw new FlywayException("No columns to update in internal table " + table);
        }
        if (isMissingUntilInserted()) {
            return 0;
        }
        final String assignments = Stream.concat(columns.stream(), Stream.of(ROW_VERSION))
            .map(column -> database.quote(column.name()) + " = ?")
            .collect(Collectors.joining(", "));
        final int updated = executeUpdate("UPDATE " + table + " SET " + assignments + whereKeyAndNotNewer(),
            Stream.of(bindings(columns, row), List.of(latestRowVersion()), keyAndNotNewer(row))
                .flatMap(Collection::stream)
                .toList());
        return checkedNotNewer(updated, row);
    }

    public int delete(final Map<String, ?> key) {
        checkKey(key);
        if (isMissingUntilInserted()) {
            return 0;
        }
        final int deleted = executeUpdate("DELETE FROM " + table + whereKeyAndNotNewer(), keyAndNotNewer(key));
        return checkedNotNewer(deleted, key);
    }

    @Override
    public String toString() {
        return table.toString();
    }

    void dropIfEmpty() {
        try {
            lock(() -> {
                if (exists() && structure.isEmpty()) {
                    table.drop();
                }
                return null;
            });
        } catch (final FlywayException e) {
            LOG.warn("Unable to drop empty internal table " + table + ": " + e.getMessage());
        }
    }

    List<InternalTableColumn> storedColumns() {
        return Stream.concat(definition.columns().stream(), Stream.of(ROW_VERSION)).toList();
    }

    List<InternalTableColumn> keyColumns() {
        return definition.columns().stream().filter(definition::isPrimaryKey).toList();
    }

    String quotedNames(final Collection<InternalTableColumn> columns) {
        return columns.stream().map(column -> database.quote(column.name())).collect(Collectors.joining(", "));
    }

    int executeUpdate(final String sql, final Iterable<Binding> bindings) {
        try (final PreparedStatement statement = jdbcConnection().prepareStatement(sql)) {
            bind(statement, bindings);
            return statement.executeUpdate();
        } catch (final SQLException e) {
            throw new FlywaySqlException("Unable to update internal table " + table, e);
        }
    }

    java.sql.Connection jdbcConnection() {
        return database.getMainConnection().getJdbcTemplate().getConnection();
    }

    private void insertRow(final Map<String, ?> row) {
        final List<InternalTableColumn> columns = storedColumns();
        executeUpdate("INSERT INTO "
            + table
            + " ("
            + quotedNames(columns)
            + ") VALUES ("
            + columns.stream().map(column -> "?").collect(Collectors.joining(", "))
            + ")", Stream.concat(bindings(definition.columns(), row).stream(), Stream.of(latestRowVersion())).toList());
    }

    private boolean isMissingUntilInserted() {
        return definition.dropWhenEmpty() && !exists();
    }

    private Binding latestRowVersion() {
        return new Binding(ROW_VERSION, definition.latestVersion().version());
    }

    private List<Binding> keyAndNotNewer(final Map<String, ?> key) {
        return Stream.concat(bindings(keyColumns(), key).stream(), Stream.of(latestRowVersion())).toList();
    }

    private int checkedNotNewer(final int affected, final Map<String, ?> key) {
        if (affected == 0) {
            query(selectAll() + whereKey(), bindings(keyColumns(), key));
        }
        return affected;
    }

    private void checkRowVersion(final Integer rowVersion) {
        final int latest = definition.latestVersion().version();
        if (rowVersion != null && rowVersion > latest) {
            throw new FlywayException("Internal table "
                + table
                + " has a row at version "
                + rowVersion
                + " but this version of Flyway only knows up to version "
                + latest
                + "; upgrade Flyway to use it");
        }
    }

    private String selectAll() {
        return "SELECT " + quotedNames(storedColumns()) + " FROM " + table;
    }

    private String whereKey() {
        return " WHERE " + keyColumns().stream()
            .map(column -> database.quote(column.name()) + " = ?")
            .collect(Collectors.joining(" AND "));
    }

    private String whereKeyAndNotNewer() {
        final String rowVersion = database.quote(ROW_VERSION.name());
        return whereKey() + " AND (" + rowVersion + " IS NULL OR " + rowVersion + " <= ?)";
    }

    private void checkColumnsExist(final Iterable<String> names) {
        for (final String name : names) {
            if (definition.columns().stream().noneMatch(column -> column.name().equals(name))) {
                throw new FlywayException("Internal table " + table + " has no column '" + name + "'");
            }
        }
    }

    private void checkKey(final Map<String, ?> values) {
        checkColumnsExist(values.keySet());
        for (final String keyColumn : definition.primaryKeyColumns()) {
            if (values.get(keyColumn) == null) {
                throw new FlywayException("Missing value for primary key column '"
                    + keyColumn
                    + "' of internal table "
                    + table);
            }
        }
    }

    private static List<Binding> bindings(final Collection<InternalTableColumn> columns, final Map<String, ?> values) {
        return columns.stream().map(column -> new Binding(column, values.get(column.name()))).toList();
    }

    private List<Map<String, Object>> query(final String sql, final Iterable<Binding> bindings) {
        if (isMissingUntilInserted()) {
            return List.of();
        }
        try (final PreparedStatement statement = jdbcConnection().prepareStatement(sql)) {
            bind(statement, bindings);
            return rows(statement);
        } catch (final SQLException e) {
            throw new FlywaySqlException("Unable to read internal table " + table, e);
        }
    }

    private List<Map<String, Object>> rows(final PreparedStatement statement) throws SQLException {
        final List<InternalTableColumn> columns = definition.columns();
        try (final ResultSet resultSet = statement.executeQuery()) {
            final List<Map<String, Object>> rows = new ArrayList<>();
            while (resultSet.next()) {
                checkRowVersion((Integer) ROW_VERSION.type().read(resultSet, columns.size() + 1, ROW_VERSION));
                final Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 0; i < columns.size(); i++) {
                    final InternalTableColumn column = columns.get(i);
                    row.put(column.name(), column.type().read(resultSet, i + 1, column));
                }
                rows.add(row);
            }
            return rows;
        }
    }

    private void bind(final PreparedStatement statement, final Iterable<Binding> bindings) throws SQLException {
        int index = 1;
        for (final Binding binding : bindings) {
            final InternalTableColumn column = binding.column();
            final int nullSqlType = dialect.getInternalTableColumnSqlType(column.type());
            column.type().bind(statement, index++, column, binding.value(), nullSqlType);
        }
    }

    private record Binding(InternalTableColumn column, Object value) {}
}
