/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.common;

import java.util.Map;

/**
 * Receives backend-neutral points synchronously from the snapshot mapper.
 */
public interface MetricRecorder {
    void recordLong(MetricDescriptor descriptor, long value, Map<String, String> attributes);

    void recordDouble(MetricDescriptor descriptor, double value, Map<String, String> attributes);
}
