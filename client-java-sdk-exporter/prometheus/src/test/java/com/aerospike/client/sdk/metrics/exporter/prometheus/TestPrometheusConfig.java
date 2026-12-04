/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.prometheus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TestPrometheusConfig {
    @TempDir
    Path temporaryDirectory;

    @Test
    void suppliesSafeDefaultsAndRejectsInvalidListeners() {
        PrometheusConfig config = PrometheusConfig.defaults();
        assertEquals("127.0.0.1", config.getBindHost());
        assertEquals(9464, config.getPort());
        assertEquals("/metrics", PrometheusConfig.DEFAULT_PATH);
        assertThrows(
            IllegalArgumentException.class,
            () -> PrometheusConfig.builder().setBindHost(" ").build()
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> PrometheusConfig.builder().setPort(-1).build()
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> PrometheusConfig.builder().setPort(65_536).build()
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> PrometheusConfig.builder().setMetricPrefix(null).build()
        );
    }

    @Test
    void validatesTlsFilesClientAuthenticationAndVersions()
            throws Exception {
        assertThrows(
            IllegalArgumentException.class,
            () -> TlsConfig.builder()
                .setCertificatePath(
                    temporaryDirectory.resolve("missing.crt")
                )
                .setPrivateKeyPath(temporaryDirectory.resolve("missing.key"))
                .build()
        );
        Path certificate = Files.writeString(
            temporaryDirectory.resolve("server.crt"),
            "test"
        );
        Path key = Files.writeString(
            temporaryDirectory.resolve("server.key"),
            "test"
        );
        IllegalArgumentException mtlsFailure = assertThrows(
            IllegalArgumentException.class,
            () -> TlsConfig.builder()
                .setCertificatePath(certificate)
                .setPrivateKeyPath(key)
                .setClientCertificateRequired(true)
                .build()
        );
        assertTrue(mtlsFailure.getMessage().contains("client CA"));
        assertThrows(
            IllegalArgumentException.class,
            () -> TlsConfig.builder()
                .setCertificatePath(certificate)
                .setPrivateKeyPath(key)
                .setMinimumVersion("SSLv3")
                .build()
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> TlsConfig.builder()
                .setCertificatePath(certificate)
                .setPrivateKeyPath(key)
                .setMinimumVersion("TLSv1.3")
                .setMaximumVersion("TLSv1.2")
                .build()
        );
    }
}
