/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.metrics.exporter.prometheus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.aerospike.client.AerospikeClient;
import com.aerospike.client.Bin;
import com.aerospike.client.Host;
import com.aerospike.client.Key;
import com.aerospike.client.metrics.LatencySnapshot;
import com.aerospike.client.metrics.LatencyType;
import com.aerospike.client.metrics.LatencyUnit;
import com.aerospike.client.metrics.MetricsExporterType;
import com.aerospike.client.metrics.MetricsPolicy;
import com.aerospike.client.metrics.MetricsSnapshot;
import com.aerospike.client.metrics.exporter.otel.OpenTelemetryMetricsExporter;
import com.aerospike.client.policy.AuthMode;
import com.aerospike.client.policy.ClientPolicy;
import com.aerospike.client.policy.TlsPolicy;

import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.metrics.export.PeriodicMetricReader;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricExporter;
import io.prometheus.metrics.core.metrics.Counter;
import io.prometheus.metrics.exporter.httpserver.HTTPServer;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import io.prometheus.metrics.model.snapshots.CounterSnapshot;
import io.prometheus.metrics.model.snapshots.HistogramSnapshot;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import io.prometheus.metrics.model.snapshots.MetricSnapshots;

@Tag("integration")
class TestAerospikePrometheusIntegration {
    @Test
    void exposesAerospikeMetricsOnRealHttpEndpoint() throws Exception {
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create(
                PrometheusConfig.builder().setPort(0).build()
            );
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        OpenTelemetryMetricsExporter exporter =
            new OpenTelemetryMetricsExporter(provider);
        try {
            exporter.export(snapshot("primary", 42));
            reader.startHttpServer();

            HttpTestClient.Response response = HttpTestClient.get(
                "http://127.0.0.1:"
                    + reader.getHttpServerPort()
                    + "/metrics"
            );
            assertEquals(200, response.statusCode());
            assertTrue(response.body().contains(
                "aerospike_client_cluster_command_count_total"
            ));
            assertTrue(response.body().contains("client_id=\"primary\""));
        }
        finally {
            exporter.close();
            provider.close();
        }
    }

    @Test
    void exposesAerospikeAndApplicationMetricsInOneScrape() {
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create();
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        OpenTelemetryMetricsExporter exporter =
            new OpenTelemetryMetricsExporter(provider);
        try {
            provider.get("application")
                .counterBuilder("application.jobs")
                .build()
                .add(9);
            exporter.export(snapshot("primary", 42));

            MetricSnapshots scrape = reader.getRegistry().scrape();
            assertTrue(hasMetric(
                scrape,
                "aerospike_client_cluster_command_count"
            ));
            assertTrue(hasMetric(scrape, "application_jobs"));
        }
        finally {
            exporter.close();
            provider.close();
        }
    }

    @Test
    void applicationOwnedServerServesNativeAndLiveAerospikeMetrics()
            throws Exception {
        PrometheusRegistry registry = new PrometheusRegistry();
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create(
                PrometheusConfig.builder()
                    .setRegistry(registry)
                    .build()
            );
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        OpenTelemetryMetricsExporter exporter =
            new OpenTelemetryMetricsExporter(provider);
        Counter orders = Counter.builder()
            .name("webapp_orders")
            .help("Orders handled by the webapp")
            .register(registry);
        HTTPServer server = HTTPServer.builder()
            .hostname("127.0.0.1")
            .port(0)
            .registry(registry)
            .buildAndStart();
        AerospikeClient client = null;
        try {
            client = new AerospikeClient(
                clientPolicy("prometheus-webapp"),
                Host.parseHosts(
                    environment("AEROSPIKE_HOST", "localhost"),
                    Integer.parseInt(environment("AEROSPIKE_PORT", "3000"))
                )
            );
            MetricsPolicy policy = new MetricsPolicy();
            policy.exporter = MetricsExporterType.CUSTOM;
            policy.exportInterval = Duration.ofMillis(100);
            policy.enableOperationalMetrics = true;
            policy.labels = Collections.singletonMap(
                "client_id",
                "prometheus-webapp"
            );
            policy.addExporter(exporter);
            client.enableMetrics(policy);

            String namespace = environment("AEROSPIKE_NAMESPACE", "test");
            Key key = new Key(
                namespace,
                environment("AEROSPIKE_SET", "metrics_exporter_it"),
                "prometheus-webapp"
            );
            client.put(null, key, new Bin("orders", 2));
            client.get(null, key);
            orders.inc(2);

            String endpoint =
                "http://127.0.0.1:" + server.getPort() + "/metrics";
            String scrape = awaitScrape(
                endpoint,
                "webapp_orders_total",
                "aerospike_client_cluster_command_count_total",
                "client_id=\"prometheus-webapp\""
            );
            assertTrue(scrape.contains("webapp_orders_total"));
            assertTrue(scrape.contains(
                "aerospike_client_cluster_command_count_total"
            ));

            provider.close();

            HttpTestClient.Response afterShutdown =
                HttpTestClient.get(endpoint);
            assertEquals(200, afterShutdown.statusCode());
            assertTrue(afterShutdown.body().contains(
                "webapp_orders_total"
            ));
            assertFalse(afterShutdown.body().contains(
                "aerospike_client_cluster_command_count_total"
            ));
        }
        finally {
            if (client != null) {
                client.disableMetrics();
                client.close();
            }
            exporter.close();
            provider.close();
            server.close();
        }
    }

    @Test
    void supportsPrometheusAndPeriodicReadersOnOneProvider() {
        CustomPrometheusMetricReader prometheus =
            CustomPrometheusMetricReader.create();
        InMemoryMetricExporter memory = InMemoryMetricExporter.create();
        PeriodicMetricReader periodic = PeriodicMetricReader.builder(memory)
            .setInterval(Duration.ofDays(1))
            .build();
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(prometheus)
            .registerMetricReader(periodic)
            .build();
        OpenTelemetryMetricsExporter exporter =
            new OpenTelemetryMetricsExporter(provider);
        try {
            exporter.export(snapshot("primary", 42));
            assertTrue(hasMetric(
                prometheus.getRegistry().scrape(),
                "aerospike_client_cluster_command_count"
            ));

            assertTrue(provider.forceFlush()
                .join(5, TimeUnit.SECONDS)
                .isSuccess());
            assertTrue(memory.getFinishedMetricItems().stream().anyMatch(
                metric -> metric.getName().equals(
                    "aerospike.client.cluster.command_count"
                )
            ));
        }
        finally {
            exporter.close();
            provider.close();
        }
    }

    @Test
    void keepsMultipleAerospikeClientsIsolated() {
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create();
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        OpenTelemetryMetricsExporter exporter =
            new OpenTelemetryMetricsExporter(provider);
        try {
            exporter.export(snapshot("primary", 42));
            exporter.export(snapshot("reporting", 7));

            CounterSnapshot commands = assertInstanceOf(
                CounterSnapshot.class,
                find(
                    reader.getRegistry().scrape(),
                    "aerospike_client_cluster_command_count"
                )
            );
            assertEquals(2, commands.getDataPoints().size());
            assertTrue(commands.getDataPoints().stream().anyMatch(point ->
                "primary".equals(point.getLabels().get("client_id"))
                    && point.getValue() == 42.0
            ));
            assertTrue(commands.getDataPoints().stream().anyMatch(point ->
                "reporting".equals(point.getLabels().get("client_id"))
                    && point.getValue() == 7.0
            ));
        }
        finally {
            exporter.close();
            provider.close();
        }
    }

    @Test
    void exposesAerospikeLatencyAsBucketCountersNotHistogram() {
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create();
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        OpenTelemetryMetricsExporter exporter =
            new OpenTelemetryMetricsExporter(provider);
        try {
            exporter.export(snapshot("primary", 42));

            MetricSnapshots scrape = reader.getRegistry().scrape();
            CounterSnapshot latency = assertInstanceOf(
                CounterSnapshot.class,
                find(
                    scrape,
                    "aerospike_client_cluster_latency"
                )
            );
            assertTrue(latency.getDataPoints().stream().anyMatch(point ->
                "+Inf".equals(point.getLabels().get("le"))
            ));
            assertFalse(scrape.stream().anyMatch(metric ->
                metric instanceof HistogramSnapshot
                    && metric.getMetadata().getName().contains("latency")
            ));
        }
        finally {
            exporter.close();
            provider.close();
        }
    }

    private static String awaitScrape(
            String endpoint,
            String... expected
    ) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        String latest = "";
        while (System.nanoTime() < deadline) {
            HttpTestClient.Response response = HttpTestClient.get(endpoint);
            latest = response.body();
            boolean complete = response.statusCode() == 200;
            for (String fragment : expected) {
                complete &= latest.contains(fragment);
            }
            if (complete) {
                return latest;
            }
            TimeUnit.MILLISECONDS.sleep(20);
        }
        throw new AssertionError(
            "Timed out waiting for shared registry scrape: " + latest
        );
    }

    private static ClientPolicy clientPolicy(String appId) {
        ClientPolicy policy = new ClientPolicy();
        policy.appId = appId;
        policy.user = environment("AEROSPIKE_USER", null);
        policy.password = environment("AEROSPIKE_PASSWORD", null);
        policy.authMode = AuthMode.valueOf(
            environment("AEROSPIKE_AUTH_MODE", AuthMode.INTERNAL.name())
                .toUpperCase()
        );
        if (Boolean.parseBoolean(
                environment("AEROSPIKE_TLS_ENABLED", "false"))) {
            policy.tlsPolicy = new TlsPolicy();
        }
        return policy;
    }

    private static String environment(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty()
            ? defaultValue
            : value.trim();
    }

    private static MetricsSnapshot snapshot(
            String clientId,
            long commandCount
    ) {
        LatencySnapshot latency = new LatencySnapshot(
            LatencyType.READ,
            new long[] {2, 3},
            1L,
            10L,
            15.0,
            5
        );
        return new MetricsSnapshot(
            Instant.now(),
            true,
            true,
            false,
            "test-cluster",
            "java",
            "10.4.0",
            "integration-test",
            Collections.singletonMap("client_id", clientId),
            1,
            0,
            0,
            0,
            0,
            commandCount,
            0,
            0,
            0,
            0,
            0.0,
            0,
            latency,
            null,
            null,
            null,
            0,
            0,
            0,
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            null,
            LatencyUnit.MILLISECONDS,
            2,
            1
        );
    }

    private static boolean hasMetric(
            MetricSnapshots metrics,
            String name
    ) {
        return metrics.stream().anyMatch(metric ->
            name.equals(metric.getMetadata().getName())
        );
    }

    private static MetricSnapshot find(
            MetricSnapshots metrics,
            String name
    ) {
        return metrics.stream()
            .filter(metric -> name.equals(metric.getMetadata().getName()))
            .findFirst()
            .orElseThrow(() -> new AssertionError(
                "metric not found: "
                    + name
                    + "; available="
                    + metrics.stream()
                        .map(metric -> metric.getMetadata().getName())
                        .sorted()
                        .collect(Collectors.toList())
            ));
    }
}
