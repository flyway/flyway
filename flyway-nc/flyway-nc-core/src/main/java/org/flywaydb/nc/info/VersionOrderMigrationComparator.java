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
package org.flywaydb.nc.info;

import java.util.Comparator;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.extensibility.MigrationType;
import org.flywaydb.core.internal.nc.NativeConnectorsMigrationComparator;

public class VersionOrderMigrationComparator implements NativeConnectorsMigrationComparator {
    private static final int BELOW_BASELINE_GROUP = 0;
    private static final int APPLIED_GROUP = 1;
    private static final int UNAPPLIED_GROUP = 2;

    @Override
    public int getPriority(final Configuration configuration) {
        return 0;
    }

    @Override
    public Comparator<MigrationInfo> getComparator(final Configuration configuration) {
        return (o1, o2) -> {
            final int groupComparison = Integer.compare(group(o1), group(o2));
            if (groupComparison != 0) {
                return groupComparison;
            }

            if (o1.isApplied()) {
                return Integer.compare(o1.getInstalledRank(), o2.getInstalledRank());
            }

            return compareVersionedBeforeRepeatable(o1, o2);
        };
    }

    private static int group(final MigrationInfo info) {
        if (info.isApplied()) {
            return APPLIED_GROUP;
        }
        if (info.getState() == MigrationState.BELOW_BASELINE || info.getState() == MigrationState.BASELINE_IGNORED) {
            return BELOW_BASELINE_GROUP;
        }
        return UNAPPLIED_GROUP;
    }

    private static int compareVersionedBeforeRepeatable(final MigrationInfo o1, final MigrationInfo o2) {
        if (o1.isVersioned() && o2.isVersioned()) {
            final int versionComparison = o1.getVersion().compareTo(o2.getVersion());
            if (versionComparison != 0) {
                return versionComparison;
            }
            return Integer.compare(typeRank(o1.getType()), typeRank(o2.getType()));
        }
        if (o1.isRepeatable() && o2.isRepeatable()) {
            return o1.getDescription().compareTo(o2.getDescription());
        }
        return o1.isVersioned() ? -1 : 1;
    }

    private static int typeRank(final MigrationType type) {
        if (type.isUndo()) {
            return 2;
        }
        return type.isBaseline() ? 1 : 0;
    }

    @Override
    public String getName() {
        return "Info";
    }
}
