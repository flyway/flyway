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
 */
package org.flywaydb.database.sqlserver;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SQLServerSchemaTest {

    @Test
    void objectQueryBindsSchemaNameAsParameter() {
        final SQLServerSchema schema = new SQLServerSchema(null, null, "database", "pr'obe");

        final String query = schema.getObjectWithParentQuery().toString();

        assertTrue(query.contains("SCHEMA_NAME(obj.schema_id) = ?"));
        assertFalse(query.contains("pr'obe"));
    }
}
