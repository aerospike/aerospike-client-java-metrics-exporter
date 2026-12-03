/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.otel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.aerospike.client.sdk.metrics.IMetricsExporter;
import com.aerospike.client.sdk.metrics.MetricsSnapshot;
import com.aerospike.client.sdk.metrics.exporter.common.ClientSnapshotRegistry;
import com.aerospike.client.sdk.metrics.exporter.common.MetricCatalog;
import com.aerospike.client.sdk.metrics.exporter.common.MetricDescriptor;
import com.aerospike.client.sdk.metrics.exporter.common.MetricRecorder;
import com.aerospike.client.sdk.metrics.exporter.common.SnapshotMetricMapper;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.metrics.ObservableDoubleMeasurement;
import io.opentelemetry.api.metrics.ObservableLongMeasurement;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;

/**
 * SDK metrics adapter for an application-owned OpenTelemetry meter provider.
 */
public final class OpenTelemetryMetricsExporter implements IMetricsExporter, AutoCloseable {
    private static final String METER_NAME = "aerospike-client-sdk";

    private final ClientSnapshotRegistry snapshots;
    private final InstrumentSet instruments;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object lifecycleLock = new Object();

    public OpenTelemetryMetricsExporter(SdkMeterProvider meterProvider) {
        this(meterProvider, new ClientSnapshotRegistry(), new SnapshotMetricMapper());
    }

    OpenTelemetryMetricsExporter(
            SdkMeterProvider meterProvider,
            ClientSnapshotRegistry snapshots,
            SnapshotMetricMapper mapper
    ) {
        if (meterProvider == null) {
            throw new IllegalArgumentException("meterProvider must not be null");
        }
        if (snapshots == null) {
            throw new IllegalArgumentException("snapshots must not be null");
        }
        if (mapper == null) {
            throw new IllegalArgumentException("mapper must not be null");
        }
        this.snapshots = snapshots;
        this.instruments = new InstrumentSet(
            meterProvider.get(METER_NAME), snapshots, mapper
        );
    }

    @Override
    public void export(MetricsSnapshot snapshot) {
        synchronized (lifecycleLock) {
            if (closed.get()) {
                throw new IllegalStateException("OpenTelemetryMetricsExporter is closed");
            }
            snapshots.update(snapshot);
        }
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            instruments.close();
            snapshots.clear();
        }
    }

    ClientSnapshotRegistry snapshotRegistry() {
        return snapshots;
    }

    int instrumentCount() {
        return instruments.size();
    }

    private static final class InstrumentSet implements AutoCloseable {
        private static final Logger LOGGER =
            Logger.getLogger(InstrumentSet.class.getName());

        private final List<AutoCloseable> handles = new ArrayList<>();
        private final AtomicBoolean closed = new AtomicBoolean();

        InstrumentSet(
                Meter meter,
                ClientSnapshotRegistry snapshots,
                SnapshotMetricMapper mapper
        ) {
            try {
                for (MetricDescriptor descriptor : MetricCatalog.all()) {
                    handles.add(register(meter, descriptor, snapshots, mapper));
                }
            }
            catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }

        int size() {
            return handles.size();
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            for (AutoCloseable handle : handles) {
                try {
                    handle.close();
                }
                catch (Exception failure) {
                    LOGGER.log(Level.WARNING, "Unable to close OTel instrument", failure);
                }
            }
        }

        private static AutoCloseable register(
                Meter meter,
                MetricDescriptor descriptor,
                ClientSnapshotRegistry snapshots,
                SnapshotMetricMapper mapper
        ) {
            if (descriptor.valueType() == MetricDescriptor.ValueType.DOUBLE) {
                return meter.gaugeBuilder(descriptor.name())
                    .setDescription(descriptor.description())
                    .setUnit(descriptor.unit())
                    .buildWithCallback(measurement -> mapper.record(
                        descriptor, snapshots, new Recorder(descriptor, measurement)
                    ));
            }
            if (descriptor.type() == MetricDescriptor.Type.GAUGE) {
                return meter.gaugeBuilder(descriptor.name())
                    .ofLongs()
                    .setDescription(descriptor.description())
                    .setUnit(descriptor.unit())
                    .buildWithCallback(measurement -> mapper.record(
                        descriptor, snapshots, new Recorder(descriptor, measurement)
                    ));
            }
            return meter.counterBuilder(descriptor.name())
                .setDescription(descriptor.description())
                .setUnit(descriptor.unit())
                .buildWithCallback(measurement -> mapper.record(
                    descriptor, snapshots, new Recorder(descriptor, measurement)
                ));
        }
    }

    private static final class Recorder implements MetricRecorder {
        private final MetricDescriptor expected;
        private final ObservableLongMeasurement longMeasurement;
        private final ObservableDoubleMeasurement doubleMeasurement;

        Recorder(MetricDescriptor expected, ObservableLongMeasurement measurement) {
            this.expected = expected;
            this.longMeasurement = measurement;
            this.doubleMeasurement = null;
        }

        Recorder(MetricDescriptor expected, ObservableDoubleMeasurement measurement) {
            this.expected = expected;
            this.longMeasurement = null;
            this.doubleMeasurement = measurement;
        }

        @Override
        public void recordLong(
                MetricDescriptor descriptor,
                long value,
                Map<String, String> attributes
        ) {
            requireExpected(descriptor);
            if (longMeasurement == null) {
                throw new IllegalStateException("No long measurement for " + descriptor.name());
            }
            longMeasurement.record(value, attributes(attributes));
        }

        @Override
        public void recordDouble(
                MetricDescriptor descriptor,
                double value,
                Map<String, String> attributes
        ) {
            requireExpected(descriptor);
            if (doubleMeasurement == null) {
                throw new IllegalStateException("No double measurement for " + descriptor.name());
            }
            doubleMeasurement.record(value, attributes(attributes));
        }

        private void requireExpected(MetricDescriptor descriptor) {
            if (descriptor != expected) {
                throw new IllegalStateException(
                    "Callback for " + expected.name() + " recorded " + descriptor.name()
                );
            }
        }

        private static Attributes attributes(Map<String, String> values) {
            AttributesBuilder builder = Attributes.builder();
            values.forEach(builder::put);
            return builder.build();
        }
    }
}
