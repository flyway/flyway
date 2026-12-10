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

import static org.flywaydb.commandline.command.CommandLineEnvironmentGroupPlanner.configurationForEnvironmentInGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import lombok.CustomLog;
import lombok.Getter;
import org.flywaydb.commandline.ExitCodes;
import org.flywaydb.commandline.configuration.CommandLineArguments;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.output.HtmlResult;
import org.flywaydb.core.api.output.OperationResult;
import org.flywaydb.core.internal.exception.FlywayMigrateException;

@CustomLog
public class EnvironmentRunContext {
    private final Configuration groupConfiguration;
    @Getter
    private final String environment;
    private final CommandLineArguments commandLineArguments;
    @Getter
    private Flyway flyway;
    @Getter
    private final List<CommandRun> commandRuns = new ArrayList<>();

    public record CommandRun(String operation,
                             OperationResult result,
                             Exception exception,
                             Integer exitCode,
                             boolean skipped) {}

    public EnvironmentRunContext(final Configuration groupConfiguration,
        final String environment,
        final CommandLineArguments commandLineArguments) {
        this.groupConfiguration = groupConfiguration;
        this.environment = environment;
        this.commandLineArguments = commandLineArguments;
    }

    public OperationResult run(final String operation, final BiConsumer<Configuration, String> beforeRun) {
        if (flyway == null) {
            final Configuration configuration = configurationForEnvironmentInGroup(groupConfiguration, environment);
            flyway = Flyway.configure(configuration.getClassLoader()).configuration(configuration).load();
        }
        beforeRun.accept(flyway.getConfiguration(), operation);
        final CommandLineOperationRunner operationRunner = new CommandLineOperationRunner(flyway,
            commandLineArguments,
            flyway.getConfiguration());
        return operationRunner.run(operation);
    }

    public boolean shouldSkip() {
        return commandRuns.stream().anyMatch(EnvironmentRunContext::stopsLaterCommands);
    }

    private static boolean stopsLaterCommands(final CommandRun run) {
        return run.exception() != null && (run.result() == null
            || run.result() instanceof final HtmlResult htmlResult
            && htmlResult.exceptionObject instanceof FlywayMigrateException);
    }

    public void recordSkipped(final String operation) {
        LOG.warn("Skipping '"
            + operation
            + "' on environment '"
            + environment
            + "' because an earlier command failed there.");
        commandRuns.add(new CommandRun(operation, null, null, null, true));
    }

    public void record(final String operation, final OperationResult result, final Exception exception) {
        if (exception != null) {
            LOG.error("Environment '" + environment + "' failed: " + exception.getMessage());
        }
        final int exitCode = exception == null ? 0 : ExitCodes.forException(exception);
        commandRuns.add(new CommandRun(operation, result, exception, exitCode, false));
    }
}
