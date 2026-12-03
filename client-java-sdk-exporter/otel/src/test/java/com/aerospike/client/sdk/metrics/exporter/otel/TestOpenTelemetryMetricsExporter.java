/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.otel;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.MetricData;

class TestOpenTelemetryMetricsExporter {
    @Test
    void requiresApplicationProviderAndOnlyUpdatesDuringExport() {
        assertThrows(IllegalArgumentException.class, () -> new OpenTelemetryMetricsExporter(null));

        TestMetricReader reader = new TestMetricReader();
        SdkMeterProvider provider = provider(reader);
        OpenTelemetryMetricsExporter exporter = new OpenTelemetryMetricsExporter(provider);
        try {
            assertEquals(37, exporter.instrumentCount());
            assertEquals(0, exporter.snapshotRegistry().size());
            assertTrue(reader.collect().isEmpty());
            exporter.export(TestSdkSnapshots.snapshot("one", 1, 11));
            assertEquals(1, exporter.snapshotRegistry().size());
        }
        finally {
            exporter.close();
            provider.close();
        }
    }

    @Test
    void exportsMultipleClientsThroughOwnedProvider() {
        TestMetricReader reader = new TestMetricReader();
        SdkMeterProvider provider = provider(reader);
        OpenTelemetryMetricsExporter exporter = new OpenTelemetryMetricsExporter(provider);
        try {
            provider.get("application").counterBuilder("application.jobs").build().add(7);
            exporter.export(TestSdkSnapshots.snapshot("one", 1, 11));
            exporter.export(TestSdkSnapshots.snapshot("two", 2, 22));

            Collection<MetricData> metrics = reader.collect();
            Map<String, Long> commands = metric(
                metrics, "aerospike.client.command_count"
            ).getLongSumData().getPoints().stream().collect(Collectors.toMap(
                point -> point.getAttributes().get(AttributeKey.stringKey("client_id")),
                point -> point.getValue()
            ));
            assertEquals(Map.of("one", 11L, "two", 22L), commands);
            assertTrue(metrics.stream().anyMatch(metric -> "application.jobs".equals(metric.getName())));
        }
        finally {
            exporter.close();
            provider.close();
        }
    }

    @Test
    void keepsApplicationProvidersIsolated() {
        TestMetricReader firstReader = new TestMetricReader();
        TestMetricReader secondReader = new TestMetricReader();
        SdkMeterProvider firstProvider = provider(firstReader);
        SdkMeterProvider secondProvider = provider(secondReader);
        OpenTelemetryMetricsExporter first =
            new OpenTelemetryMetricsExporter(firstProvider);
        OpenTelemetryMetricsExporter second =
            new OpenTelemetryMetricsExporter(secondProvider);
        try {
            first.export(TestSdkSnapshots.snapshot("first", 1, 11));
            second.export(TestSdkSnapshots.snapshot("second", 1, 22));

            assertEquals(
                "first",
                metric(firstReader.collect(), "aerospike.client.command_count")
                    .getLongSumData().getPoints().iterator().next()
                    .getAttributes().get(AttributeKey.stringKey("client_id"))
            );
            assertEquals(
                "second",
                metric(secondReader.collect(), "aerospike.client.command_count")
                    .getLongSumData().getPoints().iterator().next()
                    .getAttributes().get(AttributeKey.stringKey("client_id"))
            );
        }
        finally {
            first.close();
            second.close();
            firstProvider.close();
            secondProvider.close();
        }
    }

    @Test
    void supportsConcurrentExportAndThreadSafeShutdown() throws Exception {
        TestMetricReader reader = new TestMetricReader();
        SdkMeterProvider provider = provider(reader);
        OpenTelemetryMetricsExporter exporter = new OpenTelemetryMetricsExporter(provider);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<java.util.concurrent.Future<?>> tasks = new ArrayList<>();
        try {
            for (int index = 0; index < 24; index++) {
                String id = "client-" + index;
                tasks.add(executor.submit(() -> {
                    start.await();
                    exporter.export(TestSdkSnapshots.snapshot(id, 1, 1));
                    return null;
                }));
            }
            start.countDown();
            for (java.util.concurrent.Future<?> task : tasks) {
                task.get(10, TimeUnit.SECONDS);
            }
            assertEquals(24, exporter.snapshotRegistry().size());

            List<java.util.concurrent.Future<?>> closes = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                closes.add(executor.submit(exporter::close));
            }
            for (java.util.concurrent.Future<?> close : closes) {
                close.get(10, TimeUnit.SECONDS);
            }
            assertEquals(0, exporter.snapshotRegistry().size());
            assertEquals(0, reader.shutdownCount());
            assertThrows(
                IllegalStateException.class,
                () -> exporter.export(TestSdkSnapshots.snapshot("late", 1, 1))
            );
            assertDoesNotThrow(provider::forceFlush);
        }
        finally {
            executor.shutdownNow();
            exporter.close();
            provider.close();
        }
        assertEquals(1, reader.shutdownCount());
    }

    private static SdkMeterProvider provider(TestMetricReader reader) {
        return SdkMeterProvider.builder().registerMetricReader(reader).build();
    }

    private static MetricData metric(Collection<MetricData> metrics, String name) {
        return metrics.stream()
            .filter(metric -> name.equals(metric.getName()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Missing metric " + name));
    }
}
