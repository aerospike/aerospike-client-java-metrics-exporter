/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.common;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import com.aerospike.client.sdk.metrics.ConnectionMetricsSnapshot;
import com.aerospike.client.sdk.metrics.LatencySnapshot;
import com.aerospike.client.sdk.metrics.MetricsSnapshot;
import com.aerospike.client.sdk.metrics.NamespaceMetricsSnapshot;
import com.aerospike.client.sdk.metrics.NodeMetricsSnapshot;
import com.aerospike.client.sdk.metrics.UsageMetricsSnapshot;

/**
 * Exporter-owned immutable state. No client-owned snapshot object or mutable
 * collection escapes {@link #copyOf(MetricsSnapshot)}.
 */
final class RetainedMetricsSnapshot {
    final LocalDateTime timestamp;
    final String clusterName;
    final String clientType;
    final String clientVersion;
    final String appId;
    final Map<String, String> labels;
    final int totalNodes;
    final int recoverQueueSize;
    final int invalidNodeCount;
    final long commandCount;
    final long commandRetries;
    final long validationOpenFailure;
    final long validationTlsHandshakeFailure;
    final long validationAuthFailure;
    final double cpuPercent;
    final long memoryBytes;
    final boolean metricsEnabled;
    final boolean operationalMetricsEnabled;
    final boolean usageMetricsEnabled;
    final List<Latency> clusterLatencies;
    final List<Node> nodes;
    final List<Node> nodesDeparted;
    final Usage usage;
    final TimeUnit latencyUnit;
    final int latencyColumns;
    final int latencyShift;

    private RetainedMetricsSnapshot(MetricsSnapshot source) {
        timestamp = Objects.requireNonNull(source.timestamp, "MetricsSnapshot.timestamp");
        clusterName = source.clusterName;
        clientType = source.clientType;
        clientVersion = source.clientVersion;
        appId = source.appId;
        labels = copyLabels(source.labels);
        totalNodes = source.totalNodes;
        recoverQueueSize = source.recoverQueueSize;
        invalidNodeCount = source.invalidNodeCount;
        commandCount = source.commandCount;
        commandRetries = source.commandRetries;
        validationOpenFailure = source.validationOpenFailure;
        validationTlsHandshakeFailure = source.validationTlsHandshakeFailure;
        validationAuthFailure = source.validationAuthFailure;
        cpuPercent = source.cpuPercent;
        memoryBytes = source.memoryBytes;
        metricsEnabled = source.metricsEnabled;
        operationalMetricsEnabled = source.operationalMetricsEnabled;
        usageMetricsEnabled = source.usageMetricsEnabled;
        clusterLatencies = copyLatencies(source.clusterLatencies, "clusterLatencies");
        nodes = copyNodes(source.nodes, "nodes");
        nodesDeparted = copyNodes(source.nodesDeparted, "nodesDeparted");
        usage = source.usage == null ? null : new Usage(source.usage);
        latencyUnit = Objects.requireNonNull(source.latencyUnit, "MetricsSnapshot.latencyUnit");
        latencyColumns = source.latencyColumns;
        latencyShift = source.latencyShift;
    }

    static RetainedMetricsSnapshot copyOf(MetricsSnapshot source) {
        Objects.requireNonNull(source, "snapshot");
        return new RetainedMetricsSnapshot(source);
    }

    boolean sameClientIdentity(RetainedMetricsSnapshot other) {
        return Objects.equals(clusterName, other.clusterName)
            && Objects.equals(clientType, other.clientType)
            && Objects.equals(clientVersion, other.clientVersion)
            && Objects.equals(appId, other.appId);
    }

    private static Map<String, String> copyLabels(Map<String, String> source) {
        Objects.requireNonNull(source, "MetricsSnapshot.labels");
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    private static List<Node> copyNodes(NodeMetricsSnapshot[] source, String field) {
        Objects.requireNonNull(source, "MetricsSnapshot." + field);
        List<Node> copy = new ArrayList<>(source.length);
        for (NodeMetricsSnapshot node : source) {
            copy.add(new Node(Objects.requireNonNull(node, field + " element")));
        }
        return List.copyOf(copy);
    }

    private static List<Latency> copyLatencies(List<LatencySnapshot> source, String field) {
        Objects.requireNonNull(source, field);
        List<Latency> copy = new ArrayList<>(source.size());
        for (LatencySnapshot latency : source) {
            copy.add(new Latency(Objects.requireNonNull(latency, field + " element")));
        }
        return List.copyOf(copy);
    }

    static final class Node {
        final String name;
        final String address;
        final int port;
        final long connectionOpenFailure;
        final long connectionTlsHandshakeFailure;
        final long connectionAuthFailure;
        final Latency connectionLatency;
        final Connections connections;
        final List<Namespace> namespaces;

        Node(NodeMetricsSnapshot source) {
            name = source.nodeName;
            address = source.nodeAddress;
            port = source.nodePort;
            connectionOpenFailure = source.connectionOpenFailure;
            connectionTlsHandshakeFailure = source.connectionTlsHandshakeFailure;
            connectionAuthFailure = source.connectionAuthFailure;
            connectionLatency = source.connLatency == null ? null : new Latency(source.connLatency);
            connections = new Connections(Objects.requireNonNull(source.connections, "NodeMetricsSnapshot.connections"));
            NamespaceMetricsSnapshot[] sourceNamespaces =
                Objects.requireNonNull(source.namespaces, "NodeMetricsSnapshot.namespaces");
            List<Namespace> copy = new ArrayList<>(sourceNamespaces.length);
            for (NamespaceMetricsSnapshot namespace : sourceNamespaces) {
                copy.add(new Namespace(Objects.requireNonNull(namespace, "namespaces element")));
            }
            namespaces = List.copyOf(copy);
        }
    }

    static final class Connections {
        final int inUse;
        final int inPool;
        final int opened;
        final int closed;

        Connections(ConnectionMetricsSnapshot source) {
            inUse = source.inUse;
            inPool = source.inPool;
            opened = source.opened;
            closed = source.closed;
        }
    }

    static final class Namespace {
        final String name;
        final long errors;
        final long clientTimeouts;
        final long serverTimeouts;
        final long keyBusy;
        final long recordTooBig;
        final long deviceOverload;
        final long bytesIn;
        final long bytesOut;
        final List<Latency> latencies;

        Namespace(NamespaceMetricsSnapshot source) {
            name = source.namespace;
            errors = source.errors;
            clientTimeouts = source.clientTimeouts;
            serverTimeouts = source.serverTimeouts;
            keyBusy = source.keyBusy;
            recordTooBig = source.recordTooBig;
            deviceOverload = source.deviceOverload;
            bytesIn = source.bytesIn;
            bytesOut = source.bytesOut;
            latencies = copyLatencies(source.latencies, "NamespaceMetricsSnapshot.latencies");
        }
    }

    static final class Latency {
        final String type;
        final long min;
        final long max;
        final double sum;
        final long count;
        private final long[] bucketCounts;

        Latency(LatencySnapshot source) {
            type = Objects.requireNonNull(source.type, "LatencySnapshot.type").name();
            min = source.min;
            max = source.max;
            sum = source.sum;
            count = source.count;
            bucketCounts = Objects.requireNonNull(
                source.bucketCounts, "LatencySnapshot.bucketCounts"
            ).clone();
        }

        int bucketCount() {
            return bucketCounts.length;
        }

        long bucket(int index) {
            return bucketCounts[index];
        }

        long[] bucketCountsForTest() {
            return bucketCounts.clone();
        }
    }

    static final class Usage {
        final long blocking;
        final long deferred;
        final long background;
        final long shapePoint;
        final long shapeBatch;
        final long shapeQuery;
        final long objectMappingRead;
        final long objectMappingWrite;
        final long filterAel;
        final long filterExp;
        final long transaction;

        Usage(UsageMetricsSnapshot source) {
            blocking = source.blocking;
            deferred = source.deferred;
            background = source.background;
            shapePoint = source.shapePoint;
            shapeBatch = source.shapeBatch;
            shapeQuery = source.shapeQuery;
            objectMappingRead = source.objectMappingRead;
            objectMappingWrite = source.objectMappingWrite;
            filterAel = source.filterAel;
            filterExp = source.filterExp;
            transaction = source.transaction;
        }
    }
}
