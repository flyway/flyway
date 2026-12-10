/*-
 * ========================LICENSE_START=================================
 * flyway-commandline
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
package org.flywaydb.commandline.command;

import static org.flywaydb.core.internal.util.TelemetryUtils.getTelemetryManager;

import java.util.Optional;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.flywaydb.commandline.configuration.CommandLineArguments;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationFilter;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.output.ErrorOutput;
import org.flywaydb.core.api.output.HtmlResult;
import org.flywaydb.core.api.output.InfoResult;
import org.flywaydb.core.api.output.OperationResult;
import org.flywaydb.core.extensibility.CommandExtension;
import org.flywaydb.core.extensibility.EventTelemetryModel;
import org.flywaydb.core.extensibility.InfoTelemetryModel;
import org.flywaydb.core.internal.command.BaselineCommandExtension;
import org.flywaydb.core.internal.command.InfoCommandExtension;
import org.flywaydb.core.internal.command.MigrateCommandExtension;
import org.flywaydb.core.internal.command.RepairCommandExtension;
import org.flywaydb.core.internal.command.ValidateCommandExtension;
import org.flywaydb.core.internal.command.clean.CleanCommandExtension;
import org.flywaydb.core.internal.exception.FlywayMigrateException;
import org.flywaydb.core.internal.info.MigrationConfigPrinter;
import org.flywaydb.core.internal.info.MigrationFilterImpl;
import org.flywaydb.core.internal.info.MigrationInfoDumper;
import org.flywaydb.core.internal.util.CommandExtensionUtils;
import org.flywaydb.core.internal.util.TelemetryUtils;

@CustomLog
@RequiredArgsConstructor
public class CommandLineOperationRunner {
    private final Flyway flyway;
    private final CommandLineArguments commandLineArguments;
    private final Configuration configuration;

    public OperationResult run(final String operation) {
        return switch (operation) {
            case "clean" -> flyway.clean();
            case "baseline" -> flyway.baseline();
            case "migrate" -> migrate();
            case "validate" -> validate();
            case "info" -> info();
            case "repair" -> flyway.repair();
            case "undo" -> flyway.undo();
            default -> CommandExtensionUtils.runCommandExtension(configuration,
                operation,
                commandLineArguments.getFlags());
        };
    }

    public static Optional<CommandExtension<?>> findCommandExtension(final String operation,
        final Configuration configuration) {
        return switch (operation) {
            case "clean" -> Optional.of(new CleanCommandExtension());
            case "baseline" -> Optional.of(new BaselineCommandExtension());
            case "migrate" -> Optional.of(new MigrateCommandExtension());
            case "validate" -> Optional.of(new ValidateCommandExtension());
            case "info" -> Optional.of(new InfoCommandExtension());
            case "repair" -> Optional.of(new RepairCommandExtension());
            default -> configuration.getPluginRegister()
                .getInstancesOf(CommandExtension.class)
                .stream()
                .filter(extension -> extension.handlesCommand(operation))
                .<CommandExtension<?>>map(extension -> extension)
                .findFirst();
        };
    }

    private OperationResult migrate() {
        try {
            return flyway.migrate();
        } catch (final FlywayMigrateException e) {
            final HtmlResult result = ErrorOutput.fromMigrateException(e);
            result.setException(e);
            return result;
        }
    }

    private OperationResult validate() {
        try (final EventTelemetryModel telemetryModel = new EventTelemetryModel("validate", getTelemetryManager(configuration))) {
            try {
                if (commandLineArguments.shouldOutputJson()) {
                    return flyway.validateWithResult();
                }
                flyway.validate();
                return null;
            } catch (final Exception e) {
                telemetryModel.setException(e);
                throw e;
            }
        }
    }

    private OperationResult info() {
        try (final InfoTelemetryModel infoTelemetryModel = new InfoTelemetryModel(getTelemetryManager(configuration))) {
            try {
                final MigrationInfoService info = flyway.info();
                final MigrationInfo current = info.current();
                final MigrationVersion currentSchemaVersion = current == null
                    ? MigrationVersion.EMPTY
                    : current.getVersion();

                final MigrationVersion schemaVersionToOutput = currentSchemaVersion == null
                    ? MigrationVersion.EMPTY
                    : currentSchemaVersion;
                LOG.info("Schema version: " + schemaVersionToOutput);
                LOG.info("");

                final MigrationFilter filter = new MigrationFilterImpl(commandLineArguments.getInfoSinceDate(),
                    commandLineArguments.getInfoUntilDate(),
                    commandLineArguments.getInfoSinceVersion(),
                    commandLineArguments.getInfoUntilVersion(),
                    commandLineArguments.getInfoOfState());
                final InfoResult result = info.getInfoResult(filter);
                final MigrationInfo[] infos = info.all(filter);
                MigrationConfigPrinter.printIfNoOnDiskMigrations(LOG, infos, configuration);

                if (commandLineArguments.isFilterOnMigrationIds()) {
                    //Must use System.out here rather than LOG.info because LogCreator is empty.
                    System.out.print(MigrationInfoDumper.dumpToMigrationIds(infos));
                } else {
                    LOG.info(MigrationInfoDumper.dumpToAsciiTable(infos));
                }

                infoTelemetryModel.setNumberOfMigrations(result.migrations.size());
                infoTelemetryModel.setNumberOfPendingMigrations((int) result.migrations.stream()
                    .filter(m -> "Pending".equals(m.state))
                    .count());
                infoTelemetryModel.setOldestMigrationInstalledOnUTC(TelemetryUtils.getOldestMigration(result.migrations));
                return result;
            } catch (final Exception e) {
                infoTelemetryModel.setException(e);
                throw e;
            }
        }
    }
}
