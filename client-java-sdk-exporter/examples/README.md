# Java SDK exporter examples

The single example entry point covers the supported ownership combinations:

```bash
# OTLP only
EXPORT_MODE=otel bash client-java-sdk-exporter/examples/run.sh

# Exporter-managed Prometheus endpoint
EXPORT_MODE=prometheus PROMETHEUS_SERVER_OWNER=exporter \
  bash client-java-sdk-exporter/examples/run.sh

# Application-managed Prometheus registry/server
EXPORT_MODE=prometheus PROMETHEUS_SERVER_OWNER=application \
  bash client-java-sdk-exporter/examples/run.sh

# OTLP and Prometheus readers on one application-owned provider
EXPORT_MODE=combined bash client-java-sdk-exporter/examples/run.sh
```

The default scrape endpoint is `http://127.0.0.1:9464/metrics`.
`AEROSPIKE_HOST`, `AEROSPIKE_PORT`, `AEROSPIKE_NAMESPACE`,
`AEROSPIKE_APP_ID`, and `AEROSPIKE_CLIENT_ID` configure the workload.

For exporter-managed TLS, set `PROMETHEUS_TLS_CERT` and
`PROMETHEUS_TLS_KEY`. Add `PROMETHEUS_TLS_CLIENT_CA` to require and validate a
client certificate (mTLS). Certificate and key material are supplied by the
application and are never generated or stored by the exporter.
