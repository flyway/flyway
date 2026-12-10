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

/**
 * How a command runs when an environment group is set.
 */
public enum EnvironmentGroupBehavior {
    /**
     * Runs once for each environment in the group.
     */
    PER_ENVIRONMENT,
    /**
     * Runs once, never per environment. When every command on the command line runs once, they run with the CLI
     * configuration, without a Flyway instance.
     */
    ONCE_WITHOUT_ENVIRONMENT,
    /**
     * Fails the whole command line before anything runs.
     */
    REJECT
}
