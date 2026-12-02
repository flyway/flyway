/*-
 * ========================LICENSE_START=================================
 * flyway-database-snowflake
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
package org.flywaydb.database.snowflake;

import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.core.internal.resource.StringResource;
import org.flywaydb.core.internal.sqlscript.SqlStatementIterator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SnowflakeParserTest {
    @ParameterizedTest
    @ValueSource(strings = {"CREATE OR REPLACE ALERT", "create alert", "CREATE ALERT IF NOT EXISTS", "CREATE OR ALTER ALERT"})
    void parsesAlertConditionWithSingleStatementAction(final String createAlert) {
        assertStatementBoundaries("""
            %s my_db.my_schema.my_alert
              WAREHOUSE = my_warehouse
              SCHEDULE = '1 minute'
              IF( EXISTS(SELECT 1 ))
              THEN SELECT 1""".formatted(createAlert));
    }

    @Test
    void keepsNestedScriptingBlocksInAlertAction() {
        assertStatementBoundaries("""
            CREATE ALERT my_alert
              IF (EXISTS (SELECT CASE WHEN 1 = 1 THEN 1 END))
              THEN BEGIN
                IF (EXISTS (SELECT 1)) THEN
                  SELECT 1;
                END IF;
                SELECT 2;
              END""");
    }

    private void assertStatementBoundaries(final String alert) {
        final SnowflakeParser parser = new SnowflakeParser(new ClassicConfiguration(), new ParsingContext());
        try (SqlStatementIterator statements = parser.parse(new StringResource(alert + ";\nSELECT 3;"))) {
            assertEquals(alert, statements.next().getSql());
            assertEquals("SELECT 3", statements.next().getSql());
            assertFalse(statements.hasNext());
        }
    }
}
