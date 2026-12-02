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
package org.flywaydb.core.internal.callback;

import static org.flywaydb.core.api.callback.Event.AFTER_MIGRATE_ERROR;
import static org.flywaydb.core.api.callback.Event.BEFORE_MIGRATE;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

class MigrateErrorCallbackTest {
    @Test
    void exposesTheMigrationExceptionToTheErrorCallback(@TempDir final Path migrations) throws IOException {
        Files.writeString(migrations.resolve("V1__fail.sql"), "INSERT INTO missing_table VALUES (1);");

        final Callback callback = mock(Callback.class);
        when(callback.supports(eq(BEFORE_MIGRATE), any())).thenReturn(true);
        when(callback.supports(eq(AFTER_MIGRATE_ERROR),
            argThat(context -> context != null && context.getException() != null)))
            .thenReturn(true);

        final Flyway flyway = Flyway.configure()
            .dataSource("jdbc:h2:mem:migrateErrorCallback", "sa", "")
            .locations("filesystem:" + migrations)
            .callbacks(callback)
            .load();
        final FlywayException failure = assertThrows(FlywayException.class, flyway::migrate);

        final ArgumentCaptor<Context> context = ArgumentCaptor.forClass(Context.class);
        verify(callback).handle(eq(BEFORE_MIGRATE), context.capture());
        assertNull(context.getValue().getException());
        verify(callback).handle(eq(AFTER_MIGRATE_ERROR), context.capture());
        assertSame(failure, context.getValue().getException());
    }
}
