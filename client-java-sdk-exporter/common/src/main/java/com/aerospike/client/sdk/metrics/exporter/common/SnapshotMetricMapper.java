/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.common;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Maps the SDK-owned retained model to the Metrics v3 instrument catalog.
 */
public final class SnapshotMetricMapper {
    private static final Set<String> OWNED_ATTRIBUTES = Set.of(
        "cluster", "client_type", "client_version", "app_id",
        "node", "node_address", "node_port", "namespace",
        "latency_type", "latency_unit", "le", "conn_type"
    );

    public void record(
            MetricDescriptor descriptor,
            ClientSnapshotRegistry registry,
            MetricRecorder recorder
    ) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(recorder, "recorder");
        if (!MetricCatalog.all().contains(descriptor)) {
            throw new IllegalArgumentException("Unsupported metric descriptor: " + descriptor.name());
        }
        for (RetainedMetricsSnapshot snapshot : registry.snapshots()) {
            if (enabled(snapshot, descriptor)) {
                recordSnapshot(descriptor, snapshot, recorder);
            }
        }
    }

    private static void recordSnapshot(
            MetricDescriptor descriptor,
            RetainedMetricsSnapshot snapshot,
            MetricRecorder recorder
    ) {
        Map<String, String> global = global(snapshot);
        if (descriptor == MetricCatalog.RECOVER_QUEUE_SIZE) {
            recorder.recordLong(descriptor, snapshot.recoverQueueSize, global);
        }
        else if (descriptor == MetricCatalog.INVALID_NODE_COUNT) {
            recorder.recordLong(descriptor, snapshot.invalidNodeCount, global);
        }
        else if (descriptor == MetricCatalog.COMMAND_COUNT) {
            recorder.recordLong(descriptor, snapshot.commandCount, global);
        }
        else if (descriptor == MetricCatalog.COMMAND_RETRIES) {
            recorder.recordLong(descriptor, snapshot.commandRetries, global);
        }
        else if (descriptor == MetricCatalog.CPU_PERCENT) {
            recorder.recordDouble(descriptor, snapshot.cpuPercent, global);
        }
        else if (descriptor == MetricCatalog.MEMORY_BYTES) {
            recorder.recordLong(descriptor, snapshot.memoryBytes, global);
        }
        else if (descriptor == MetricCatalog.VALIDATION_OPEN_FAILURE) {
            recorder.recordLong(descriptor, snapshot.validationOpenFailure, global);
        }
        else if (descriptor == MetricCatalog.VALIDATION_TLS_HANDSHAKE_FAILURE) {
            recorder.recordLong(descriptor, snapshot.validationTlsHandshakeFailure, global);
        }
        else if (descriptor == MetricCatalog.VALIDATION_AUTH_FAILURE) {
            recorder.recordLong(descriptor, snapshot.validationAuthFailure, global);
        }
        else if (isNodeMetric(descriptor)) {
            forEachNode(snapshot, node -> recordNode(descriptor, snapshot, node, recorder));
        }
        else if (isNamespaceMetric(descriptor)) {
            forEachNode(snapshot, node -> {
                for (RetainedMetricsSnapshot.Namespace namespace : node.namespaces) {
                    if (namespace.name != null && !namespace.name.isBlank()) {
                        recordNamespace(descriptor, snapshot, node, namespace, recorder);
                    }
                }
            });
        }
        else if (descriptor == MetricCatalog.LATENCY_BUCKET) {
            for (RetainedMetricsSnapshot.Latency latency : snapshot.clusterLatencies) {
                recordLatency(descriptor, snapshot, latency, global, recorder);
            }
        }
        else if (descriptor == MetricCatalog.NAMESPACE_LATENCY_BUCKET) {
            forEachNode(snapshot, node -> {
                for (RetainedMetricsSnapshot.Namespace namespace : node.namespaces) {
                    if (namespace.name == null || namespace.name.isBlank()) {
                        continue;
                    }
                    Map<String, String> attributes = namespace(snapshot, node, namespace);
                    for (RetainedMetricsSnapshot.Latency latency : namespace.latencies) {
                        recordLatency(descriptor, snapshot, latency, attributes, recorder);
                    }
                }
            });
        }
        else if (descriptor == MetricCatalog.NODE_CONN_LATENCY_BUCKET) {
            forEachNode(snapshot, node -> recordLatency(
                descriptor, snapshot, node.connectionLatency, node(snapshot, node), recorder
            ));
        }
        else {
            recordUsage(descriptor, snapshot, global, recorder);
        }
    }

    private static boolean isNodeMetric(MetricDescriptor descriptor) {
        return descriptor == MetricCatalog.NODE_CONNECTIONS_IN_USE
            || descriptor == MetricCatalog.NODE_CONNECTIONS_IN_POOL
            || descriptor == MetricCatalog.NODE_CONNECTIONS_OPENED
            || descriptor == MetricCatalog.NODE_CONNECTIONS_CLOSED
            || descriptor == MetricCatalog.NODE_CONNECTION_OPEN_FAILURE
            || descriptor == MetricCatalog.NODE_CONNECTION_TLS_HANDSHAKE_FAILURE
            || descriptor == MetricCatalog.NODE_CONNECTION_AUTH_FAILURE;
    }

    private static void recordNode(
            MetricDescriptor descriptor,
            RetainedMetricsSnapshot snapshot,
            RetainedMetricsSnapshot.Node node,
            MetricRecorder recorder
    ) {
        long value;
        if (descriptor == MetricCatalog.NODE_CONNECTIONS_IN_USE) {
            value = node.connections.inUse;
        }
        else if (descriptor == MetricCatalog.NODE_CONNECTIONS_IN_POOL) {
            value = node.connections.inPool;
        }
        else if (descriptor == MetricCatalog.NODE_CONNECTIONS_OPENED) {
            value = node.connections.opened;
        }
        else if (descriptor == MetricCatalog.NODE_CONNECTIONS_CLOSED) {
            value = node.connections.closed;
        }
        else if (descriptor == MetricCatalog.NODE_CONNECTION_OPEN_FAILURE) {
            value = node.connectionOpenFailure;
        }
        else if (descriptor == MetricCatalog.NODE_CONNECTION_TLS_HANDSHAKE_FAILURE) {
            value = node.connectionTlsHandshakeFailure;
        }
        else {
            value = node.connectionAuthFailure;
        }
        recorder.recordLong(descriptor, value, node(snapshot, node));
    }

    private static boolean isNamespaceMetric(MetricDescriptor descriptor) {
        return descriptor == MetricCatalog.NAMESPACE_ERRORS
            || descriptor == MetricCatalog.NAMESPACE_CLIENT_TIMEOUTS
            || descriptor == MetricCatalog.NAMESPACE_SERVER_TIMEOUTS
            || descriptor == MetricCatalog.NAMESPACE_KEY_BUSY
            || descriptor == MetricCatalog.NAMESPACE_RECORD_TOO_BIG
            || descriptor == MetricCatalog.NAMESPACE_DEVICE_OVERLOAD
            || descriptor == MetricCatalog.NAMESPACE_BYTES_IN
            || descriptor == MetricCatalog.NAMESPACE_BYTES_OUT;
    }

    private static void recordNamespace(
            MetricDescriptor descriptor,
            RetainedMetricsSnapshot snapshot,
            RetainedMetricsSnapshot.Node node,
            RetainedMetricsSnapshot.Namespace namespace,
            MetricRecorder recorder
    ) {
        long value;
        if (descriptor == MetricCatalog.NAMESPACE_ERRORS) {
            value = namespace.errors;
        }
        else if (descriptor == MetricCatalog.NAMESPACE_CLIENT_TIMEOUTS) {
            value = namespace.clientTimeouts;
        }
        else if (descriptor == MetricCatalog.NAMESPACE_SERVER_TIMEOUTS) {
            value = namespace.serverTimeouts;
        }
        else if (descriptor == MetricCatalog.NAMESPACE_KEY_BUSY) {
            value = namespace.keyBusy;
        }
        else if (descriptor == MetricCatalog.NAMESPACE_RECORD_TOO_BIG) {
            value = namespace.recordTooBig;
        }
        else if (descriptor == MetricCatalog.NAMESPACE_DEVICE_OVERLOAD) {
            value = namespace.deviceOverload;
        }
        else if (descriptor == MetricCatalog.NAMESPACE_BYTES_IN) {
            value = namespace.bytesIn;
        }
        else {
            value = namespace.bytesOut;
        }
        recorder.recordLong(descriptor, value, namespace(snapshot, node, namespace));
    }

    private static void recordUsage(
            MetricDescriptor descriptor,
            RetainedMetricsSnapshot snapshot,
            Map<String, String> attributes,
            MetricRecorder recorder
    ) {
        RetainedMetricsSnapshot.Usage usage = snapshot.usage;
        if (usage == null) {
            return;
        }
        long value;
        if (descriptor == MetricCatalog.FEATURE_API_BLOCKING) value = usage.blocking;
        else if (descriptor == MetricCatalog.FEATURE_API_DEFERRED) value = usage.deferred;
        else if (descriptor == MetricCatalog.FEATURE_API_BACKGROUND) value = usage.background;
        else if (descriptor == MetricCatalog.FEATURE_SHAPE_POINT) value = usage.shapePoint;
        else if (descriptor == MetricCatalog.FEATURE_SHAPE_BATCH) value = usage.shapeBatch;
        else if (descriptor == MetricCatalog.FEATURE_SHAPE_QUERY) value = usage.shapeQuery;
        else if (descriptor == MetricCatalog.FEATURE_OBJECT_MAPPING_READ) value = usage.objectMappingRead;
        else if (descriptor == MetricCatalog.FEATURE_OBJECT_MAPPING_WRITE) value = usage.objectMappingWrite;
        else if (descriptor == MetricCatalog.FEATURE_FILTER_AEL) value = usage.filterAel;
        else if (descriptor == MetricCatalog.FEATURE_FILTER_EXP) value = usage.filterExp;
        else throw new IllegalArgumentException("Unmapped descriptor: " + descriptor.name());
        recorder.recordLong(descriptor, value, attributes);
    }

    private static void recordLatency(
            MetricDescriptor descriptor,
            RetainedMetricsSnapshot snapshot,
            RetainedMetricsSnapshot.Latency latency,
            Map<String, String> baseAttributes,
            MetricRecorder recorder
    ) {
        if (latency == null || latency.count <= 0L) {
            return;
        }
        long cumulative = 0L;
        for (int index = 0; index < latency.bucketCount(); index++) {
            cumulative += latency.bucket(index);
            Map<String, String> attributes = new LinkedHashMap<>(baseAttributes);
            attributes.put("latency_type", latency.type.toLowerCase(Locale.ROOT));
            attributes.put("latency_unit", snapshot.latencyUnit.name().toLowerCase(Locale.ROOT));
            attributes.put("le", index == latency.bucketCount() - 1
                ? "+Inf"
                : formatBound(Math.scalb(1.0, index * snapshot.latencyShift)));
            recorder.recordLong(descriptor, cumulative, attributes);
        }
    }

    private static boolean enabled(
            RetainedMetricsSnapshot snapshot,
            MetricDescriptor descriptor
    ) {
        return switch (descriptor.tier()) {
            case STANDARD -> true;
            case OPERATIONAL -> snapshot.operationalMetricsEnabled;
            case USAGE -> snapshot.usageMetricsEnabled;
        };
    }

    private static Map<String, String> global(RetainedMetricsSnapshot snapshot) {
        Map<String, String> attributes = new LinkedHashMap<>();
        Map<String, String> labels = new TreeMap<>(snapshot.labels);
        labels.keySet().removeAll(OWNED_ATTRIBUTES);
        attributes.putAll(labels);
        put(attributes, "cluster", snapshot.clusterName);
        put(attributes, "client_type", snapshot.clientType);
        put(attributes, "client_version", snapshot.clientVersion);
        put(attributes, "app_id", snapshot.appId);
        return attributes;
    }

    private static Map<String, String> node(
            RetainedMetricsSnapshot snapshot,
            RetainedMetricsSnapshot.Node node
    ) {
        Map<String, String> attributes = global(snapshot);
        put(attributes, "node", node.name);
        put(attributes, "node_address", node.address);
        attributes.put("node_port", Integer.toString(node.port));
        return attributes;
    }

    private static Map<String, String> namespace(
            RetainedMetricsSnapshot snapshot,
            RetainedMetricsSnapshot.Node node,
            RetainedMetricsSnapshot.Namespace namespace
    ) {
        Map<String, String> attributes = node(snapshot, node);
        put(attributes, "namespace", namespace.name);
        return attributes;
    }

    private static void forEachNode(
            RetainedMetricsSnapshot snapshot,
            Consumer<RetainedMetricsSnapshot.Node> consumer
    ) {
        Set<String> active = new HashSet<>();
        for (RetainedMetricsSnapshot.Node node : snapshot.nodes) {
            active.add(nodeKey(node));
            consumer.accept(node);
        }
        for (RetainedMetricsSnapshot.Node node : snapshot.nodesDeparted) {
            if (!active.contains(nodeKey(node))) {
                consumer.accept(node);
            }
        }
    }

    private static String nodeKey(RetainedMetricsSnapshot.Node node) {
        return node.name != null && !node.name.isBlank()
            ? "name:" + node.name
            : "address:" + node.address + ':' + node.port;
    }

    private static void put(Map<String, String> target, String name, String value) {
        if (value != null && !value.isEmpty()) {
            target.put(name, value);
        }
    }

    private static String formatBound(double value) {
        long integral = (long) value;
        return integral == value ? Long.toString(integral) : Double.toString(value);
    }
}
