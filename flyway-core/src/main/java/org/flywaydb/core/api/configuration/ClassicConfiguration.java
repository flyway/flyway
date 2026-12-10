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
package org.flywaydb.core.api.configuration;

import static org.flywaydb.core.internal.configuration.ConfigUtils.isOSS;
import static org.flywaydb.core.internal.configuration.ConfigUtils.removeBoolean;
import static org.flywaydb.core.internal.configuration.ConfigUtils.removeInteger;
import static org.flywaydb.core.internal.util.UrlUtils.guardJdbcSecretsManagerURL;

import org.flywaydb.core.internal.license.FlywayEditionUpgradeRequiredException;
import tools.jackson.databind.ObjectMapper;
import java.io.File;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.sql.DataSource;
import lombok.CustomLog;
import lombok.Setter;
import lombok.experimental.ExtensionMethod;
import org.flywaydb.core.ProgressLogger;
import org.flywaydb.core.ProgressLoggerEmpty;
import org.flywaydb.core.ProgressLoggerJsonFactory;
import org.flywaydb.core.api.ClassProvider;
import org.flywaydb.core.api.CoreErrorCode;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.MigrationPattern;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.ResourceProvider;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.migration.JavaMigration;
import org.flywaydb.core.api.pattern.ValidatePattern;
import org.flywaydb.core.api.resolver.MigrationResolver;
import org.flywaydb.core.extensibility.ConfigurationExtension;
import org.flywaydb.core.extensibility.ConfigurationProvider;
import org.flywaydb.core.extensibility.PluginConfigurationReloader;
import org.flywaydb.core.extensibility.LicenseGuard;
import org.flywaydb.core.extensibility.Tier;
import org.flywaydb.core.internal.configuration.ConfigUtils;
import org.flywaydb.core.internal.configuration.models.ConfigurationModel;
import org.flywaydb.core.internal.configuration.models.DataSourceModel;
import org.flywaydb.core.internal.configuration.models.EnvironmentModel;
import org.flywaydb.core.internal.configuration.models.FlywayEnvironmentModel;
import org.flywaydb.core.internal.configuration.models.FlywayModel;
import org.flywaydb.core.internal.configuration.models.ResolvedEnvironment;
import org.flywaydb.core.internal.configuration.resolvers.EnvironmentProvisioner;
import org.flywaydb.core.internal.configuration.resolvers.EnvironmentResolver;
import org.flywaydb.core.internal.configuration.resolvers.PropertyResolver;
import org.flywaydb.core.internal.configuration.resolvers.ProvisionerMode;
import org.flywaydb.core.internal.jdbc.DriverDataSource;
import org.flywaydb.core.internal.nc.NativeConnectorsModeUtils;
import org.flywaydb.core.internal.plugin.PluginRegister;
import org.flywaydb.core.internal.proprietaryStubs.CherryPickConfigurationExtensionStub;
import org.flywaydb.core.internal.proprietaryStubs.DryRunConfigurationExtensionStub;
import org.flywaydb.core.internal.scanner.ClasspathClassScanner;
import org.flywaydb.core.internal.util.ClassUtils;
import org.flywaydb.core.internal.util.ExceptionUtils;
import org.flywaydb.core.internal.util.Locations;
import org.flywaydb.core.internal.util.MergeUtils;
import org.flywaydb.core.internal.util.StringUtils;

/**
 * JavaBean-style configuration for Flyway. This is primarily meant for compatibility with scenarios where the new
 * FluentConfiguration isn't an easy fit, such as Spring XML bean configuration.
 * <p>This configuration can then be passed to Flyway using the <code>new Flyway(Configuration)</code> constructor.</p>
 */
@CustomLog
@ExtensionMethod(Tier.class)
public class ClassicConfiguration implements Configuration {
    public static final String TEMP_ENVIRONMENT_NAME = "tempConfigEnvironment";
    private static final Pattern ANY_WORD_BETWEEN_TWO_QUOTES_PATTERN = Pattern.compile("\"([^\"]*)\"");
    private static final Pattern ANY_WORD_BETWEEN_TWO_DOTS_PATTERN = Pattern.compile("\\.(.*?)\\.");
    private final Map<String, DataSourceModel> dataSources = new HashMap<>();
    private final Map<String, ResolvedEnvironment> resolvedEnvironments = new HashMap<>();
    private final Collection<Callback> callbacks = new ArrayList<>();
    private ClasspathClassScanner classScanner;
    private EnvironmentResolver environmentResolver;
    @Setter
    private ConfigurationModel modernConfig = ConfigurationModel.defaults();
    @Setter
    private String workingDirectory;
    private ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
    @Setter
    private ResourceProvider resourceProvider;
    @Setter
    private ClassProvider<JavaMigration> javaMigrationClassProvider;
    private JavaMigration[] javaMigrations = {};
    private MigrationResolver[] resolvers = {};
    @Setter
    private PluginRegister pluginRegister = new PluginRegister();

    public ClassicConfiguration(final ConfigurationModel modernConfig) {
        this.classScanner = new ClasspathClassScanner(this.classLoader);
        this.modernConfig = modernConfig;
    }

    public ClassicConfiguration() {
        this.classScanner = new ClasspathClassScanner(this.classLoader);
    }

    /**
     * @param classLoader The ClassLoader to use for loading migrations, resolvers, etc. from the classpath. (default:
     *                    Thread.currentThread().getContextClassLoader())
     */
    public ClassicConfiguration(final ClassLoader classLoader) {
        if (classLoader != null) {
            this.classLoader = classLoader;
        }
        classScanner = new ClasspathClassScanner(this.classLoader);
    }

    /**
     * Creates a new configuration with the same values as this existing one.
     */
    public ClassicConfiguration(final Configuration configuration) {
        this(configuration.getClassLoader());
        configure(configuration);
    }

    public void setClassLoader(final ClassLoader classLoader) {
        this.classLoader = classLoader;
        classScanner = new ClasspathClassScanner(this.classLoader);
    }

    private static void parsePropertiesFromConfigExtension(final Map<? super String, Map<String, Object>> configExtensionsPropertyMap,
        final Collection<? super String> keysToRemove,
        final Map.Entry<String, String> params,
        final String fixedKey,
        final ConfigurationExtension configExtension) {
        final List<String> fields = Arrays.stream(configExtension.getClass().getDeclaredFields())
            .map(Field::getName)
            .toList();

        if (keysToRemove.contains(params.getKey()) && configExtension.isStub()) {
            return;
        }

        final String rootKey = fixedKey.contains(".") ? fixedKey.substring(0, fixedKey.indexOf(".")) : fixedKey;
        if (fields.contains(rootKey)) {
            Object value = params.getValue();

            if (!configExtensionsPropertyMap.containsKey(configExtension.getClass().toString())) {
                configExtensionsPropertyMap.put(configExtension.getClass().toString(), new HashMap<>());
            }

            if (fixedKey.contains(".")) {
                final String[] path = fixedKey.split("\\.");
                Map<String, Object> currentConfigExtensionProperties = new HashMap<>();
                if (!configExtensionsPropertyMap.get(configExtension.getClass().toString()).containsKey(path[0])) {
                    configExtensionsPropertyMap.get(configExtension.getClass().toString())
                        .put(path[0], currentConfigExtensionProperties);
                } else {
                    currentConfigExtensionProperties = (Map<String, Object>) configExtensionsPropertyMap.get(
                        configExtension.getClass().toString()).get(path[0]);
                }
                Object currentConfigExtension = configExtension;
                final Field[] declaredFields = configExtension.getClass().getDeclaredFields();
                Field field = Arrays.stream(declaredFields)
                    .filter(f -> f.getName().equals(path[0]))
                    .findFirst()
                    .orElse(null);
                try {
                    currentConfigExtension = field.getType().getDeclaredConstructor().newInstance();
                } catch (final Exception e) {
                    LOG.error("Failed to get configuration extension", e);
                }

                for (int i = 1; i < path.length; i++) {
                    final String currentPath = path[i];
                    try {
                        final Field[] subFields = currentConfigExtension.getClass().getDeclaredFields();
                        field = Arrays.stream(subFields)
                            .filter(f -> f.getName().equals(currentPath))
                            .findFirst()
                            .orElse(null);
                        if (field.getType() == List.class || field.getType() == String[].class) {
                            value = ((String) value).split(",");
                        } else if (field.getType() == Boolean.class) {
                            currentConfigExtension = null;
                        } else {
                            currentConfigExtension = field.getType().getDeclaredConstructor().newInstance();
                        }
                    } catch (final Exception ignored) {
                    }
                    if (i < path.length - 1) {
                        final Map<String, Object> newValue = new HashMap<>();
                        currentConfigExtensionProperties.put(path[i], newValue);
                        currentConfigExtensionProperties = newValue;
                    } else {
                        currentConfigExtensionProperties.put(path[i], value);
                    }
                }
            } else {
                configExtensionsPropertyMap.get(configExtension.getClass().toString()).put(fixedKey, value);
            }

            keysToRemove.add(params.getKey());
        }
    }

    public DataSource getDataSource() {
        // TODO: This needs work
        final DataSourceModel model = dataSources.getOrDefault(getCurrentEnvironmentName(), null);
        if (model != null && model.getDataSource() != null) {
            return model.getDataSource();
        }

        if (StringUtils.hasText(getUrl()) && NativeConnectorsModeUtils.canCreateDataSource(this)) {
            final DataSource dataSource = new DriverDataSource(classLoader,
                getDriver(),
                getUrl(),
                getUser(),
                getPassword(),
                this,
                getJdbcProperties());

            dataSources.put(getCurrentEnvironmentName(), new DataSourceModel(dataSource, true));

            return dataSource;
        }

        return null;
    }

    public void setDataSource(final DataSource dataSource) {
        dataSources.put(getCurrentEnvironmentName(), new DataSourceModel(dataSource, false));
    }

    public String getDefaultSchema() {
        if (getEnvironmentOverrides().getDefaultSchema() != null) {
            return getEnvironmentOverrides().getDefaultSchema();
        }
        return getModernFlyway().getDefaultSchema();
    }

    public void setDefaultSchema(final String defaultSchema) {
        getModernFlyway().setDefaultSchema(defaultSchema);
    }

    public ResolvedEnvironment getCurrentResolvedEnvironment() {
        return getCurrentResolvedEnvironment(null);
    }

    private ResolvedEnvironment getCurrentResolvedEnvironment(final ProgressLogger progress) {
        final String envName = getCurrentEnvironmentName();

        final String envProvisionMode = getModernFlyway().getProvisionMode();
        final ProvisionerMode provisionerMode = StringUtils.hasText(envProvisionMode) ? ProvisionerMode.fromString(
            envProvisionMode) : ProvisionerMode.Provision;
        final ResolvedEnvironment resolved = getResolvedEnvironment(envName, provisionerMode, progress);

        if (resolved != null) {
            return resolved;
        } else if ("-".equals(envName)) {
            return new ResolvedEnvironment();
        } else {
            throw new FlywayException("Environment '"
                + envName
                + "' not found. Check that this environment exists in your configuration.");
        }
    }

    public ResolvedEnvironment getResolvedEnvironment(final String envName,
        final ProvisionerMode provisionerMode,
        final ProgressLogger progress) {
        if (environmentResolver == null) {
            environmentResolver = new EnvironmentResolver(createResolverMapWithAliases(pluginRegister.getInstancesOf(
                PropertyResolver.class)),
                pluginRegister.getInstancesOf(EnvironmentProvisioner.class)
                    .stream()
                    .collect(Collectors.toMap(EnvironmentProvisioner::getName, x -> x)));
        }

        final ResolvedEnvironment cachedEnvironment = resolvedEnvironments.get(envName);
        if (cachedEnvironment != null
            && !provisionerMode.isHigherPriorityThan(cachedEnvironment.getProvisionerMode())) {
            return resolvedEnvironments.get(envName);
        }

        if (!modernConfig.getEnvironments().containsKey(envName)) {
            return null;
        }

        if (dataSources.containsKey(envName) && dataSources.get(envName).isDataSourceGenerated()) {
            dataSources.remove(envName);
        }

        final EnvironmentModel unresolved = modernConfig.getEnvironments().get(envName);
        final ResolvedEnvironment resolved = environmentResolver.resolve(envName,
            unresolved,
            provisionerMode,
            this,
            progress == null ? new ProgressLoggerEmpty() : progress);
        resolvedEnvironments.put(envName, resolved);
        return resolved;
    }

    public void resolveCurrentEnvironment(final ProgressLogger progress) {
        getCurrentResolvedEnvironment(progress);
    }

    private Map<String, PropertyResolver> createResolverMapWithAliases(final List<PropertyResolver> resolvers) {
        final Map<String, PropertyResolver> map = new HashMap<>();
        for (final PropertyResolver resolver : resolvers) {
            // Register by primary name
            map.put(resolver.getName(), resolver);
            // Register by all aliases
            for (final String alias : resolver.getAliases()) {
                map.put(alias, resolver);
            }
        }
        return map;
    }

    private FlywayModel getModernFlyway() {
        return modernConfig.getFlyway();
    }

    private FlywayEnvironmentModel getEnvironmentOverrides() {
        try {
            return getCurrentUnresolvedEnvironment().getFlyway();
        } catch (final FlywayException e) {
            return getModernFlyway();
        }
    }

    @Override
    public String[] getSchemas() {
        return getCurrentResolvedEnvironment().getSchemas().toArray(String[]::new);
    }

    public void setSchemas(final String[] tokenizeToStringArray) {
        final List<String> schemas = Arrays.stream(tokenizeToStringArray).collect(Collectors.toList());
        getCurrentUnresolvedEnvironment().setSchemas(schemas);
        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());
    }

    @Override
    public boolean isReportEnabled() {
        if (getEnvironmentOverrides().getReportEnabled() != null) {
            return getEnvironmentOverrides().getReportEnabled();
        }
        return getModernFlyway().getReportEnabled() != null && getModernFlyway().getReportEnabled();
    }

    public void setReportEnabled(final Boolean reportEnabled) {
        getModernFlyway().setReportEnabled(reportEnabled);
    }

    @Override
    public Charset getEncoding() {
        if (getEnvironmentOverrides().getEncoding() != null) {
            return Charset.forName(getEnvironmentOverrides().getEncoding());
        }
        return Charset.forName(getModernFlyway().getEncoding());
    }

    public void setEncoding(final Charset encoding) {
        getModernFlyway().setEncoding(encoding.name());
    }

    @Override
    public boolean isDetectEncoding() {
        if (getEnvironmentOverrides().getDetectEncoding() != null) {
            return getEnvironmentOverrides().getDetectEncoding();
        }
        return getModernFlyway().getDetectEncoding();
    }

    /**
     * Whether Flyway should try to automatically detect SQL migration file encoding
     *
     * @param detectEncoding {@code true} to enable auto detection, {@code false} otherwise
     *                       <i>Flyway Teams only</i>
     */
    public void setDetectEncoding(final boolean detectEncoding) {
        getModernFlyway().setDetectEncoding(detectEncoding);
    }

    @Override
    public String getReportFilename() {
        if (getEnvironmentOverrides().getReportFilename() != null) {
            return getEnvironmentOverrides().getReportFilename();
        }
        return getModernFlyway().getReportFilename();
    }

    public void setReportFilename(final String reportFilename) {
        getModernFlyway().setReportFilename(reportFilename);
    }

    @Override
    public Map<String, ResolvedEnvironment> getCachedResolvedEnvironments() {
        return Map.copyOf(resolvedEnvironments);
    }

    @Override
    public Map<String, DataSourceModel> getCachedDataSources() {
        return Map.copyOf(dataSources);
    }

    @Override
    public Callback[] getCallbacks() {
        loadUnloadedCallbacks();
        return callbacks.toArray(Callback[]::new);
    }

    public void setCallbacks(final Callback... callbacks) {
        this.callbacks.clear();
        this.callbacks.addAll(Arrays.asList(callbacks));
    }

    @Override
    public MigrationResolver[] getResolvers() {
        final List<String> resolversToAdd = getEnvironmentOverrides().getMigrationResolvers() != null
            ? getEnvironmentOverrides().getMigrationResolvers()
            : getModernFlyway().getMigrationResolvers();

        if (resolversToAdd != null) {
            final Collection<MigrationResolver> migrationResolvers = new ArrayList<>(Arrays.asList(resolvers));
            migrationResolvers.addAll(resolversToAdd.stream()
                .filter(p -> Arrays.stream(resolvers).noneMatch(r -> r.getClass().getCanonicalName().equals(p)))
                .map(p -> ClassUtils.<MigrationResolver>instantiate(p, classLoader))
                .toList());
            setResolvers(migrationResolvers.toArray(MigrationResolver[]::new));
        }
        return resolvers;
    }

    /**
     * Sets custom MigrationResolvers to be used in addition to the built-in ones for resolving Migrations to apply.
     *
     * @param resolvers The custom MigrationResolvers to be used in addition to the built-in ones for resolving
     *                  Migrations to apply. (default: empty list)
     */
    public void setResolvers(final MigrationResolver... resolvers) {
        this.resolvers = resolvers;
    }

    @Override
    public String getUrl() {
        return getCurrentResolvedEnvironment().getUrl();
    }

    public void setUrl(final String url) {
        getCurrentUnresolvedEnvironment().setUrl(url);
        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());

        guardJdbcSecretsManagerURL(url);
    }

    @Override
    public String getUser() {
        return getCurrentResolvedEnvironment().getUser();
    }

    public void setUser(final String user) {
        getCurrentUnresolvedEnvironment().setUser(user);
        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());
    }

    @Override
    public String getPassword() {
        return getCurrentResolvedEnvironment().getPassword();
    }

    public void setPassword(final String password) {
        getCurrentUnresolvedEnvironment().setPassword(password);
        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());
    }

    @Override
    public Location[] getLocations() {
        List<String> locationsList = getModernFlyway().getLocations();
        if (getEnvironmentOverrides().getLocations() != null) {
            locationsList = getEnvironmentOverrides().getLocations();
        }
        final Locations locations = new Locations(locationsList.toArray(String[]::new));
        return locations.getLocations().toArray(Location[]::new);
    }

    @Override
    public Location[] getCallbackLocations() {
        final Collection<String> stringLocations = Optional.ofNullable(getEnvironmentOverrides().getCallbackLocations())
            .orElse(Optional.ofNullable(getModernFlyway().getCallbackLocations()).orElse(Collections.emptyList()));
        return new Locations(stringLocations.toArray(String[]::new)).getLocations().toArray(Location[]::new);
    }

    /**
     * Sets the locations to scan recursively for migrations. The location type is determined by its prefix. Unprefixed
     * locations or locations starting with {@code classpath:} point to a package on the classpath and may contain both
     * SQL and Java-based migrations. Locations starting with {@code filesystem:} point to a directory on the
     * filesystem, may only contain SQL migrations and are only scanned recursively down non-hidden directories.
     *
     * @param locations Locations to scan recursively for migrations. (default: db/migration)
     */
    public void setLocations(final Location... locations) {
        getModernFlyway().setLocations(Arrays.stream(locations)
            .map(Location::getDescriptor)
            .collect(Collectors.toList()));
    }

    /**
     * Sets the locations to scan recursively for callbacks. The location type is determined by its prefix. Unprefixed
     * locations or locations starting with {@code classpath:} point to a package on the classpath and may contain both
     * SQL and Java-based callbacks. Locations starting with {@code filesystem:} point to a directory on the filesystem,
     * may only contain SQL callbacks and are only scanned recursively down non-hidden directories.
     *
     * @param callbackLocations Locations to scan recursively for callbacks.
     */
    public void setCallbackLocations(final Location... callbackLocations) {
        getModernFlyway().setCallbackLocations(Arrays.stream(callbackLocations)
            .map(Location::getDescriptor)
            .collect(Collectors.toList()));
    }

    @Override
    public boolean isBaselineOnMigrate() {
        if (getEnvironmentOverrides().getBaselineOnMigrate() != null) {
            return getEnvironmentOverrides().getBaselineOnMigrate();
        }
        return getModernFlyway().getBaselineOnMigrate();
    }

    public void setBaselineOnMigrate(final Boolean baselineOnMigrateProp) {
        getModernFlyway().setBaselineOnMigrate(baselineOnMigrateProp);
    }

    @Override
    public boolean isSkipExecutingMigrations() {
        if (getEnvironmentOverrides().getSkipExecutingMigrations() != null) {
            return getEnvironmentOverrides().getSkipExecutingMigrations();
        }
        return getModernFlyway().getSkipExecutingMigrations();
    }

    /**
     * Whether Flyway should skip actually executing the contents of the migrations and only update the schema history
     * table. This should be used when you have applied a migration manually (via executing the sql yourself, or via an
     * IDE), and just want the schema history table to reflect this. Use in conjunction with {@code cherryPick} to skip
     * specific migrations instead of all pending ones.
     */
    public void setSkipExecutingMigrations(final boolean skipExecutingMigrations) {
        getModernFlyway().setSkipExecutingMigrations(skipExecutingMigrations);
    }

    @Override
    public boolean isOutOfOrder() {
        if (getEnvironmentOverrides().getOutOfOrder() != null) {
            return getEnvironmentOverrides().getOutOfOrder();
        }
        return getModernFlyway().getOutOfOrder();
    }

    public void setOutOfOrder(final Boolean outOfOrderProp) {
        getModernFlyway().setOutOfOrder(outOfOrderProp);
    }

    @Override
    public ValidatePattern[] getIgnoreMigrationPatterns() {
        List<String> ignoreMigrationPatternsList = getModernFlyway().getIgnoreMigrationPatterns();
        if (getEnvironmentOverrides().getIgnoreMigrationPatterns() != null) {
            ignoreMigrationPatternsList = getEnvironmentOverrides().getIgnoreMigrationPatterns();
        }
        final String[] ignoreMigrationPatterns = ignoreMigrationPatternsList.toArray(String[]::new);
        if (Arrays.equals(ignoreMigrationPatterns, new String[] { "" })) {
            return new ValidatePattern[0];
        } else {
            return Arrays.stream(ignoreMigrationPatterns)
                .map(ValidatePattern::fromPattern)
                .toArray(ValidatePattern[]::new);
        }
    }

    /**
     * Ignore migrations that match this comma-separated list of patterns when validating migrations. Each pattern is of
     * the form <migration_type>:<migration_state> See <a
     * href="https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-ignore-migration-patterns-setting">...</a>
     * for full details Example: repeatable:missing,versioned:pending,*:failed
     */
    public void setIgnoreMigrationPatterns(final String... ignoreMigrationPatterns) {
        getModernFlyway().setIgnoreMigrationPatterns(Arrays.stream(ignoreMigrationPatterns)
            .collect(Collectors.toList()));
    }

    /**
     * Ignore migrations that match this array of ValidatePatterns when validating migrations. See <a
     * href="https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-ignore-migration-patterns-setting">...</a>
     * for full details
     */
    public void setIgnoreMigrationPatterns(final ValidatePattern... ignoreMigrationPatterns) {
        getModernFlyway().setIgnoreMigrationPatterns(Arrays.stream(ignoreMigrationPatterns)
            .map(ValidatePattern::toString)
            .collect(Collectors.toList()));
    }

    @Override
    public boolean isValidateMigrationNaming() {
        if (getEnvironmentOverrides().getValidateMigrationNaming() != null) {
            return getEnvironmentOverrides().getValidateMigrationNaming();
        }
        return getModernFlyway().getValidateMigrationNaming();
    }

    public void setValidateMigrationNaming(final Boolean validateMigrationNamingProp) {
        getModernFlyway().setValidateMigrationNaming(validateMigrationNamingProp);
    }

    @Override
    public boolean isValidateOnMigrate() {
        if (getEnvironmentOverrides().getValidateOnMigrate() != null) {
            return getEnvironmentOverrides().getValidateOnMigrate();
        }
        return getModernFlyway().getValidateOnMigrate();
    }

    public void setValidateOnMigrate(final Boolean validateOnMigrateProp) {
        getModernFlyway().setValidateOnMigrate(validateOnMigrateProp);
    }

    @Override
    public boolean isCleanDisabled() {
        if (getEnvironmentOverrides().getCleanDisabled() != null) {
            return getEnvironmentOverrides().getCleanDisabled();
        }
        return getModernFlyway().getCleanDisabled();
    }

    public void setCleanDisabled(final Boolean cleanDisabledProp) {
        getModernFlyway().setCleanDisabled(cleanDisabledProp);
    }

    @Override
    public boolean isCommunityDBSupportEnabled() {
        if (getEnvironmentOverrides().getCommunityDBSupportEnabled() != null) {
            return getEnvironmentOverrides().getCommunityDBSupportEnabled();
        }
        return getModernFlyway().getCommunityDBSupportEnabled();
    }

    public void setCommunityDBSupportEnabled(final Boolean communityDBSupportEnabled) {
        getModernFlyway().setCommunityDBSupportEnabled(communityDBSupportEnabled);
    }

    @Override
    public boolean isMixed() {
        if (getEnvironmentOverrides().getMixed() != null) {
            return getEnvironmentOverrides().getMixed();
        }
        return getModernFlyway().getMixed();
    }

    public void setMixed(final Boolean mixedProp) {
        getModernFlyway().setMixed(mixedProp);
    }

    @Override
    public boolean isGroup() {
        if (getEnvironmentOverrides().getGroup() != null) {
            return getEnvironmentOverrides().getGroup();
        }
        return getModernFlyway().getGroup();
    }

    public void setGroup(final Boolean groupProp) {
        getModernFlyway().setGroup(groupProp);
    }

    @Override
    public String getInstalledBy() {
        if (getEnvironmentOverrides().getInstalledBy() != null) {
            return getEnvironmentOverrides().getInstalledBy();
        }
        return getModernFlyway().getInstalledBy();
    }

    /**
     * The username that will be recorded in the schema history table as having applied the migration.
     *
     * @param installedBy The username or {@code null} for the current database user of the connection. (default:
     *                    {@code null}).
     */
    public void setInstalledBy(String installedBy) {
        if ("".equals(installedBy)) {
            installedBy = null;
        }
        getModernFlyway().setInstalledBy(installedBy);
    }

    @Override
    public String[] getErrorOverrides() {
        if (getEnvironmentOverrides().getErrorOverrides() != null) {
            return getEnvironmentOverrides().getErrorOverrides().toArray(String[]::new);
        }
        return getModernFlyway().getErrorOverrides().toArray(String[]::new);
    }

    /**
     * Rules for the built-in error handler that let you override specific SQL states and errors codes in order to force
     * specific errors or warnings to be treated as debug messages, info messages, warnings or errors.
     * <p>Each error override has the following format: {@code STATE:12345:W}.
     * It is a 5 character SQL state (or * to match all SQL states), a colon, the SQL error code (or * to match all SQL
     * error codes), a colon and finally the desired behavior that should override the initial one.</p>
     * <p>The following behaviors are accepted:</p>
     * <ul>
     * <li>{@code D} to force a debug message</li>
     * <li>{@code D-} to force a debug message, but do not show the original sql state and error code</li>
     * <li>{@code I} to force an info message</li>
     * <li>{@code I-} to force an info message, but do not show the original sql state and error code</li>
     * <li>{@code W} to force a warning</li>
     * <li>{@code W-} to force a warning, but do not show the original sql state and error code</li>
     * <li>{@code E} to force an error</li>
     * <li>{@code E-} to force an error, but do not show the original sql state and error code</li>
     * </ul>
     * <p>Example 1: to force Oracle stored procedure compilation issues to produce
     * errors instead of warnings, the following errorOverride can be used: {@code 99999:17110:E}</p>
     * <p>Example 2: to force SQL Server PRINT messages to be displayed as info messages (without SQL state and error
     * code details) instead of warnings, the following errorOverride can be used: {@code S0001:0:I-}</p>
     * <p>Example 3: to force all errors with SQL error code 123 to be treated as warnings instead,
     * the following errorOverride can be used: {@code *:123:W}</p>
     * <i>Flyway Teams only</i>
     *
     * @param errorOverrides The ErrorOverrides or an empty array if none are defined. (default: none)
     */
    public void setErrorOverrides(final String... errorOverrides) {
        if (isOSS()) {
            throw new FlywayEditionUpgradeRequiredException(LicenseGuard.getTier(this), "errorOverrides");
        }

        getModernFlyway().setErrorOverrides(Arrays.stream(errorOverrides).collect(Collectors.toList()));
    }

    @Override
    public OutputStream getDryRunOutput() {
        final String dryRunOutputFileName = getEnvironmentOverrides().getDryRunOutput() != null
            ? getEnvironmentOverrides().getDryRunOutput()
            : getModernFlyway().getDryRunOutput();

        return pluginRegister.getInstanceOf(DryRunConfigurationExtensionStub.class)
            .getOrResolveOutputStream(dryRunOutputFileName, this);
    }

    /**
     * Sets the stream where to output the SQL statements of a migration dry run. {@code null} to execute the SQL
     * statements directly against the database. The stream will be closed when Flyway finishes writing the output.
     * <i>Flyway Teams only</i>
     *
     * @param dryRunOutput The output file or {@code null} to execute the SQL statements directly against the database.
     */
    public void setDryRunOutput(final OutputStream dryRunOutput) {
        if (isOSS()) {
            throw new FlywayEditionUpgradeRequiredException(null, "dryRunOutput");
        }
        pluginRegister.getInstanceOf(DryRunConfigurationExtensionStub.class).setOutputStream(dryRunOutput);
    }

    @Override
    public boolean isStream() {
        return getEnvironmentOverrides().getStream() != null
            ? getEnvironmentOverrides().getStream()
            : getModernFlyway().getStream();
    }

    /**
     * Whether to stream SQL migrations when executing them. Streaming doesn't load the entire migration in memory at
     * once. Instead each statement is loaded individually. This is particularly useful for very large SQL migrations
     * composed of multiple MB or even GB of reference data, as this dramatically reduces Flyway's memory consumption.
     * <i>Flyway Teams only</i>
     *
     * @param stream {@code true} to stream SQL migrations. {@code false} to fully loaded them in memory instead.
     *               (default: {@code false})
     */
    public void setStream(final boolean stream) {
        getModernFlyway().setStream(stream);
    }

    @Override
    public boolean isBatch() {
        return getEnvironmentOverrides().getBatch() != null
            ? getEnvironmentOverrides().getBatch()
            : getModernFlyway().getBatch();
    }

    /**
     * Whether to batch SQL statements when executing them. Batching can save up to 99 percent of network roundtrips by
     * sending up to 100 statements at once over the network to the database, instead of sending each statement
     * individually. This is particularly useful for very large SQL migrations composed of multiple MB or even GB of
     * reference data, as this can dramatically reduce the network overhead. This is supported for INSERT, UPDATE,
     * DELETE, MERGE and UPSERT statements. All other statements are automatically executed without batching.
     * <i>Flyway Teams only</i>
     *
     * @param batch {@code true} to batch SQL statements. {@code false} to execute them individually instead. (default:
     *              {@code false})
     */
    public void setBatch(final boolean batch) {
        getModernFlyway().setBatch(batch);
    }

    @Override
    public String getKerberosConfigFile() {
        return getEnvironmentOverrides().getKerberosConfigFile() != null
            ? getEnvironmentOverrides().getKerberosConfigFile()
            : getModernFlyway().getKerberosConfigFile();
    }

    /**
     * When connecting to a Kerberos service to authenticate, the path to the Kerberos config file.
     * <i>Flyway Teams only</i>
     */
    public void setKerberosConfigFile(final String kerberosConfigFile) {
        if (isOSS()) {
            throw new FlywayEditionUpgradeRequiredException(LicenseGuard.getTier(this), "kerberosConfigFile");
        }

        getModernFlyway().setKerberosConfigFile(kerberosConfigFile);
    }

    @Override
    public boolean isOutputQueryResults() {
        return getEnvironmentOverrides().getOutputQueryResults() != null
            ? getEnvironmentOverrides().getOutputQueryResults()
            : getModernFlyway().getOutputQueryResults();
    }

    /**
     * Whether Flyway should output a table with the results of queries when executing migrations.
     * <i>Flyway Teams only</i>
     *
     * @return {@code true} to output the results table (default: {@code true})
     */
    public void setOutputQueryResults(final boolean outputQueryResults) {
        getModernFlyway().setOutputQueryResults(outputQueryResults);
    }

    @Override
    public boolean isCreateSchemas() {
        return getEnvironmentOverrides().getCreateSchemas() != null
            ? getEnvironmentOverrides().getCreateSchemas()
            : getModernFlyway().getCreateSchemas();
    }

    @Override
    public int getLockRetryCount() {
        return getEnvironmentOverrides().getLockRetryCount() != null
            ? getEnvironmentOverrides().getLockRetryCount()
            : getModernFlyway().getLockRetryCount();
    }

    public void setLockRetryCount(final Integer lockRetryCount) {
        getModernFlyway().setLockRetryCount(lockRetryCount);
    }

    @Override
    public Map<String, String> getJdbcProperties() {
        return getCurrentResolvedEnvironment().getJdbcProperties();
    }

    /**
     * Properties to pass to the JDBC driver object.
     */
    public void setJdbcProperties(final Map<String, String> jdbcProperties) {
        getCurrentUnresolvedEnvironment().setJdbcProperties(jdbcProperties);
        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());
    }

    @Override
    public boolean isFailOnMissingLocations() {
        return getEnvironmentOverrides().getFailOnMissingLocations() != null
            ? getEnvironmentOverrides().getFailOnMissingLocations()
            : getModernFlyway().getFailOnMissingLocations();
    }

    public void setFailOnMissingLocations(final Boolean failOnMissingLocationsProp) {
        getModernFlyway().setFailOnMissingLocations(failOnMissingLocationsProp);
    }

    @Override
    public String[] getLoggers() {
        return getEnvironmentOverrides().getLoggers() != null ? getEnvironmentOverrides().getLoggers()
            .toArray(String[]::new) : getModernFlyway().getLoggers().toArray(String[]::new);
    }

    /**
     * The loggers Flyway should use. Valid options are:
     *
     * <ul>
     *     <li>auto: Auto detect the logger (default behavior)</li>
     *     <li>console: Use stdout/stderr (only available when using the CLI)</li>
     *     <li>slf4j: Use the slf4j logger</li>
     *     <li>log4j2: Use the log4j2 logger</li>
     *     <li>apache-commons: Use the Apache Commons logger</li>
     * </ul>
     * Alternatively you can provide the fully qualified class name for any other logger to use that.
     */
    public void setLoggers(final String... loggers) {
        getModernFlyway().setLoggers(Arrays.stream(loggers).collect(Collectors.toList()));
    }

    @Override
    public int getConnectRetries() {
        final var connectionRetries = getCurrentResolvedEnvironment().getConnectRetries();
        return connectionRetries != null ? connectionRetries : 0;
    }

    /**
     * The maximum number of retries when attempting to connect to the database. After each failed attempt, Flyway will
     * wait 1 second before attempting to connect again, up to the maximum number of times specified by connectRetries.
     * The interval between retries doubles with each subsequent attempt.
     *
     * @param connectRetries The maximum number of retries (default: 0).
     */
    public void setConnectRetries(final int connectRetries) {
        if (connectRetries < 0) {
            throw new FlywayException("Invalid number of connectRetries (must be 0 or greater): " + connectRetries,
                CoreErrorCode.CONFIGURATION);
        }
        getCurrentUnresolvedEnvironment().setConnectRetries(connectRetries);
        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());
    }

    @Override
    public int getConnectRetriesInterval() {
        final Integer connectionRetriesInterval = getCurrentResolvedEnvironment().getConnectRetriesInterval();
        return connectionRetriesInterval != null ? connectionRetriesInterval : 120;
    }

    /**
     * The maximum time between retries when attempting to connect to the database in seconds. This will cap the
     * interval between connect retry to the value provided.
     *
     * @param connectRetriesInterval The maximum time between retries in seconds (default: 120).
     */
    public void setConnectRetriesInterval(final int connectRetriesInterval) {
        if (connectRetriesInterval < 0) {
            throw new FlywayException("Invalid number for connectRetriesInterval (must be 0 or greater): "
                + connectRetriesInterval, CoreErrorCode.CONFIGURATION);
        }
        getCurrentUnresolvedEnvironment().setConnectRetriesInterval(connectRetriesInterval);
        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());
    }

    @Override
    public String getInitSql() {
        return getCurrentResolvedEnvironment().getInitSql();
    }

    public void setInitSql(final String initSqlProp) {
        getCurrentUnresolvedEnvironment().setInitSql(initSqlProp);
        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());
    }

    @Override
    public MigrationVersion getBaselineVersion() {
        final String baselineVersion = getEnvironmentOverrides().getBaselineVersion() != null
            ? getEnvironmentOverrides().getBaselineVersion()
            : getModernFlyway().getBaselineVersion();

        return MigrationVersion.fromVersion(baselineVersion != null ? baselineVersion : "1");
    }

    public void setBaselineVersion(final String baselineVersionProp) {
        getModernFlyway().setBaselineVersion(baselineVersionProp);
    }

    public void setBaselineVersion(final MigrationVersion baselineVersion) {
        getModernFlyway().setBaselineVersion(baselineVersion.getVersion());
    }

    @Override
    public String getBaselineDescription() {
        return getEnvironmentOverrides().getBaselineDescription() != null
            ? getEnvironmentOverrides().getBaselineDescription()
            : getModernFlyway().getBaselineDescription();
    }

    public void setBaselineDescription(final String baselineDescriptionProp) {
        getModernFlyway().setBaselineDescription(baselineDescriptionProp);
    }

    @Override
    public boolean isSkipDefaultResolvers() {
        return getEnvironmentOverrides().getSkipDefaultResolvers() != null
            ? getEnvironmentOverrides().getSkipDefaultResolvers()
            : getModernFlyway().getSkipDefaultResolvers();
    }

    public void setSkipDefaultResolvers(final Boolean skipDefaultResolversProp) {
        getModernFlyway().setSkipDefaultResolvers(skipDefaultResolversProp);
    }

    @Override
    public boolean isSkipDefaultCallbacks() {
        return getEnvironmentOverrides().getSkipDefaultCallbacks() != null
            ? getEnvironmentOverrides().getSkipDefaultCallbacks()
            : getModernFlyway().getSkipDefaultCallbacks();
    }

    public void setSkipDefaultCallbacks(final Boolean skipDefaultCallbacksProp) {
        getModernFlyway().setSkipDefaultCallbacks(skipDefaultCallbacksProp);
    }

    @Override
    public String getSqlMigrationPrefix() {
        return getEnvironmentOverrides().getSqlMigrationPrefix() != null
            ? getEnvironmentOverrides().getSqlMigrationPrefix()
            : getModernFlyway().getSqlMigrationPrefix();
    }

    /**
     * Sets the file name prefix for sql migrations. SQL migrations have the following file name structure:
     * prefixVERSIONseparatorDESCRIPTIONsuffix, which using the defaults translates to V1_1__My_description.sql
     *
     * @param sqlMigrationPrefix The file name prefix for sql migrations (default: V)
     */
    public void setSqlMigrationPrefix(final String sqlMigrationPrefix) {
        getModernFlyway().setSqlMigrationPrefix(sqlMigrationPrefix);
    }

    @Override
    public boolean isExecuteInTransaction() {
        return getEnvironmentOverrides().getExecuteInTransaction() != null
            ? getEnvironmentOverrides().getExecuteInTransaction()
            : getModernFlyway().getExecuteInTransaction();
    }

    /**
     * Sets whether SQL should be executed within a transaction.
     *
     * @param executeInTransaction {@code true} to enable execution of SQL in a transaction, {@code false} otherwise
     */
    public void setExecuteInTransaction(final boolean executeInTransaction) {
        getModernFlyway().setExecuteInTransaction(executeInTransaction);
    }

    @Override
    public String getRepeatableSqlMigrationPrefix() {
        return getEnvironmentOverrides().getRepeatableSqlMigrationPrefix() != null
            ? getEnvironmentOverrides().getRepeatableSqlMigrationPrefix()
            : getModernFlyway().getRepeatableSqlMigrationPrefix();
    }

    public void setRepeatableSqlMigrationPrefix(final String repeatableSqlMigrationPrefixProp) {
        getModernFlyway().setRepeatableSqlMigrationPrefix(repeatableSqlMigrationPrefixProp);
    }

    @Override
    public String getSqlMigrationSeparator() {
        return getEnvironmentOverrides().getSqlMigrationSeparator() != null
            ? getEnvironmentOverrides().getSqlMigrationSeparator()
            : getModernFlyway().getSqlMigrationSeparator();
    }

    /**
     * Sets the file name separator for sql migrations. SQL migrations have the following file name structure:
     * prefixVERSIONseparatorDESCRIPTIONsuffix, which using the defaults translates to V1_1__My_description.sql
     *
     * @param sqlMigrationSeparator The file name separator for sql migrations (default: __)
     */
    public void setSqlMigrationSeparator(final String sqlMigrationSeparator) {
        if (!StringUtils.hasLength(sqlMigrationSeparator)) {
            throw new FlywayException("sqlMigrationSeparator cannot be empty!", CoreErrorCode.CONFIGURATION);
        }

        getModernFlyway().setSqlMigrationSeparator(sqlMigrationSeparator);
    }

    @Override
    public String[] getSqlMigrationSuffixes() {
        return getEnvironmentOverrides().getSqlMigrationSuffixes() != null
            ? getEnvironmentOverrides().getSqlMigrationSuffixes().toArray(String[]::new)
            : getModernFlyway().getSqlMigrationSuffixes().toArray(String[]::new);
    }

    /**
     * The file name suffixes for SQL migrations. (default: .sql) SQL migrations have the following file name structure:
     * prefixVERSIONseparatorDESCRIPTIONsuffix, which using the defaults translates to V1_1__My_description.sql Multiple
     * suffixes (like .sql,.pkg,.pkb) can be specified for easier compatibility with other tools such as editors with
     * specific file associations.
     *
     * @param sqlMigrationSuffixes The file name suffixes for SQL migrations.
     */
    public void setSqlMigrationSuffixes(final String... sqlMigrationSuffixes) {
        getModernFlyway().setSqlMigrationSuffixes(Arrays.stream(sqlMigrationSuffixes).collect(Collectors.toList()));
    }

    @Override
    public boolean isPlaceholderReplacement() {
        return getEnvironmentOverrides().getPlaceholderReplacement() != null
            ? getEnvironmentOverrides().getPlaceholderReplacement()
            : getModernFlyway().getPlaceholderReplacement();
    }

    public void setPlaceholderReplacement(final Boolean placeholderReplacementProp) {
        getModernFlyway().setPlaceholderReplacement(placeholderReplacementProp);
    }

    @Override
    public String getPlaceholderSuffix() {
        return getEnvironmentOverrides().getPlaceholderSuffix() != null
            ? getEnvironmentOverrides().getPlaceholderSuffix()
            : getModernFlyway().getPlaceholderSuffix();
    }

    /**
     * Sets the suffix of every placeholder.
     *
     * @param placeholderSuffix The suffix of every placeholder. (default: } )
     */
    public void setPlaceholderSuffix(final String placeholderSuffix) {
        if (!StringUtils.hasLength(placeholderSuffix)) {
            throw new FlywayException("placeholderSuffix cannot be empty!", CoreErrorCode.CONFIGURATION);
        }
        getModernFlyway().setPlaceholderSuffix(placeholderSuffix);
    }

    @Override
    public String getPlaceholderPrefix() {
        return getEnvironmentOverrides().getPlaceholderPrefix() != null
            ? getEnvironmentOverrides().getPlaceholderPrefix()
            : getModernFlyway().getPlaceholderPrefix();
    }

    /**
     * Sets the prefix of every placeholder.
     *
     * @param placeholderPrefix The prefix of every placeholder. (default: ${ )
     */
    public void setPlaceholderPrefix(final String placeholderPrefix) {
        if (!StringUtils.hasLength(placeholderPrefix)) {
            throw new FlywayException("placeholderPrefix cannot be empty!", CoreErrorCode.CONFIGURATION);
        }
        getModernFlyway().setPlaceholderPrefix(placeholderPrefix);
    }

    @Override
    public String getPlaceholderSeparator() {
        return getEnvironmentOverrides().getPlaceholderSeparator() != null
            ? getEnvironmentOverrides().getPlaceholderSeparator()
            : getModernFlyway().getPlaceholderSeparator();
    }

    /**
     * Sets the separator of default placeholders.
     *
     * @param placeholderSeparator The separator of default placeholders. (default: : )
     */
    public void setPlaceholderSeparator(final String placeholderSeparator) {
        if (!StringUtils.hasLength(placeholderSeparator)) {
            throw new FlywayException("placeholderSeparator cannot be empty!", CoreErrorCode.CONFIGURATION);
        }
        getModernFlyway().setPlaceholderSeparator(placeholderSeparator);
    }

    @Override
    public String getScriptPlaceholderSuffix() {
        return getEnvironmentOverrides().getScriptPlaceholderSuffix() != null
            ? getEnvironmentOverrides().getScriptPlaceholderSuffix()
            : getModernFlyway().getScriptPlaceholderSuffix();
    }

    /**
     * Sets the suffix of every placeholder.
     *
     * @param scriptPlaceholderSuffix The suffix of every placeholder. (default: __ )
     */
    public void setScriptPlaceholderSuffix(final String scriptPlaceholderSuffix) {
        if (!StringUtils.hasLength(scriptPlaceholderSuffix)) {
            throw new FlywayException("scriptPlaceholderSuffix cannot be empty!", CoreErrorCode.CONFIGURATION);
        }
        getModernFlyway().setScriptPlaceholderSuffix(scriptPlaceholderSuffix);
    }

    @Override
    public String getScriptPlaceholderPrefix() {
        return getEnvironmentOverrides().getScriptPlaceholderPrefix() != null
            ? getEnvironmentOverrides().getScriptPlaceholderPrefix()
            : getModernFlyway().getScriptPlaceholderPrefix();
    }

    /**
     * Sets the prefix of every script placeholder.
     *
     * @param scriptPlaceholderPrefix The prefix of every placeholder. (default: FP__ )
     */
    public void setScriptPlaceholderPrefix(final String scriptPlaceholderPrefix) {
        if (!StringUtils.hasLength(scriptPlaceholderPrefix)) {
            throw new FlywayException("scriptPlaceholderPrefix cannot be empty!", CoreErrorCode.CONFIGURATION);
        }
        getModernFlyway().setScriptPlaceholderPrefix(scriptPlaceholderPrefix);
    }

    @Override
    public String getPowershellExecutable() {
        return getEnvironmentOverrides().getPowershellExecutable() != null
            ? getEnvironmentOverrides().getPowershellExecutable()
            : getModernFlyway().getPowershellExecutable();
    }

    /**
     * Sets the PowerShell executable used for running PowerShell scripts.
     *
     * @param powershellExecutable The PowerShell executable (default: "powershell" on Windows, "pwsh" on other
     *                             platforms)
     */
    public void setPowershellExecutable(final String powershellExecutable) {
        getModernFlyway().setPowershellExecutable(powershellExecutable);
    }

    @Override
    public Map<String, String> getPlaceholders() {
        return getEnvironmentOverrides().getPlaceholders() != null
            ? getEnvironmentOverrides().getPlaceholders()
            : getModernFlyway().getPlaceholders();
    }

    public void setPlaceholders(final Map<String, String> placeholdersFromProps) {
        getModernFlyway().setPlaceholders(placeholdersFromProps);
    }

    @Override
    public MigrationVersion getTarget() {
        final String target = getEnvironmentOverrides().getTarget() != null
            ? getEnvironmentOverrides().getTarget()
            : getModernFlyway().getTarget();
        if (target.endsWith("?")) {
            getModernFlyway().setFailOnMissingTarget(false);
            return MigrationVersion.fromVersion(target.substring(0, target.length() - 1));
        } else {
            getModernFlyway().setFailOnMissingTarget(true);
            return MigrationVersion.fromVersion(target);
        }
    }

    public void setTarget(final MigrationVersion target) {
        if (target != null) {
            getModernFlyway().setTarget(target.getName());
        } else {
            getModernFlyway().setTarget("latest");
        }
    }

    @Override
    public boolean isFailOnMissingTarget() {
        return getEnvironmentOverrides().getFailOnMissingTarget() != null
            ? getEnvironmentOverrides().getFailOnMissingTarget()
            : getModernFlyway().getFailOnMissingTarget();
    }

    @Override
    public MigrationPattern[] getCherryPick() {
        final var patternsStub = pluginRegister.getInstanceOf(CherryPickConfigurationExtensionStub.class);
        if (patternsStub == null) {
            LOG.debug("CherryPickConfigurationExtension not found");
            return null;
        }

        return patternsStub.getMigrationPatterns(this);
    }

    @Override
    public String getTable() {
        return getEnvironmentOverrides().getTable() != null
            ? getEnvironmentOverrides().getTable()
            : getModernFlyway().getTable();
    }

    public void setTable(final String tableProp) {
        getModernFlyway().setTable(tableProp);
    }

    @Override
    public String getTablespace() {
        return getEnvironmentOverrides().getTablespace() != null
            ? getEnvironmentOverrides().getTablespace()
            : getModernFlyway().getTablespace();
    }

    public void setTablespace(final String tablespaceProp) {
        getModernFlyway().setTablespace(tablespaceProp);
    }

    /**
     * Sets the file where to output the SQL statements of a migration dry run. {@code null} to execute the SQL
     * statements directly against the database. If the file specified is in a non-existent directory, Flyway will
     * create all directories and parent directories as needed.
     * <i>Flyway Teams only</i>
     *
     * @param dryRunOutput The output file or {@code null} to execute the SQL statements directly against the database.
     */
    public void setDryRunOutputAsFile(final File dryRunOutput) {
        setDryRunOutputAsFileName(dryRunOutput == null ? null : dryRunOutput.getAbsolutePath());
    }

    /**
     * Sets the file where to output the SQL statements of a migration dry run. {@code null} to execute the SQL
     * statements directly against the database. If the file specified is in a non-existent directory, Flyway will
     * create all directories and parent directories as needed. Paths starting with s3: point to a bucket in AWS S3,
     * which must exist. They are in the format s3:<bucket>(/optionalfolder/subfolder)/filename.sql Paths starting with
     * gcs: point to a bucket in Google Cloud Storage, which must exist. They are in the format
     * gcs:<bucket>(/optionalfolder/subfolder)/filename.sql
     * <i>Flyway Teams only</i>
     *
     * @param dryRunOutputFileName The name of the output file or {@code null} to execute the SQL statements directly
     *                             against the database.
     */
    public void setDryRunOutputAsFileName(final String dryRunOutputFileName) {
        if (isOSS()) {
            throw new FlywayEditionUpgradeRequiredException(null, "dryRunOutput");
        }
        pluginRegister.getInstanceOf(DryRunConfigurationExtensionStub.class).setOutputStream(null);
        getModernFlyway().setDryRunOutput(dryRunOutputFileName);
    }

    /**
     * Sets the locations to scan recursively for migrations. The location type is determined by its prefix. Unprefixed
     * locations or locations starting with {@code classpath:} point to a package on the classpath and may contain both
     * SQL and Java-based migrations. Locations starting with {@code filesystem:} point to a directory on the
     * filesystem, may only contain SQL migrations and are only scanned recursively down non-hidden directories.
     *
     * @param locations Locations to scan recursively for migrations. (default: db/migration)
     */
    public void setLocationsAsStrings(final String... locations) {
        getModernFlyway().setLocations(Arrays.stream(locations).collect(Collectors.toList()));
    }

    /**
     * Sets the locations to scan recursively for callbacks. The location type is determined by its prefix. Unprefixed
     * locations or locations starting with {@code classpath:} point to a package on the classpath and may contain both
     * SQL and Java-based callbacks. Locations starting with {@code filesystem:} point to a directory on the filesystem,
     * may only contain SQL callbacks and are only scanned recursively down non-hidden directories.
     *
     * @param callbackLocations Locations to scan recursively for callbacks.
     */
    public void setCallbackLocationsAsStrings(final String... callbackLocations) {
        getModernFlyway().setCallbackLocations(Arrays.stream(callbackLocations).collect(Collectors.toList()));
    }

    public void setEnvironment(final String environment) {
        if (modernConfig.getEnvironments().containsKey(environment)) {
            getModernFlyway().setEnvironment(environment);
        } else {
            final Optional<String> suggestion = findCaseInsensitiveMatch(modernConfig.getEnvironments().keySet(),
                environment);
            throw new FlywayException("Environment '" + environment + "' not found." + suggestion.map(s ->
                " Did you mean '"
                    + s
                    + "'?").orElse(""));
        }
    }

    public void setEnvironmentGroup(final String environmentGroup) {
        if (!StringUtils.hasText(environmentGroup)) {
            getModernFlyway().setEnvironmentGroup(null);
            return;
        }
        validateEnvironmentGroupExists(environmentGroup);
        getModernFlyway().setEnvironmentGroup(environmentGroup);
    }

    public void setProvisionMode(final ProvisionerMode provisionerMode) {
        getModernFlyway().setProvisionMode(provisionerMode.getValue());
    }

    @Override
    public String getAggregationBucket() {
        return getModernFlyway().getAggregationBucket();
    }

    public void setAggregationBucket(final String aggregationBucket) {
        getModernFlyway().setAggregationBucket(aggregationBucket);
    }

    // Backwards compatible alias for provisionMode
    public void setEnvironmentProvisionMode(final ProvisionerMode provisionMode) {
        setProvisionMode(provisionMode);
    }

    public void setAllEnvironments(final Map<String, EnvironmentModel> environments) {
        modernConfig.setEnvironments(environments);
        resolvedEnvironments.clear();
    }

    /**
     * Sets the encoding of SQL migrations.
     *
     * @param encoding The encoding of SQL migrations. (default: UTF-8)
     */
    public void setEncodingAsString(final String encoding) {
        getModernFlyway().setEncoding(encoding);
    }

    /**
     * Sets the target version up to which Flyway should consider migrations. Migrations with a higher version number
     * will be ignored. Special values:
     * <ul>
     * <li>{@code current}: Designates the current version of the schema</li>
     * <li>{@code latest}: The latest version of the schema, as defined by the migration with the highest version</li>
     * <li>{@code next}: The next version of the schema, as defined by the first pending migration</li>
     * <li>
     *     &lt;version&gt;? (end with a '?'): Instructs Flyway not to fail if the target version doesn't exist.
     *     In this case, Flyway will go up to but not beyond the specified target
     *     (default: fail if the target version doesn't exist) <i>Flyway Teams only</i>
     * </li>
     * </ul>
     * Defaults to {@code latest}.
     */
    public void setTargetAsString(final String target) {
        getModernFlyway().setTarget(target);
    }

    /**
     * The manually added Java-based migrations. These are not Java-based migrations discovered through classpath
     * scanning and instantiated by Flyway. Instead these are manually added instances of JavaMigration. This is
     * particularly useful when working with a dependency injection container, where you may want the DI container to
     * instantiate the class and wire up its dependencies for you.
     *
     * @param javaMigrations The manually added Java-based migrations. An empty array if none. (default: none)
     */
    public void setJavaMigrations(final JavaMigration... javaMigrations) {
        if (javaMigrations == null) {
            throw new FlywayException("javaMigrations cannot be null", CoreErrorCode.CONFIGURATION);
        }
        this.javaMigrations = javaMigrations;
    }

    /**
     * Sets the datasource to use. Must have the necessary privileges to execute DDL. To use a custom ClassLoader,
     * setClassLoader() must be called prior to calling this method.
     *
     * @param url      The JDBC URL of the database.
     * @param user     The user of the database.
     * @param password The password of the database.
     */
    public void setDataSource(final String url, final String user, final String password) {
        getCurrentUnresolvedEnvironment().setUrl(url);
        getCurrentUnresolvedEnvironment().setUser(user);
        getCurrentUnresolvedEnvironment().setPassword(password);

        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());
        if (NativeConnectorsModeUtils.canCreateDataSource(this)) {
            dataSources.put(getCurrentEnvironmentName(),
                new DataSourceModel(new DriverDataSource(classLoader,
                    null,
                    url,
                    user,
                    password,
                    this,
                    getCurrentUnresolvedEnvironment().getJdbcProperties()), true));
        }
        guardJdbcSecretsManagerURL(url);
    }

    /**
     * Sets the version to tag an existing schema with when executing baseline.
     *
     * @param baselineVersion The version to tag an existing schema with when executing baseline. (default: 1)
     */
    public void setBaselineVersionAsString(final String baselineVersion) {
        setBaselineVersion(baselineVersion);
    }

    /**
     * Set the callbacks for lifecycle notifications.
     *
     * @param callbacks The fully qualified class names, or full qualified package to scan, of the callbacks for
     *                  lifecycle notifications. (default: none)
     */
    public void setCallbacksAsClassNames(final String... callbacks) {
        getModernFlyway().setCallbacks(Arrays.stream(callbacks).collect(Collectors.toList()));
    }

    private void loadUnloadedCallbacks() {
        final List<String> callbacks = getEnvironmentOverrides().getCallbacks() != null
            ? getEnvironmentOverrides().getCallbacks()
            : getModernFlyway().getCallbacks();

        for (final String callback : callbacks) {
            final List<Callback> newCallbacks = loadCallbackPath(callback);
            this.callbacks.addAll(newCallbacks.stream().filter(this::callbackNotLoadedYet).toList());
        }
    }

    /**
     * Load this callback path as a class if it exists, else scan this location for classes that implement Callback.
     *
     * @param callbackPath The path to load or scan.
     */
    private List<Callback> loadCallbackPath(final String callbackPath) {
        final List<Callback> callbacks = new ArrayList<>();
        // try to load it as a classname
        Object o = null;
        try {
            o = ClassUtils.instantiate(callbackPath, classLoader);
        } catch (final FlywayException ex) {
            // If the path failed to load, assume it points to a package instead.
        }

        if (o != null) {
            // If we have a non-null o, check that it inherits from the right interface
            if (o instanceof Callback) {
                callbacks.add((Callback) o);
            } else {
                throw new FlywayException("Invalid callback: "
                    + callbackPath
                    + " (must implement org.flywaydb.core.api.callback.Callback)", CoreErrorCode.CONFIGURATION);
            }
        } else {
            // else try to scan this location and load all callbacks found within
            callbacks.addAll(loadCallbackLocation(callbackPath, true));
        }

        return callbacks;
    }

    private boolean callbackNotLoadedYet(final Callback callback) {
        return this.callbacks.stream()
            .noneMatch(c -> c.getClass().getCanonicalName().equals(callback.getClass().getCanonicalName()));
    }

    /**
     * Scan this location for classes that implement Callback.
     *
     * @param path            The path to scan.
     * @param errorOnNotFound Whether to show an error if the location is not found.
     */
    public List<Callback> loadCallbackLocation(final String path, final boolean errorOnNotFound) {
        final List<Callback> callbacks = new ArrayList<>();
        final List<String> callbackClasses = classScanner.scanForType(path, Callback.class, errorOnNotFound);
        for (final String callback : callbackClasses) {
            Class<? extends Callback> callbackClass;
            try {
                callbackClass = ClassUtils.loadClass(Callback.class, callback, classLoader);
            } catch (final Throwable e) {
                final Throwable rootCause = ExceptionUtils.getRootCause(e);
                LOG.warn("Skipping " + Callback.class + ": " + ClassUtils.formatThrowable(e) + (rootCause == e
                    ? ""
                    : " caused by " + ClassUtils.formatThrowable(rootCause) + " at " + ExceptionUtils.getThrowLocation(
                        rootCause)));
                callbackClass = null;
            }
            if (callbackClass != null) { // Filter out abstract classes
                final Callback callbackObj = ClassUtils.instantiate(callback, classLoader);
                callbacks.add(callbackObj);
            }
        }

        return callbacks;
    }

    /**
     * Sets custom MigrationResolvers to be used in addition to the built-in ones for resolving Migrations to apply.
     *
     * @param resolvers The fully qualified class names of the custom MigrationResolvers to be used in addition to the
     *                  built-in ones for resolving Migrations to apply. (default: empty list)
     */
    public void setResolversAsClassNames(final String... resolvers) {
        getModernFlyway().setMigrationResolvers(Arrays.stream(resolvers).collect(Collectors.toList()));
    }

    /**
     * Whether Flyway should attempt to create the schemas specified in the schemas property.
     *
     * @param createSchemas @{code true} to attempt to create the schemas (default: {@code true})
     */
    public void setShouldCreateSchemas(final boolean createSchemas) {
        getModernFlyway().setCreateSchemas(createSchemas);
    }

    /**
     * Configure with the same values as this existing configuration.
     */
    public void configure(final Configuration configuration) {
        modernConfig = ConfigurationModel.clone(configuration.getModernConfig());
        workingDirectory = configuration.getWorkingDirectory();

        setJavaMigrations(configuration.getJavaMigrations());
        resourceProvider = configuration.getResourceProvider();
        javaMigrationClassProvider = configuration.getJavaMigrationClassProvider();
        setCallbacks(configuration.getCallbacks());

        setClassLoader(configuration.getClassLoader());

        setResolvers(configuration.getResolvers().clone());

        resolvedEnvironments.clear();
        resolvedEnvironments.putAll(configuration.getCachedResolvedEnvironments());
        dataSources.clear();
        dataSources.putAll(configuration.getCachedDataSources());
        pluginRegister = configuration.getPluginRegister().getCopy();
        pluginRegister.getInstanceOf(DryRunConfigurationExtensionStub.class)
            .setOutputStream(configuration.getDryRunOutput());

        configureFromConfigurationProviders(this);
    }

    /**
     * Configures Flyway with these properties. This overwrites any existing configuration. Properties are documented
     * here: <a href="https://documentation.red-gate.com/fd/parameters-184127474.html">...</a>
     * <p>To use a custom ClassLoader, setClassLoader() must be called prior to calling this method.</p>
     *
     * @param properties Properties used for configuration.
     * @throws FlywayException when the configuration failed.
     */
    public void configure(final Properties properties) {
        configure(ConfigUtils.propertiesToMap(properties));
    }

    private void setJarDirsAsStrings(final String... jarDirs) {
        getModernFlyway().setJarDirs(Arrays.stream(jarDirs).collect(Collectors.toList()));
    }

    /**
     * Configures Flyway with these properties. This overwrites any existing configuration. Properties are documented
     * here: <a href="https://documentation.red-gate.com/fd/parameters-184127474.html">...</a>
     * <p>To use a custom ClassLoader, it must be passed to the Flyway constructor prior to calling this method.</p>
     *
     * @param props Properties used for configuration.
     * @throws FlywayException when the configuration failed.
     */

    public void configure(Map<String, String> props) {
        // Make copy to prevent removing elements from the original.
        final Map<String, String> tempProps = new HashMap<>(props);

        for (final String key : props.keySet()) {
            if (key.startsWith("environments." + TEMP_ENVIRONMENT_NAME)) {
                tempProps.put(key.replace("environments." + TEMP_ENVIRONMENT_NAME, "flyway"), props.get(key));
            }
        }

        props = new HashMap<>(tempProps);

        props.computeIfAbsent(ConfigUtils.REPORT_FILENAME, k -> getModernFlyway().getReportFilename());

        final Map<String, Map<String, Object>> configExtensionsPropertyMap = new HashMap<>();

        final Collection<String> keysToRemove = new ArrayList<>();

        for (final Map.Entry<String, String> params : props.entrySet()) {

            final String text = params.getKey();
            final Matcher matcher = ANY_WORD_BETWEEN_TWO_DOTS_PATTERN.matcher(text);
            final String rootNamespace = matcher.find() ? matcher.group(1) : "";

            final List<ConfigurationExtension> configExtensions = pluginRegister.getInstancesOf(ConfigurationExtension.class)
                .stream()
                .filter(c -> c.getNamespace().isEmpty() || rootNamespace.equals(c.getNamespace()))
                .toList();

            configExtensions.forEach(c -> {
                String replaceNamespace = "flyway.";
                if (StringUtils.hasText(rootNamespace) && !c.getNamespace().isEmpty()) {
                    replaceNamespace = "flyway." + rootNamespace + ".";
                }
                final String fixedKey = params.getKey().replace(replaceNamespace, "");
                parsePropertiesFromConfigExtension(configExtensionsPropertyMap, keysToRemove, params, fixedKey, c);
            });
        }

        determineKeysToRemoveAndRemoveFromProps(configExtensionsPropertyMap, keysToRemove, props);

        final String reportFilenameProp = props.remove(ConfigUtils.REPORT_FILENAME);
        if (reportFilenameProp != null) {
            setReportFilename(reportFilenameProp);
        }

        final String driverProp = props.remove(ConfigUtils.DRIVER);
        if (driverProp != null) {
            setDriver(driverProp);
        }
        final String urlProp = props.remove(ConfigUtils.URL);
        if (urlProp != null) {
            setUrl(urlProp);
        }
        final String userProp = props.remove(ConfigUtils.USER);
        if (userProp != null) {
            setUser(userProp);
        }

        final String outputProgress = props.remove(ConfigUtils.OUTPUT_PROGRESS);
        if (outputProgress != null) {
            getModernFlyway().setOutputProgress(Boolean.parseBoolean(outputProgress));
        }

        final String outputLogsInJson = props.remove(ConfigUtils.OUTPUT_LOGS_IN_JSON);
        if (outputLogsInJson != null) {
            getModernFlyway().setOutputLogsInJson(Boolean.parseBoolean(outputLogsInJson));
        }

        final String passwordProp = props.remove(ConfigUtils.PASSWORD);
        if (passwordProp != null) {
            setPassword(passwordProp);
        }
        final Integer connectRetriesProp = removeInteger(props, ConfigUtils.CONNECT_RETRIES);
        if (connectRetriesProp != null) {
            setConnectRetries(connectRetriesProp);
        }
        final Integer connectRetriesIntervalProp = removeInteger(props, ConfigUtils.CONNECT_RETRIES_INTERVAL);
        if (connectRetriesIntervalProp != null) {
            setConnectRetriesInterval(connectRetriesIntervalProp);
        }
        final String initSqlProp = props.remove(ConfigUtils.INIT_SQL);
        if (initSqlProp != null) {
            setInitSql(initSqlProp);
        }
        final String outputType = props.remove(ConfigUtils.OUTPUT_TYPE);
        if (outputType != null) {
            getModernFlyway().setOutputType(outputType);
        }
        final String locationsProp = props.remove(ConfigUtils.LOCATIONS);
        if (locationsProp != null) {
            setLocationsAsStrings(StringUtils.tokenizeToStringArray(locationsProp, ","));
        }
        final String callbackLocationsProp = props.remove(ConfigUtils.CALLBACK_LOCATIONS);
        if (callbackLocationsProp != null) {
            setCallbackLocationsAsStrings(StringUtils.tokenizeToStringArray(callbackLocationsProp, ","));
        }
        final String jarDirsProp = props.remove(ConfigUtils.JAR_DIRS);
        if (jarDirsProp != null) {
            setJarDirsAsStrings(StringUtils.tokenizeToStringArray(jarDirsProp, ","));
        }
        final Boolean placeholderReplacementProp = removeBoolean(props, ConfigUtils.PLACEHOLDER_REPLACEMENT);
        if (placeholderReplacementProp != null) {
            setPlaceholderReplacement(placeholderReplacementProp);
        }
        final String placeholderPrefixProp = props.remove(ConfigUtils.PLACEHOLDER_PREFIX);
        if (placeholderPrefixProp != null) {
            setPlaceholderPrefix(placeholderPrefixProp);
        }
        final String placeholderSuffixProp = props.remove(ConfigUtils.PLACEHOLDER_SUFFIX);
        if (placeholderSuffixProp != null) {
            setPlaceholderSuffix(placeholderSuffixProp);
        }
        final String placeholderSeparatorProp = props.remove(ConfigUtils.PLACEHOLDER_SEPARATOR);
        if (placeholderSeparatorProp != null) {
            setPlaceholderSeparator(placeholderSeparatorProp);
        }
        final String scriptPlaceholderPrefixProp = props.remove(ConfigUtils.SCRIPT_PLACEHOLDER_PREFIX);
        if (scriptPlaceholderPrefixProp != null) {
            setScriptPlaceholderPrefix(scriptPlaceholderPrefixProp);
        }
        final String scriptPlaceholderSuffixProp = props.remove(ConfigUtils.SCRIPT_PLACEHOLDER_SUFFIX);
        if (scriptPlaceholderSuffixProp != null) {
            setScriptPlaceholderSuffix(scriptPlaceholderSuffixProp);
        }
        final String powershellExecutableProp = props.remove(ConfigUtils.POWERSHELL_EXECUTABLE);
        if (powershellExecutableProp != null) {
            setPowershellExecutable(powershellExecutableProp);
        }
        final String sqlMigrationPrefixProp = props.remove(ConfigUtils.SQL_MIGRATION_PREFIX);
        if (sqlMigrationPrefixProp != null) {
            setSqlMigrationPrefix(sqlMigrationPrefixProp);
        }
        final String repeatableSqlMigrationPrefixProp = props.remove(ConfigUtils.REPEATABLE_SQL_MIGRATION_PREFIX);
        if (repeatableSqlMigrationPrefixProp != null) {
            setRepeatableSqlMigrationPrefix(repeatableSqlMigrationPrefixProp);
        }
        final String sqlMigrationSeparatorProp = props.remove(ConfigUtils.SQL_MIGRATION_SEPARATOR);
        if (sqlMigrationSeparatorProp != null) {
            setSqlMigrationSeparator(sqlMigrationSeparatorProp);
        }
        final String sqlMigrationSuffixesProp = props.remove(ConfigUtils.SQL_MIGRATION_SUFFIXES);
        if (sqlMigrationSuffixesProp != null) {
            setSqlMigrationSuffixes(StringUtils.tokenizeToStringArray(sqlMigrationSuffixesProp, ","));
        }
        final String encodingProp = props.remove(ConfigUtils.ENCODING);
        if (encodingProp != null) {
            setEncodingAsString(encodingProp);
        }
        final Boolean detectEncoding = removeBoolean(props, ConfigUtils.DETECT_ENCODING);
        if (detectEncoding != null) {
            setDetectEncoding(detectEncoding);
        }
        final Boolean executeInTransaction = removeBoolean(props, ConfigUtils.EXECUTE_IN_TRANSACTION);
        if (executeInTransaction != null) {
            setExecuteInTransaction(executeInTransaction);
        }
        final String defaultSchemaProp = props.remove(ConfigUtils.DEFAULT_SCHEMA);
        if (defaultSchemaProp != null) {
            setDefaultSchema(defaultSchemaProp);
        }
        final String schemasProp = props.remove(ConfigUtils.SCHEMAS);
        if (schemasProp != null) {
            setSchemas(StringUtils.tokenizeToStringArray(schemasProp, ","));
        }
        final String tableProp = props.remove(ConfigUtils.TABLE);
        if (tableProp != null) {
            setTable(tableProp);
        }
        final String tablespaceProp = props.remove(ConfigUtils.TABLESPACE);
        if (tablespaceProp != null) {
            setTablespace(tablespaceProp);
        }
        final Boolean cleanDisabledProp = removeBoolean(props, ConfigUtils.CLEAN_DISABLED);
        if (cleanDisabledProp != null) {
            setCleanDisabled(cleanDisabledProp);
        }
        final Boolean communityDBSupportEnabledProd = removeBoolean(props, ConfigUtils.COMMUNITY_DB_SUPPORT_ENABLED);
        if (communityDBSupportEnabledProd != null) {
            setCommunityDBSupportEnabled(communityDBSupportEnabledProd);
        }
        final Boolean reportEnabledProp = removeBoolean(props, ConfigUtils.REPORT_ENABLED);
        if (reportEnabledProp != null) {
            setReportEnabled(reportEnabledProp);
        }
        final Boolean validateOnMigrateProp = removeBoolean(props, ConfigUtils.VALIDATE_ON_MIGRATE);
        if (validateOnMigrateProp != null) {
            setValidateOnMigrate(validateOnMigrateProp);
        }
        final String baselineVersionProp = props.remove(ConfigUtils.BASELINE_VERSION);
        if (baselineVersionProp != null) {
            setBaselineVersion(baselineVersionProp);
        }
        final String baselineDescriptionProp = props.remove(ConfigUtils.BASELINE_DESCRIPTION);
        if (baselineDescriptionProp != null) {
            setBaselineDescription(baselineDescriptionProp);
        }
        final Boolean baselineOnMigrateProp = removeBoolean(props, ConfigUtils.BASELINE_ON_MIGRATE);
        if (baselineOnMigrateProp != null) {
            setBaselineOnMigrate(baselineOnMigrateProp);
        }
        final Boolean validateMigrationNamingProp = removeBoolean(props, ConfigUtils.VALIDATE_MIGRATION_NAMING);
        if (validateMigrationNamingProp != null) {
            setValidateMigrationNaming(validateMigrationNamingProp);
        }
        final String targetProp = props.remove(ConfigUtils.TARGET);
        if (targetProp != null) {
            setTargetAsString(targetProp);
        }
        final String loggersProp = props.remove(ConfigUtils.LOGGERS);
        if (loggersProp != null) {
            setLoggers(StringUtils.tokenizeToStringArray(loggersProp, ","));
        }
        final Integer lockRetryCount = removeInteger(props, ConfigUtils.LOCK_RETRY_COUNT);
        if (lockRetryCount != null) {
            setLockRetryCount(lockRetryCount);
        }
        final Boolean outOfOrderProp = removeBoolean(props, ConfigUtils.OUT_OF_ORDER);
        if (outOfOrderProp != null) {
            setOutOfOrder(outOfOrderProp);
        }
        final Boolean skipExecutingMigrationsProp = removeBoolean(props, ConfigUtils.SKIP_EXECUTING_MIGRATIONS);
        if (skipExecutingMigrationsProp != null) {
            setSkipExecutingMigrations(skipExecutingMigrationsProp);
        }
        final Boolean outputQueryResultsProp = removeBoolean(props, ConfigUtils.OUTPUT_QUERY_RESULTS);
        if (outputQueryResultsProp != null) {
            setOutputQueryResults(outputQueryResultsProp);
        }
        final String resolversProp = props.remove(ConfigUtils.RESOLVERS);
        if (StringUtils.hasLength(resolversProp)) {
            setResolversAsClassNames(StringUtils.tokenizeToStringArray(resolversProp, ","));
        }
        final Boolean skipDefaultResolversProp = removeBoolean(props, ConfigUtils.SKIP_DEFAULT_RESOLVERS);
        if (skipDefaultResolversProp != null) {
            setSkipDefaultResolvers(skipDefaultResolversProp);
        }
        final String callbacksProp = props.remove(ConfigUtils.CALLBACKS);
        if (StringUtils.hasLength(callbacksProp)) {
            setCallbacksAsClassNames(StringUtils.tokenizeToStringArray(callbacksProp, ","));
        }
        final Boolean skipDefaultCallbacksProp = removeBoolean(props, ConfigUtils.SKIP_DEFAULT_CALLBACKS);
        if (skipDefaultCallbacksProp != null) {
            setSkipDefaultCallbacks(skipDefaultCallbacksProp);
        }
        final Map<String, String> placeholdersFromProps = getPropertiesUnderNamespace(props,
            getPlaceholders(),
            ConfigUtils.PLACEHOLDERS_PROPERTY_PREFIX);
        setPlaceholders(placeholdersFromProps);
        final Boolean mixedProp = removeBoolean(props, ConfigUtils.MIXED);
        if (mixedProp != null) {
            setMixed(mixedProp);
        }
        final Boolean groupProp = removeBoolean(props, ConfigUtils.GROUP);
        if (groupProp != null) {
            setGroup(groupProp);
        }
        final String installedByProp = props.remove(ConfigUtils.INSTALLED_BY);
        if (installedByProp != null) {
            setInstalledBy(installedByProp);
        }
        final String dryRunOutputProp = props.remove(ConfigUtils.DRYRUN_OUTPUT);
        if (dryRunOutputProp != null) {
            setDryRunOutputAsFileName(dryRunOutputProp);
        }
        final String errorOverridesProp = props.remove(ConfigUtils.ERROR_OVERRIDES);
        if (errorOverridesProp != null) {
            setErrorOverrides(StringUtils.tokenizeToStringArray(errorOverridesProp, ","));
        }
        final Boolean streamProp = removeBoolean(props, ConfigUtils.STREAM);
        if (streamProp != null) {
            setStream(streamProp);
        }
        final Boolean batchProp = removeBoolean(props, ConfigUtils.BATCH);
        if (batchProp != null) {
            setBatch(batchProp);
        }
        final Boolean createSchemasProp = removeBoolean(props, ConfigUtils.CREATE_SCHEMAS);
        if (createSchemasProp != null) {
            setShouldCreateSchemas(createSchemasProp);
        }
        final String kerberosConfigFile = props.remove(ConfigUtils.KERBEROS_CONFIG_FILE);
        if (kerberosConfigFile != null) {
            setKerberosConfigFile(kerberosConfigFile);
        }
        final String ignoreMigrationPatternsProp = props.remove(ConfigUtils.IGNORE_MIGRATION_PATTERNS);
        if (ignoreMigrationPatternsProp != null) {
            setIgnoreMigrationPatterns(StringUtils.tokenizeToStringArray(ignoreMigrationPatternsProp, ","));
        }
        final Boolean failOnMissingLocationsProp = removeBoolean(props, ConfigUtils.FAIL_ON_MISSING_LOCATIONS);
        if (failOnMissingLocationsProp != null) {
            setFailOnMissingLocations(failOnMissingLocationsProp);
        }

        final Map<String, String> jdbcPropertiesFromProps = getPropertiesUnderNamespace(props,
            getJdbcProperties(),
            ConfigUtils.JDBC_PROPERTIES_PREFIX);
        if (!jdbcPropertiesFromProps.isEmpty()) {
            setJdbcProperties(jdbcPropertiesFromProps);
        }

        if (getDataSource() == null || Stream.of(urlProp, driverProp, userProp, passwordProp)
            .anyMatch(StringUtils::hasText)) {
            final String environmentName = getCurrentEnvironmentName();
            if (resolvedEnvironments.containsKey(environmentName) && !resolvedEnvironmentMatchesClassicConfig(
                resolvedEnvironments.get(environmentName))) {
                requestResolvedEnvironmentRefresh(environmentName);
            }

            if (Stream.of(urlProp, driverProp, userProp, passwordProp).anyMatch(StringUtils::hasText)) {
                DriverDataSource driverDataSource = null;
                boolean isGenerated = false;
                if (StringUtils.hasText(urlProp) && NativeConnectorsModeUtils.canCreateDataSource(this)) {
                    driverDataSource = new DriverDataSource(classLoader,
                        getDriver(),
                        getUrl(),
                        getUser(),
                        getPassword(),
                        this,
                        getJdbcProperties());
                    isGenerated = true;
                }
                dataSources.put(environmentName, new DataSourceModel(driverDataSource, isGenerated));
            }
        }

        ConfigUtils.checkConfigurationForUnrecognisedProperties(props, "flyway.");
    }

    public String getDriver() {
        return getCurrentResolvedEnvironment().getDriver();
    }

    public void setDriver(final String driver) {
        getCurrentUnresolvedEnvironment().setDriver(driver);
        requestResolvedEnvironmentRefresh(getCurrentEnvironmentName());
    }

    public void requestResolvedEnvironmentRefresh(final String environmentName) {
        resolvedEnvironments.remove(environmentName);

        final DataSourceModel model = dataSources.get(environmentName);
        if (model != null && model.isDataSourceGenerated()) {
            dataSources.remove(environmentName);
        }
    }

    //todo - this seems a little simple, but it's a start
    private boolean resolvedEnvironmentMatchesClassicConfig(final ResolvedEnvironment environment) {
        return Objects.equals(this.getUrl(), environment.getUrl()) && Objects.equals(this.getUser(),
            environment.getUser()) && Objects.equals(this.getPassword(), environment.getPassword());
    }

    public List<String> getEnvironmentNamesInGroup(final String environmentGroup) {
        validateEnvironmentGroupExists(environmentGroup);
        validateEnvironmentGroupTags();

        return modernConfig.getEnvironments()
            .entrySet()
            .stream()
            .filter(entry -> entry.getValue().getEnvironmentGroups() != null
                && entry.getValue().getEnvironmentGroups().contains(environmentGroup))
            .map(Map.Entry::getKey)
            .sorted()
            .toList();
    }

    private void validateEnvironmentGroupTags() {
        final Collection<String> definedGroups = modernConfig.getEnvironmentGroups().keySet();
        final List<String> undefinedTags = modernConfig.getEnvironments()
            .entrySet()
            .stream()
            .filter(entry -> entry.getValue().getEnvironmentGroups() != null)
            .sorted(Map.Entry.comparingByKey())
            .flatMap(entry -> entry.getValue()
                .getEnvironmentGroups()
                .stream()
                .filter(tag -> !definedGroups.contains(tag))
                .map(tag -> "environment '"
                    + entry.getKey()
                    + "' is tagged with '"
                    + tag
                    + "'"
                    + findCaseInsensitiveMatch(definedGroups, tag).map(s -> " (did you mean '" + s + "'?)")
                    .orElse("")))
            .toList();

        if (!undefinedTags.isEmpty()) {
            throw new FlywayException("Environment groups not found:\n"
                + String.join("\n", undefinedTags)
                + "\nCheck that these environment groups exist in your configuration.");
        }
    }

    private void validateEnvironmentGroupExists(final String environmentGroup) {
        if (!modernConfig.getEnvironmentGroups().containsKey(environmentGroup)) {
            final Optional<String> suggestion = findCaseInsensitiveMatch(modernConfig.getEnvironmentGroups().keySet(),
                environmentGroup);
            throw new FlywayException("Environment group '"
                + environmentGroup
                + "' not found. Check that this environment group exists in your configuration."
                + suggestion.map(s -> " Did you mean '" + s + "'?").orElse(""));
        }
    }

    public String getCurrentEnvironmentName() {
        String envName = getModernFlyway().getEnvironment();
        if (!StringUtils.hasText(envName)) {
            envName = ConfigurationModel.DEFAULT_ENVIRONMENT;
        }
        if (!modernConfig.getEnvironments().containsKey(envName) && !"-".equals(envName)) {
            final Optional<String> suggestion = findCaseInsensitiveMatch(modernConfig.getEnvironments().keySet(),
                envName);
            throw new FlywayException("Environment '"
                + envName
                + "' not found. Check that this environment exists in your configuration."
                + suggestion.map(s -> " Did you mean '" + s + "'?").orElse(""));
        }

        return envName;
    }

    public String getCurrentEnvironmentGroupName() {
        final String environmentGroup = getModernFlyway().getEnvironmentGroup();
        if (!StringUtils.hasText(environmentGroup)) {
            return null;
        }
        validateEnvironmentGroupExists(environmentGroup);
        return environmentGroup;
    }

    private static Optional<String> findCaseInsensitiveMatch(final Collection<String> names, final String name) {
        return names
            .stream()
            .filter(key -> key.equalsIgnoreCase(name))
            .findFirst();
    }

    private EnvironmentModel getCurrentUnresolvedEnvironment() {
        return modernConfig.getEnvironments().getOrDefault(getCurrentEnvironmentName(), new EnvironmentModel());
    }

    private void determineKeysToRemoveAndRemoveFromProps(final Map<String, Map<String, Object>> configExtensionsPropertyMap,
        final Collection<String> keysToRemove,
        final Map<String, String> props) {
        for (final Map.Entry<String, Map<String, Object>> property : configExtensionsPropertyMap.entrySet()) {
            final ConfigurationExtension cfg = pluginRegister.getInstancesOf(ConfigurationExtension.class)
                .stream()
                .filter(c -> c.getClass().toString().equals(property.getKey()))
                .findFirst()
                .orElse(null);
            if (cfg != null) {

                if (!ConfigurationExtension.JACKSON_DATABIND_PRESENT) {
                    final String keys = String.join(", ", property.getValue().keySet());
                    throw new FlywayException(
                        "Configuring '" + keys + "' via this API requires 'jackson-databind' on the classpath. "
                            + "Add it as a dependency, or set it through getConfigurationExtension("
                            + cfg.getClass().getSimpleName()
                            + ".class) instead.",
                        CoreErrorCode.CONFIGURATION);
                }

                final Map<String, Object> mpTmp = property.getValue();

                try {
                    final ObjectMapper objectMapper = new ObjectMapper();
                    final Map<String, Object> mp = new HashMap<>();
                    for (final Map.Entry<String, Object> entry : mpTmp.entrySet()) {
                        final Field[] subFields = cfg.getClass().getDeclaredFields();
                        final Field field = Arrays.stream(subFields)
                            .filter(f -> f.getName().equals(entry.getKey()))
                            .findFirst()
                            .orElse(null);
                        final Object value = (field.getType() == List.class || field.getType() == String[].class)
                            ? ((String) entry.getValue()).split(",")
                            : entry.getValue();

                        mp.put(entry.getKey(), value);
                    }
                    final ConfigurationExtension newConfigurationExtension = objectMapper.convertValue(mp,
                        cfg.getClass());
                    MergeUtils.mergeModel(newConfigurationExtension, cfg);
                } catch (final Exception e) {
                    final Matcher matcher = ANY_WORD_BETWEEN_TWO_QUOTES_PATTERN.matcher(e.getMessage());
                    if (matcher.find()) {
                        final String errorProperty = matcher.group(1);
                        final List<String> propsToRemove = keysToRemove.stream()
                            .filter(k -> k.endsWith(errorProperty))
                            .toList();
                        keysToRemove.removeAll(propsToRemove);
                    }
                }
            }
        }

        props.keySet().removeAll(keysToRemove);
    }

    private void configureFromConfigurationProviders(final ClassicConfiguration configuration) {
        final Map<String, String> config = new HashMap<>();
        for (final ConfigurationProvider configurationProvider : pluginRegister.getInstancesOf(ConfigurationProvider.class)) {
            final ConfigurationExtension configurationExtension = (ConfigurationExtension) pluginRegister.getExact(
                configurationProvider.getConfigurationExtensionClass());
            try {
                config.putAll(configurationProvider.getConfiguration(configurationExtension, configuration));
            } catch (final Exception e) {
                throw new FlywayException("Unable to read configuration from " + configurationProvider.getClass()
                    .getName() + ": " + e.getMessage());
            }
        }
        configure(config);
    }

    private Map<String, String> getPropertiesUnderNamespace(final Map<String, String> properties,
        final Map<String, String> current,
        final String namespace) {
        final Iterator<Map.Entry<String, String>> iterator = properties.entrySet().iterator();
        while (iterator.hasNext()) {
            final Map.Entry<String, String> entry = iterator.next();
            final String propertyName = entry.getKey();

            if (propertyName.startsWith(namespace) && propertyName.length() > namespace.length()) {
                final String placeholderName = propertyName.substring(namespace.length());
                final String placeholderValue = entry.getValue();
                current.put(placeholderName, placeholderValue);
                iterator.remove();
            }
        }
        return current;
    }

    /**
     * Configures Flyway using FLYWAY_* environment variables.
     */
    public void configureUsingEnvVars() {
        configure(ConfigUtils.environmentVariablesToPropertyMap());
    }

    @Override
    public ProgressLogger createProgress(final String operationName) {
        if (getModernFlyway().getOutputProgress() && "json".equalsIgnoreCase(getModernFlyway().getOutputType())) {
            return ProgressLoggerJsonFactory.get(operationName);
        } else {
            return new ProgressLoggerEmpty();
        }
    }

    public <T extends ConfigurationExtension> T getConfigurationExtension(final Class<T> extensionClass) {
        return pluginRegister.getExact(extensionClass);
    }

    public ConfigurationModel getModernConfig() {return this.modernConfig;}

    public String getWorkingDirectory() {return this.workingDirectory;}

    public ClassLoader getClassLoader() {return this.classLoader;}

    public ResourceProvider getResourceProvider() {return this.resourceProvider;}

    public ClassProvider<JavaMigration> getJavaMigrationClassProvider() {return this.javaMigrationClassProvider;}

    public JavaMigration[] getJavaMigrations() {return this.javaMigrations;}

    public PluginRegister getPluginRegister() {return this.pluginRegister;}

    /**
     * Reloads the plugin configuration of the current environment from the configuration model. Call this after
     * changing the environment or the plugin register to make the environment's plugin parameter overrides take
     * effect. Any value set directly on a plugin configuration extension for a parameter that the configuration
     * model sets is discarded and replaced by the model's value, so set such values after reloading. Requires
     * flyway-core-utilities on the classpath.
     */
    public void reloadPluginConfiguration() {
        final String environment = getModernFlyway().getEnvironment();
        Optional.ofNullable(pluginRegister.getInstanceOf(PluginConfigurationReloader.class))
            .ifPresent(listener -> listener.reload(modernConfig,
                pluginRegister,
                StringUtils.hasText(environment) ? environment : ConfigurationModel.DEFAULT_ENVIRONMENT));
    }

    public List<String> getJarDirs() {
        if (getEnvironmentOverrides().getJarDirs() != null) {
            return getEnvironmentOverrides().getJarDirs();
        }

        return getModernFlyway().getJarDirs();
    }
}
