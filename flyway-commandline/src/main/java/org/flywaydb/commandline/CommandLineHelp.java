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
package org.flywaydb.commandline;

import java.util.ArrayList;
import java.util.List;
import lombok.CustomLog;
import org.flywaydb.commandline.configuration.CommandLineArguments;
import org.flywaydb.core.extensibility.CommandExtension;
import org.flywaydb.core.extensibility.ConfigurationParameter;
import org.flywaydb.core.internal.configuration.CoreConfigurationParameters;
import org.flywaydb.core.internal.configuration.HelpText;
import org.flywaydb.core.internal.plugin.PluginRegister;
import org.flywaydb.core.internal.util.FlywayDbWebsiteLinks;
import org.flywaydb.core.internal.util.Pair;
import org.flywaydb.core.internal.util.StringUtils;

@CustomLog
public class CommandLineHelp {
    public static boolean printHelp(final CommandLineArguments commandLineArguments,
        final PluginRegister pluginRegister) {
        final StringBuilder helpText = new StringBuilder();
        final CommandLineArguments.PrintUsage result = commandLineArguments.shouldPrintUsage(helpText);

        if (result == CommandLineArguments.PrintUsage.PRINT_NONE) {
            return false;
        } else {
            if (StringUtils.hasText(helpText.toString())) {
                LOG.info(helpText.toString());
            } else {
                printUsage(result == CommandLineArguments.PrintUsage.PRINT_ORIGINAL, pluginRegister);
            }
            return true;
        }
    }

    private static void printUsage(final Boolean fullVersion, final PluginRegister pluginRegister) {
        final HelpText help = new HelpText();
        final List<String> usage = List.of("flyway [options] [command]", "flyway help [command]");
        help.setUsage(usage);

        if (fullVersion) {
            final String additionalInfo = "By default, the configuration will be read from conf/flyway.toml file.\n"
                + "Options passed from the command-line override the configuration.";
            help.setAdditionalInfo(additionalInfo);
        }

        final List<Pair<String, String>> commands = new ArrayList<>(pluginRegister.getInstancesOf(CommandExtension.class)
            .stream()
            .flatMap(e -> e.getUsage()
                .stream()
                .map(p -> e.inPreview() ? Pair.of(p.getLeft() + " (preview)", p.getRight()) : p))
            .toList());
        commands.add(Pair.of("help", "Print this usage info and exit"));

        help.setCommands(commands);

        final List<ConfigurationParameter> parameters = new ArrayList<>();
        if (fullVersion) {
            parameters.addAll(allParameters());
        } else {
            parameters.addAll(driverParameters());
            parameters.add(new ConfigurationParameter("(To see all configuration options please run flyway --help)",
                null,
                false));
        }
        help.setParameters(parameters);

        final List<ConfigurationParameter> flags = List.of(new ConfigurationParameter("-X",
                "Print debug output",
                false),
            new ConfigurationParameter("-q", "Suppress all output, except for errors and warnings", false),
            new ConfigurationParameter("--help, -h, -?", "Print this usage info and exit", false));
        help.setFlags(flags);

        final List<String> examples = List.of(
            "flyway -user=myuser -password=s3cr3t -url=jdbc:h2:mem -placeholders.abc=def migrate",
            "flyway help check");
        help.setExamples(examples);
        help.setDocumentationLink(FlywayDbWebsiteLinks.USAGE_COMMANDLINE);

        LOG.info(help.getText());
    }

    private static List<ConfigurationParameter> driverParameters() {
        return CoreConfigurationParameters.getConfigurationParameters(CoreConfigurationParameters.DRIVER,
            CoreConfigurationParameters.URL,
            CoreConfigurationParameters.USER,
            CoreConfigurationParameters.PASSWORD);
    }

    private static List<ConfigurationParameter> allParameters() {
        return CoreConfigurationParameters.getConfigurationParameters(CoreConfigurationParameters.values());
    }
}
