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

import lombok.CustomLog;
import org.flywaydb.core.ProgressLogger;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.executor.Context;
import org.flywaydb.core.api.output.CommandResultFactory;
import org.flywaydb.core.api.output.MigrateErrorResult;
import org.flywaydb.core.api.output.MigrateResult;
import org.flywaydb.core.api.resolver.ResolvedMigration;
import org.flywaydb.core.internal.callback.CallbackExecutor;
import org.flywaydb.core.internal.database.base.Connection;
import org.flywaydb.core.internal.database.base.Database;
import org.flywaydb.core.internal.database.base.Schema;
import org.flywaydb.core.internal.exception.FlywayMigrateException;
import org.flywaydb.core.internal.exception.FlywayRollbackFailedException;
import org.flywaydb.core.internal.info.MigrationConfigPrinter;
import org.flywaydb.core.internal.info.MigrationInfoImpl;
import org.flywaydb.core.internal.info.MigrationInfoServiceImpl;
import org.flywaydb.core.internal.jdbc.ExecutionTemplateFactory;
import org.flywaydb.core.internal.resolver.CompositeMigrationResolver;
import org.flywaydb.core.internal.schemahistory.SchemaHistory;
import org.flywaydb.core.internal.util.*;

import java.sql.SQLException;
import java.util.*;

@CustomLog
public class DbMigrate {

    private final Database database;
    private final SchemaHistory schemaHistory;
    /**
     * The schema containing the schema history table.
     */
    private final Schema schema;
    private final CompositeMigrationResolver migrationResolver;
    private final Configuration configuration;
    private final CallbackExecutor<Event> callbackExecutor;
    /**
     * The connection to use to perform the actual database migrations.
     */
    private final Connection connectionUserObjects;
    private MigrateResult migrateResult;
    /**
     * This is used to remember the type of migration between calls to migrateGroup().
     */
    private boolean isPreviousVersioned;
    private final List<ResolvedMigration> appliedResolvedMigrations = new ArrayList<>();
    private final ProgressLogger progress;

    public DbMigrate(final Database database,
        final SchemaHistory schemaHistory,
        final Schema schema,
        final CompositeMigrationResolver migrationResolver,
        final Configuration configuration,
        final CallbackExecutor<Event> callbackExecutor) {
        this.database = database;
        this.connectionUserObjects = database.getMigrationConnection();
        this.schemaHistory = schemaHistory;
        this.schema = schema;
        this.migrationResolver = migrationResolver;
        this.configuration = configuration;
        this.callbackExecutor = callbackExecutor;
        this.progress = configuration.createProgress("migrate");
        callbackExecutor.onMigrationConnectionEvent(Event.AFTER_CONNECT);
    }

    /**
     * Starts the actual migration.
     */
    public MigrateResult migrate() throws FlywayException {
        callbackExecutor.onMigrateOrUndoEvent(Event.BEFORE_MIGRATE);

        migrateResult = CommandResultFactory.createMigrateResult(database.getCatalog(),
            database.getDatabaseType().getName(),
            configuration);

        int count;
        try {

            count = configuration.isGroup() ?
                // When group is active, start the transaction boundary early to
                // ensure that all changes to the schema history table are either committed or rolled back atomically.
                schemaHistory.lock(this::migrateAll, nextPendingMigrationsRequireSessionLock()) :
                // For all regular cases, proceed with the migration as usual.
                migrateAll();

            migrateResult.targetSchemaVersion = getTargetVersion();
            migrateResult.migrationsExecuted = count;

            logSummary(count, migrateResult.getTotalMigrationTime(), migrateResult.targetSchemaVersion);
        } catch (FlywayException e) {
            callbackExecutor.onMigrateOrUndoEvent(Event.AFTER_MIGRATE_ERROR, new MigrateErrorResult(migrateResult, e));
            throw e;
        }

        if (count > 0) {
            callbackExecutor.onMigrateOrUndoEvent(Event.AFTER_MIGRATE_APPLIED);
        }
        callbackExecutor.onMigrateOrUndoEvent(Event.AFTER_MIGRATE);

        return migrateResult;
    }

    private String getTargetVersion() {
        if (!migrateResult.migrations.isEmpty()) {
            for (int i = migrateResult.migrations.size() - 1; i >= 0; i--) {
                final String targetVersion = migrateResult.migrations.get(i).version;
                if (!targetVersion.isEmpty()) {
                    return targetVersion;
                }
            }
        }
        return null;
    }

    private int migrateAll() {
        int total = 0;
        isPreviousVersioned = true;

        if (configuration.isGroup() && !database.supportsDdlTransactions()) {
            LOG.warn(
                "Enabling the 'group' parameter is recommended only for databases that support DDL transactions. Using this parameter with "
                    + database.getDatabaseType().getName()
                    + " may cause undefined behavior in Flyway");
        }

        while (true) {
            final boolean firstRun = total == 0;
            final int count = configuration.isGroup()
                // With group active a lock on the schema history table has already been acquired.
                ? migrateGroup(firstRun)
                // Otherwise acquire the lock now. The lock will be released at the end of each migration.
                : schemaHistory.lock(() -> migrateGroup(firstRun), nextPendingMigrationsRequireSessionLock());

            migrateResult.migrationsExecuted += count;
            total += count;
            if (count == 0) {
                // No further migrations available
                break;
            } else if (configuration.getTarget() == MigrationVersion.NEXT) {
                // With target=next we only execute one migration
                break;
            }
        }

        if (isPreviousVersioned) {
            callbackExecutor.onMigrateOrUndoEvent(Event.AFTER_VERSIONED);
        }

        return total;
    }

    /**
     * Determines, without acquiring the schema history lock, whether the migration(s) about to be locked for
     * require a session-scoped lock rather than a transactional one. With {@code group} disabled, the lock is
     * re-acquired for each individual migration, so only the next pending migration matters. With {@code group}
     * enabled, all pending migrations are applied under a single lock acquisition, so any one of them requiring
     * non-transactional execution means the whole batch does too.
     */
    private boolean nextPendingMigrationsRequireSessionLock() {
        final MigrationInfoServiceImpl infoService = new MigrationInfoServiceImpl(migrationResolver,
            schemaHistory,
            database,
            configuration,
            configuration.getTarget(),
            configuration.isOutOfOrder(),
            ValidatePatternUtils.getIgnoreAllPattern());
        infoService.refresh();

        final MigrationInfoImpl[] pending = infoService.pending();
        if (pending.length == 0) {
            return false;
        }

        return configuration.isGroup()
            ? Arrays.stream(pending)
                .anyMatch(migration -> !migration.getResolvedMigration().getExecutor().canExecuteInTransaction())
            : !pending[0].getResolvedMigration().getExecutor().canExecuteInTransaction();
    }

    /**
     * Migrate a group of one (group = false) or more (group = true) migrations.
     *
     * @param firstRun Whether this is the first time this code runs in this migration run.
     * @return The number of newly applied migrations.
     */
    private Integer migrateGroup(final boolean firstRun) {
        final MigrationInfoServiceImpl infoService = new MigrationInfoServiceImpl(migrationResolver,
            schemaHistory,
            database,
            configuration,
            configuration.getTarget(),
            configuration.isOutOfOrder(),
            ValidatePatternUtils.getIgnoreAllPattern());
        infoService.refresh();

        final MigrationInfo current = infoService.current();
        final MigrationVersion currentSchemaVersion = current == null ? MigrationVersion.EMPTY : current.getVersion();
        if (firstRun) {
            LOG.info("Current version of schema " + schema + ": " + currentSchemaVersion);

            final MigrationVersion schemaVersionToOutput = currentSchemaVersion == null
                ? MigrationVersion.EMPTY
                : currentSchemaVersion;
            migrateResult.initialSchemaVersion = schemaVersionToOutput.getVersion();

            if (configuration.isOutOfOrder()) {
                LOG.info("outOfOrder mode is active. Migration of schema " + schema + " may not be reproducible.");
            }

            MigrationConfigPrinter.printIfNoOnDiskMigrations(LOG, infoService.all(), configuration);
        }

        final MigrationInfo[] future = infoService.future();
        if (future.length > 0) {
            final List<MigrationInfo> resolved = Arrays.asList(infoService.resolved());
            Collections.reverse(resolved);
            if (resolved.isEmpty()) {
                LOG.error("Schema "
                    + schema
                    + " has version "
                    + currentSchemaVersion
                    + ", but no migration could be resolved in the configured locations !");
            } else {
                for (final MigrationInfo migrationInfo : resolved) {
                    // Only consider versioned migrations
                    if (migrationInfo.getVersion() != null) {
                        LOG.warn("Schema "
                            + schema
                            + " has a version ("
                            + currentSchemaVersion
                            + ") that is newer than the latest available migration ("
                            + migrationInfo.getVersion()
                            + ") !");
                        break;
                    }
                }
            }
        }

        final MigrationInfoImpl[] failed = infoService.failed();
        if (failed.length > 0) {
            if ((failed.length == 1)
                && (failed[0].getState() == MigrationState.FUTURE_FAILED)
                && ValidatePatternUtils.isFutureIgnored(configuration.getIgnoreMigrationPatterns())) {
                LOG.warn("Schema "
                    + schema
                    + " contains a failed future migration to version "
                    + failed[0].getVersion()
                    + " !");
            } else {
                final boolean inTransaction = failed[0].canExecuteInTransaction();
                if (failed[0].getVersion() == null) {
                    throw new FlywayMigrateException(failed[0],
                        "Schema "
                            + schema
                            + " contains a failed repeatable migration ("
                            + doQuote(failed[0].getDescription())
                            + ") !",
                        inTransaction,
                        migrateResult);
                }
                throw new FlywayMigrateException(failed[0],
                    "Schema " + schema + " contains a failed migration to version " + failed[0].getVersion() + " !",
                    inTransaction,
                    migrateResult);
            }
        }

        Arrays.stream(infoService.pending()).forEach(migrateResult::putPendingMigration);

        final LinkedHashMap<MigrationInfoImpl, Boolean> group = new LinkedHashMap<>();
        for (final MigrationInfoImpl pendingMigration : infoService.pending()) {
            if (appliedResolvedMigrations.contains(pendingMigration.getResolvedMigration())) {
                continue;
            }

            final boolean isOutOfOrder = pendingMigration.getVersion() != null
                && pendingMigration.getVersion().compareTo(currentSchemaVersion) < 0;

            group.put(pendingMigration, isOutOfOrder);

            if (!configuration.isGroup()) {
                // Only include one pending migration if group is disabled
                break;
            }
        }

        if (!group.isEmpty()) {
            applyMigrations(group, configuration.isSkipExecutingMigrations());
        }
        return group.size();
    }

    private void logSummary(final int migrationSuccessCount, final long executionTime, final String targetVersion) {
        if (migrationSuccessCount == 0) {
            LOG.info("Schema " + schema + " is up to date. No migration necessary.");
            return;
        }

        final String targetText = (targetVersion != null) ? ", now at version v" + targetVersion : "";

        final String migrationText = "migration" + StringUtils.pluralizeSuffix(migrationSuccessCount);

        LOG.info("Successfully applied "
            + migrationSuccessCount
            + " "
            + migrationText
            + " to schema "
            + schema
            + targetText
            + " (execution time "
            + TimeFormat.format(executionTime)
            + ")");
    }

    /**
     * Applies this migration to the database. The migration state and the execution time are updated accordingly.
     */
    private void applyMigrations(final LinkedHashMap<MigrationInfoImpl, Boolean> group,
        final boolean skipExecutingMigrations) {
        final boolean executeGroupInTransaction = isExecuteGroupInTransaction(group);
        final StopWatch stopWatch = new StopWatch();
        try {
            if (executeGroupInTransaction) {
                ExecutionTemplateFactory.createExecutionTemplate(connectionUserObjects.getJdbcConnection(), database)
                    .execute(() -> {
                        doMigrateGroup(group, stopWatch, skipExecutingMigrations, true);
                        return null;
                    });
            } else {
                doMigrateGroup(group, stopWatch, skipExecutingMigrations, false);
            }
        } catch (FlywayMigrateException e) {
            final MigrationInfo migration = e.getMigration();
            final String failedMsg = "Migration of " + toMigrationText(migration,
                e.isExecutableInTransaction(),
                e.isOutOfOrder()) + " failed!";
            stopWatch.stop();
            final int executionTime = (int) stopWatch.getTotalTimeMillis();

            migrateResult.putFailedMigration(migration, executionTime);

            if (database.supportsDdlTransactions() && executeGroupInTransaction) {
                if (ExceptionUtils.exceptionHasSuppressedOf(e, FlywayRollbackFailedException.class)) {
                    // Flyway is unable to determine the rollback state precisely, so we deliberately only log the result
                    LOG.error(failedMsg);
                } else {
                    LOG.error(failedMsg + " Changes successfully rolled back.");
                    migrateResult.markAsRolledBack(group.keySet().stream().toList());
                }
            } else {
                LOG.error(failedMsg + " Please restore backups and roll back database and code!");
                schemaHistory.addAppliedMigration(migration.getVersion(),
                    migration.getDescription(),
                    migration.getType(),
                    migration.getScript(),
                    migration.getChecksum(),
                    executionTime,
                    false);
            }
            throw e;
        }
    }

    private boolean isExecuteGroupInTransaction(final LinkedHashMap<MigrationInfoImpl, Boolean> group) {
        boolean executeGroupInTransaction = true;
        boolean first = true;

        for (final Map.Entry<MigrationInfoImpl, Boolean> entry : group.entrySet()) {
            final ResolvedMigration resolvedMigration = entry.getKey().getResolvedMigration();
            final boolean inTransaction = resolvedMigration.getExecutor().canExecuteInTransaction();

            if (first) {
                executeGroupInTransaction = inTransaction;
                first = false;
                continue;
            }

            if (!configuration.isMixed() && executeGroupInTransaction != inTransaction) {
                throw new FlywayMigrateException(entry.getKey(),
                    "Detected both transactional and non-transactional migrations within the same migration group"
                        + " (even though mixed is false). First offending migration: "
                        + doQuote((resolvedMigration.getVersion() == null ? "" : resolvedMigration.getVersion()) + (
                        StringUtils.hasLength(resolvedMigration.getDescription())
                            ? " " + resolvedMigration.getDescription()
                            : ""))
                        + (inTransaction ? "" : " [non-transactional]"),
                    inTransaction,
                    migrateResult);
            }

            executeGroupInTransaction &= inTransaction;
        }

        return executeGroupInTransaction;
    }

    private void doMigrateGroup(final LinkedHashMap<MigrationInfoImpl, Boolean> group,
        final StopWatch stopWatch,
        final boolean skipExecutingMigrations,
        final boolean isExecuteInTransaction) {
        final Context context = new Context() {
            @Override
            public Configuration getConfiguration() {
                return configuration;
            }

            @Override
            public java.sql.Connection getConnection() {
                return connectionUserObjects.getJdbcConnection();
            }
        };

        progress.pushSteps(group.size());
        for (final Map.Entry<MigrationInfoImpl, Boolean> entry : group.entrySet()) {
            final MigrationInfoImpl migration = entry.getKey();
            final boolean isOutOfOrder = entry.getValue();

            final String migrationText = toMigrationText(migration, migration.canExecuteInTransaction(), isOutOfOrder);

            stopWatch.start();

            if (isPreviousVersioned && migration.getVersion() == null) {
                callbackExecutor.onMigrateOrUndoEvent(Event.AFTER_VERSIONED);
                callbackExecutor.onMigrateOrUndoEvent(Event.BEFORE_REPEATABLES);
                isPreviousVersioned = false;
            }

            if (skipExecutingMigrations) {
                LOG.debug("Skipping execution of migration of " + migrationText);
                progress.log("Skipping migration of " + migration.getScript());
            } else {
                LOG.debug("Starting migration of " + migrationText + " ...");
                progress.log("Starting migration of " + migration.getScript() + " ...");

                connectionUserObjects.restoreOriginalState();
                connectionUserObjects.changeCurrentSchemaTo(schema);

                try {
                    callbackExecutor.setMigrationInfo(migration);
                    callbackExecutor.onEachMigrateOrUndoEvent(Event.BEFORE_EACH_MIGRATE);
                    try {
                        LOG.info("Migrating " + migrationText);
                        progress.log("Migrating " + migration.getScript());

                        // With single connection databases we need to manually disable the transaction for the
                        // migration as it is turned on for schema history changes
                        final boolean oldAutoCommit = context.getConnection().getAutoCommit();
                        if (database.useSingleConnection() && !isExecuteInTransaction) {
                            context.getConnection().setAutoCommit(true);
                        }
                        migration.getResolvedMigration().getExecutor().execute(context);
                        if (database.useSingleConnection() && !isExecuteInTransaction) {
                            context.getConnection().setAutoCommit(oldAutoCommit);
                        }

                        appliedResolvedMigrations.add(migration.getResolvedMigration());
                    } catch (FlywayException e) {
                        callbackExecutor.onEachMigrateOrUndoEvent(Event.AFTER_EACH_MIGRATE_ERROR);
                        throw new FlywayMigrateException(migration,
                            isOutOfOrder,
                            e,
                            migration.canExecuteInTransaction(),
                            migrateResult);
                    } catch (SQLException e) {
                        callbackExecutor.onEachMigrateOrUndoEvent(Event.AFTER_EACH_MIGRATE_ERROR);
                        throw new FlywayMigrateException(migration,
                            isOutOfOrder,
                            e,
                            migration.canExecuteInTransaction(),
                            migrateResult);
                    }

                    LOG.debug("Successfully completed migration of " + migrationText);
                    progress.log("Successfully completed migration of " + migration.getScript());
                    callbackExecutor.onEachMigrateOrUndoEvent(Event.AFTER_EACH_MIGRATE);
                } finally {
                    callbackExecutor.setMigrationInfo(null);
                }
            }

            stopWatch.stop();
            final int executionTime = (int) stopWatch.getTotalTimeMillis();

            migrateResult.migrations.add(CommandResultFactory.createMigrateOutput(migration, executionTime, null));
            migrateResult.putSuccessfulMigration(migration, executionTime);

            schemaHistory.addAppliedMigration(migration.getVersion(),
                migration.getDescription(),
                migration.getType(),
                migration.getScript(),
                migration.getResolvedMigration().getChecksum(),
                executionTime,
                true);
        }
    }

    private String toMigrationText(final MigrationInfo migration,
        final boolean canExecuteInTransaction,
        final boolean isOutOfOrder) {
        final String migrationText;
        if (migration.getVersion() != null) {
            migrationText = "schema " + schema + " to version " + doQuote(migration.getVersion()
                + (StringUtils.hasLength(migration.getDescription()) ? " - " + migration.getDescription() : "")) + (
                isOutOfOrder
                    ? " [out of order]"
                    : "") + (canExecuteInTransaction ? "" : " [non-transactional]");
        } else {
            migrationText = "schema " + schema + " with repeatable migration " + doQuote(migration.getDescription()) + (
                canExecuteInTransaction
                    ? ""
                    : " [non-transactional]");
        }
        return migrationText;
    }

    private String doQuote(final String text) {
        return "\"" + text + "\"";
    }
}
