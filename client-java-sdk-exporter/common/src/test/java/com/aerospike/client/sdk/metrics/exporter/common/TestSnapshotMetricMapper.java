/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

class TestSnapshotMetricMapper {
    @Test
    void mapsEverySupportedSdkField() {
        ClientSnapshotRegistry registry = registry(
            SdkSnapshotFixture.complete("client-a", true, true)
        );
        CapturingRecorder recorder = recordAll(registry);

        assertValue(recorder, MetricCatalog.RECOVER_QUEUE_SIZE, 2);
        assertValue(recorder, MetricCatalog.INVALID_NODE_COUNT, 3);
        assertValue(recorder, MetricCatalog.COMMAND_COUNT, 4);
        assertValue(recorder, MetricCatalog.COMMAND_RETRIES, 5);
        assertEquals(9.5, recorder.first(MetricCatalog.CPU_PERCENT).doubleValue);
        assertValue(recorder, MetricCatalog.MEMORY_BYTES, 10);
        assertValue(recorder, MetricCatalog.VALIDATION_OPEN_FAILURE, 6);
        assertValue(recorder, MetricCatalog.VALIDATION_TLS_HANDSHAKE_FAILURE, 7);
        assertValue(recorder, MetricCatalog.VALIDATION_AUTH_FAILURE, 8);

        assertValue(recorder, MetricCatalog.NODE_CONNECTION_OPEN_FAILURE, 21);
        assertValue(recorder, MetricCatalog.NODE_CONNECTION_TLS_HANDSHAKE_FAILURE, 22);
        assertValue(recorder, MetricCatalog.NODE_CONNECTION_AUTH_FAILURE, 23);
        assertValue(recorder, MetricCatalog.NODE_CONNECTIONS_IN_USE, 24);
        assertValue(recorder, MetricCatalog.NODE_CONNECTIONS_IN_POOL, 25);
        assertValue(recorder, MetricCatalog.NODE_CONNECTIONS_OPENED, 26);
        assertValue(recorder, MetricCatalog.NODE_CONNECTIONS_CLOSED, 27);

        assertValue(recorder, MetricCatalog.NAMESPACE_ERRORS, 11);
        assertValue(recorder, MetricCatalog.NAMESPACE_CLIENT_TIMEOUTS, 12);
        assertValue(recorder, MetricCatalog.NAMESPACE_SERVER_TIMEOUTS, 13);
        assertValue(recorder, MetricCatalog.NAMESPACE_KEY_BUSY, 14);
        assertValue(recorder, MetricCatalog.NAMESPACE_RECORD_TOO_BIG, 15);
        assertValue(recorder, MetricCatalog.NAMESPACE_DEVICE_OVERLOAD, 16);
        assertValue(recorder, MetricCatalog.NAMESPACE_BYTES_IN, 17);
        assertValue(recorder, MetricCatalog.NAMESPACE_BYTES_OUT, 18);

        assertValue(recorder, MetricCatalog.FEATURE_API_BLOCKING, 51);
        assertValue(recorder, MetricCatalog.FEATURE_API_DEFERRED, 52);
        assertValue(recorder, MetricCatalog.FEATURE_API_BACKGROUND, 53);
        assertValue(recorder, MetricCatalog.FEATURE_SHAPE_POINT, 54);
        assertValue(recorder, MetricCatalog.FEATURE_SHAPE_BATCH, 55);
        assertValue(recorder, MetricCatalog.FEATURE_SHAPE_QUERY, 56);
        assertValue(recorder, MetricCatalog.FEATURE_OBJECT_MAPPING_READ, 57);
        assertValue(recorder, MetricCatalog.FEATURE_OBJECT_MAPPING_WRITE, 58);
        assertValue(recorder, MetricCatalog.FEATURE_FILTER_AEL, 59);
        assertValue(recorder, MetricCatalog.FEATURE_FILTER_EXP, 60);

        assertEquals(List.of(2L, 5L, 10L), recorder.values(MetricCatalog.LATENCY_BUCKET));
        assertEquals(
            List.of(1L, 3L, 8L),
            recorder.values(MetricCatalog.NAMESPACE_LATENCY_BUCKET)
        );
        assertEquals(
            List.of(1L, 2L, 4L),
            recorder.values(MetricCatalog.NODE_CONN_LATENCY_BUCKET)
        );
        assertEquals(
            List.of("1", "2", "+Inf"),
            recorder.points(MetricCatalog.LATENCY_BUCKET).stream()
                .map(point -> point.attributes.get("le"))
                .toList()
        );
    }

    @Test
    void gatesOperationalAndUsageIndependently() {
        CapturingRecorder disabled = recordAll(registry(
            SdkSnapshotFixture.complete("off", false, false)
        ));
        assertFalse(disabled.points.isEmpty());
        assertTrue(disabled.points.stream().allMatch(
            point -> point.descriptor.tier() == MetricDescriptor.Tier.STANDARD
        ));

        CapturingRecorder usageOnly = recordAll(registry(
            SdkSnapshotFixture.complete("usage", false, true)
        ));
        assertTrue(usageOnly.points.stream().noneMatch(
            point -> point.descriptor.tier() == MetricDescriptor.Tier.OPERATIONAL
        ));
        assertTrue(usageOnly.points.stream().anyMatch(
            point -> point.descriptor.tier() == MetricDescriptor.Tier.USAGE
        ));
    }

    @Test
    void deduplicatesActiveAndDepartedNodesAndUsesApprovedAttributes() {
        SdkSnapshotFixture fixture = SdkSnapshotFixture.complete("dedup", true, true);
        SdkSnapshotFixture.set(
            fixture.snapshot,
            "nodesDeparted",
            new com.aerospike.client.sdk.metrics.NodeMetricsSnapshot[] {fixture.nodes[0]}
        );
        CapturingRecorder recorder = recordAll(registry(fixture));
        assertEquals(1, recorder.points(MetricCatalog.NODE_CONNECTIONS_IN_USE).size());

        Set<String> attributeNames = recorder.points.stream()
            .flatMap(point -> point.attributes.keySet().stream())
            .collect(Collectors.toSet());
        assertTrue(attributeNames.containsAll(Set.of(
            "client_id", "owner", "cluster", "client_type", "client_version",
            "app_id", "node", "node_address", "node_port"
        )));
        assertFalse(attributeNames.contains("conn_type"));
        assertFalse(recorder.points.stream().anyMatch(
            point -> "must-not-override".equals(point.attributes.get("node"))
        ));
    }

    @Test
    void omitsEmptyLatencySeries() {
        SdkSnapshotFixture fixture = SdkSnapshotFixture.complete("empty-latency", true, true);
        SdkSnapshotFixture.set(fixture.snapshot.nodes[0].connLatency, "count", 0L);
        CapturingRecorder recorder = recordAll(registry(fixture));
        assertTrue(recorder.points(MetricCatalog.NODE_CONN_LATENCY_BUCKET).isEmpty());
    }

    @Test
    void emitsSupportedZeroButNeverCreatesUnsupportedSdkSeries() {
        SdkSnapshotFixture fixture = SdkSnapshotFixture.complete("zero", true, true);
        SdkSnapshotFixture.set(fixture.snapshot, "recoverQueueSize", 0);
        CapturingRecorder recorder = recordAll(registry(fixture));

        assertEquals(0L, recorder.first(MetricCatalog.RECOVER_QUEUE_SIZE).longValue);
        Set<String> names = recorder.points.stream()
            .map(point -> point.descriptor.name())
            .collect(Collectors.toSet());
        assertTrue(names.stream().noneMatch(name ->
            name.contains("eventloop")
                || name.contains("delay_queue")
                || name.contains("async")
                || name.contains("transaction")
        ));
    }

    @Test
    void catalogContainsNoUnsupportedOrUnapprovedFamilies() {
        assertEquals(37, MetricCatalog.all().size());
        Set<String> names = MetricCatalog.all().stream()
            .map(MetricDescriptor::name)
            .collect(Collectors.toSet());
        assertEquals(names.size(), MetricCatalog.all().size());
        assertTrue(names.stream().noneMatch(name ->
            name.contains("delay_queue")
                || name.contains("eventloop")
                || name.contains("open_connections")
                || name.contains("transaction")
                || name.contains("retry_count")
        ));
    }

    private static ClientSnapshotRegistry registry(SdkSnapshotFixture fixture) {
        ClientSnapshotRegistry registry = new ClientSnapshotRegistry();
        registry.update(fixture.snapshot);
        return registry;
    }

    private static CapturingRecorder recordAll(ClientSnapshotRegistry registry) {
        SnapshotMetricMapper mapper = new SnapshotMetricMapper();
        CapturingRecorder recorder = new CapturingRecorder();
        for (MetricDescriptor descriptor : MetricCatalog.all()) {
            mapper.record(descriptor, registry, recorder);
        }
        return recorder;
    }

    private static void assertValue(
            CapturingRecorder recorder,
            MetricDescriptor descriptor,
            long expected
    ) {
        assertEquals(expected, recorder.first(descriptor).longValue);
    }

    private static final class CapturingRecorder implements MetricRecorder {
        final List<Point> points = new ArrayList<>();

        @Override
        public void recordLong(
                MetricDescriptor descriptor,
                long value,
                Map<String, String> attributes
        ) {
            points.add(new Point(descriptor, value, null, Map.copyOf(attributes)));
        }

        @Override
        public void recordDouble(
                MetricDescriptor descriptor,
                double value,
                Map<String, String> attributes
        ) {
            points.add(new Point(descriptor, null, value, Map.copyOf(attributes)));
        }

        Point first(MetricDescriptor descriptor) {
            return points(descriptor).getFirst();
        }

        List<Point> points(MetricDescriptor descriptor) {
            return points.stream().filter(point -> point.descriptor == descriptor).toList();
        }

        List<Long> values(MetricDescriptor descriptor) {
            return points(descriptor).stream().map(point -> point.longValue).toList();
        }
    }

    private record Point(
        MetricDescriptor descriptor,
        Long longValue,
        Double doubleValue,
        Map<String, String> attributes
    ) {
    }
}
