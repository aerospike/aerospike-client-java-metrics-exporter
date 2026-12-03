/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.examples.sdk.metrics;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.aerospike.client.sdk.Cluster;
import com.aerospike.client.sdk.ClusterDefinition;
import com.aerospike.client.sdk.DataSet;
import com.aerospike.client.sdk.Session;
import com.aerospike.client.sdk.metrics.MetricsExporterType;
import com.aerospike.client.sdk.metrics.exporter.otel.OpenTelemetryMetricsExporter;
import com.aerospike.client.sdk.metrics.exporter.prometheus.CustomPrometheusMetricReader;
import com.aerospike.client.sdk.metrics.exporter.prometheus.PrometheusConfig;
import com.aerospike.client.sdk.metrics.exporter.prometheus.TlsConfig;
import com.aerospike.client.sdk.policy.Behavior;

import io.opentelemetry.exporter.otlp.metrics.OtlpGrpcMetricExporter;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.SdkMeterProviderBuilder;
import io.opentelemetry.sdk.metrics.export.PeriodicMetricReader;
import io.prometheus.metrics.exporter.httpserver.HTTPServer;
import io.prometheus.metrics.model.registry.PrometheusRegistry;

/**
 * Runs the Java SDK metrics adapter with OTel, Prometheus, or both.
 *
 * <p>Environment controls:</p>
 * <ul>
 *   <li>{@code EXPORT_MODE=otel|prometheus|combined}</li>
 *   <li>{@code PROMETHEUS_SERVER_OWNER=exporter|application}</li>
 *   <li>{@code PROMETHEUS_TLS_CERT}, {@code PROMETHEUS_TLS_KEY}, and optional
 *       {@code PROMETHEUS_TLS_CLIENT_CA} for exporter-managed TLS/mTLS</li>
 * </ul>
 */
public final class SdkMetricsExporterExample {
    private static final Duration DEFAULT_DURATION = Duration.ofSeconds(60);
    private static final Duration EXPORT_INTERVAL = Duration.ofSeconds(5);

    private SdkMetricsExporterExample() {
    }

    public static void main(String[] args) throws Exception {
        Duration duration = parseDuration(args);
        Mode mode = Mode.valueOf(
            environment("EXPORT_MODE", "combined").toUpperCase(Locale.ROOT)
        );
        boolean applicationManaged = "application".equalsIgnoreCase(
            environment("PROMETHEUS_SERVER_OWNER", "exporter")
        );

        OtlpGrpcMetricExporter transport = null;
        PeriodicMetricReader periodicReader = null;
        CustomPrometheusMetricReader prometheusReader = null;
        HTTPServer applicationServer = null;
        SdkMeterProvider meterProvider = null;
        OpenTelemetryMetricsExporter aerospikeExporter = null;
        Cluster cluster = null;

        try {
            SdkMeterProviderBuilder providerBuilder = SdkMeterProvider.builder();
            if (mode.usesOtlp()) {
                transport = OtlpGrpcMetricExporter.builder()
                    .setEndpoint(environment(
                        "OTEL_EXPORTER_OTLP_ENDPOINT",
                        "http://localhost:4317"
                    ))
                    .build();
                periodicReader = PeriodicMetricReader.builder(transport)
                    .setInterval(EXPORT_INTERVAL)
                    .build();
                providerBuilder.registerMetricReader(periodicReader);
            }

            if (mode.usesPrometheus()) {
                PrometheusConfig.Builder config = PrometheusConfig.builder()
                    .setBindHost(environment("PROMETHEUS_BIND_HOST", "127.0.0.1"))
                    .setPort(Integer.parseInt(environment("PROMETHEUS_PORT", "9464")));
                PrometheusRegistry registry = null;
                if (applicationManaged) {
                    registry = new PrometheusRegistry();
                    config.setRegistry(registry);
                }
                else {
                    TlsConfig tls = tlsConfigFromEnvironment();
                    if (tls != null) {
                        config.setTlsConfig(tls);
                    }
                }
                prometheusReader = CustomPrometheusMetricReader.create(config.build());
                providerBuilder.registerMetricReader(prometheusReader);

                if (applicationManaged) {
                    applicationServer = HTTPServer.builder()
                        .hostname(environment("PROMETHEUS_BIND_HOST", "127.0.0.1"))
                        .port(Integer.parseInt(environment("PROMETHEUS_PORT", "9464")))
                        .registry(registry)
                        .buildAndStart();
                }
            }

            meterProvider = providerBuilder.build();
            aerospikeExporter = new OpenTelemetryMetricsExporter(meterProvider);
            if (prometheusReader != null && !applicationManaged) {
                prometheusReader.startHttpServer();
            }

            OpenTelemetryMetricsExporter configuredExporter = aerospikeExporter;
            Map<String, String> labels = labels();
            cluster = new ClusterDefinition(
                    environment("AEROSPIKE_HOST", "localhost"),
                    Integer.parseInt(environment("AEROSPIKE_PORT", "3000"))
                )
                .appId(environment("AEROSPIKE_APP_ID", "sdk-metrics-example"))
                .clusterName(environment("AEROSPIKE_CLUSTER_NAME", null))
                .withSystemSettings(settings -> settings.metrics(metrics -> metrics
                    .enabled(true)
                    .exporter(MetricsExporterType.CUSTOM)
                    .addExporter(configuredExporter)
                    .labels(labels)
                    .exportInterval(Duration.ofSeconds(1))
                    .extended(extended -> extended
                        .operational(operational -> operational.enabled(true))
                        .usage(usage -> usage.enabled(true))
                    )
                ))
                .connect();

            if (prometheusReader != null) {
                int port = applicationManaged
                    ? applicationServer.getPort()
                    : prometheusReader.getHttpServerPort();
                System.out.println("Prometheus: http://127.0.0.1:" + port + "/metrics");
            }
            runWorkload(
                cluster,
                environment("AEROSPIKE_NAMESPACE", "test"),
                duration
            );
        }
        finally {
            if (cluster != null) {
                cluster.close();
            }
            if (aerospikeExporter != null) {
                aerospikeExporter.close();
            }
            if (meterProvider != null) {
                meterProvider.close();
            }
            if (applicationServer != null) {
                applicationServer.close();
            }
        }
    }

    private static void runWorkload(
            Cluster cluster,
            String namespace,
            Duration duration
    ) throws InterruptedException {
        Session session = cluster.createSession(Behavior.DEFAULT);
        DataSet dataSet = DataSet.of(namespace, "sdk_metrics_example");
        long deadline = System.nanoTime() + duration.toNanos();
        int sequence = 0;
        while (System.nanoTime() < deadline) {
            int id = sequence % 100;
            session.upsert(dataSet)
                .bins("sequence", "source")
                .id(id).values(sequence, "sdk-metrics-exporter")
                .execute();
            session.query(dataSet.id(id)).execute().getFirst();
            sequence++;
            TimeUnit.MILLISECONDS.sleep(20);
        }
    }

    private static Map<String, String> labels() {
        Map<String, String> labels = new LinkedHashMap<String, String>();
        labels.put("client_id", environment("AEROSPIKE_CLIENT_ID", "sdk-example"));
        labels.put("environment", "example");
        return labels;
    }

    private static TlsConfig tlsConfigFromEnvironment() {
        String certificate = environment("PROMETHEUS_TLS_CERT", null);
        String privateKey = environment("PROMETHEUS_TLS_KEY", null);
        if (certificate == null && privateKey == null) {
            return null;
        }
        if (certificate == null || privateKey == null) {
            throw new IllegalArgumentException(
                "PROMETHEUS_TLS_CERT and PROMETHEUS_TLS_KEY must be set together"
            );
        }
        TlsConfig.Builder builder = TlsConfig.builder()
            .setCertificatePath(Path.of(certificate))
            .setPrivateKeyPath(Path.of(privateKey));
        String clientCa = environment("PROMETHEUS_TLS_CLIENT_CA", null);
        if (clientCa != null) {
            builder
                .setClientCaPath(Path.of(clientCa))
                .setClientCertificateRequired(true);
        }
        return builder.build();
    }

    private static Duration parseDuration(String[] args) {
        if (args.length == 0) {
            return DEFAULT_DURATION;
        }
        if (args.length != 1 || !args[0].startsWith("--duration=")) {
            throw new IllegalArgumentException(
                "Expected no arguments or --duration=<positive-seconds>"
            );
        }
        long seconds = Long.parseLong(args[0].substring("--duration=".length()));
        if (seconds <= 0) {
            throw new IllegalArgumentException("duration seconds must be positive");
        }
        return Duration.ofSeconds(seconds);
    }

    private static String environment(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty() ? defaultValue : value.trim();
    }

    private enum Mode {
        OTEL,
        PROMETHEUS,
        COMBINED;

        boolean usesOtlp() {
            return this == OTEL || this == COMBINED;
        }

        boolean usesPrometheus() {
            return this == PROMETHEUS || this == COMBINED;
        }
    }
}
