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

import lombok.CustomLog;
import org.flywaydb.core.ProgressLogger;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.output.CleanResult;
import org.flywaydb.core.internal.callback.CallbackExecutor;
import org.flywaydb.core.internal.command.clean.CleanModel.Mode;
import org.flywaydb.core.internal.database.base.Connection;
import org.flywaydb.core.internal.database.base.Database;
import org.flywaydb.core.internal.database.base.Schema;
import org.flywaydb.core.internal.exception.FlywaySqlException;
import org.flywaydb.core.internal.jdbc.ExecutionTemplate;
import org.flywaydb.core.internal.jdbc.ExecutionTemplateFactory;
import org.flywaydb.core.internal.jdbc.PlainExecutionTemplate;
import org.flywaydb.core.internal.schemahistory.SchemaHistory;
import org.flywaydb.core.internal.util.StopWatch;
import org.flywaydb.core.internal.util.TimeFormat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@CustomLog
public class CleanExecutor {
    private final Connection connection;
    private final Database database;
    private final SchemaHistory schemaHistory;
    private final CallbackExecutor<Event> callbackExecutor;
    private final ProgressLogger progress;
    private final CleanModel cleanModel;
    private final Mode mode;

    public CleanExecutor(final Connection connection,
        final Database database,
        final SchemaHistory schemaHistory,
        final CallbackExecutor<Event> callbackExecutor,
        final CleanModel cleanModel) {
        this.connection = connection;
        this.database = database;
        this.schemaHistory = schemaHistory;
        this.callbackExecutor = callbackExecutor;
        this.progress = database.getConfiguration().createProgress("clean");
        this.cleanModel = cleanModel;
        this.mode = cleanModel.getMode() == null ? Mode.DEFAULT : Mode.valueOf(cleanModel.getMode());
    }

    public void clean(final Schema defaultSchema, final Schema[] schemas, final CleanResult cleanResult) {
        final Schema[] schemasToClean = getSchemasToClean(schemas);
        try {
            connection.changeCurrentSchemaTo(defaultSchema);
            clean(schemasToClean, cleanResult, getSchemasToDrop(schemasToClean));
        } catch (FlywayException e) {
            callbackExecutor.onEvent(Event.AFTER_CLEAN_ERROR);
            throw e;
        }
    }

    private void clean(final Schema[] schemas, final CleanResult cleanResult, final List<String> dropSchemas) {
        dropDatabaseObjectsPreSchemas();

        final List<Schema> schemaList = new ArrayList<>(Arrays.asList(schemas));
        for (int i = 0; i < schemaList.size(); ) {
            final Schema schema = schemaList.get(i);
            if (!schema.exists()) {
                final String unknownSchemaWarning = "Unable to clean unknown schema: " + schema;
                cleanResult.addWarning(unknownSchemaWarning);
                LOG.warn(unknownSchemaWarning);
                schemaList.remove(i);
            } else {
                i++;
            }
        }
        cleanSchemas(schemaList.toArray(Schema[]::new), dropSchemas, cleanResult);
        Collections.reverse(schemaList);
        cleanSchemas(schemaList.toArray(Schema[]::new), dropSchemas, null);

        dropDatabaseObjectsPostSchemas(schemas);

        for (final Schema schema : schemas) {
            if (dropSchemas.contains(schema.getName())) {
                dropSchema(schema, cleanResult);
            }
        }
    }

    private void dropDatabaseObjectsPreSchemas() {
        LOG.debug("Dropping pre-schema database level objects...");
        final StopWatch stopWatch = new StopWatch();
        stopWatch.start();
        try {
            ExecutionTemplateFactory.createExecutionTemplate(connection.getJdbcConnection(), database, true)
                .execute(() -> {
                    database.cleanPreSchemas();
                    return null;
                });
            stopWatch.stop();
            LOG.info(String.format("Successfully dropped pre-schema database level objects (execution time %s)",
                TimeFormat.format(stopWatch.getTotalTimeMillis())));
        } catch (FlywaySqlException e) {
            LOG.debug(e.getMessage());
            LOG.warn("Unable to drop pre-schema database level objects");
        }
    }

    private void dropDatabaseObjectsPostSchemas(final Schema[] schemas) {
        LOG.debug("Dropping post-schema database level objects...");
        final StopWatch stopWatch = new StopWatch();
        stopWatch.start();
        try {
            ExecutionTemplateFactory.createExecutionTemplate(connection.getJdbcConnection(), database, true)
                .execute(() -> {
                    database.cleanPostSchemas(schemas);
                    return null;
                });
            stopWatch.stop();
            LOG.info(String.format("Successfully dropped post-schema database level objects (execution time %s)",
                TimeFormat.format(stopWatch.getTotalTimeMillis())));
        } catch (FlywaySqlException e) {
            LOG.debug(e.getMessage());
            LOG.warn("Unable to drop post-schema database level objects");
        }
    }

    private void dropSchema(final Schema schema, final CleanResult cleanResult) {
        LOG.debug("Dropping schema " + schema + "...");
        progress.log("Dropping schema " + schema);
        final StopWatch stopWatch = new StopWatch();
        stopWatch.start();
        try {
            ExecutionTemplateFactory.createExecutionTemplate(connection.getJdbcConnection(), database, true)
                .execute(() -> {
                    schema.drop();
                    return null;
                });

            cleanResult.schemasDropped.add(schema.getName());
            progress.log("Successfully dropped schema " + schema);

            stopWatch.stop();
            LOG.info(String.format("Successfully dropped schema %s (execution time %s)",
                schema,
                TimeFormat.format(stopWatch.getTotalTimeMillis())));
        } catch (FlywaySqlException e) {
            LOG.debug(e.getMessage());
            LOG.warn("Unable to drop schema " + schema + ". It was cleaned instead.");
            cleanResult.schemasCleaned.add(schema.getName());
        }
    }

    private void cleanSchemas(final Schema[] schemas, final List<String> dropSchemas, final CleanResult cleanResult) {
        for (final Schema schema : schemas) {
            if (dropSchemas.contains(schema.getName())) {
                try {
                    cleanSchema(schema);
                } catch (FlywayException ignored) {
                }
            } else {
                cleanSchema(schema);
                if (cleanResult != null) {
                    cleanResult.schemasCleaned.add(schema.getName());
                }
            }
        }
    }

    private void cleanSchema(final Schema schema) {
        LOG.debug("Cleaning schema " + schema + "...");
        progress.log("Cleaning schema " + schema);
        final StopWatch stopWatch = new StopWatch();
        stopWatch.start();
        doCleanSchema(schema);
        stopWatch.stop();
        progress.log("Successfully cleaned schema " + schema);
        LOG.info(String.format("Successfully cleaned schema %s (execution time %s)",
            schema,
            TimeFormat.format(stopWatch.getTotalTimeMillis())));
    }

    private void doCleanSchema(final Schema schema) {
        final ExecutionTemplate executionTemplate = mode == Mode.ALL
            ? new PlainExecutionTemplate(true)
            : ExecutionTemplateFactory.createExecutionTemplate(connection.getJdbcConnection(), database, true);
        executionTemplate.execute(() -> {
            schema.clean();
            return null;
        });
    }

    private Schema[] getSchemasToClean(final Schema[] schemas) {
        if (mode == Mode.DEFAULT) {
            return schemas;
        }

        if (database.getConfiguration().getSchemas().length > 0) {
            throw new FlywayException("'flyway.schemas' must be empty when using clean modes other than default");
        }

        return Arrays.stream(database.getAllSchemas())
            .filter(s -> cleanModel.getSchemas() == null || !cleanModel.getSchemas()
                .getExclude()
                .contains(s.getName()))
            .toArray(Schema[]::new);
    }

    private List<String> getSchemasToDrop(final Schema[] schemas) {
        if (mode == Mode.ALL) {
            return Arrays.stream(schemas).map(Schema::getName).toList();
        }

        try {
            return schemaHistory.getSchemasCreatedByFlyway();
        } catch (Exception e) {
            LOG.error("Error while checking whether the schemas should be dropped. Schemas will not be dropped", e);
            return new ArrayList<>();
        }
    }
}
