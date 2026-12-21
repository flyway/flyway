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

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import lombok.CustomLog;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.resource.LoadableResource;
import org.flywaydb.core.internal.scanner.cloud.CloudScanner;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.pagination.sync.SdkIterable;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Uri;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.paginators.ListObjectsV2Iterable;

@CustomLog
public class AwsS3Scanner extends CloudScanner {
    private final boolean throwOnMissingLocations;

    /**
     * Creates a new AWS S3 scanner.
     *
     * @param encoding                The encoding to use.
     * @param throwOnMissingLocations whether to throw on missing locations.
     */
    public AwsS3Scanner(final Charset encoding, final boolean throwOnMissingLocations) {
        super(encoding);
        this.throwOnMissingLocations = throwOnMissingLocations;
    }

    /**
     * Scans S3 for the resources. In AWS SDK v2, only the region that the client is configured with can be used. The
     * format of the path is expected to be {@code s3:{bucketName}/{optional prefix}}.
     *
     * @param location The location in S3 to start searching. Subdirectories are also searched.
     * @return The resources that were found.
     */
    @Override
    public Collection<LoadableResource> scanForResources(final Location location) {
        final String bucketName = getBucketName(location);
        final String prefix = getPrefix(bucketName, location.getRootPath());
        final S3Client s3Client = S3ClientFactory.getClient();
        try {
            final ListObjectsV2Request.Builder builder = ListObjectsV2Request.builder()
                .bucket(bucketName)
                .prefix(prefix);
            final ListObjectsV2Request request = builder.build();
            final ListObjectsV2Iterable listObjectResult = s3Client.listObjectsV2Paginator(request);
            return getLoadableResources(bucketName, listObjectResult, s3Client);
        } catch (final SdkClientException e) {

            if (throwOnMissingLocations) {
                throw new FlywayException("Could not access s3 location:"
                    + bucketName
                    + prefix
                    + " due to error: "
                    + e.getMessage(), e);
            }

            LOG.error("Skipping s3 location:" + bucketName + prefix + " due to error: " + e.getMessage());
            return Collections.emptyList();
        }
    }

    Optional<LoadableResource> getResource(final Location location) {
        try {
            final String bucketName = getBucketName(location);
            final String prefix = getPrefix(bucketName, location.getRootPath());
            final S3Client s3Client = S3ClientFactory.getClient();
            final S3Uri s3Uri;
            s3Uri = s3Client.utilities().parseUri(new URI("s3://" + location.getRootPath()));
            try {
                final ListObjectsV2Request.Builder builder = ListObjectsV2Request.builder()
                    .bucket(bucketName)
                    .prefix(prefix);
                final ListObjectsV2Request request = builder.build();
                final ListObjectsV2Response listObjectResult = s3Client.listObjectsV2(request);

                return listObjectResult.contents()
                    .stream()
                    .filter(obj -> obj.key().equals(s3Uri.key().orElse(null)))
                    .findFirst()
                    .map(x -> new AwsS3Resource(bucketName, x, encoding, s3Client));
            } catch (final SdkClientException e) {

                throw new FlywayException("Could not access s3 location:"
                    + bucketName
                    + prefix
                    + " due to error: "
                    + e.getMessage(), e);
            }
        } catch (final URISyntaxException e) {
            throw new FlywayException(e);
        }
    }

    private Collection<LoadableResource> getLoadableResources(final String bucketName,
        final ListObjectsV2Iterable listObjectResult, final S3Client s3Client) {
        final SdkIterable<S3Object> objectSummaries = listObjectResult.contents();
        final Collection<LoadableResource> resources = new TreeSet<>();
        for (final S3Object objectSummary : objectSummaries) {
            LOG.debug("Found Amazon S3 resource: " + (bucketName + "/") + objectSummary.key());
            resources.add(new AwsS3Resource(bucketName, objectSummary, encoding, s3Client));
        }
        return resources;
    }
}
