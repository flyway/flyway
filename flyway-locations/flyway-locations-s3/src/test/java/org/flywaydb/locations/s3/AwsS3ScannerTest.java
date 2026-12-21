/*-
 * ========================LICENSE_START=================================
 * flyway-locations-s3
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
package org.flywaydb.locations.s3;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.Collection;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.resource.LoadableResource;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Utilities;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.paginators.ListObjectsV2Iterable;

class AwsS3ScannerTest {
    private final S3Client client = mock(S3Client.class);
    private final AwsS3Scanner scanner = new AwsS3Scanner(UTF_8, true);

    @Test
    void reusesListingClientAcrossResourceReads() throws IOException {
        when(client.listObjectsV2Paginator(any(ListObjectsV2Request.class)))
            .thenAnswer(call -> new ListObjectsV2Iterable(client, call.getArgument(0)));
        stubObjects("V1__one.sql", "V2__two.sql");

        try (MockedStatic<S3ClientFactory> factory = mockStatic(S3ClientFactory.class)) {
            factory.when(S3ClientFactory::getClient).thenReturn(client);
            Collection<LoadableResource> resources = scanner.scanForResources(Location.fromPath("s3:", "bucket"));
            assertEquals(2, resources.size());
            for (LoadableResource resource : resources) {
                assertReadable(resource);
            }
            factory.verify(S3ClientFactory::getClient);
        }
    }

    @Test
    void reusesListingClientForSingleResourceLookup() throws IOException {
        when(client.utilities()).thenReturn(S3Utilities.builder().region(Region.US_EAST_1).build());
        stubObjects("V1__one.sql");

        try (MockedStatic<S3ClientFactory> factory = mockStatic(S3ClientFactory.class)) {
            factory.when(S3ClientFactory::getClient).thenReturn(client);
            Location location = Location.fromPath("s3:", "bucket/V1__one.sql");
            LoadableResource resource = scanner.getResource(location).orElseThrow();
            assertReadable(resource);
            factory.verify(S3ClientFactory::getClient);
        }
    }

    private void stubObjects(String... keys) {
        ListObjectsV2Response listing = ListObjectsV2Response.builder()
            .contents(Arrays.stream(keys).map(key -> S3Object.builder().key(key).build()).toList())
            .build();
        when(client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(listing);
        when(client.getObject(any(GetObjectRequest.class))).thenAnswer(call -> {
            GetObjectRequest request = call.getArgument(0);
            return new ResponseInputStream<>(GetObjectResponse.builder().build(),
                new ByteArrayInputStream(request.key().getBytes(UTF_8)));
        });
    }

    private static void assertReadable(LoadableResource resource) throws IOException {
        try (Reader reader = resource.read()) {
            StringWriter contents = new StringWriter();
            reader.transferTo(contents);
            assertEquals(resource.getFilename(), contents.toString());
        }
    }
}
