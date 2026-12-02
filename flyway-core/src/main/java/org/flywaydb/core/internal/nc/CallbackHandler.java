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
package org.flywaydb.core.internal.nc;

import java.util.Collection;
import java.util.function.Function;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.CallbackEvent;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.output.OperationResult;
import org.flywaydb.core.api.resource.LoadableResourceMetadata;
import org.flywaydb.core.extensibility.Plugin;
import org.flywaydb.core.internal.parser.ParsingContext;

public interface CallbackHandler extends Plugin {

    void registerCallbacks(final Configuration configuration,
        final Collection<LoadableResourceMetadata> resources,
        final Function<String, ? extends CallbackEvent<?>> eventResolver);

    void handleEvent(final CallbackEvent<?> event,
        final NativeConnectorsDatabase database,
        final Configuration configuration,
        final ParsingContext parsingContext);

    void handleEvent(final CallbackEvent<?> event,
        final NativeConnectorsDatabase database,
        final Configuration configuration,
        final ParsingContext parsingContext,
        final OperationResult operationResult);

    default void handleErrorEvent(final CallbackEvent<?> event,
        final NativeConnectorsDatabase database,
        final Configuration configuration,
        final ParsingContext parsingContext,
        final FlywayException exception) {
        handleEvent(event, database, configuration, parsingContext, null);
    }
}
