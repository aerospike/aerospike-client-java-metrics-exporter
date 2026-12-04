/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.common;

import static com.aerospike.client.sdk.metrics.exporter.common.MetricDescriptor.Tier.OPERATIONAL;
import static com.aerospike.client.sdk.metrics.exporter.common.MetricDescriptor.Tier.STANDARD;
import static com.aerospike.client.sdk.metrics.exporter.common.MetricDescriptor.Tier.USAGE;
import static com.aerospike.client.sdk.metrics.exporter.common.MetricDescriptor.Type.COUNTER;
import static com.aerospike.client.sdk.metrics.exporter.common.MetricDescriptor.Type.CUMULATIVE_BUCKETS;
import static com.aerospike.client.sdk.metrics.exporter.common.MetricDescriptor.Type.GAUGE;
import static com.aerospike.client.sdk.metrics.exporter.common.MetricDescriptor.ValueType.DOUBLE;
import static com.aerospike.client.sdk.metrics.exporter.common.MetricDescriptor.ValueType.LONG;

import java.util.List;

/**
 * Java SDK Metrics v3 instruments. Replacing the leading dotted prefix with
 * {@code aerospike_client_} yields each authoritative export name.
 */
public final class MetricCatalog {
    public static final MetricDescriptor RECOVER_QUEUE_SIZE = gauge(
        "aerospike.client.recover_queue_size", "Connections waiting for recovery", "{connection}", STANDARD);
    public static final MetricDescriptor INVALID_NODE_COUNT = counter(
        "aerospike.client.invalid_node_count", "Failed peer validations", "{node}", STANDARD);
    public static final MetricDescriptor COMMAND_COUNT = counter(
        "aerospike.client.command_count", "Sampled public API calls", "{command}", OPERATIONAL);
    public static final MetricDescriptor COMMAND_RETRIES = counter(
        "aerospike.client.command_retries", "Retries in sampled API calls", "{retry}", OPERATIONAL);
    public static final MetricDescriptor CPU_PERCENT = doubleGauge(
        "aerospike.client.cpu_percent", "Client process CPU utilization", "%", OPERATIONAL);
    public static final MetricDescriptor MEMORY_BYTES = gauge(
        "aerospike.client.memory_bytes", "Client process memory usage", "By", OPERATIONAL);
    public static final MetricDescriptor VALIDATION_OPEN_FAILURE = counter(
        "aerospike.client.validation_open_failure", "Cluster validation open failures", "{error}", OPERATIONAL);
    public static final MetricDescriptor VALIDATION_TLS_HANDSHAKE_FAILURE = counter(
        "aerospike.client.validation_tls_handshake_failure", "Cluster validation TLS failures", "{error}", OPERATIONAL);
    public static final MetricDescriptor VALIDATION_AUTH_FAILURE = counter(
        "aerospike.client.validation_auth_failure", "Cluster validation authentication failures", "{error}", OPERATIONAL);

    public static final MetricDescriptor NODE_CONNECTIONS_IN_USE = gauge(
        "aerospike.client.node.connections_in_use", "Node connections in use", "{connection}", STANDARD);
    public static final MetricDescriptor NODE_CONNECTIONS_IN_POOL = gauge(
        "aerospike.client.node.connections_in_pool", "Idle node connections", "{connection}", STANDARD);
    public static final MetricDescriptor NODE_CONNECTIONS_OPENED = counter(
        "aerospike.client.node.connections_opened", "Node connections opened", "{connection}", STANDARD);
    public static final MetricDescriptor NODE_CONNECTIONS_CLOSED = counter(
        "aerospike.client.node.connections_closed", "Node connections closed", "{connection}", STANDARD);
    public static final MetricDescriptor NODE_CONNECTION_OPEN_FAILURE = counter(
        "aerospike.client.node.connection_open_failure", "Node connection open failures", "{error}", OPERATIONAL);
    public static final MetricDescriptor NODE_CONNECTION_TLS_HANDSHAKE_FAILURE = counter(
        "aerospike.client.node.connection_tls_handshake_failure", "Node connection TLS failures", "{error}", OPERATIONAL);
    public static final MetricDescriptor NODE_CONNECTION_AUTH_FAILURE = counter(
        "aerospike.client.node.connection_auth_failure", "Node connection authentication failures", "{error}", OPERATIONAL);

    public static final MetricDescriptor NAMESPACE_ERRORS = counter(
        "aerospike.client.namespace.errors", "Namespace operation errors", "{error}", OPERATIONAL);
    public static final MetricDescriptor NAMESPACE_CLIENT_TIMEOUTS = counter(
        "aerospike.client.namespace.client_timeouts", "Namespace client timeouts", "{timeout}", OPERATIONAL);
    public static final MetricDescriptor NAMESPACE_SERVER_TIMEOUTS = counter(
        "aerospike.client.namespace.server_timeouts", "Namespace server timeouts", "{timeout}", OPERATIONAL);
    public static final MetricDescriptor NAMESPACE_KEY_BUSY = counter(
        "aerospike.client.namespace.key_busy", "Namespace key-busy errors", "{error}", OPERATIONAL);
    public static final MetricDescriptor NAMESPACE_RECORD_TOO_BIG = counter(
        "aerospike.client.namespace.record_too_big", "Namespace record-too-big errors", "{error}", OPERATIONAL);
    public static final MetricDescriptor NAMESPACE_DEVICE_OVERLOAD = counter(
        "aerospike.client.namespace.device_overload", "Namespace device-overload errors", "{error}", OPERATIONAL);
    public static final MetricDescriptor NAMESPACE_BYTES_IN = counter(
        "aerospike.client.namespace.bytes_in", "Bytes received by namespace operations", "By", OPERATIONAL);
    public static final MetricDescriptor NAMESPACE_BYTES_OUT = counter(
        "aerospike.client.namespace.bytes_out", "Bytes sent by namespace operations", "By", OPERATIONAL);

    public static final MetricDescriptor LATENCY_BUCKET = buckets(
        "aerospike.client.latency_bucket", "Whole-call latency by upper bound");
    public static final MetricDescriptor NAMESPACE_LATENCY_BUCKET = buckets(
        "aerospike.client.namespace.latency_bucket", "Namespace RPC latency by upper bound");
    public static final MetricDescriptor NODE_CONN_LATENCY_BUCKET = buckets(
        "aerospike.client.node.conn_latency_bucket", "Node connection latency by upper bound");

    public static final MetricDescriptor FEATURE_API_BLOCKING = usage("api_blocking", "Blocking API calls");
    public static final MetricDescriptor FEATURE_API_DEFERRED = usage("api_deferred", "Deferred API calls");
    public static final MetricDescriptor FEATURE_API_BACKGROUND = usage("api_background", "Background API calls");
    public static final MetricDescriptor FEATURE_SHAPE_POINT = usage("shape_point", "Point API calls");
    public static final MetricDescriptor FEATURE_SHAPE_BATCH = usage("shape_batch", "Batch API calls");
    public static final MetricDescriptor FEATURE_SHAPE_QUERY = usage("shape_query", "Query or scan API calls");
    public static final MetricDescriptor FEATURE_OBJECT_MAPPING_READ = usage("object_mapping_read", "Object-mapped reads");
    public static final MetricDescriptor FEATURE_OBJECT_MAPPING_WRITE = usage("object_mapping_write", "Object-mapped writes");
    public static final MetricDescriptor FEATURE_FILTER_AEL = usage("filter_ael", "AEL-filtered calls");
    public static final MetricDescriptor FEATURE_FILTER_EXP = usage("filter_exp", "Expression-filtered calls");

    // TODO: RetainedMetricsSnapshot keeps SDK transaction usage, but v1's
    // authoritative export-name table does not approve a transaction family.

    private static final List<MetricDescriptor> ALL = List.of(
        RECOVER_QUEUE_SIZE, INVALID_NODE_COUNT,
        COMMAND_COUNT, COMMAND_RETRIES, CPU_PERCENT, MEMORY_BYTES,
        VALIDATION_OPEN_FAILURE, VALIDATION_TLS_HANDSHAKE_FAILURE, VALIDATION_AUTH_FAILURE,
        NODE_CONNECTIONS_IN_USE, NODE_CONNECTIONS_IN_POOL,
        NODE_CONNECTIONS_OPENED, NODE_CONNECTIONS_CLOSED,
        NODE_CONNECTION_OPEN_FAILURE, NODE_CONNECTION_TLS_HANDSHAKE_FAILURE,
        NODE_CONNECTION_AUTH_FAILURE, NAMESPACE_ERRORS,
        NAMESPACE_CLIENT_TIMEOUTS, NAMESPACE_SERVER_TIMEOUTS, NAMESPACE_KEY_BUSY,
        NAMESPACE_RECORD_TOO_BIG, NAMESPACE_DEVICE_OVERLOAD,
        NAMESPACE_BYTES_IN, NAMESPACE_BYTES_OUT, LATENCY_BUCKET,
        NAMESPACE_LATENCY_BUCKET, NODE_CONN_LATENCY_BUCKET,
        FEATURE_API_BLOCKING, FEATURE_API_DEFERRED, FEATURE_API_BACKGROUND,
        FEATURE_SHAPE_POINT, FEATURE_SHAPE_BATCH, FEATURE_SHAPE_QUERY,
        FEATURE_OBJECT_MAPPING_READ, FEATURE_OBJECT_MAPPING_WRITE,
        FEATURE_FILTER_AEL, FEATURE_FILTER_EXP
    );

    private MetricCatalog() {
    }

    public static List<MetricDescriptor> all() {
        return ALL;
    }

    private static MetricDescriptor gauge(String name, String description, String unit, MetricDescriptor.Tier tier) {
        return new MetricDescriptor(name, description, unit, GAUGE, LONG, tier);
    }

    private static MetricDescriptor doubleGauge(String name, String description, String unit, MetricDescriptor.Tier tier) {
        return new MetricDescriptor(name, description, unit, GAUGE, DOUBLE, tier);
    }

    private static MetricDescriptor counter(String name, String description, String unit, MetricDescriptor.Tier tier) {
        return new MetricDescriptor(name, description, unit, COUNTER, LONG, tier);
    }

    private static MetricDescriptor buckets(String name, String description) {
        return new MetricDescriptor(name, description, "{operation}", CUMULATIVE_BUCKETS, LONG, OPERATIONAL);
    }

    private static MetricDescriptor usage(String suffix, String description) {
        return counter("aerospike.client.feature." + suffix, description, "{call}", USAGE);
    }
}
