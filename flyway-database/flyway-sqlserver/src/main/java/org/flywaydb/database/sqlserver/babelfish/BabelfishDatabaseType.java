/*-
 * ========================LICENSE_START=================================
 * flyway-sqlserver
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
package org.flywaydb.database.sqlserver.babelfish;

import lombok.CustomLog;
import org.flywaydb.database.sqlserver.SQLServerDatabaseType;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.internal.database.base.Database;
import org.flywaydb.core.internal.jdbc.JdbcConnectionFactory;
import org.flywaydb.core.internal.jdbc.JdbcTemplate;
import org.flywaydb.core.internal.jdbc.StatementInterceptor;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

@CustomLog
public class BabelfishDatabaseType extends SQLServerDatabaseType {
    @Override
    protected boolean supportsJTDS() {
        return false;
    }

    @Override
    public String getName() {
        return "Babelfish";
    }

    @Override
    public List<String> getSupportedEngines() {
        return List.of("Babelfish");
    }

    @Override
    public int getPriority() {
        return 1;
    }

    @Override
    public boolean handlesDatabaseProductNameAndVersion(final String databaseProductName,
        final String databaseProductVersion,
        final Connection connection) {
        if (databaseProductName.startsWith("Microsoft SQL Server")) {
            try {
                final String babelfish = new JdbcTemplate(connection, this).queryForString(
                    "SELECT CAST(SERVERPROPERTY('Babelfish') AS VARCHAR(10))");
                return "1".equals(babelfish);
            } catch (SQLException e) {
                LOG.debug("Unable to check Babelfish property - assuming not Babelfish. " + e.getMessage());
                return false;
            }
        }

        return false;
    }

    @Override
    public Database createDatabase(final Configuration configuration,
        final JdbcConnectionFactory jdbcConnectionFactory,
        final StatementInterceptor statementInterceptor) {
        return new BabelfishDatabase(configuration, jdbcConnectionFactory, statementInterceptor);
    }
}
