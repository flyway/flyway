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
package org.flywaydb.core.internal.command;

import static org.flywaydb.core.internal.util.TelemetryUtils.getTelemetryManager;

import java.util.List;
import org.flywaydb.core.FlywayExecutor;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.output.ValidateResult;
import org.flywaydb.core.extensibility.CommandExtension;

public class ValidateCommandExtension implements CommandExtension<ValidateResult> {
    private final FlywayExecutor flywayExecutor;

    public ValidateCommandExtension() {
        this(null);
    }

    public ValidateCommandExtension(final FlywayExecutor flywayExecutor) {
        this.flywayExecutor = flywayExecutor;
    }

    @Override
    public boolean handlesCommand(final String command) {
        return "validate".equals(command);
    }

    @Override
    public boolean handlesParameter(final String parameter) {
        return false;
    }

    @Override
    public ValidateResult handle(final Configuration config, final List<String> flags) throws FlywayException {
        if (flags != null && !flags.isEmpty()) {
            throw new FlywayException("validate does not accept flags: " + flags);
        }

        final FlywayExecutor executor = flywayExecutor != null ? flywayExecutor : new FlywayExecutor(config);
        return executor.execute((migrationResolver, schemaHistory, database, defaultSchema, schemas, callbackExecutor, statementInterceptor) -> {
            final ValidateResult validateResult = new DbValidate(database,
                schemaHistory,
                defaultSchema,
                migrationResolver,
                config,
                callbackExecutor,
                config.getIgnoreMigrationPatterns()).validate();

            callbackExecutor.onOperationFinishEvent(Event.AFTER_VALIDATE_OPERATION_FINISH, validateResult);

            return validateResult;
        }, true, getTelemetryManager(config));
    }
}
