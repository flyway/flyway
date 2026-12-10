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
package org.flywaydb.core.internal.command.clean;

import static org.flywaydb.core.internal.util.TelemetryUtils.getTelemetryManager;

import java.util.List;
import org.flywaydb.core.FlywayExecutor;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.output.CleanResult;
import org.flywaydb.core.extensibility.CommandExtension;

public class CleanCommandExtension implements CommandExtension<CleanResult> {
    private final FlywayExecutor flywayExecutor;

    public CleanCommandExtension() {
        this(null);
    }

    public CleanCommandExtension(final FlywayExecutor flywayExecutor) {
        this.flywayExecutor = flywayExecutor;
    }

    @Override
    public boolean handlesCommand(final String command) {
        return "clean".equals(command);
    }

    @Override
    public boolean handlesParameter(final String parameter) {
        return false;
    }

    @Override
    public CleanResult handle(final Configuration config, final List<String> flags) throws FlywayException {
        if (flags != null && !flags.isEmpty()) {
            throw new FlywayException("clean does not accept flags: " + flags);
        }

        final FlywayExecutor executor = flywayExecutor != null ? flywayExecutor : new FlywayExecutor(config);
        return executor.execute((migrationResolver, schemaHistory, database, defaultSchema, schemas, callbackExecutor, statementInterceptor) -> {
            final CleanResult cleanResult = new DbClean(database,
                schemaHistory,
                defaultSchema,
                schemas,
                callbackExecutor,
                config).clean();

            callbackExecutor.onOperationFinishEvent(Event.AFTER_CLEAN_OPERATION_FINISH, cleanResult);

            return cleanResult;
        }, false, getTelemetryManager(config));
    }
}
