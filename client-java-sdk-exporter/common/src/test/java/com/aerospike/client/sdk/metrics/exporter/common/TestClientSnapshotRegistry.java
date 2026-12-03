/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.common;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class TestClientSnapshotRegistry {
    @Test
    void deepCopiesEveryMutableLayerAndLatencySummaries() {
        SdkSnapshotFixture fixture = SdkSnapshotFixture.complete("client-a", true, true);
        ClientSnapshotRegistry registry = new ClientSnapshotRegistry();
        registry.update(fixture.snapshot);

        RetainedMetricsSnapshot retained = registry.snapshotForTest("client-a");
        RetainedMetricsSnapshot.Latency latency = retained.clusterLatencies.getFirst();
        assertEquals(java.time.LocalDateTime.of(2026, 12, 2, 1, 2, 3), retained.timestamp);
        assertEquals("cluster-a", retained.clusterName);
        assertEquals("java-sdk", retained.clientType);
        assertEquals("1.0.0", retained.clientVersion);
        assertEquals("app-a", retained.appId);
        assertEquals(1, retained.totalNodes);
        assertEquals(2, retained.recoverQueueSize);
        assertEquals(3, retained.invalidNodeCount);
        assertEquals(4, retained.commandCount);
        assertEquals(5, retained.commandRetries);
        assertEquals(6, retained.validationOpenFailure);
        assertEquals(7, retained.validationTlsHandshakeFailure);
        assertEquals(8, retained.validationAuthFailure);
        assertEquals(9.5, retained.cpuPercent);
        assertEquals(10, retained.memoryBytes);
        assertTrue(retained.metricsEnabled);
        assertTrue(retained.operationalMetricsEnabled);
        assertTrue(retained.usageMetricsEnabled);
        assertEquals(TimeUnit.MILLISECONDS, retained.latencyUnit);
        assertEquals(3, retained.latencyColumns);
        assertEquals(1, retained.latencyShift);
        assertEquals(1, latency.min);
        assertEquals(16, latency.max);
        assertEquals(25.5, latency.sum);
        assertEquals(10, latency.count);
        assertArrayEquals(new long[] {2, 3, 5}, latency.bucketCountsForTest());
        assertEquals(51, retained.usage.blocking);
        assertEquals(52, retained.usage.deferred);
        assertEquals(53, retained.usage.background);
        assertEquals(54, retained.usage.shapePoint);
        assertEquals(55, retained.usage.shapeBatch);
        assertEquals(56, retained.usage.shapeQuery);
        assertEquals(57, retained.usage.objectMappingRead);
        assertEquals(58, retained.usage.objectMappingWrite);
        assertEquals(59, retained.usage.filterAel);
        assertEquals(60, retained.usage.filterExp);
        assertEquals(61, retained.usage.transaction);
        RetainedMetricsSnapshot.Node active = retained.nodes.getFirst();
        assertEquals("N1", active.name);
        assertEquals("127.0.0.1", active.address);
        assertEquals(3000, active.port);
        assertEquals(21, active.connectionOpenFailure);
        assertEquals(22, active.connectionTlsHandshakeFailure);
        assertEquals(23, active.connectionAuthFailure);
        assertEquals(24, active.connections.inUse);
        assertEquals(25, active.connections.inPool);
        assertEquals(26, active.connections.opened);
        assertEquals(27, active.connections.closed);
        RetainedMetricsSnapshot.Namespace namespace = active.namespaces.get(1);
        assertEquals("test", namespace.name);
        assertEquals(11, namespace.errors);
        assertEquals(12, namespace.clientTimeouts);
        assertEquals(13, namespace.serverTimeouts);
        assertEquals(14, namespace.keyBusy);
        assertEquals(15, namespace.recordTooBig);
        assertEquals(16, namespace.deviceOverload);
        assertEquals(17, namespace.bytesIn);
        assertEquals(18, namespace.bytesOut);

        fixture.labels.put("owner", "mutated");
        fixture.clusterBuckets[0] = 999;
        fixture.clusterLatencies.clear();
        SdkSnapshotFixture.set(fixture.snapshot.nodes[0], "nodeName", "mutated-active");
        SdkSnapshotFixture.set(fixture.snapshot.nodes[0].namespaces[1], "namespace", "mutated-ns");
        fixture.nodes[0] = null;
        fixture.namespaces[1] = null;
        SdkSnapshotFixture.set(fixture.snapshot.usage, "blocking", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "deferred", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "background", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "shapePoint", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "shapeBatch", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "shapeQuery", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "objectMappingRead", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "objectMappingWrite", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "filterAel", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "filterExp", 999L);
        SdkSnapshotFixture.set(fixture.snapshot.usage, "transaction", 999L);
        SdkSnapshotFixture.set(
            fixture.snapshot.nodesDeparted[0],
            "nodeName",
            "mutated"
        );

        assertEquals("sdk-team", retained.labels.get("owner"));
        assertEquals(1, retained.clusterLatencies.size());
        assertArrayEquals(new long[] {2, 3, 5}, latency.bucketCountsForTest());
        assertEquals("N1", retained.nodes.getFirst().name);
        assertEquals("test", retained.nodes.getFirst().namespaces.get(1).name);
        assertEquals("N2", retained.nodesDeparted.getFirst().name);
        assertEquals(51, retained.usage.blocking);
        assertEquals(52, retained.usage.deferred);
        assertEquals(53, retained.usage.background);
        assertEquals(54, retained.usage.shapePoint);
        assertEquals(55, retained.usage.shapeBatch);
        assertEquals(56, retained.usage.shapeQuery);
        assertEquals(57, retained.usage.objectMappingRead);
        assertEquals(58, retained.usage.objectMappingWrite);
        assertEquals(59, retained.usage.filterAel);
        assertEquals(60, retained.usage.filterExp);
        assertEquals(61, retained.usage.transaction);
    }

    @Test
    void supportsMultipleClientsAndReplacesSameIdentity() {
        ClientSnapshotRegistry registry = new ClientSnapshotRegistry();
        registry.update(SdkSnapshotFixture.complete("one", true, true).snapshot);
        registry.update(SdkSnapshotFixture.complete("two", true, true).snapshot);
        registry.update(SdkSnapshotFixture.complete("one", false, false).snapshot);
        assertEquals(2, registry.size());
    }

    @Test
    void rejectsMissingBlankMalformedAndDuplicateIds() {
        ClientSnapshotRegistry registry = new ClientSnapshotRegistry();

        SdkSnapshotFixture missing = SdkSnapshotFixture.complete("missing", true, true);
        missing.labels.remove("client_id");
        assertThrows(IllegalArgumentException.class, () -> registry.update(missing.snapshot));

        SdkSnapshotFixture blank = SdkSnapshotFixture.complete("blank", true, true);
        blank.labels.put("client_id", " ");
        assertThrows(IllegalArgumentException.class, () -> registry.update(blank.snapshot));

        SdkSnapshotFixture malformed = SdkSnapshotFixture.complete("bad", true, true);
        malformed.labels.put("bad-name", "value");
        assertThrows(IllegalArgumentException.class, () -> registry.update(malformed.snapshot));

        registry.update(SdkSnapshotFixture.complete("duplicate", true, true).snapshot);
        SdkSnapshotFixture duplicate = SdkSnapshotFixture.complete("duplicate", true, true);
        SdkSnapshotFixture.withIdentity(duplicate.snapshot, "other-cluster", "other-app");
        assertThrows(IllegalArgumentException.class, () -> registry.update(duplicate.snapshot));
    }

    @Test
    void acceptsConcurrentClientUpdates() throws Exception {
        ClientSnapshotRegistry registry = new ClientSnapshotRegistry();
        int clients = 32;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        List<java.util.concurrent.Future<?>> tasks = new ArrayList<>();
        try {
            for (int index = 0; index < clients; index++) {
                String id = "client-" + index;
                tasks.add(executor.submit(() -> {
                    start.await();
                    registry.update(SdkSnapshotFixture.complete(id, true, true).snapshot);
                    return null;
                }));
            }
            start.countDown();
            for (java.util.concurrent.Future<?> task : tasks) {
                task.get(10, TimeUnit.SECONDS);
            }
        }
        finally {
            executor.shutdownNow();
        }
        assertEquals(clients, registry.size());
    }
}
