/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.prometheus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.sdk.metrics.InstrumentType;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.AggregationTemporality;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.metrics.export.CollectionRegistration;
import io.opentelemetry.sdk.resources.Resource;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import io.prometheus.metrics.model.snapshots.CounterSnapshot;
import io.prometheus.metrics.model.snapshots.GaugeSnapshot;
import io.prometheus.metrics.model.snapshots.HistogramSnapshot;
import io.prometheus.metrics.model.snapshots.InfoSnapshot;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import io.prometheus.metrics.model.snapshots.MetricSnapshots;

class TestCustomPrometheusMetricReader {
    @Test
    void convertsStableMetricDataAndAppliesAllOptions() {
        PrometheusConfig config = PrometheusConfig.builder()
            .setMetricPrefix("sdk-prefix")
            .setResourceAttributeFilter(name -> name.equals("service.name"))
            .build();
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create(config);
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .setResource(Resource.create(Attributes.builder()
                .put("service.name", "orders")
                .put("ignored", "value")
                .build()))
            .registerMetricReader(reader)
            .build();
        try {
            Meter meter = provider.meterBuilder("scope.name")
                .setInstrumentationVersion("1.2.3")
                .build();
            Attributes attributes = Attributes.builder()
                .put("label-with.dots", "value")
                .build();
            meter.counterBuilder("request.count")
                .build()
                .add(7, attributes);
            meter.upDownCounterBuilder("queue.depth")
                .build()
                .add(-2, attributes);
            meter.gaugeBuilder("temperature")
                .setUnit("Cel")
                .buildWithCallback(value -> value.record(21.5, attributes));
            meter.histogramBuilder("request.duration")
                .setUnit("ms")
                .build()
                .record(12.5, attributes);

            MetricSnapshots snapshots = reader.getRegistry().scrape();
            CounterSnapshot counter = assertInstanceOf(
                CounterSnapshot.class,
                find(snapshots, "sdk_prefix_request_count")
            );
            assertEquals(
                "value",
                counter.getDataPoints().get(0)
                    .getLabels()
                    .get("label_with_dots")
            );
            assertEquals(
                "orders",
                counter.getDataPoints().get(0)
                    .getLabels()
                    .get("service_name")
            );
            assertEquals(
                "scope.name",
                counter.getDataPoints().get(0)
                    .getLabels()
                    .get("otel_scope_name")
            );
            assertInstanceOf(
                GaugeSnapshot.class,
                find(snapshots, "sdk_prefix_queue_depth")
            );
            assertInstanceOf(
                GaugeSnapshot.class,
                find(snapshots, "sdk_prefix_temperature_celsius")
            );
            assertInstanceOf(
                HistogramSnapshot.class,
                find(snapshots, "sdk_prefix_request_duration_milliseconds")
            );
            assertInstanceOf(InfoSnapshot.class, find(snapshots, "target"));
        }
        finally {
            provider.close();
        }
    }

    @Test
    void supportsPrivateAndCallerOwnedRegistriesAndUnregistersOnClose() {
        CustomPrometheusMetricReader privateReader =
            CustomPrometheusMetricReader.create();
        PrometheusRegistry supplied = new PrometheusRegistry();
        CustomPrometheusMetricReader suppliedReader =
            CustomPrometheusMetricReader.create(
                PrometheusConfig.builder()
                    .setRegistry(supplied)
                    .setTargetInfoEnabled(false)
                    .setScopeInformationEnabled(false)
                    .build()
            );
        assertNotSame(
            PrometheusRegistry.defaultRegistry,
            privateReader.getRegistry()
        );
        assertSame(supplied, suppliedReader.getRegistry());
        privateReader.shutdown();
        suppliedReader.shutdown();
        assertEquals(0, supplied.scrape().size());
    }

    @Test
    void requestsCumulativeTemporalityAndHasIdempotentLifecycle() {
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create();
        for (InstrumentType type : InstrumentType.values()) {
            assertEquals(
                AggregationTemporality.CUMULATIVE,
                reader.getAggregationTemporality(type)
            );
        }
        assertThrows(IllegalStateException.class, reader::startHttpServer);
        reader.register(CollectionRegistration.noop());
        assertThrows(
            IllegalStateException.class,
            () -> reader.register(CollectionRegistration.noop())
        );
        assertTrue(reader.shutdown().join(5, TimeUnit.SECONDS).isSuccess());
        assertTrue(reader.shutdown().join(5, TimeUnit.SECONDS).isSuccess());
        assertFalse(reader.forceFlush().isSuccess());
        assertEquals(0, reader.getRegistry().scrape().size());
    }

    @Test
    void rejectsLabelsThatCollideAfterSanitization() {
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create();
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        try {
            provider.get("collision")
                .counterBuilder("colliding.labels")
                .build()
                .add(1, Attributes.builder()
                    .put("label.dot", "first")
                    .put("label-dot", "second")
                    .build());
            IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> reader.getRegistry().scrape()
            );
            assertTrue(failure.getMessage().contains(
                "both normalize to Prometheus label label_dot"
            ));
        }
        finally {
            provider.close();
        }
    }

    @Test
    void serializesConcurrentScrapesWithoutBlockingShutdown()
            throws Exception {
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximumActive = new AtomicInteger();
        reader.register(new CollectionRegistration() {
            @Override
            public Collection<MetricData> collectAllMetrics() {
                int now = active.incrementAndGet();
                maximumActive.accumulateAndGet(now, Math::max);
                entered.countDown();
                await(release);
                active.decrementAndGet();
                return Collections.emptyList();
            }
        });
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            Future<?> first =
                executor.submit(() -> reader.getRegistry().scrape());
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Future<?> second = executor.submit(() -> {
                reader.collect();
            });
            Future<?> shutdown = executor.submit(() -> {
                reader.shutdown();
            });
            shutdown.get(5, TimeUnit.SECONDS);
            assertFalse(first.isDone());
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            assertEquals(1, maximumActive.get());
        }
        finally {
            release.countDown();
            executor.shutdownNow();
            reader.shutdown();
        }
    }

    private static MetricSnapshot find(
            MetricSnapshots snapshots,
            String name
    ) {
        return snapshots.stream()
            .filter(snapshot ->
                name.equals(snapshot.getMetadata().getName()))
            .findFirst()
            .orElseThrow(() ->
                new AssertionError("metric not found: " + name)
            );
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
