/*-
 * ========================LICENSE_START=================================
 * flyway-nc-core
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
package org.flywaydb.nc.preparation;

import static org.flywaydb.core.internal.util.TelemetryUtils.getTelemetryManager;
import static org.flywaydb.nc.utils.NativeConnectorsUtils.logNativeConnectorsDataTelemetry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import lombok.CustomLog;
import lombok.Getter;
import org.flywaydb.core.api.CoreLocationPrefix;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.resource.LoadableResourceMetadata;
import org.flywaydb.nc.callbacks.CallbackManager;
import org.flywaydb.core.internal.nc.NativeConnectorsDatabase;
import org.flywaydb.core.internal.nc.schemahistory.SchemaHistoryModel;
import org.flywaydb.core.extensibility.Plugin;
import org.flywaydb.core.internal.parser.ParsingContext;
import org.flywaydb.nc.utils.VerbUtils;

@CustomLog
@Getter
public final class PreparationContext implements Plugin, AutoCloseable {

    private NativeConnectorsDatabase database;

    private SchemaHistoryModel schemaHistoryModel;

    private Collection<LoadableResourceMetadata> resources;

    private Collection<LoadableResourceMetadata> callbackResources;

    private MigrationInfo[] migrations;

    private ParsingContext parsingContext;

    private boolean isInitialized;

    private String cacheString;

    private CompletableFuture<Void> databaseTelemetry = CompletableFuture.completedFuture(null);

    public void initialize(final Configuration configuration) {
        initialize(configuration, false);
    }

    public void initialize(final Configuration configuration, final boolean isolated) {
        try {
            database = VerbUtils.getNativeConnectorsDatabase(configuration, isolated);

            parsingContext = new ParsingContext();
            parsingContext.populate(database, configuration);

            final Future<Collection<LoadableResourceMetadata>> resourcesFuture = CompletableFuture.supplyAsync(() -> VerbUtils.scanForResources(
                configuration,
                parsingContext,
                configuration.getLocations()));

            resources = (Collection<LoadableResourceMetadata>) getFromFuture(resourcesFuture);

            if (configuration.getCallbackLocations().length > 0) {
                final Location[] callbackLocations = filterOutNonExistentCallbackLocations(configuration.getCallbackLocations());
                final Future<Collection<LoadableResourceMetadata>> callbackResourcesFuture = CompletableFuture.supplyAsync(
                    () -> VerbUtils.scanForResources(configuration, parsingContext, callbackLocations));

                callbackResources = (Collection<LoadableResourceMetadata>) getFromFuture(callbackResourcesFuture);
            } else {
                callbackResources = resources;
            }

            if (configuration.getInitSql() != null) {
                throw new FlywayException(
                    "InitSql is not supported in Native Connectors. Please use the afterConnect callback instead");
            }
            final CallbackManager callbackManager = new CallbackManager(configuration,
                callbackResources,
                Event::fromId);
            callbackManager.handleEvent(Event.AFTER_CONNECT, database, configuration, parsingContext);

            final CompletableFuture<SchemaHistoryModel> schemaHistoryModelFuture = CompletableFuture.supplyAsync(() -> VerbUtils.getSchemaHistoryModel(
                configuration,
                database));

            schemaHistoryModel = (SchemaHistoryModel) getFromFuture(schemaHistoryModelFuture);

            final NativeConnectorsDatabase<?> initializedDatabase = database;
            databaseTelemetry = CompletableFuture.runAsync(() -> logNativeConnectorsDataTelemetry(
                getTelemetryManager(configuration), initializedDatabase.getDatabaseMetaData()))
                .exceptionally(error -> null);

            cacheString = getCacheString(configuration);

            migrations = VerbUtils.getMigrations(schemaHistoryModel,
                resources.toArray(LoadableResourceMetadata[]::new),
                configuration);

            isInitialized = true;
        } catch (final SQLException sqlException) {
            throw new FlywayException(sqlException);
        }
    }

    @Override
    public void close() {
        if (database != null) {
            databaseTelemetry.join();
            database.close();
        }
    }

    private String getCacheString(final Configuration configuration) {
        return String.join(",",
            Arrays.stream(configuration.getLocations()).map(Object::toString).toArray(String[]::new))
            + configuration.getPlaceholders()
            .entrySet()
            .stream()
            .map(x -> "[" + x.getKey() + "=" + x.getValue() + "]")
            .reduce("", String::concat);
    }

    public void refresh(final Configuration configuration) {
        if (database.isClosed()) {
            try {
                database = VerbUtils.getNativeConnectorsDatabase(configuration);
            } catch (final SQLException sqlException) {
                throw new FlywayException(sqlException);
            }
        }

        schemaHistoryModel = VerbUtils.getSchemaHistoryModel(configuration, database);
        migrations = VerbUtils.getMigrations(schemaHistoryModel,
            resources.toArray(LoadableResourceMetadata[]::new),
            configuration);
    }

    public static PreparationContext get(final Configuration configuration, final boolean cached) {
        final PreparationContext preparationContext = configuration.getPluginRegister()
            .getExact(PreparationContext.class);

        if (cached) {
            preparationContext.refresh(configuration);
        } else {
            preparationContext.initialize(configuration);
        }

        return preparationContext;
    }

    private static Location[] filterOutNonExistentCallbackLocations(final Location[] callbackLocations) {
        return Arrays.stream(callbackLocations).filter(location -> {
            if (CoreLocationPrefix.FILESYSTEM_PREFIX.equals(location.getPrefix())
                && !Files.exists(Path.of(location.getRootPath()))) {
                LOG.info("Skipping callback location " + location.getRootPath() + " as it does not exist");
                return false;
            }
            return true;
        }).toArray(Location[]::new);
    }

    private Object getFromFuture(final Future<?> future) {
        try {
            return future.get();
        } catch (final ExecutionException | InterruptedException e) {
            if (e.getCause() != null) {
                throw new FlywayException(e.getCause());
            } else {
                throw new FlywayException(e);
            }
        }
    }
}
