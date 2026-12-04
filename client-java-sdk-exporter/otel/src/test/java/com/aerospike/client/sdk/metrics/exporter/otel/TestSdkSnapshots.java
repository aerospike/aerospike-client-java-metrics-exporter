/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.otel;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.aerospike.client.sdk.metrics.MetricsSnapshot;
import com.aerospike.client.sdk.metrics.NodeMetricsSnapshot;

import sun.misc.Unsafe;

final class TestSdkSnapshots {
    private static final Unsafe UNSAFE = unsafe();

    private TestSdkSnapshots() {
    }

    static MetricsSnapshot snapshot(String clientId, int nodes, long commands) {
        MetricsSnapshot value = allocate(MetricsSnapshot.class);
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("client_id", clientId);
        set(value, "timestamp", LocalDateTime.now());
        set(value, "clusterName", "cluster");
        set(value, "clientType", "java-sdk");
        set(value, "clientVersion", "1.0.0");
        set(value, "appId", "app");
        set(value, "labels", labels);
        set(value, "totalNodes", nodes);
        set(value, "recoverQueueSize", 2);
        set(value, "invalidNodeCount", 3);
        set(value, "commandCount", commands);
        set(value, "commandRetries", 5L);
        set(value, "validationOpenFailure", 6L);
        set(value, "validationTlsHandshakeFailure", 7L);
        set(value, "validationAuthFailure", 8L);
        set(value, "cpuPercent", 9.5d);
        set(value, "memoryBytes", 10L);
        set(value, "metricsEnabled", true);
        set(value, "operationalMetricsEnabled", true);
        set(value, "usageMetricsEnabled", false);
        set(value, "clusterLatencies", new ArrayList<>());
        set(value, "nodes", new NodeMetricsSnapshot[0]);
        set(value, "nodesDeparted", new NodeMetricsSnapshot[0]);
        set(value, "usage", null);
        set(value, "latencyUnit", TimeUnit.MILLISECONDS);
        set(value, "latencyColumns", 7);
        set(value, "latencyShift", 1);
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

    private static void set(Object target, String fieldName, Object value) {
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
