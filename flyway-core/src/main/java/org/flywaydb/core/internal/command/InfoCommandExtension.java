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
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.extensibility.CommandExtension;
import org.flywaydb.core.extensibility.EnvironmentGroupBehavior;

public class InfoCommandExtension implements CommandExtension<MigrationInfoService> {
    private final FlywayExecutor flywayExecutor;

    public InfoCommandExtension() {
        this(null);
    }

    public InfoCommandExtension(final FlywayExecutor flywayExecutor) {
        this.flywayExecutor = flywayExecutor;
    }

    @Override
    public boolean handlesCommand(final String command) {
        return "info".equals(command);
    }

    @Override
    public boolean handlesParameter(final String parameter) {
        return false;
    }

    @Override
    public EnvironmentGroupBehavior getEnvironmentGroupBehavior() {
        return EnvironmentGroupBehavior.PER_ENVIRONMENT;
    }

    @Override
    public MigrationInfoService handle(final Configuration config, final List<String> flags) throws FlywayException {
        if (flags != null && !flags.isEmpty()) {
            throw new FlywayException("info does not accept flags: " + flags);
        }

        final FlywayExecutor executor = flywayExecutor != null ? flywayExecutor : new FlywayExecutor(config);
        return executor.execute((migrationResolver, schemaHistory, database, defaultSchema, schemas, callbackExecutor, statementInterceptor) -> {
            final MigrationInfoService migrationInfoService = new DbInfo(migrationResolver,
                schemaHistory,
                config,
                database,
                callbackExecutor,
                schemas).info();

            callbackExecutor.onOperationFinishEvent(Event.AFTER_INFO_OPERATION_FINISH,
                migrationInfoService.getInfoResult());

            return migrationInfoService;
        }, true, getTelemetryManager(config));
    }
}
