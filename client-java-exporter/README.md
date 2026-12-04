# Legacy Java client (JDK 21) exporter

This family consumes `com.aerospike:aerospike-client-jdk21` and publishes:

- `com.aerospike:aerospike-client-jdk21-metrics-common`
- `com.aerospike:aerospike-client-jdk21-metrics-otel`
- `com.aerospike:aerospike-client-jdk21-metrics-prometheus`

Applications normally declare only the OTel or Prometheus artifact. The common
artifact is transitive. OTel API and SDK dependencies are `provided`, and the
application owns its `SdkMeterProvider`.

Build this family independently:

```bash
mvn -f client-java-exporter/pom.xml verify
mvn -f client-java-exporter/pom.xml -Pintegration-tests verify
```

The examples include OTel-only, direct Prometheus, combined readers,
exporter/application-owned HTTP server arrangements, and TLS/mTLS configuration.
Run the complete local stack with:

```bash
./client-java-exporter/examples/run.sh
```

This family retains the legacy client's sync/async connection distinction and
event-loop fields. Its public output behavior is preserved during the monorepo
move; schema corrections must be reviewed separately against the current
Metrics v3 specification.
