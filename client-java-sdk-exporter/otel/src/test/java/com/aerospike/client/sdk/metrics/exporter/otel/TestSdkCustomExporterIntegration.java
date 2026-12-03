/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.otel;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import com.aerospike.client.sdk.Cluster;
import com.aerospike.client.sdk.ClusterDefinition;
import com.aerospike.client.sdk.metrics.MetricsExporterType;

import io.opentelemetry.sdk.metrics.SdkMeterProvider;

/**
 * Exercises the SDK-owned CUSTOM exporter path against a real Aerospike
 * cluster. The test skips when no integration cluster is available.
 */
@Tag("integration")
class TestSdkCustomExporterIntegration {
    @Test
    void sdkInvokesCustomExporterWithoutOwningProvider() throws Exception {
        TestMetricReader reader = new TestMetricReader();
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        OpenTelemetryMetricsExporter exporter =
            new OpenTelemetryMetricsExporter(provider);
        Cluster cluster = null;
        try {
            provider.get("application")
                .counterBuilder("application.sdk.integration")
                .build()
                .add(1);

            ClusterDefinition definition = new ClusterDefinition(
                    environment("AEROSPIKE_HOST", "localhost"),
                    Integer.parseInt(environment("AEROSPIKE_PORT", "3000"))
                )
                .appId("sdk-exporter-integration")
                .withSystemSettings(settings -> settings.metrics(metrics -> metrics
                    .enabled(true)
                    .exporter(MetricsExporterType.CUSTOM)
                    .addExporter(exporter)
                    .labels(Map.of("client_id", "sdk-integration"))
                    .exportInterval(Duration.ofMillis(100))
                    .extended(extended -> extended
                        .operational(operational -> operational.enabled(true))
                        .usage(usage -> usage.enabled(true))
                    )
                ));
            try {
                cluster = definition.connect();
            }
            catch (RuntimeException unavailable) {
                Assumptions.assumeTrue(
                    false,
                    "Aerospike integration cluster unavailable: " + unavailable.getMessage()
                );
            }

            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (exporter.snapshotRegistry().size() == 0
                    && System.nanoTime() < deadline) {
                Thread.sleep(25);
            }
            assertTrue(
                exporter.snapshotRegistry().size() > 0,
                "SDK did not invoke the configured CUSTOM exporter"
            );
            assertFalse(reader.collect().isEmpty());

            exporter.close();
            assertTrue(reader.shutdownCount() == 0);
            assertTrue(provider.forceFlush().isSuccess());
        }
        finally {
            if (cluster != null) {
                cluster.close();
            }
            exporter.close();
            provider.close();
        }
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
