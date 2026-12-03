/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.common;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;

import com.aerospike.client.sdk.metrics.MetricsSnapshot;

/**
 * Retains one deeply copied SDK snapshot per {@code client_id}.
 */
public final class ClientSnapshotRegistry {
    public static final String CLIENT_ID = "client_id";

    private static final Pattern LABEL_NAME =
        Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*");

    private final ConcurrentMap<String, RetainedMetricsSnapshot> snapshots =
        new ConcurrentHashMap<>();

    public void update(MetricsSnapshot snapshot) {
        validate(snapshot);
        String clientId = snapshot.labels.get(CLIENT_ID);
        RetainedMetricsSnapshot retained = RetainedMetricsSnapshot.copyOf(snapshot);
        snapshots.compute(clientId, (ignored, current) -> {
            if (current != null && !current.sameClientIdentity(retained)) {
                throw new IllegalArgumentException(
                    "duplicate client_id '" + clientId + "' has a different client identity"
                );
            }
            return retained;
        });
    }

    public int size() {
        return snapshots.size();
    }

    public void clear() {
        snapshots.clear();
    }

    Collection<RetainedMetricsSnapshot> snapshots() {
        return List.copyOf(new ArrayList<>(snapshots.values()));
    }

    RetainedMetricsSnapshot snapshotForTest(String clientId) {
        return snapshots.get(clientId);
    }

    private static void validate(MetricsSnapshot snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot must not be null");
        }
        if (snapshot.timestamp == null) {
            throw new IllegalArgumentException("MetricsSnapshot.timestamp must not be null");
        }
        if (snapshot.labels == null) {
            throw new IllegalArgumentException("MetricsSnapshot.labels must not be null");
        }
        for (Map.Entry<String, String> label : snapshot.labels.entrySet()) {
            String name = label.getKey();
            if (name == null || !LABEL_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException(
                    "MetricsSnapshot label name must match [a-zA-Z_][a-zA-Z0-9_]*: " + name
                );
            }
            if (label.getValue() == null) {
                throw new IllegalArgumentException(
                    "MetricsSnapshot label value must not be null: " + name
                );
            }
        }
        String clientId = snapshot.labels.get(CLIENT_ID);
        if (clientId == null || clientId.isBlank()) {
            throw new IllegalArgumentException(
                "MetricsSnapshot.labels must contain a non-blank client_id"
            );
        }
        if (!clientId.equals(clientId.trim())) {
            throw new IllegalArgumentException(
                "MetricsSnapshot client_id must not have leading or trailing whitespace"
            );
        }
        if (snapshot.latencyUnit == null) {
            throw new IllegalArgumentException("MetricsSnapshot.latencyUnit must not be null");
        }
        if (snapshot.latencyColumns < 1) {
            throw new IllegalArgumentException("MetricsSnapshot.latencyColumns must be positive");
        }
        if (snapshot.latencyShift < 0) {
            throw new IllegalArgumentException("MetricsSnapshot.latencyShift must not be negative");
        }
        if (snapshot.usageMetricsEnabled && snapshot.usage == null) {
            throw new IllegalArgumentException(
                "MetricsSnapshot.usage must not be null when usage metrics are enabled"
            );
        }
    }
}
