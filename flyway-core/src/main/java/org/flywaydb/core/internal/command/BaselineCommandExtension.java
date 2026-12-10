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
import lombok.CustomLog;
import org.flywaydb.core.FlywayExecutor;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.output.BaselineResult;
import org.flywaydb.core.extensibility.CommandExtension;
import org.flywaydb.core.internal.util.FlywayDbWebsiteLinks;

@CustomLog
public class BaselineCommandExtension implements CommandExtension<BaselineResult> {
    private final FlywayExecutor flywayExecutor;

    public BaselineCommandExtension() {
        this(null);
    }

    public BaselineCommandExtension(final FlywayExecutor flywayExecutor) {
        this.flywayExecutor = flywayExecutor;
    }

    @Override
    public boolean handlesCommand(final String command) {
        return "baseline".equals(command);
    }

    @Override
    public boolean handlesParameter(final String parameter) {
        return false;
    }

    @Override
    public BaselineResult handle(final Configuration config, final List<String> flags) throws FlywayException {
        if (flags != null && !flags.isEmpty()) {
            throw new FlywayException("baseline does not accept flags: " + flags);
        }

        final FlywayExecutor executor = flywayExecutor != null ? flywayExecutor : new FlywayExecutor(config);
        return executor.execute((migrationResolver, schemaHistory, database, defaultSchema, schemas, callbackExecutor, statementInterceptor) -> {
            if (config.isCreateSchemas()) {
                new DbSchemas(database, schemas, schemaHistory, callbackExecutor).create(true);
            } else {
                LOG.warn("The configuration option 'createSchemas' is false.\n"
                    + "Even though Flyway is configured not to create any schemas, the schema history table still needs a schema to reside in.\n"
                    + "You must manually create a schema for the schema history table to reside in.\n"
                    + "See "
                    + FlywayDbWebsiteLinks.MIGRATIONS);
            }

            final BaselineResult baselineResult = new DbBaseline(schemaHistory,
                config.getBaselineVersion(),
                config.getBaselineDescription(),
                callbackExecutor,
                database).baseline();

            callbackExecutor.onOperationFinishEvent(Event.AFTER_BASELINE_OPERATION_FINISH, baselineResult);

            return baselineResult;
        }, false, getTelemetryManager(config));
    }
}
