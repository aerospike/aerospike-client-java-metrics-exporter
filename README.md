# Aerospike Java client metrics exporters

This monorepo contains independent OpenTelemetry and Prometheus exporter
families for two different Aerospike Java clients. It does not add telemetry
dependencies to either client and is not the server-side
[Aerospike Prometheus Exporter](https://github.com/aerospike/aerospike-prometheus-exporter).

## Client families

| Directory                  | Client contract                 | Java | Publishable artifacts                                                                                                       |
| -------------------------- | ------------------------------- | ---- | --------------------------------------------------------------------------------------------------------------------------- |
| `client-java-exporter`     | Legacy `aerospike-client-jdk21` | 21   | `aerospike-client-jdk21-metrics-common`, `aerospike-client-jdk21-metrics-otel`, `aerospike-client-jdk21-metrics-prometheus` |
| `client-java-sdk-exporter` | `aerospike-client-sdk`          | 21   | `aerospike-client-sdk-metrics-common`, `aerospike-client-sdk-metrics-otel`, `aerospike-client-sdk-metrics-prometheus`       |

Each directory is a separate Maven family with its own parent POM, dependency
management, `VERSION` file, release version, compatibility matrix, and release
bundle. The root POM only aggregates both families and must not be published.

The two `common` modules are deliberately independent. The legacy and SDK
snapshot contracts differ, so there is no shared production DTO, registry, or
mapper between them. Common behavior is enforced by tests.

## Which dependency should an application use?

An OTel application declares the OTel artifact matching its client:

```xml
<!-- Legacy JDK 21 client -->
<dependency>
  <groupId>com.aerospike</groupId>
  <artifactId>aerospike-client-jdk21-metrics-otel</artifactId>
  <version>0.0.1-SNAPSHOT</version>
</dependency>

<!-- Java SDK: use this instead for aerospike-client-sdk -->
<dependency>
  <groupId>com.aerospike</groupId>
  <artifactId>aerospike-client-sdk-metrics-otel</artifactId>
  <version>0.0.1-SNAPSHOT</version>
</dependency>
```

A Prometheus application declares only the matching Prometheus artifact:

```xml
<dependency>
  <groupId>com.aerospike</groupId>
  <artifactId>aerospike-client-sdk-metrics-prometheus</artifactId>
  <version>0.0.1-SNAPSHOT</version>
</dependency>
```

Replace `sdk` with `jdk21` for the legacy client. The Prometheus artifact pulls
its family's OTel and common artifacts transitively. Applications normally do
not declare a `common` artifact directly.

OTel API and metrics SDK dependencies are `provided`. The application owns the
`SdkMeterProvider`, OTLP readers/exporters, Prometheus readers, registries, and
HTTP server lifecycle. The adapter never installs a global provider and never
closes an application-owned provider.

Stable Prometheus client_java dependencies exist only in the Prometheus
artifacts. The official OTel Prometheus alpha exporter is a test-scope
compatibility oracle; it is not referenced by production code or delivered to
customers.

## OpenTelemetry and Prometheus ownership

`export(snapshot)` synchronously deep-copies the client-owned snapshot and then
returns. OTel collection, Prometheus scraping, and network I/O use the retained
exporter-owned data and do not block the client export callback.

Prometheus supports two explicit modes:

- Exporter-managed: construct a reader and call `startHttpServer()`. Construction
  never binds a port. The default endpoint is
  `http://127.0.0.1:9464/metrics`.
- Application-managed: supply a `PrometheusRegistry` and start the HTTP server
  yourself. Reader shutdown unregisters its collector but does not stop that
  server.

The default registry is private; the global registry is never selected
implicitly. Exporter-managed endpoints support TLS and mTLS with
application-supplied certificate files.

OTLP and Prometheus readers can be registered on one application-owned
provider:

```java
SdkMeterProvider provider = SdkMeterProvider.builder()
    .registerMetricReader(periodicOtlpReader)
    .registerMetricReader(prometheusReader)
    .build();
```

## SDK-specific behavior

The Java SDK has one combined connection pool snapshot per node. Its deferred
APIs use Java 21 virtual threads and the same socket pools; there is no legacy
async event-loop connection stack. Therefore SDK metrics:

- do not carry `conn_type`;
- do not emit async-pool metrics;
- do not emit event-loop process or queue metrics;
- do not emit the legacy delay-queue metric;
- omit unsupported instruments instead of exporting zero.

The SDK exporter preserves the validation and node connection-failure splits,
client/server timeout splits, record-too-big and device-overload counters,
active and departed nodes, usage counters, and cluster/namespace/connection
latency scopes provided by the SDK contract.

The SDK contract currently contains a `transaction` usage field, but the
authoritative v1 `aerospike_client_*` table does not assign it a public export
name. It remains unexported until that table promotes a name. The same table
currently lacks a public name for the SDK snapshot's active-node total, so that
field is retained but not emitted rather than being assigned an invented name.

## Latency limitation

The adapters retain latency bucket counts plus sum, count, minimum, and maximum.
The current generic OTel-to-Prometheus reader exposes the existing cumulative
bucket-counter series. It does not expose a native Prometheus histogram family
with `_bucket`, `_sum`, and `_count`; consequently `histogram_quantile()` is not
supported for these Aerospike latency series yet.

## Build

All commands require Java 21.

```bash
# Legacy family only
mvn -f client-java-exporter/pom.xml verify

# SDK family only
mvn -f client-java-sdk-exporter/pom.xml verify

# Both independent families
mvn verify
```

Integration tests are opt-in:

```bash
mvn -f client-java-exporter/pom.xml -Pintegration-tests verify
mvn -f client-java-sdk-exporter/pom.xml -Pintegration-tests verify
```

Tests that use a live cluster read `AEROSPIKE_HOST`, `AEROSPIKE_PORT`,
`AEROSPIKE_NAMESPACE`, and authentication/TLS environment settings. HTTP,
registry, converter, and TLS/mTLS integration tests are independent of a live
Aerospike cluster.

Each family documents its example commands under its `examples` directory.

## Version and release lines

The JDK 21 legacy and Java SDK families are released independently. A change to
one family does not require releasing the other. Release automation must select
the family POM and `VERSION` file, build only that reactor, and publish only
that family's three production artifacts.

Approved JFrog build and release-bundle names are:

- JDK 21: `aerospike-client-jdk21-telemetry-exporter`
- Java SDK: `aerospike-client-java-sdk-telemetry-exporter`
- JDK 8: `aerospike-client-jdk8-telemetry-exporter`

Pushes to `stage` publish a changed family with a resolvable client dependency
as an immutable `<base>-SNAPSHOT_<full-commit-SHA>`, create its internal
release bundle, and promote it to JFrog DEV only. The SDK qualifies now; JDK 21
remains explicitly blocked while its required client commit is source-only.
Pull requests, feature branches, `main`, and `master` do not publish snapshots.

JDK 8 is a separate release line maintained on `OM-386` / `stage-jdk8`. Its
future artifact IDs are:

- `aerospike-client-jdk8-metrics-common`
- `aerospike-client-jdk8-metrics-otel`
- `aerospike-client-jdk8-metrics-prometheus`

JDK 8 restructuring, CI/CD, and shared-workflow changes remain a reviewed
follow-up on `OM-386` / `stage-jdk8`; this branch does not publish that family.
Performance tests belong in `aerospike-client-telemetry-perf`.

## Compatibility source

The JDK 21 family is tested against source-only client commit
`d1105aaed81e3c82a7bd5cb0f0fb4f352cd576c0`; production snapshot publication
is blocked until a matching internal or official client coordinate exists.
The SDK family is developed against
internal client snapshot
`1.0.0-SNAPSHOT_341d49813b61278ebb97480a095ccd30e791bb21`.
The SDK snapshot exists in internal JFrog and is pinned to an immutable commit.
Replace each temporary dependency with its official stable release when
available.
Do not claim compatibility with other client or OTel versions until they are
tested and added to the family compatibility matrix.
