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
package org.flywaydb.commandline.command.dbsupport;

import static org.flywaydb.core.internal.database.DatabaseTypeRegister.getDatabaseTypes;
import static org.flywaydb.core.internal.util.TelemetryUtils.getTelemetryManager;

import java.util.List;
import lombok.CustomLog;
import lombok.SneakyThrows;
import org.flywaydb.core.TelemetrySpan;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.extensibility.CommandExtension;
import org.flywaydb.core.extensibility.EnvironmentGroupBehavior;
import org.flywaydb.core.extensibility.EventTelemetryModel;
import org.flywaydb.core.extensibility.LicenseGuard;
import org.flywaydb.core.internal.database.GeneralDatabaseType;
import org.flywaydb.core.internal.license.VersionPrinter;
import org.flywaydb.core.internal.util.Pair;
import org.flywaydb.core.internal.util.StringUtils;

@CustomLog
public class ListEnginesCommandExtension implements CommandExtension<DbSupportResult> {
    private static final String DB_SUPPORT = "list-engines";
    private static final String HEADERS_DATABASE_NAME = "Database Name";

    @Override
    public boolean handlesCommand(final String command) {
        return command.equals(DB_SUPPORT);
    }

    @Override
    public boolean handlesParameter(final String parameter) {
        return false;
    }

    @Override
    public EnvironmentGroupBehavior getEnvironmentGroupBehavior() {
        return EnvironmentGroupBehavior.ONCE_WITHOUT_ENVIRONMENT;
    }

    @Override
    @SneakyThrows
    public DbSupportResult handle(final Configuration config, final List<String> flags) throws FlywayException {
        return TelemetrySpan.trackSpan(new EventTelemetryModel(DB_SUPPORT, getTelemetryManager(config)),
            (telemetryModel) -> listEngines(config));
    }

    private DbSupportResult listEngines(final Configuration config) {
        final List<DbInfoResult> databaseInfos = getEngines();

        if (!databaseInfos.isEmpty()) {

            int nameLength = databaseInfos.stream().map(p -> p.name().length()).max(Integer::compare).get() + 2;

            if (nameLength < HEADERS_DATABASE_NAME.length() + 2) {
                nameLength = HEADERS_DATABASE_NAME.length() + 2;
            }

            LOG.info(StringUtils.rightPad(HEADERS_DATABASE_NAME, nameLength, ' '));
            LOG.info(StringUtils.rightPad(StringUtils.leftPad("", nameLength, '-'), nameLength, ' '));

            for (final DbInfoResult p : databaseInfos) {
                LOG.info(StringUtils.rightPad(p.name(), nameLength, ' '));
            }
        }

        return new DbSupportResult(VersionPrinter.getVersion(),
            DB_SUPPORT,
            LicenseGuard.getTier(config),
            databaseInfos);
    }

    @Override
    public List<Pair<String, String>> getUsage() {
        return List.of(Pair.of(DB_SUPPORT, "Lists the database engines that Flyway has loaded support for."));
    }

    /**
     * Get the currently supported database engines.
     */
    private List<DbInfoResult> getEngines() {
        return getDatabaseTypes().stream().map(GeneralDatabaseType::getName).distinct().map(DbInfoResult::new).toList();
    }
}
