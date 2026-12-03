/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.common;

/**
 * Backend-neutral definition of one SDK metric instrument.
 */
public record MetricDescriptor(
    String name,
    String description,
    String unit,
    Type type,
    ValueType valueType,
    Tier tier
) {
    public enum Type {
        GAUGE,
        COUNTER,
        CUMULATIVE_BUCKETS
    }

    public enum ValueType {
        LONG,
        DOUBLE
    }

    public enum Tier {
        STANDARD,
        OPERATIONAL,
        USAGE
    }
}
