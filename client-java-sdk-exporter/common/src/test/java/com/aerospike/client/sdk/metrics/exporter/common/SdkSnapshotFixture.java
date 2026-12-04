/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.common;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.aerospike.client.sdk.metrics.ConnectionMetricsSnapshot;
import com.aerospike.client.sdk.metrics.LatencySnapshot;
import com.aerospike.client.sdk.metrics.LatencyType;
import com.aerospike.client.sdk.metrics.MetricsSnapshot;
import com.aerospike.client.sdk.metrics.NamespaceMetricsSnapshot;
import com.aerospike.client.sdk.metrics.NodeMetricsSnapshot;
import com.aerospike.client.sdk.metrics.UsageMetricsSnapshot;

import sun.misc.Unsafe;

/**
 * Test-only seam for client-internal-only snapshot constructors.
 */
final class SdkSnapshotFixture {
    private static final Unsafe UNSAFE = unsafe();

    final MetricsSnapshot snapshot;
    final Map<String, String> labels;
    final List<LatencySnapshot> clusterLatencies;
    final NodeMetricsSnapshot[] nodes;
    final NamespaceMetricsSnapshot[] namespaces;
    final long[] clusterBuckets;

    private SdkSnapshotFixture(
            MetricsSnapshot snapshot,
            Map<String, String> labels,
            List<LatencySnapshot> clusterLatencies,
            NodeMetricsSnapshot[] nodes,
            NamespaceMetricsSnapshot[] namespaces,
            long[] clusterBuckets
    ) {
        this.snapshot = snapshot;
        this.labels = labels;
        this.clusterLatencies = clusterLatencies;
        this.nodes = nodes;
        this.namespaces = namespaces;
        this.clusterBuckets = clusterBuckets;
    }

    static SdkSnapshotFixture complete(String clientId, boolean operational, boolean usageEnabled) {
        long[] clusterBuckets = {2, 3, 5};
        LatencySnapshot clusterLatency = latency(
            LatencyType.READ, 1, 16, 25.5, 10, clusterBuckets
        );
        List<LatencySnapshot> clusterLatencies = new ArrayList<>();
        clusterLatencies.add(clusterLatency);

        NamespaceMetricsSnapshot blank = namespace("", new ArrayList<>(), 100);
        NamespaceMetricsSnapshot test = namespace(
            "test",
            new ArrayList<>(List.of(latency(
                LatencyType.WRITE, 2, 32, 45.5, 8, new long[] {1, 2, 5}
            ))),
            10
        );
        NamespaceMetricsSnapshot[] namespaces = {blank, test};

        NodeMetricsSnapshot active = node(
            "N1", "127.0.0.1", 3000, namespaces,
            latency(LatencyType.CONN, 1, 8, 12.5, 4, new long[] {1, 1, 2}),
            20
        );
        NodeMetricsSnapshot[] nodes = {active};
        NodeMetricsSnapshot departed = node(
            "N2", "127.0.0.2", 3001,
            new NamespaceMetricsSnapshot[] {namespace("test", new ArrayList<>(), 30)},
            null,
            40
        );

        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("client_id", clientId);
        labels.put("owner", "sdk-team");
        labels.put("node", "must-not-override");

        MetricsSnapshot snapshot = allocate(MetricsSnapshot.class);
        set(snapshot, "timestamp", LocalDateTime.of(2026, 12, 2, 1, 2, 3));
        set(snapshot, "clusterName", "cluster-a");
        set(snapshot, "clientType", "java-sdk");
        set(snapshot, "clientVersion", "1.0.0");
        set(snapshot, "appId", "app-a");
        set(snapshot, "labels", labels);
        set(snapshot, "totalNodes", 1);
        set(snapshot, "recoverQueueSize", 2);
        set(snapshot, "invalidNodeCount", 3);
        set(snapshot, "commandCount", 4L);
        set(snapshot, "commandRetries", 5L);
        set(snapshot, "validationOpenFailure", 6L);
        set(snapshot, "validationTlsHandshakeFailure", 7L);
        set(snapshot, "validationAuthFailure", 8L);
        set(snapshot, "cpuPercent", 9.5d);
        set(snapshot, "memoryBytes", 10L);
        set(snapshot, "metricsEnabled", true);
        set(snapshot, "operationalMetricsEnabled", operational);
        set(snapshot, "usageMetricsEnabled", usageEnabled);
        set(snapshot, "clusterLatencies", clusterLatencies);
        set(snapshot, "nodes", nodes);
        set(snapshot, "nodesDeparted", new NodeMetricsSnapshot[] {departed});
        set(snapshot, "usage", usage(50));
        set(snapshot, "latencyUnit", TimeUnit.MILLISECONDS);
        set(snapshot, "latencyColumns", 3);
        set(snapshot, "latencyShift", 1);
        return new SdkSnapshotFixture(
            snapshot, labels, clusterLatencies, nodes, namespaces, clusterBuckets
        );
    }

    static MetricsSnapshot withIdentity(MetricsSnapshot source, String cluster, String appId) {
        set(source, "clusterName", cluster);
        set(source, "appId", appId);
        return source;
    }

    private static NodeMetricsSnapshot node(
            String name,
            String address,
            int port,
            NamespaceMetricsSnapshot[] namespaces,
            LatencySnapshot latency,
            int base
    ) {
        NodeMetricsSnapshot value = allocate(NodeMetricsSnapshot.class);
        set(value, "nodeName", name);
        set(value, "nodeAddress", address);
        set(value, "nodePort", port);
        set(value, "connectionOpenFailure", (long) base + 1);
        set(value, "connectionTlsHandshakeFailure", (long) base + 2);
        set(value, "connectionAuthFailure", (long) base + 3);
        set(value, "connLatency", latency);
        ConnectionMetricsSnapshot connections = allocate(ConnectionMetricsSnapshot.class);
        set(connections, "inUse", base + 4);
        set(connections, "inPool", base + 5);
        set(connections, "opened", base + 6);
        set(connections, "closed", base + 7);
        set(value, "connections", connections);
        set(value, "namespaces", namespaces);
        return value;
    }

    private static NamespaceMetricsSnapshot namespace(
            String name,
            List<LatencySnapshot> latencies,
            int base
    ) {
        NamespaceMetricsSnapshot value = allocate(NamespaceMetricsSnapshot.class);
        set(value, "namespace", name);
        set(value, "errors", (long) base + 1);
        set(value, "clientTimeouts", (long) base + 2);
        set(value, "serverTimeouts", (long) base + 3);
        set(value, "keyBusy", (long) base + 4);
        set(value, "recordTooBig", (long) base + 5);
        set(value, "deviceOverload", (long) base + 6);
        set(value, "bytesIn", (long) base + 7);
        set(value, "bytesOut", (long) base + 8);
        set(value, "latencies", latencies);
        return value;
    }

    private static LatencySnapshot latency(
            LatencyType type,
            long min,
            long max,
            double sum,
            long count,
            long[] buckets
    ) {
        LatencySnapshot value = allocate(LatencySnapshot.class);
        set(value, "type", type);
        set(value, "min", min);
        set(value, "max", max);
        set(value, "sum", sum);
        set(value, "count", count);
        set(value, "bucketCounts", buckets);
        return value;
    }

    private static UsageMetricsSnapshot usage(int base) {
        UsageMetricsSnapshot value = allocate(UsageMetricsSnapshot.class);
        set(value, "blocking", (long) base + 1);
        set(value, "deferred", (long) base + 2);
        set(value, "background", (long) base + 3);
        set(value, "shapePoint", (long) base + 4);
        set(value, "shapeBatch", (long) base + 5);
        set(value, "shapeQuery", (long) base + 6);
        set(value, "objectMappingRead", (long) base + 7);
        set(value, "objectMappingWrite", (long) base + 8);
        set(value, "filterAel", (long) base + 9);
        set(value, "filterExp", (long) base + 10);
        set(value, "transaction", (long) base + 11);
        return value;
    }

    private static <T> T allocate(Class<T> type) {
        try {
            return type.cast(UNSAFE.allocateInstance(type));
        }
        catch (InstantiationException failure) {
            throw new AssertionError(failure);
        }
    }

    static void set(Object target, String fieldName, Object value) {
        try {
            Field field = target.getClass().getField(fieldName);
            long offset = UNSAFE.objectFieldOffset(field);
            Class<?> type = field.getType();
            if (type == int.class) UNSAFE.putInt(target, offset, (Integer) value);
            else if (type == long.class) UNSAFE.putLong(target, offset, (Long) value);
            else if (type == double.class) UNSAFE.putDouble(target, offset, (Double) value);
            else if (type == boolean.class) UNSAFE.putBoolean(target, offset, (Boolean) value);
            else UNSAFE.putObject(target, offset, value);
        }
        catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static Unsafe unsafe() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (Unsafe) field.get(null);
        }
        catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }
}
