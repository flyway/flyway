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
package org.flywaydb.core.internal.parser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlaceholderReplacingReaderTest {
    @ParameterizedTest
    @CsvSource({
        "${, $tag$${name}$tag$, $tag$value$tag$",
        "${, $$${name}$$, $$value$$",
        "${, ${name}${name}$, valuevalue$",
        "aab, aaabname}, avalue",
        "aab, aaaa, aaaa"
    })
    void matchesOverlappingPrefixes(final String prefix, final String input, final String expected) throws IOException {
        try (var reader = new PlaceholderReplacingReader(prefix, "}", ":", Map.of("name", "value"), new StringReader(input))) {
            final StringWriter output = new StringWriter();
            reader.transferTo(output);
            assertEquals(expected, output.toString());
        }
    }

    @Test
    void resetRestoresAPartialPrefix() throws IOException {
        try (var reader = new PlaceholderReplacingReader("${", "}", ":", Map.of("x", "1"), new StringReader("$${x}"))) {
            assertEquals('$', reader.read());
            reader.mark(8);
            assertEquals('1', reader.read());
            reader.reset();
            assertEquals('1', reader.read());
            assertEquals(-1, reader.read());
        }
    }
}
