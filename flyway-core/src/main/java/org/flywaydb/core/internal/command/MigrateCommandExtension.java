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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import lombok.CustomLog;
import org.flywaydb.core.FlywayExecutor;
import org.flywaydb.core.api.CoreErrorCode;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.flywaydb.core.api.output.MigrateResult;
import org.flywaydb.core.api.output.ValidateResult;
import org.flywaydb.core.api.pattern.ValidatePattern;
import org.flywaydb.core.extensibility.CommandExtension;
import org.flywaydb.core.extensibility.EnvironmentGroupBehavior;
import org.flywaydb.core.internal.Topic;
import org.flywaydb.core.internal.database.base.Schema;
import org.flywaydb.core.internal.util.FlywayDbWebsiteLinks;
import org.flywaydb.core.internal.util.StringUtils;

@CustomLog
public class MigrateCommandExtension implements CommandExtension<MigrateResult> {
    private final FlywayExecutor flywayExecutor;
    private final MigrateTelemetryModel telemetryModel;

    public MigrateCommandExtension() {
        this(null, null);
    }

    public MigrateCommandExtension(final FlywayExecutor flywayExecutor, final MigrateTelemetryModel telemetryModel) {
        this.flywayExecutor = flywayExecutor;
        this.telemetryModel = telemetryModel;
    }

    @Override
    public boolean handlesCommand(final String command) {
        return "migrate".equals(command);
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
    public MigrateResult handle(final Configuration config, final List<String> flags) throws FlywayException {
        if (flags != null && !flags.isEmpty()) {
            throw new FlywayException("migrate does not accept flags: " + flags);
        }

        final FlywayExecutor executor = flywayExecutor != null ? flywayExecutor : new FlywayExecutor(config);
        return executor.execute((migrationResolver, schemaHistory, database, defaultSchema, schemas, callbackExecutor, statementInterceptor) -> {
            if (config.isValidateOnMigrate()) {
                final Collection<ValidatePattern> ignorePatterns = new ArrayList<>(Arrays.asList(config.getIgnoreMigrationPatterns()));
                ignorePatterns.add(ValidatePattern.fromPattern("*:pending"));
                final ValidateResult validateResult = new DbValidate(database,
                    schemaHistory,
                    defaultSchema,
                    migrationResolver,
                    config,
                    callbackExecutor,
                    ignorePatterns.toArray(ValidatePattern[]::new)).validate();
                if (!validateResult.validationSuccessful) {
                    throw new FlywayValidateException(validateResult.errorDetails,
                        validateResult.getAllErrorMessages());
                }
            }

            // Record emptiness before creating schemas. Creating a missing schema also creates
            // the history table, which would skip this baseline and non-empty-schema check.
            final boolean schemaHistoryExisted = schemaHistory.exists();
            final Collection<Schema> nonEmptySchemas = new ArrayList<>();
            if (!schemaHistoryExisted) {
                for (final Schema schema : schemas) {
                    if (schema.exists() && !schema.empty()) {
                        nonEmptySchemas.add(schema);
                    }
                }
            }

            final boolean preserveNonEmptyDecision = !schemaHistoryExisted
                && !nonEmptySchemas.isEmpty()
                && !config.isSkipExecutingMigrations();
            if (preserveNonEmptyDecision
                && !config.isBaselineOnMigrate()
                && !schemaHistory.exists()) {
                // Second check for MySQL which is sometimes flaky otherwise
                throw nonEmptySchemaWithoutHistory(nonEmptySchemas);
            }

            final boolean deferSchemaHistoryInitialization = preserveNonEmptyDecision
                && config.isBaselineOnMigrate()
                && !schemaHistory.exists();
            List<Schema> schemasCreatedWithoutHistory = List.of();
            if (config.isCreateSchemas()) {
                final DbSchemas dbSchemas = new DbSchemas(database, schemas, schemaHistory, callbackExecutor);
                if (deferSchemaHistoryInitialization) {
                    schemasCreatedWithoutHistory = dbSchemas.create(false, false);
                } else {
                    dbSchemas.create(false);
                }
            } else if (!defaultSchema.exists()) {
                LOG.warn("The configuration option 'createSchemas' is false.\n"
                    + "However, the schema history table still needs a schema to reside in.\n"
                    + "You must manually create a schema for the schema history table to reside in.\n"
                    + "See "
                    + FlywayDbWebsiteLinks.MIGRATIONS);
            }

            if (!schemaHistory.exists()) {
                if (nonEmptySchemas.isEmpty() && config.isBaselineOnMigrate()) {
                    LOG.info(
                        "All configured schemas are empty; a baseline marker will not be added to Flyway's schema history table. "
                            + "A baseline or migration script with a lower version than the baseline version may execute if available. Check the Schemas parameter if this is not intended. See "
                            + FlywayDbWebsiteLinks.getRedirectLinkFromTopic(Topic.BASELINE_ON_MIGRATE)
                            + " for more info");
                }

                if (!nonEmptySchemas.isEmpty() && !config.isSkipExecutingMigrations()) {
                    if (config.isBaselineOnMigrate()) {
                        new DbBaseline(schemaHistory,
                            config.getBaselineVersion(),
                            config.getBaselineDescription(),
                            callbackExecutor,
                            database).baseline();
                    } else if (!schemaHistory.exists()) {
                        // Second check for MySQL which is sometimes flaky otherwise
                        throw nonEmptySchemaWithoutHistory(nonEmptySchemas);
                    }
                }

                schemaHistory.create(false);
                if (!schemasCreatedWithoutHistory.isEmpty()) {
                    schemaHistory.addSchemasMarker(schemasCreatedWithoutHistory.toArray(Schema[]::new));
                }
            }

            final MigrateResult result = new DbMigrate(database,
                schemaHistory,
                defaultSchema,
                migrationResolver,
                config,
                callbackExecutor).migrate();
            if (telemetryModel != null) {
                telemetryModel.setFromMigrateResult(result);
            }
            callbackExecutor.onOperationFinishEvent(Event.AFTER_MIGRATE_OPERATION_FINISH, result);

            return result;
        }, true, getTelemetryManager(config));
    }

    private static FlywayException nonEmptySchemaWithoutHistory(final Collection<Schema> nonEmptySchemas) {
        return new FlywayException("Found non-empty schema(s) "
            + StringUtils.collectionToCommaDelimitedString(nonEmptySchemas)
            + " but no schema history table. Use baseline()"
            + " or set baselineOnMigrate to true to initialize the schema history table.",
            CoreErrorCode.NON_EMPTY_SCHEMA_WITHOUT_SCHEMA_HISTORY_TABLE);
    }
}
