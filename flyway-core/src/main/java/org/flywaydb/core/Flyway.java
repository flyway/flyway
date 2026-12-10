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
package org.flywaydb.core;

import static org.flywaydb.core.internal.nc.NativeConnectorsModeUtils.canUseNativeConnectors;
import static org.flywaydb.core.internal.nc.NativeConnectorsModeUtils.findVerbExtension;
import static org.flywaydb.core.internal.util.TelemetryUtils.getTelemetryManager;

import lombok.CustomLog;
import lombok.Setter;
import lombok.SneakyThrows;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.flywaydb.core.api.logging.LogFactory;
import org.flywaydb.core.api.output.*;
import org.flywaydb.core.extensibility.ConfigurationExtension;
import org.flywaydb.core.extensibility.EventTelemetryModel;
import org.flywaydb.core.extensibility.LicenseGuard;
import org.flywaydb.core.extensibility.Tier;
import org.flywaydb.core.extensibility.VerbExtension;
import org.flywaydb.core.internal.command.*;
import org.flywaydb.core.internal.command.clean.CleanCommandExtension;
import org.flywaydb.core.internal.util.CommandExtensionUtils;
import org.flywaydb.core.internal.util.FlywayDbWebsiteLinks;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * This is the centre point of Flyway, and for most users, the only class they will ever have to deal with.
 * <p>
 * It is THE public API from which all important Flyway functions such as clean, validate and migrate can be called.
 * <p>
 * To get started all you need to do is create a configured Flyway object and then invoke its principal methods.
 * <pre>
 * Flyway flyway = Flyway.configure().dataSource(url, user, password).load();
 * flyway.migrate();
 * </pre>
 * Note that a configured Flyway object is immutable. If you change the configuration you will end up creating a new
 * Flyway object.
 */
@CustomLog
public class Flyway {
    private final ClassicConfiguration configuration;
    private final FlywayExecutor flywayExecutor;

    /**
     * This is your starting point. This creates a configuration which can be customized to your needs before being
     * loaded into a new Flyway instance using the load() method.
     * <p>
     * In its simplest form, this is how you configure Flyway with all defaults to get started:
     * <pre>Flyway flyway = Flyway.configure().dataSource(url, user, password).load();</pre>
     * <p>
     * After that you have a fully-configured Flyway instance at your disposal which can be used to invoke Flyway
     * functionality such as migrate() or clean().
     *
     * @return A new configuration from which Flyway can be loaded.
     */
    public static FluentConfiguration configure() {
        return new FluentConfiguration();
    }

    /**
     * This is your starting point. This creates a configuration which can be customized to your needs before being
     * loaded into a new Flyway instance using the load() method.
     * <p>
     * In its simplest form, this is how you configure Flyway with all defaults to get started:
     * <pre>Flyway flyway = Flyway.configure().dataSource(url, user, password).load();</pre>
     * <p>
     * After that you have a fully-configured Flyway instance at your disposal which can be used to invoke Flyway
     * functionality such as migrate() or clean().
     *
     * @param classLoader The class loader to use when loading classes and resources.
     * @return A new configuration from which Flyway can be loaded.
     */
    public static FluentConfiguration configure(final ClassLoader classLoader) {
        return new FluentConfiguration(classLoader);
    }

    /**
     * Creates a new instance of Flyway with this configuration. In general the Flyway.configure() factory method should
     * be preferred over this constructor, unless you need to create or reuse separate Configuration objects.
     *
     * @param configuration The configuration to use.
     */
    public Flyway(final Configuration configuration) {
        this.configuration = new ClassicConfiguration(configuration);
        final List<Callback> callbacks = this.configuration.loadCallbackLocation("db/callback", false);
        if (!callbacks.isEmpty()) {
            this.configuration.setCallbacks(callbacks.toArray(Callback[]::new));
        }
        this.flywayExecutor = new FlywayExecutor(this.configuration);

        LogFactory.setConfiguration(this.configuration);

        if (LicenseGuard.isLicensed(this.configuration, List.of(Tier.ENTERPRISE))) {
            FlywayDbWebsiteLinks.FEEDBACK_SURVEY_LINK = FlywayDbWebsiteLinks.FEEDBACK_SURVEY_LINK_ENTERPRISE;
        } else {
            FlywayDbWebsiteLinks.FEEDBACK_SURVEY_LINK = FlywayDbWebsiteLinks.FEEDBACK_SURVEY_LINK_COMMUNITY;
        }
    }

    /**
     * @return The configuration that Flyway is using.
     */
    public Configuration getConfiguration() {
        return configuration;
    }

    /**
     * @return The configuration extension type requested from the plugin register.
     */
    public <T extends ConfigurationExtension> T getConfigurationExtension(final Class<T> configClass) {
        return getConfiguration().getPluginRegister().getExact(configClass);
    }

    /**
     * Starts the database migration. All pending migrations will be applied in order. Calling migrate on an up-to-date
     * database has no effect.
     * <img src="https://flyway.github.io/flyway/assets/command-migrate.png" alt="migrate">
     *
     * @return An object summarising the successfully applied migrations.
     * @throws FlywayException when the migration failed.
     */
    @SneakyThrows
    public MigrateResult migrate() throws FlywayException {
        final FlywayTelemetryManager flywayTelemetryManager = getTelemetryManager(configuration);
        try (final MigrateTelemetryModel telemetryModel = new MigrateTelemetryModel(flywayTelemetryManager)) {
            final Optional<VerbExtension> verb = findNativeConnectorsVerb("migrate");
            if (verb.isPresent()) {
                final var result = (MigrateResult) verb.get().executeVerb(configuration);
                telemetryModel.setFromMigrateResult(result);
                return result;
            }

            try {
                return new MigrateCommandExtension(flywayExecutor, telemetryModel).handle(configuration, Collections.emptyList());
            } catch (final Exception e) {
                telemetryModel.setException(e);
                throw e;
            }
        }
    }

    /**
     * Retrieves the complete information about all the migrations including applied, pending and current migrations
     * with details and status.
     * <img src="https://flyway.github.io/flyway/assets/command-info.png" alt="info">
     *
     * @return All migrations sorted by version, oldest first.
     * @throws FlywayException when the info retrieval failed.
     */
    public MigrationInfoService info() {
        final Optional<VerbExtension> verb = findNativeConnectorsVerb("info");
        if (verb.isPresent()) {
            return (MigrationInfoService) verb.get().executeVerb(configuration);
        }
        return new InfoCommandExtension(flywayExecutor).handle(configuration, Collections.emptyList());
    }

    /**
     * Drops all objects (tables, views, procedures, triggers, ...) in the configured schemas. The schemas are cleaned
     * in the order specified by the {@code schemas} property.
     * <img src="https://flyway.github.io/flyway/assets/command-clean.png" alt="clean">
     *
     * @return An object summarising the actions taken
     * @throws FlywayException when the clean fails.
     */
    @SneakyThrows
    public CleanResult clean() {
        final FlywayTelemetryManager flywayTelemetryManager = getTelemetryManager(configuration);
        try (final EventTelemetryModel telemetryModel = new EventTelemetryModel("clean", flywayTelemetryManager)) {
            final Optional<VerbExtension> verb = findNativeConnectorsVerb("clean");
            if (verb.isPresent()) {
                return (CleanResult) verb.get().executeVerb(configuration);
            }

            try {
                return new CleanCommandExtension(flywayExecutor).handle(configuration, Collections.emptyList());
            } catch (final Exception e) {
                telemetryModel.setException(e);
                throw e;
            }
        }
    }

    /**
     * Validate applied migrations against resolved ones (on the filesystem or classpath) to detect accidental changes
     * that may prevent the schema(s) from being recreated exactly. Validation fails if:
     * <ul>
     * <li>differences in migration names, types or checksums are found</li>
     * <li>versions have been applied that aren't resolved locally anymore</li>
     * <li>versions have been resolved that haven't been applied yet</li>
     * </ul>
     *
     * <img src="https://flyway.github.io/flyway/assets/command-validate.png" alt="validate">
     *
     * @throws FlywayException         when something went wrong during validation.
     * @throws FlywayValidateException when the validation failed.
     */
    public void validate() throws FlywayException {
        final ValidateResult validateResult = validateWithResult();
        if (!validateResult.validationSuccessful) {
            throw new FlywayValidateException(validateResult.errorDetails, validateResult.getAllErrorMessages());
        }
    }

    /**
     * Validate applied migrations against resolved ones (on the filesystem or classpath) to detect accidental changes
     * that may prevent the schema(s) from being recreated exactly. Validation fails if:
     * <ul>
     * <li>differences in migration names, types or checksums are found</li>
     * <li>versions have been applied that aren't resolved locally anymore</li>
     * <li>versions have been resolved that haven't been applied yet</li>
     * </ul>
     *
     * <img src="https://flyway.github.io/flyway/assets/command-validate.png" alt="validate">
     *
     * @return An object summarising the validation results
     * @throws FlywayException when something went wrong during validation.
     */
    public ValidateResult validateWithResult() throws FlywayException {
        final Optional<VerbExtension> verb = findNativeConnectorsVerb("validate");
        if (verb.isPresent()) {
            return (ValidateResult) verb.get().executeVerb(configuration);
        }
        return new ValidateCommandExtension(flywayExecutor).handle(configuration, Collections.emptyList());
    }

    /**
     * Baselines an existing database, excluding all migrations up to and including baselineVersion.
     * <p>
     * <img src="https://flyway.github.io/flyway/assets/command-baseline.png" alt="baseline">
     *
     * @return An object summarising the actions taken
     * @throws FlywayException when the schema baseline failed.
     */
    @SneakyThrows
    public BaselineResult baseline() throws FlywayException {
        final FlywayTelemetryManager flywayTelemetryManager = getTelemetryManager(configuration);
        try (final EventTelemetryModel telemetryModel = new EventTelemetryModel("baseline", flywayTelemetryManager)) {
            final Optional<VerbExtension> verb = findNativeConnectorsVerb("baseline");
            if (verb.isPresent()) {
                return (BaselineResult) verb.get().executeVerb(configuration);
            }

            try {
                return new BaselineCommandExtension(flywayExecutor).handle(configuration, Collections.emptyList());
            } catch (final Exception e) {
                telemetryModel.setException(e);
                throw e;
            }
        }
    }

    /**
     * Repairs the Flyway schema history table. This will perform the following actions:
     * <ul>
     * <li>Remove any failed migrations on databases without DDL transactions (User objects left behind must still be cleaned up manually)</li>
     * <li>Realign the checksums, descriptions and types of the applied migrations with the ones of the available migrations</li>
     * </ul>
     * <img src="https://flyway.github.io/flyway/assets/command-repair.png" alt="repair">
     *
     * @return An object summarising the actions taken
     * @throws FlywayException when the schema history table repair failed.
     */
    @SneakyThrows
    public RepairResult repair() throws FlywayException {
        final FlywayTelemetryManager flywayTelemetryManager = getTelemetryManager(configuration);
        try (final EventTelemetryModel telemetryModel = new EventTelemetryModel("repair", flywayTelemetryManager)) {
            final Optional<VerbExtension> verb = findNativeConnectorsVerb("repair");
            if (verb.isPresent()) {
                return (RepairResult) verb.get().executeVerb(configuration);
            }

            try {
                return new RepairCommandExtension(flywayExecutor).handle(configuration, Collections.emptyList());
            } catch (final Exception e) {
                telemetryModel.setException(e);
                throw e;
            }
        }
    }

    /**
     * Undoes the most recently applied versioned migration. If target is specified, Flyway will attempt to undo
     * versioned migrations in the order they were applied until it hits one with a version below the target. If there
     * is no versioned migration to undo, calling undo has no effect.
     * <i>Flyway Teams only</i>
     * <img src="https://flyway.github.io/flyway/assets/command-undo.png" alt="undo">
     *
     * @return An object summarising the successfully undone migrations.
     * @throws FlywayException when undo failed.
     */
    public OperationResult undo() throws FlywayException {
        final Optional<VerbExtension> verb = findNativeConnectorsVerb("undo");
        if (verb.isPresent()) {
            final FlywayTelemetryManager flywayTelemetryManager = getTelemetryManager(configuration);
            try (final EventTelemetryModel ignored = new EventTelemetryModel("undo", flywayTelemetryManager)) {
                return verb.get().executeVerb(configuration);
            }
        }
        return CommandExtensionUtils.runCommandExtension(configuration, "undo", Collections.emptyList());
    }

    private Optional<VerbExtension> findNativeConnectorsVerb(final String command) {
        if (!canUseNativeConnectors(configuration)) {
            return Optional.empty();
        }

        final Optional<VerbExtension> verb = findVerbExtension(configuration, command);
        if (verb.isPresent()) {
            LOG.debug("Native Connectors for " + command + " is set and a verb is present");
        } else {
            LOG.warn("Native Connectors for " + command + " is set but no verb is present");
        }
        return verb;
    }
}
