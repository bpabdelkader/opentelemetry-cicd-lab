# Elastic APM lab architecture and data guide

## 1. Lab architecture

| Source | Destination | Port | Protocol | Direction |
|---|---|---:|---|---|
| Java Agent | OTel Collector | 4317 | gRPC | Inbound |
| Java Agent | OTel Collector | 4318 | HTTP | Inbound |
| OTel Collector | Elastic Agent Gateway | 4317 | gRPC | Outbound |
| Elastic Agent Gateway | Elasticsearch | 9200 | HTTP(S) | Outbound |
| Browser | Kibana | 5601 | HTTP | Inbound |
| Kibana | Elasticsearch | 9200 | HTTP | Outbound |

### Linux host

The CommerceLab Java application runs directly on the host. The OpenTelemetry Java Agent instruments HTTP requests, emits traces and spans, and collects JVM metrics. Logs are exported when log instrumentation is configured. The agent sends OTLP over gRPC on port 4317 or HTTP on port 4318.

### Docker services

The OpenTelemetry Collector receives OTLP and host metrics every 15 seconds. It batches data and exports OTLP to the Elastic Agent Gateway.

The Gateway has three pipelines:

- **Traces**: batch, Elastic APM processor, Elasticsearch. The Elastic APM connector also creates aggregated metrics.
- **Metrics**: cumulative-to-delta conversion, batch, Elasticsearch.
- **Logs**: batch, Elasticsearch.

The Gateway writes OTel-mapped streams to Elasticsearch: `metrics-*.otel-*`, `traces-*.otel-*`, and `logs-*.otel-*`. Kibana is available at `localhost:5601` for Discover/KQL, Observability/APM, dashboards, and visualizations.

Compose publishes these ports on loopback:

```text
127.0.0.1:4317-4318 -> OTel Collector
127.0.0.1:9200      -> Elasticsearch
127.0.0.1:5601      -> Kibana
```

The host application can send telemetry to `http://localhost:4317` with gRPC. The Collectors communicate over the internal Docker network at `elastic-agent-gateway:4317`. Do not use `localhost:4317` in the first Collector's configuration to reach the Gateway. Inside a container, localhost refers to that container.

## 2. Telemetry signals

OpenTelemetry has three main signals: metrics, traces, and logs.

### A. Host metrics

The first Collector gathers host metrics through its `hostmetrics` receiver. The receiver uses a 15-second interval, `/hostfs` as its root path, and CPU, memory, disk, filesystem, load, and network scrapers.

| Scraper | Metric | Meaning |
|---|---|---|
| CPU | `system.cpu.time` | CPU time by state |
| CPU | `system.cpu.utilization` | CPU utilization |
| Memory | `system.memory.usage` | Used and free memory |
| Memory | `system.memory.utilization` | Memory utilization |
| Disk | `system.disk.io` | Bytes read and written |
| Disk | `system.disk.operations` | Number of operations |
| Filesystem | `system.filesystem.usage` | Filesystem space used |
| Filesystem | `system.filesystem.utilization` | Filesystem utilization |
| Load | `system.cpu.load_average.1m` | One-minute average load |
| Network | `system.network.io` | Inbound and outbound network traffic |
| Network | `system.network.errors` | Network errors |

### B. Application metrics

The OpenTelemetry Java Agent provides JVM and HTTP metrics.

| Family | Metric | Meaning |
|---|---|---|
| JVM | `jvm.memory.used` | Memory used by pool |
| JVM | `jvm.memory.committed` | Memory committed by the JVM |
| JVM | `jvm.memory.limit` | Memory limit |
| JVM | `jvm.gc.duration` | Garbage-collection duration |
| JVM | `jvm.thread.count` | Thread count |
| JVM | `jvm.class.count` | Loaded class count |
| JVM | `jvm.cpu.recent_utilization` | JVM CPU utilization |
| JVM | `jvm.buffer.memory.used` | Buffer memory used |
| HTTP | `http.server.request.duration` | Duration of incoming requests |
| HTTP | `http.server.active_requests` | Active requests |
| HTTP | `http.client.request.duration` | Duration of outgoing HTTP calls |

### C. Custom business metrics

CommerceLab also records `commerce.order.amount`. This custom metric is not emitted automatically by the standard Java Agent. The application creates it with the OpenTelemetry Metrics API or compatible instrumentation.

The Gateway's `cumulativetodelta` processor includes `jvm.gc.duration`, `http.server.request.duration`, and `commerce.order.amount`.

## 3. Elasticsearch data streams

The Gateway uses the Elasticsearch exporter with OTel mapping:

```yaml
elasticsearch/otel:
  endpoints:
    - ${env:ELASTIC_ENDPOINT}
  mapping:
    mode: otel
```

This stores data using native OTel conventions instead of the legacy ECS format used by older Elastic APM agents. Data stream names and query fields follow those conventions.

| Signal | Data stream pattern |
|---|---|
| Metrics | `metrics-*.otel-*` |
| Traces | `traces-*.otel-*` |
| Logs | `logs-*.otel-*` |
| Aggregated metrics | `metrics-*.[1m\|10m\|60m].otel-*` |

Common data streams include `metrics-hostmetricsreceiver.otel-default` for host metrics, `metrics-generic.otel-default` for JVM, HTTP, and business metrics, `traces-generic.otel-default` for traces, and `logs-generic.otel-default` for logs.

List the actual streams with:

```bash
curl -s 'http://localhost:9200/_data_stream/*' | jq -r '.data_streams[].name'
curl -s 'http://localhost:9200/_cat/indices?v'
```

## 4. Metric names and Elasticsearch fields

Keep three concepts separate when querying data:

1. The OpenTelemetry metric name.
2. The Elasticsearch field that contains the metric value.
3. The attributes used to filter or group data points.

For example, `jvm.memory.used` is an OTel metric name. It can have attributes such as `attributes.jvm.memory.pool.name` and `attributes.jvm.memory.type`. Filesystem attributes can identify mount points and states.

| Prefix | Meaning | Example |
|---|---|---|
| `system.*` | System metrics | `system.cpu.time` |
| `jvm.*` | JVM metrics | `jvm.memory.used` |
| `http.server.*` | Incoming HTTP metrics | `http.server.request.duration` |
| `http.client.*` | Outgoing HTTP metrics | `http.client.request.duration` |
| `commerce.*` | Custom business metrics | `commerce.order.amount` |
| `attributes.*` | Data-point attributes | `attributes.system.filesystem.mountpoint` |
| `resource.attributes.*` | OTel resource attributes | `resource.attributes.host.name` |
| `service.*` | Service information | `service.name` |
| `data_stream.*` | Storage information | `data_stream.dataset` |

Host metrics generally route to `metrics-hostmetricsreceiver.otel-default`. Metrics without a dedicated route generally go to `metrics-generic.otel-default`.

```text
metrics-hostmetricsreceiver.otel-default
  system.cpu.* / system.memory.* / system.disk.* / system.filesystem.* / system.network.*

metrics-generic.otel-default
  jvm.memory.* / jvm.gc.* / http.server.* / commerce.*
```

## 5. Query data in Kibana

In Discover, select these data streams or data views:

- Host metrics: `metrics-hostmetricsreceiver.otel-default`
- Logs: `logs-generic.otel-default`
- System metrics in a `metrics-*` data view: filter with `data_stream.dataset: "hostmetricsreceiver.otel"`
- JVM and HTTP metrics in a `metrics-*` data view: filter with `data_stream.dataset: "generic.otel"`

Useful fields include `metrics.system.memory.usage`, `metrics.system.cpu.load_average.1m`, `metrics.jvm.memory.used`, `metrics.jvm.gc.duration`, `metrics.jvm.thread.count`, `metrics.commerce.orders.created`, and `http.server.request.duration`.

Equivalent ES|QL filters:

```text
TS metrics-* | WHERE KQL("data_stream.dataset: hostmetricsreceiver.otel")
TS metrics-* | WHERE KQL("data_stream.dataset: generic.otel")
```

Check whether a field exists with Elasticsearch field capabilities:

```bash
curl -s 'http://localhost:9200/metrics-*/_field_caps?fields=metrics.system.cpu.time,system.cpu.time&pretty'
```

## 6. Follow telemetry through the pipeline

Start the CommerceLab application in one terminal. From another terminal, generate a request and inspect recent logs from both Collectors:

```bash
curl http://localhost:8082/api/products

cd /opt/otel-lab
docker compose -f compose.yaml logs --since=5m otel-collector
docker compose -f compose.yaml logs --since=5m elastic-agent-gateway
```

You can also follow each container's logs:

```bash
docker logs -f otel-lab-otel-collector-1
docker logs -f otel-lab-elastic-agent-gateway-1
```

Check Elasticsearch data streams and indices:

```bash
curl -s http://127.0.0.1:9200/_data_stream?pretty
curl -s http://127.0.0.1:9200/_cat/indices?v
```

The sample output previously showed 22 trace documents, 4,194 generic metric documents, and APM-generated transaction metric streams. Index status can be yellow on a single-node Elasticsearch cluster because replica shards have nowhere else to be assigned. Primary data remains available.

Check Kibana from Ubuntu:

```bash
curl -s -o /dev/null -w 'HTTP %{http_code}\n' http://127.0.0.1:5601/api/status
```

Kibana is bound to `127.0.0.1`. Open an SSH tunnel from your workstation:

```bash
ssh -L 5601:127.0.0.1:5601 bpabdelkader@192.168.1.83
```

Generate sample requests against the standalone demo on port 8081:

```bash
for i in {1..100000}; do curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8081/error; done
for i in {1..20000}; do curl -s http://localhost:8081/hello >/dev/null; curl -s 'http://localhost:8081/work?ms=500' >/dev/null; curl -s http://localhost:8081/error >/dev/null; done
for i in {1..100000}; do curl -s 'http://localhost:8081/work?ms=500' >/dev/null; done
```
