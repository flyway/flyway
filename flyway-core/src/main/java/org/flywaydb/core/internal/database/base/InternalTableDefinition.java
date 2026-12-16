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

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.flywaydb.core.api.FlywayException;

public final class InternalTableDefinition {
    static final InternalTableColumn ROW_VERSION = new InternalTableColumn("flyway_row_version",
        InternalTableColumnType.INTEGER);

    private final String name;
    private final List<String> primaryKeyColumns;
    private final List<InternalTableVersion> versions;
    private final boolean dropWhenEmpty;

    private InternalTableDefinition(final Builder builder) {
        this.name = builder.name;
        this.primaryKeyColumns = builder.primaryKeyColumns == null ? List.of() : List.copyOf(builder.primaryKeyColumns);
        this.versions = List.copyOf(builder.versions);
        this.dropWhenEmpty = builder.dropWhenEmpty;
        if (this.primaryKeyColumns.isEmpty()) {
            throw new FlywayException("Internal table '" + name + "' needs at least one primary key column");
        }
        if (this.versions.isEmpty()) {
            throw new FlywayException("Internal table '" + name + "' needs at least one version");
        }
        final int first = this.versions.get(0).version();
        if (first != 0 && first != 1) {
            throw new FlywayException("Internal table '"
                + name
                + "' must start at version 0 or 1 but starts at "
                + first);
        }
        for (int i = 0; i < this.versions.size(); i++) {
            final InternalTableVersion version = this.versions.get(i);
            if (version.version() != first + i) {
                throw new FlywayException("Internal table '"
                    + name
                    + "' has version "
                    + version.version()
                    + " where version "
                    + (first + i)
                    + " was expected; versions must be consecutive");
            }
            checkVersion(name, this.primaryKeyColumns, this.versions.subList(0, i), version);
        }
    }

    public static Builder named(final String name) {
        return new Builder(name);
    }

    public String name() {
        return name;
    }

    public List<String> primaryKeyColumns() {
        return primaryKeyColumns;
    }

    boolean dropWhenEmpty() {
        return dropWhenEmpty;
    }

    InternalTableVersion firstVersion() {
        return versions.get(0);
    }

    InternalTableVersion latestVersion() {
        return versions.get(versions.size() - 1);
    }

    List<InternalTableColumn> columns() {
        return latestVersion().columns();
    }

    boolean isPrimaryKey(final InternalTableColumn column) {
        return primaryKeyColumns.contains(column.name());
    }

    private static void checkVersion(final String name,
        final Collection<String> primaryKeyColumns,
        final Iterable<InternalTableVersion> earlierVersions,
        final InternalTableVersion version) {
        for (final String primaryKeyColumn : primaryKeyColumns) {
            if (column(version, primaryKeyColumn).isEmpty()) {
                throw new FlywayException("Internal table '"
                    + name
                    + "' version "
                    + version.version()
                    + " does not have primary key column '"
                    + primaryKeyColumn
                    + "'");
            }
        }
        final Collection<String> columnNames = new HashSet<>();
        for (final InternalTableColumn column : version.columns()) {
            if (!columnNames.add(column.name())) {
                throw new FlywayException("Internal table '"
                    + name
                    + "' version "
                    + version.version()
                    + " declares column '"
                    + column.name()
                    + "' twice");
            }
            if (column.name().equals(ROW_VERSION.name())) {
                throw new FlywayException("Internal table '"
                    + name
                    + "' version "
                    + version.version()
                    + " uses the reserved column name '"
                    + ROW_VERSION.name()
                    + "'");
            }
            for (final InternalTableVersion earlierVersion : earlierVersions) {
                column(earlierVersion, column.name()).ifPresent(earlier -> checkTypeChange(name,
                    primaryKeyColumns,
                    version,
                    earlier,
                    column));
            }
        }
    }

    private static void checkTypeChange(final String name,
        final Collection<String> primaryKeyColumns,
        final InternalTableVersion version,
        final InternalTableColumn earlier,
        final InternalTableColumn column) {
        final boolean allowed = primaryKeyColumns.contains(column.name())
            ? earlier.type() == column.type()
            : earlier.type().canWidenTo(column.type());
        if (!allowed) {
            throw new FlywayException("Internal table '"
                + name
                + "' version "
                + version.version()
                + " changes "
                + (primaryKeyColumns.contains(column.name()) ? "primary key column '" : "column '")
                + column.name()
                + "' from "
                + earlier.type()
                + " to "
                + column.type()
                + ", which is not allowed");
        }
    }

    private static Optional<InternalTableColumn> column(final InternalTableVersion version, final String name) {
        return version.columns().stream().filter(column -> column.name().equals(name)).findFirst();
    }

    public static final class Builder {
        private final String name;
        private final List<InternalTableVersion> versions = new ArrayList<>();
        private List<String> primaryKeyColumns;
        private boolean dropWhenEmpty;

        private Builder(final String name) {
            this.name = name;
        }

        public Builder primaryKey(final String... columns) {
            primaryKeyColumns = List.of(columns);
            return this;
        }

        public Builder version(final int version, final Consumer<VersionBuilder> columns) {
            final VersionBuilder builder = new VersionBuilder();
            columns.accept(builder);
            versions.add(new InternalTableVersion(version, builder.columns));
            return this;
        }

        public Builder dropWhenEmpty() {
            dropWhenEmpty = true;
            return this;
        }

        public InternalTableDefinition build() {
            return new InternalTableDefinition(this);
        }
    }

    public static final class VersionBuilder {
        private final List<InternalTableColumn> columns = new ArrayList<>();

        private VersionBuilder() {}

        public VersionBuilder column(final String column, final InternalTableColumnType type) {
            columns.add(new InternalTableColumn(column, type));
            return this;
        }
    }
}
