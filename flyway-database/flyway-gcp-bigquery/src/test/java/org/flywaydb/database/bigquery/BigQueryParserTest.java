/*-
 * ========================LICENSE_START=================================
 * flyway-gcp-bigquery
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
package org.flywaydb.database.bigquery;

import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.core.internal.resource.StringResource;
import org.flywaydb.core.internal.sqlscript.SqlStatementIterator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class BigQueryParserTest {
    @Test
    void keepsStatementsAfterEndForInTheEnclosingBlock() {
        assertStatementBoundaries("""
            begin
                for item in (select 1 as id) do
                    select item.id;
                end for;
                select 2;
            end""");
    }

    @Test
    void keepsNestedBlocksInsideAProcedureWithAForLoop() {
        assertStatementBoundaries("""
            CREATE PROCEDURE dataset.example()
            BEGIN
                FOR item IN (SELECT 1 AS id) DO
                    BEGIN
                        SELECT item.id;
                    END;
                END FOR;
            END""");
    }

    private void assertStatementBoundaries(final String block) {
        final BigQueryParser parser = new BigQueryParser(new ClassicConfiguration(), new ParsingContext());
        try (SqlStatementIterator statements = parser.parse(new StringResource(block + ";\nSELECT 3;"))) {
            assertEquals(block, statements.next().getSql());
            assertEquals("SELECT 3", statements.next().getSql());
            assertFalse(statements.hasNext());
        }
    }
}
