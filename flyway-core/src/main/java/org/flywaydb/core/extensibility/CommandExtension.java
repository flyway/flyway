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
package org.flywaydb.core.extensibility;

import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.output.OperationResult;

import java.util.List;

/**
 * @apiNote This interface is under development and not recommended for use.
 */
public interface CommandExtension<T extends OperationResult> extends PluginMetadata {
    /**
     * @param command The CLI command to check is handled
     * @return Whether this extension handles the specified command
     */
    boolean handlesCommand(String command);

    /**
     * @param flag The CLI flag to get the command for
     * @return The command, or null if no action is to be taken
     */
    default String getCommandForFlag(final String flag) {
        return null;
    }

    /**
     * @return How this command runs, including when an environment group is set
     */
    default EnvironmentGroupBehavior getEnvironmentGroupBehavior() {
        return EnvironmentGroupBehavior.REJECT;
    }

    /**
     * @return Whether this extension needs the default CLI SQL location to be resolved
     */
    default boolean requiresDefaultLocations() {
        return true;
    }

    /**
     * @param parameter The parameter to check is handled
     * @return Whether this extension handles the specified parameter
     */
    boolean handlesParameter(String parameter);

    /**
     * @param config The configuration provided to Flyway
     * @param flags  The CLI flags provided to Flyway
     * @return The result of this command being handled
     */
    T handle(Configuration config, List<String> flags) throws FlywayException;
}
