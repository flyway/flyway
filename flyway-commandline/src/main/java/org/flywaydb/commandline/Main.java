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

import static org.flywaydb.commandline.CommandLineHelp.printHelp;
import static org.flywaydb.commandline.CommandLineJsonResultPrinter.printJson;
import static org.flywaydb.commandline.MavenVersionChecker.printUpdateMessage;
import static org.flywaydb.commandline.ThreadUtils.terminate;
import static org.flywaydb.commandline.command.CommandLineEnvironmentGroupPlanner.allRunOnceWithoutEnvironment;
import static org.flywaydb.commandline.command.CommandLineEnvironmentGroupPlanner.checkEnvironmentGroupSupported;
import static org.flywaydb.commandline.command.CommandLineEnvironmentGroupPlanner.configurationWithoutEnvironment;
import static org.flywaydb.commandline.command.CommandLineEnvironmentGroupPlanner.configurationWithoutEnvironmentGroup;
import static org.flywaydb.commandline.command.CommandLineEnvironmentGroupPlanner.environmentGroupFailure;
import static org.flywaydb.commandline.command.CommandLineEnvironmentGroupPlanner.runsOnceWithoutEnvironment;
import static org.flywaydb.commandline.logging.LoggingUtils.getLogCreator;
import static org.flywaydb.commandline.logging.LoggingUtils.initLogging;
import static org.flywaydb.core.internal.logging.PreviewFeatureWarning.ENVIRONMENT_GROUPS;
import static org.flywaydb.core.internal.logging.PreviewFeatureWarning.logPreviewFeature;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.flywaydb.commandline.callback.CommandlineCallbackExecutor;
import org.flywaydb.commandline.command.CommandLineOperationRunner;
import org.flywaydb.commandline.command.EnvironmentGroupResult;
import org.flywaydb.commandline.command.EnvironmentGroupResult.EnvironmentResult;
import org.flywaydb.commandline.command.EnvironmentRunContext;
import org.flywaydb.commandline.configuration.CommandLineArguments;
import org.flywaydb.commandline.configuration.ConfigurationManagerImpl;
import org.flywaydb.commandline.logging.console.ConsoleLog.Level;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.FlywayTelemetryManager;
import org.flywaydb.core.ProgressLoggerJsonFactory;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Event;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.logging.Log;
import org.flywaydb.core.api.logging.LogFactory;
import org.flywaydb.core.api.output.CompositeResult;
import org.flywaydb.core.api.output.ErrorOutput;
import org.flywaydb.core.api.output.HtmlResult;
import org.flywaydb.core.api.output.OperationResult;
import org.flywaydb.core.extensibility.EventTelemetryModel;
import org.flywaydb.core.extensibility.LicenseGuard;
import org.flywaydb.core.internal.configuration.ConfigUtils;
import org.flywaydb.core.internal.exception.FlywayMigrateException;
import org.flywaydb.core.internal.license.FlywayExpiredLicenseKeyException;
import org.flywaydb.core.internal.logging.EvolvingLog;
import org.flywaydb.core.internal.logging.buffered.BufferedLog;
import org.flywaydb.core.internal.plugin.PluginRegister;
import org.flywaydb.core.internal.reports.ReportGenerationOutput;
import org.flywaydb.core.internal.reports.ReportGenerationOutputMerger;
import org.flywaydb.core.internal.reports.ResultReportGenerator;
import org.flywaydb.core.internal.util.CommandExtensionUtils;
import org.flywaydb.core.internal.util.FlywayDbWebsiteLinks;
import org.flywaydb.core.utilities.progresslogger.ProgressLoggerJson;
import tools.jackson.core.JacksonException;

public class Main {
    private static Log LOG;
    private static final PluginRegister PLUGIN_REGISTER = new PluginRegister();
    private static boolean hasPrintedLicense;
    private static final String DEBUG_FLAG_SUGGESTION = "Run with -X to see debug output.";

    public static void main(final String[] args) throws Exception {
        int exitCode = 0;
        JavaVersionPrinter.printJavaVersion();

        final var telemetryStartSpan = new EventTelemetryModel("telemetry-startup", null);
        final var flywayTelemetryManager = PLUGIN_REGISTER.getInstanceOf(FlywayTelemetryManager.class);
        final var flywayTelemetryHandle = flywayTelemetryManager.start(telemetryStartSpan.getStartTime());
        telemetryStartSpan.setId(flywayTelemetryManager.startEvent(telemetryStartSpan));
        flywayTelemetryManager.logEvent(telemetryStartSpan);

        try {
            final CommandLineArguments commandLineArguments = new CommandLineArguments(PLUGIN_REGISTER, args);
            LOG = initLogging(Main.class, commandLineArguments);
            ProgressLoggerJsonFactory.setSupplier(ProgressLoggerJson::new);

            try {
                ReportGenerationOutput reportGenerationOutput = new ReportGenerationOutput();
                Configuration configuration;

                try (final var ignored = new EventTelemetryModel("parse-args", flywayTelemetryManager)) {
                    commandLineArguments.validate();
                    LogFactory.setLogLevel(commandLineArguments.getLogLevel().toLogLevel());
                    LogFactory.setJsonLogsEnabled(commandLineArguments.shouldOutputLogsInJson());

                    if (printHelp(commandLineArguments, PLUGIN_REGISTER)) {
                        terminate(0, flywayTelemetryHandle);
                        return;
                    }
                    configuration = new ConfigurationManagerImpl().getConfiguration(commandLineArguments);
                    ProxyDiagnostics.logEffectiveProxyState();
                    flywayTelemetryManager.notifyPermitChanged(LicenseGuard.getPermit(configuration));
                    flywayTelemetryManager.notifyRootConfigChanged(configuration);
                }

                final CompletableFuture<String> updateCheckFuture = commandLineArguments.skipCheckForUpdate()
                    || "json".equalsIgnoreCase(configuration.getModernConfig().getFlyway().getOutputType())
                    ? CompletableFuture.completedFuture(null)
                    : CompletableFuture.supplyAsync(() -> {
                        try (final var ignored = new EventTelemetryModel("check-for-update", flywayTelemetryManager)) {
                            return new MavenVersionChecker().checkForVersionUpdates();
                        }
                    });

                final OperationResult result;
                if (allRunOnceWithoutEnvironment(commandLineArguments, configuration)) {
                    final Configuration onceConfiguration = configurationWithoutEnvironment(configuration);
                    result = executeEachCommandOnceWithoutEnvironment(commandLineArguments, onceConfiguration);
                    reportGenerationOutput = runReportGenerators(result, onceConfiguration);
                    throwResultException(result);
                } else if (ConfigUtils.isEnvironmentGroupRun(configuration)) {
                    result = executeEachCommandAcrossEnvironmentGroup(commandLineArguments, configuration);
                } else {
                    result = executeFlyway(commandLineArguments, commandLineArguments.getOperations(), configuration);
                    reportGenerationOutput = runReportGenerators(result, configuration);
                    throwResultException(result);
                }

                if (commandLineArguments.shouldOutputJson()) {
                    printJson(commandLineArguments, result, reportGenerationOutput.reportDetails);
                }

                printUpdateMessage(updateCheckFuture);
            } catch (final Exception e) {
                final OperationResult errorOutput = ErrorOutput.toOperationResult(e);
                printError(commandLineArguments, e, errorOutput);
                exitCode = ExitCodes.forException(e);
            } finally {
                flushLog(commandLineArguments);
            }
        } finally {
            terminate(exitCode, flywayTelemetryHandle);
        }
    }

    private static ReportGenerationOutput runReportGenerators(final OperationResult result,
        final Configuration configuration) {
        ReportGenerationOutput reportGenerationOutput = new ReportGenerationOutput();
        final var callbackExecutor = new CommandlineCallbackExecutor<>(configuration, Event.class);
        final List<ResultReportGenerator> reportGenerators = PLUGIN_REGISTER.getInstancesOf(
            ResultReportGenerator.class);
        for (final ResultReportGenerator resultReportGenerator : reportGenerators) {
            final ReportGenerationOutput output = resultReportGenerator.generateReport(result, configuration);
            reportGenerationOutput = ReportGenerationOutputMerger.merge(reportGenerationOutput, output);
        }

        callbackExecutor.onReportGeneratedEvent(Event.AFTER_REPORT_GENERATED, reportGenerationOutput.reportDetails);
        return reportGenerationOutput;
    }

    private static void printLicenseInfo(final Configuration configuration, final String operation) {
        if (!hasPrintedLicense && !"auth".equals(operation)) {
            try {
                LicenseGuard.getPermit(configuration).print();
                LOG.info("See release notes here: " + FlywayDbWebsiteLinks.RELEASE_NOTES);
            } catch (final FlywayExpiredLicenseKeyException e) {
                LOG.error(e.getMessage());
            }
            for (final String warning : LicenseGuard.consumeDeferredWarnings(configuration)) {
                LOG.warn(warning);
            }
            hasPrintedLicense = true;
        }
    }

    private static OperationResult executeEachCommandOnceWithoutEnvironment(
        final CommandLineArguments commandLineArguments,
        final Configuration configuration) {
        LogFactory.setConfiguration(configuration);
        final List<String> operations = commandLineArguments.getOperations();
        if (operations.size() == 1) {
            final String operation = operations.get(0);
            printLicenseInfo(configuration, operation);
            return CommandExtensionUtils.runCommandExtension(configuration, operation, commandLineArguments.getFlags());
        }
        final Collection<OperationResult> individualResults = new ArrayList<>(operations.size());
        for (final String operation : operations) {
            printLicenseInfo(configuration, operation);
            final OperationResult operationResult = CommandExtensionUtils.runCommandExtension(configuration,
                operation,
                commandLineArguments.getFlags());
            if (operationResult != null) {
                individualResults.add(operationResult);
            }
        }
        return new CompositeResult<>(individualResults);
    }

    private static OperationResult executeEachCommandAcrossEnvironmentGroup(
        final CommandLineArguments commandLineArguments,
        final Configuration configuration) throws Exception {
        final String environmentGroup = configuration.getCurrentEnvironmentGroupName();

        checkEnvironmentGroupSupported(commandLineArguments, configuration);
        logPreviewFeature(ENVIRONMENT_GROUPS);

        final List<String> environments = configuration.getEnvironmentNamesInGroup(environmentGroup);
        final List<EnvironmentRunContext> contexts = environments.stream()
            .map(environment -> new EnvironmentRunContext(configuration, environment, commandLineArguments))
            .toList();
        final List<OperationResult> results = new ArrayList<>();
        final Map<String, Exception> failures = new LinkedHashMap<>();
        for (final String operation : commandLineArguments.getOperations()) {
            if (runsOnceWithoutEnvironment(operation, configuration)) {
                try {
                    final Configuration onceConfiguration = configurationWithoutEnvironmentGroup(configuration);
                    final OperationResult onceResult = executeFlyway(commandLineArguments,
                        List.of(operation),
                        onceConfiguration);
                    if (onceResult != null) {
                        runReportGenerators(onceResult, onceConfiguration);
                        results.add(onceResult);
                        throwResultException(onceResult);
                    }
                } catch (final Exception e) {
                    if (!failures.isEmpty()) {
                        e.addSuppressed(environmentGroupFailure(environmentGroup, environments.size(), failures));
                    }
                    throw e;
                }
                continue;
            }
            final Map<String, EnvironmentResult> environmentResults = new LinkedHashMap<>();
            for (final EnvironmentRunContext context : contexts) {
                if (context.shouldSkip()) {
                    context.recordSkipped(operation);
                    continue;
                }
                OperationResult environmentResult = null;
                Exception exception = null;
                try {
                    environmentResult = context.run(operation, Main::printLicenseInfo);
                    if (environmentResult != null) {
                        environmentResults.put(context.getEnvironment(),
                            new EnvironmentResult(environmentResult,
                                runReportGenerators(environmentResult,
                                    context.getFlyway().getConfiguration()).reportDetails));
                        throwResultException(environmentResult);
                    }
                } catch (final Exception e) {
                    exception = e;
                    failures.put(context.getEnvironment(), e);
                }
                context.record(operation, environmentResult, exception);
            }
            results.add(new EnvironmentGroupResult(environmentGroup, environmentResults));
        }

        if (!failures.isEmpty()) {
            throw environmentGroupFailure(environmentGroup, environments.size(), failures);
        }
        return results.size() == 1 ? results.get(0) : new CompositeResult<>(results);
    }

    private static void throwResultException(final OperationResult result) throws Exception {
        // Computed directly from the result, independent of report-generator plugins,
        // so whether Flyway signals failure can never depend on whether report generation ran
        // or on how many/which ResultReportGenerator plugins are enabled.
        final Exception resultException = ReportGenerationOutputMerger.getAggregateExceptions(result);
        if (resultException != null) {
            throw resultException;
        }
    }

    private static OperationResult executeFlyway(final CommandLineArguments commandLineArguments,
        final List<String> operations,
        final Configuration configuration) {
        final Flyway flyway = Flyway.configure(configuration.getClassLoader()).configuration(configuration).load();
        final Configuration flywayConfiguration = flyway.getConfiguration();
        final CommandLineOperationRunner operationRunner = new CommandLineOperationRunner(flyway,
            commandLineArguments,
            flywayConfiguration);
        final OperationResult result;

        if (operations.size() == 1) {
            final String operation = operations.get(0);
            printLicenseInfo(configuration, operation);
            result = operationRunner.run(operation);
        } else {
            final Collection<OperationResult> individualResults = new ArrayList<>(operations.size());
            for (final String operation : operations) {
                printLicenseInfo(configuration, operation);
                final OperationResult operationResult = operationRunner.run(operation);

                if (operationResult == null) {
                    continue;
                }

                individualResults.add(operationResult);
                if (operationResult instanceof HtmlResult
                    && ((HtmlResult) operationResult).exceptionObject instanceof FlywayMigrateException) {
                    break;
                }
            }
            result = new CompositeResult<>(individualResults);
        }

        if (configuration instanceof final ClassicConfiguration classicConfiguration) {
            classicConfiguration.configure(flywayConfiguration);
        }

        if (configuration instanceof final FluentConfiguration fluentConfiguration) {
            fluentConfiguration.configuration(flywayConfiguration);
        }

        return result;
    }

    private static void printError(final CommandLineArguments commandLineArguments,
        final Exception e,
        final OperationResult errorResult) throws JacksonException {
        if (commandLineArguments.shouldOutputJson()) {
            printJson(commandLineArguments, errorResult, null);
        } else {
            if (commandLineArguments.getLogLevel() == Level.DEBUG) {
                LOG.error("Unexpected error", e);
            } else {
                LOG.error(formatErrorWithDebugHint(e));
            }
        }
        flushLog(commandLineArguments);
    }

    private static void flushLog(final CommandLineArguments commandLineArguments) {
        final Log currentLog = ((EvolvingLog) LOG).getLog();
        if (currentLog instanceof BufferedLog) {
            ((BufferedLog) currentLog).flush(getLogCreator(commandLineArguments).createLogger(Main.class));
        }
    }

    private static String formatErrorWithDebugHint(Throwable e) {
        final StringBuilder condensedMessages = new StringBuilder();
        String preamble = "";
        while (e != null) {
            if (e instanceof FlywayException) {
                condensedMessages.append(preamble).append(e.getMessage());
            } else {
                condensedMessages.append(preamble).append(e);
            }
            preamble = "\r\nCaused by: ";
            e = e.getCause();
        }
        condensedMessages.append(System.lineSeparator()).append(DEBUG_FLAG_SUGGESTION);
        return condensedMessages.toString();
    }
}
