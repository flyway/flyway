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

import java.util.List;
import java.util.Map;
import org.flywaydb.commandline.configuration.CommandLineArguments;
import org.flywaydb.core.api.CoreErrorCode;
import org.flywaydb.core.api.ErrorCode;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.extensibility.CommandExtension;
import org.flywaydb.core.extensibility.EnvironmentGroupBehavior;
import org.flywaydb.core.internal.configuration.models.ConfigurationModel;

public class CommandLineEnvironmentGroupPlanner {
    public static void checkEnvironmentGroupSupported(final CommandLineArguments commandLineArguments,
        final Configuration configuration) {
        final String environmentGroup = configuration.getCurrentEnvironmentGroupName();
        final List<String> operations = commandLineArguments.getOperations();
        final List<String> unsupportedOperations = operations.stream()
            .filter(operation -> !commandSupportsEnvironmentGroups(operation, configuration))
            .toList();
        if (unsupportedOperations.size() == operations.size()) {
            throw new FlywayException("Environment group '"
                + environmentGroup
                + "' is set, but none of these commands support environment groups: "
                + String.join(" ", operations)
                + ". Set an environment instead.", CoreErrorCode.CONFIGURATION);
        }
        if (!unsupportedOperations.isEmpty()) {
            throw new FlywayException("Environment group '"
                + environmentGroup
                + "' is set, but commands that support environment groups cannot be chained with commands that don't: "
                + String.join(" ", unsupportedOperations)
                + ". Run them separately.", CoreErrorCode.CONFIGURATION);
        }

        if (commandLineArguments.isFilterOnMigrationIds()) {
            throw new FlywayException("Environment group '"
                + environmentGroup
                + "' cannot be used with -migrationIds yet. Set an environment instead.",
                CoreErrorCode.CONFIGURATION);
        }

        if (configuration.getEnvironmentNamesInGroup(environmentGroup).isEmpty()) {
            throw new FlywayException("Environment group '" + environmentGroup + "' has no environments.",
                CoreErrorCode.CONFIGURATION);
        }
    }

    public static Configuration configurationForEnvironmentInGroup(final Configuration configuration,
        final String environment) {
        final ClassicConfiguration environmentConfiguration = new ClassicConfiguration(configuration);
        environmentConfiguration.setEnvironment(environment);
        environmentConfiguration.reloadPluginConfiguration();
        return environmentConfiguration;
    }

    public static Configuration configurationWithoutEnvironmentGroup(final Configuration configuration) {
        final ClassicConfiguration configurationWithoutGroup = new ClassicConfiguration(configuration);
        configurationWithoutGroup.setEnvironmentGroup(null);
        return configurationWithoutGroup;
    }

    public static Configuration configurationWithoutEnvironment(final Configuration configuration) {
        final ClassicConfiguration configurationWithoutEnvironment = new ClassicConfiguration(configuration);
        configurationWithoutEnvironment.setEnvironmentGroup(null);
        configurationWithoutEnvironment.setEnvironment(ConfigurationModel.DEFAULT_ENVIRONMENT);
        configurationWithoutEnvironment.reloadPluginConfiguration();
        return configurationWithoutEnvironment;
    }

    public static boolean runsOnceWithoutEnvironment(final String operation, final Configuration configuration) {
        return environmentGroupBehavior(operation, configuration) == EnvironmentGroupBehavior.ONCE_WITHOUT_ENVIRONMENT;
    }

    public static boolean allRunOnceWithoutEnvironment(final CommandLineArguments commandLineArguments,
        final Configuration configuration) {
        return commandLineArguments.getOperations()
            .stream()
            .allMatch(operation -> runsOnceWithoutEnvironment(operation, configuration));
    }

    public static FlywayException environmentGroupFailure(final String environmentGroup,
        final int environmentCount,
        final Map<String, Exception> failures) {
        final Exception firstFailure = failures.values().iterator().next();
        final ErrorCode errorCode = firstFailure instanceof final FlywayException flywayException
            ? flywayException.getErrorCode()
            : CoreErrorCode.ERROR;
        final FlywayException summary = new FlywayException("Environment group '"
            + environmentGroup
            + "': "
            + failures.size()
            + " of "
            + environmentCount
            + " environments failed: "
            + String.join(", ", failures.keySet()), errorCode);
        failures.values().forEach(summary::addSuppressed);
        return summary;
    }

    private static boolean commandSupportsEnvironmentGroups(final String operation, final Configuration configuration) {
        return environmentGroupBehavior(operation, configuration) != EnvironmentGroupBehavior.REJECT;
    }

    private static EnvironmentGroupBehavior environmentGroupBehavior(final String operation,
        final Configuration configuration) {
        return CommandLineOperationRunner.findCommandExtension(operation, configuration)
            .map(CommandExtension::getEnvironmentGroupBehavior)
            .orElse(EnvironmentGroupBehavior.REJECT);
    }
}
