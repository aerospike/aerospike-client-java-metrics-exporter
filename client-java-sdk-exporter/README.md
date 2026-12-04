# Java SDK metrics exporter

This family consumes internal snapshot
`com.aerospike:aerospike-client-sdk:1.0.0-SNAPSHOT_341d49813b61278ebb97480a095ccd30e791bb21`.
Replace it with the first official SDK release containing the metrics API.

Publishable artifacts:

- `com.aerospike:aerospike-client-sdk-metrics-common`
- `com.aerospike:aerospike-client-sdk-metrics-otel`
- `com.aerospike:aerospike-client-sdk-metrics-prometheus`

Applications normally declare only the OTel or Prometheus artifact. The common
artifact is transitive. The application supplies and owns `SdkMeterProvider`.

The adapter is registered through the SDK's real CUSTOM exporter path:

```java
SdkMeterProvider provider = SdkMeterProvider.builder()
    .registerMetricReader(prometheusReader)
    .build();

OpenTelemetryMetricsExporter exporter =
    new OpenTelemetryMetricsExporter(provider);

Cluster cluster = new ClusterDefinition("localhost", 3000)
    .withSystemSettings(settings -> settings.metrics(metrics -> metrics
        .enabled(true)
        .exporter(MetricsExporterType.CUSTOM)
        .addExporter(exporter)
        .labels(Map.of("client_id", "orders-sdk"))
        .extended(extended -> extended
            .operational(operational -> operational.enabled(true))
            .usage(usage -> usage.enabled(true)))))
    .connect();
```

`client_id` must be a non-blank stable label and must uniquely identify each
SDK client retained by one adapter.

## SDK semantics

The SDK has one combined connection pool per node. Deferred APIs run on Java 21
virtual threads and share those pools. The exporter therefore emits no
`conn_type`, async-pool, event-loop, or legacy delay-queue series.

Unsupported metrics are omitted rather than represented as zero. Operational
and usage fields are emitted only when their snapshot tier is enabled.

The snapshot is valid only during `export()`. The exporter deep-copies labels,
node/departed-node arrays, namespace arrays, latency lists and buckets, usage
data, and scalar values before returning.

The contract currently includes `usage.transaction`, but the authoritative v1
export-name table does not approve a public name for it. It is intentionally
not exported yet. The snapshot's `totalNodes` field is retained for contract
completeness but is also not exported because the authoritative table currently
has no public active-node-count name.

## Build and examples

```bash
mvn -f client-java-sdk-exporter/pom.xml verify
mvn -f client-java-sdk-exporter/pom.xml -Pintegration-tests verify
```

See `examples/README.md` for OTel-only, Prometheus-only, combined,
exporter-managed, application-managed, TLS, and mTLS invocation patterns.

The current latency representation is cumulative bucket counters rather than a
native Prometheus histogram family, so `histogram_quantile()` is not supported.
