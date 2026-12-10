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

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import java.util.Map;
import org.flywaydb.core.api.output.OperationResult;
import org.flywaydb.core.internal.reports.ReportDetails;

public record EnvironmentGroupResult(String environmentGroup, Map<String, EnvironmentResult> environments)
    implements OperationResult {

    @JsonInclude(Include.NON_NULL)
    public record EnvironmentResult(OperationResult result, String jsonReport, String htmlReport) {
        public EnvironmentResult(final OperationResult result, final ReportDetails reportDetails) {
            this(result, reportDetails.getJsonReportFilename(), reportDetails.getHtmlReportFilename());
        }
    }
}
