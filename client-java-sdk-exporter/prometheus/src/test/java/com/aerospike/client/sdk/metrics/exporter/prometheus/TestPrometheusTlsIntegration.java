/*
 * Copyright 2012-2026 Aerospike, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.aerospike.client.sdk.metrics.exporter.prometheus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Duration;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.opentelemetry.sdk.metrics.SdkMeterProvider;

@Tag("integration")
class TestPrometheusTlsIntegration {
    @TempDir
    static Path temporaryDirectory;

    private static OpenSslCertificates.Material material;

    @BeforeAll
    static void generateCertificates() throws Exception {
        assumeTrue(
            OpenSslCertificates.isAvailable(),
            "OpenSSL is required for Prometheus TLS integration tests"
        );
        material = OpenSslCertificates.generate(temporaryDirectory);
    }

    @Test
    void servesTlsAndRequiresValidClientCertificateForMtls()
            throws Exception {
        try (RunningServer tls = startServer(false)) {
            tls.provider.get("tls-test")
                .counterBuilder("secure.requests")
                .build()
                .add(2);
            HttpResponse<String> response =
                request(tls.endpoint(), sslContext(false));
            assertEquals(200, response.statusCode());
            assertTrue(response.body().contains("secure_requests_total"));
        }
        try (RunningServer mtls = startServer(true)) {
            assertThrows(
                IOException.class,
                () -> request(mtls.endpoint(), sslContext(false))
            );
            assertEquals(
                200,
                request(mtls.endpoint(), sslContext(true)).statusCode()
            );
        }
    }

    @Test
    void rejectsBadTlsMaterialBeforeBinding() throws Exception {
        IllegalArgumentException mismatch = assertStartRejected(
            material.serverCertificate,
            material.mismatchedServerKey,
            null
        );
        assertTrue(mismatch.getMessage().contains("does not match"));

        Path invalidCertificate =
            Files.writeString(
                temporaryDirectory.resolve("invalid-certificate.pem"),
                "not a certificate"
            );
        Path invalidKey = Files.writeString(
            temporaryDirectory.resolve("invalid-private.key"),
            "not a private key"
        );
        assertStartRejected(
            invalidCertificate,
            material.serverKey,
            null
        );
        assertStartRejected(
            material.serverCertificate,
            invalidKey,
            null
        );
        IllegalArgumentException invalidCa = assertStartRejected(
            material.serverCertificate,
            material.serverKey,
            material.serverCertificate
        );
        assertTrue(invalidCa.getMessage().contains("non-CA"));
    }

    private static RunningServer startServer(boolean mtls)
            throws Exception {
        TlsConfig.Builder tls = TlsConfig.builder()
            .setCertificatePath(material.serverCertificate)
            .setPrivateKeyPath(material.serverKey);
        if (mtls) {
            tls.setClientCaPath(material.caCertificate)
                .setClientCertificateRequired(true);
        }
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create(
                PrometheusConfig.builder()
                    .setPort(0)
                    .setTlsConfig(tls.build())
                    .build()
            );
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        try {
            reader.startHttpServer();
            return new RunningServer(reader, provider);
        }
        catch (Exception e) {
            provider.close();
            throw e;
        }
    }

    private static IllegalArgumentException assertStartRejected(
            Path certificate,
            Path key,
            Path clientCa
    ) {
        TlsConfig.Builder tls = TlsConfig.builder()
            .setCertificatePath(certificate)
            .setPrivateKeyPath(key);
        if (clientCa != null) {
            tls.setClientCaPath(clientCa);
        }
        CustomPrometheusMetricReader reader =
            CustomPrometheusMetricReader.create(
                PrometheusConfig.builder()
                    .setPort(0)
                    .setTlsConfig(tls.build())
                    .build()
            );
        SdkMeterProvider provider = SdkMeterProvider.builder()
            .registerMetricReader(reader)
            .build();
        try {
            return assertThrows(
                IllegalArgumentException.class,
                reader::startHttpServer
            );
        }
        finally {
            provider.close();
        }
    }

    private static HttpResponse<String> request(
            String endpoint,
            SSLContext context
    ) throws IOException, InterruptedException {
        return HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .sslContext(context)
            .build()
            .send(
                HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            );
    }

    private static SSLContext sslContext(boolean withClientCertificate)
            throws Exception {
        KeyStore trustStore = KeyStore.getInstance(
            KeyStore.getDefaultType()
        );
        trustStore.load(null);
        try (InputStream input =
                Files.newInputStream(material.caCertificate)) {
            Certificate ca = CertificateFactory
                .getInstance("X.509")
                .generateCertificate(input);
            trustStore.setCertificateEntry("test-ca", ca);
        }
        TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(
            TrustManagerFactory.getDefaultAlgorithm()
        );
        trustManagers.init(trustStore);

        KeyManager[] keyManagers = null;
        if (withClientCertificate) {
            KeyStore clientStore = KeyStore.getInstance("PKCS12");
            try (InputStream input =
                    Files.newInputStream(material.clientStore)) {
                clientStore.load(
                    input,
                    OpenSslCertificates.STORE_PASSWORD
                );
            }
            KeyManagerFactory factory = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm()
            );
            factory.init(
                clientStore,
                OpenSslCertificates.STORE_PASSWORD
            );
            keyManagers = factory.getKeyManagers();
        }
        SSLContext result = SSLContext.getInstance("TLS");
        result.init(keyManagers, trustManagers.getTrustManagers(), null);
        return result;
    }

    private static final class RunningServer implements AutoCloseable {
        private final CustomPrometheusMetricReader reader;
        private final SdkMeterProvider provider;

        private RunningServer(
                CustomPrometheusMetricReader reader,
                SdkMeterProvider provider
        ) {
            this.reader = reader;
            this.provider = provider;
        }

        private String endpoint() {
            return "https://localhost:"
                + reader.getHttpServerPort()
                + "/metrics";
        }

        @Override
        public void close() {
            provider.close();
        }
    }
}
