/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.prometheus;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.aerospike.client.sdk.Cluster;
import com.aerospike.client.sdk.ClusterDefinition;
import com.aerospike.client.sdk.metrics.MetricsExporterType;
import com.aerospike.client.sdk.metrics.exporter.otel.OpenTelemetryMetricsExporter;

import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.export.PeriodicMetricReader;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;

/**
 * Verifies the complete SDK CUSTOM-exporter to direct Prometheus scrape path.
 */
@Tag("integration")
class TestSdkPrometheusIntegration {
    @Test
    void realSdkSnapshotAppearsOnMetricsEndpoint() throws Exception {
        CustomPrometheusMetricReader reader = CustomPrometheusMetricReader.create(
            PrometheusConfig.builder().setPort(0).build()
        );
        InMemoryMetricExporter periodicExporter = InMemoryMetricExporter.create();
        PeriodicMetricReader periodicReader = PeriodicMetricReader
            .builder(periodicExporter)
            .setInterval(Duration.ofDays(1))
            .build();
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .registerMetricReader(periodicReader)
            .build();
        OpenTelemetryMetricsExporter exporter =
            new OpenTelemetryMetricsExporter(provider);
        Cluster cluster = null;
        try {
            reader.startHttpServer();
            ClusterDefinition definition = new ClusterDefinition(
                    environment("AEROSPIKE_HOST", "localhost"),
                    Integer.parseInt(environment("AEROSPIKE_PORT", "3000"))
                )
                .appId("sdk-prometheus-integration")
                .withSystemSettings(settings -> settings.metrics(metrics -> metrics
                    .enabled(true)
                    .exporter(MetricsExporterType.CUSTOM)
                    .addExporter(exporter)
                    .labels(Map.of("client_id", "sdk-prometheus-integration"))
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

            String endpoint = "http://127.0.0.1:"
                + reader.getHttpServerPort() + "/metrics";
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            String body = "";
            while (System.nanoTime() < deadline) {
                body = get(endpoint);
                if (body.contains("aerospike_client_recover_queue_size")
                        && body.contains("client_id=\"sdk-prometheus-integration\"")) {
                    break;
                }
                Thread.sleep(25);
            }
            assertTrue(
                body.contains("aerospike_client_recover_queue_size"),
                "SDK metric was not exposed by the direct Prometheus endpoint"
            );
            assertTrue(body.contains("client_id=\"sdk-prometheus-integration\""));
            assertTrue(
                provider.forceFlush().join(5, TimeUnit.SECONDS).isSuccess(),
                "Periodic reader did not flush"
            );
            assertTrue(periodicExporter.getFinishedMetricItems().stream().anyMatch(
                metric -> metric.getName().equals("aerospike.client.recover_queue_size")
            ));
        }
        finally {
            if (cluster != null) {
                cluster.close();
            }
            exporter.close();
            provider.close();
        }
    }

    private static String get(String endpoint) throws Exception {
        return HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI.create(endpoint)).GET().build(),
            HttpResponse.BodyHandlers.ofString()
        ).body();
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
