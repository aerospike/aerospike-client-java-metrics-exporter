/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.prometheus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.prometheus.metrics.exporter.httpserver.HTTPServer;
import io.prometheus.metrics.model.registry.PrometheusRegistry;

@Tag("integration")
class TestPrometheusHttpServerIntegration {
    @Test
    void constructionNeverBindsAndExplicitStartServesRealScrapes()
            throws Exception {
        int reservedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            reservedPort = socket.getLocalPort();
        }
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create(
                PrometheusConfig.builder().setPort(reservedPort).build()
            );
        assertFalse(reader.isHttpServerRunning());
        try (ServerSocket proof = new ServerSocket()) {
            proof.bind(new InetSocketAddress("127.0.0.1", reservedPort));
        }

        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        try {
            provider.get("http-test")
                .counterBuilder("requests")
                .build()
                .add(4);
            reader.startHttpServer();
            String endpoint = "http://127.0.0.1:"
                + reader.getHttpServerPort()
                + "/metrics";
            HttpResponse<String> response = request(endpoint);
            assertEquals(200, response.statusCode());
            assertTrue(response.body().contains("requests_total"));
            assertTrue(response.body().contains(
                "requests_total{otel_scope_name=\"http-test\"} 4.0"
            ));
            assertThrows(
                IllegalStateException.class,
                reader::startHttpServer
            );
        }
        finally {
            provider.close();
        }
        assertFalse(reader.isHttpServerRunning());
    }

    @Test
    void reportsPortConflictsAndCleansUpPartialStartup()
            throws Exception {
        try (ServerSocket occupied = new ServerSocket()) {
            occupied.bind(new InetSocketAddress("127.0.0.1", 0));
            int port = occupied.getLocalPort();
            CustomPrometheusMetricReader reader =
                CustomPrometheusMetricReader.create(
                    PrometheusConfig.builder().setPort(port).build()
                );
            SdkMeterProvider provider = SdkMeterProvider.builder()
                .registerMetricReader(reader)
                .build();
            try {
                IOException failure = assertThrows(
                    IOException.class,
                    reader::startHttpServer
                );
                assertTrue(failure.getMessage().contains(
                    "127.0.0.1:" + port
                ));
                assertFalse(reader.isHttpServerRunning());
            }
            finally {
                provider.close();
            }
            assertEquals(0, reader.getRegistry().scrape().size());
        }
    }

    @Test
    void callerOwnedServerRemainsAliveButCollectorIsUnregistered()
            throws Exception {
        PrometheusRegistry registry = new PrometheusRegistry();
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create(
                PrometheusConfig.builder().setRegistry(registry).build()
            );
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        HTTPServer server = HTTPServer.builder()
            .hostname("127.0.0.1")
            .port(0)
            .registry(registry)
            .buildAndStart();
        try {
            provider.get("caller-owned")
                .counterBuilder("alive")
                .build()
                .add(1);
            String endpoint = "http://127.0.0.1:"
                + server.getPort()
                + "/metrics";
            assertTrue(request(endpoint).body().contains("alive"));
            provider.close();
            HttpResponse<String> afterClose = request(endpoint);
            assertEquals(200, afterClose.statusCode());
            assertFalse(afterClose.body().contains("alive"));
        }
        finally {
            provider.close();
            server.close();
        }
    }

    @Test
    void exporterOwnedServerStopsOnProviderShutdown() throws Exception {
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create(
                PrometheusConfig.builder().setPort(0).build()
            );
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        reader.startHttpServer();
        String endpoint = "http://127.0.0.1:"
            + reader.getHttpServerPort()
            + "/metrics";
        assertEquals(200, request(endpoint).statusCode());
        provider.close();
        assertThrows(IOException.class, () -> request(endpoint));
    }

    private static HttpResponse<String> request(String endpoint)
            throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();
        return client.send(
            HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString()
        );
    }
}
