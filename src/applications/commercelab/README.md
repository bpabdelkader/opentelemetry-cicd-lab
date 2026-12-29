# OpenTelemetry and Elastic APM case study: CommerceLab

This application expands a single-controller example into a layered commerce API. It listens on port `8082`, alongside `otel-demo` on port `8081`.

## Architecture

```text
HTTP / Spring MVC
  -> CommerceController
    -> CatalogService / OrderService
      -> InventoryService / PaymentGateway / ShippingService
      -> Spring Data JPA repositories
        -> PostgreSQL

OpenTelemetry Java Agent: automatic HTTP, JVM, and JDBC instrumentation
OpenTelemetry API: business spans and custom metrics
OTel Collector -> Elastic Agent Gateway -> Elasticsearch -> Kibana / Elastic APM
```

Payment and shipping are simulated dependencies in separate components. They add configurable latency and business spans. A future step could split them into independent HTTP services to explore context propagation between services.

## Layers

- **API**: request validation and REST routes.
- **Business services**: catalog, inventory, orders, payment, and shipping.
- **Persistence**: Spring Data JPA and PostgreSQL.
- **Observability**: automatic Java Agent instrumentation, manual spans, and business metrics.

Business spans include `order.create`, `inventory.reserve`, `order.pay`, `payment.authorize`, `order.ship`, and `shipping.create_label`. The agent instruments JDBC operations.

Business metrics: `commerce.orders.created`, `commerce.payment.attempts` (the `outcome` attribute), and `commerce.order.amount` (USD).

## Routes

| Method | Route | Purpose |
|---|---|---|
| GET | `/api/products` | List products |
| GET | `/api/products/{sku}` | Get a product |
| GET | `/api/inventory/{sku}` | Get inventory |
| POST | `/api/orders` | Create an order and reserve inventory |
| GET | `/api/orders` | List orders |
| GET | `/api/orders/{id}` | Get an order |
| POST | `/api/orders/{id}/pay` | Pay; `simulateFailure=true` triggers a 502 error |
| POST | `/api/orders/{id}/ship` | Ship a paid order |
| GET | `/actuator/health` | Application and PostgreSQL health |

Errors to explore: missing product or order -> `404`, insufficient inventory or invalid order state -> `409`, simulated payment failure -> `502`, invalid payload -> `400`.

Products seeded at first startup: `book-otel`, `keyboard-mech`, `coffee-beans`.

## Install on Ubuntu

Extract the project directory to `/opt/otel-lab/commerce-case-study`, then run:

```bash
cd /opt/otel-lab/commerce-case-study
docker compose -f postgres.compose.yaml up -d
docker compose -f postgres.compose.yaml ps
mvn package
```

The PostgreSQL container publishes `127.0.0.1:5433`. Its data is kept in the Docker volume `commerce-postgres-data`.

### Prepare the Elastic Gateway

The Gateway's `cumulativetodelta` processor converts cumulative histograms before the Elasticsearch exporter. In `/opt/otel-lab/elastic-agent/gateway.yaml`, add `commerce.order.amount` to its `metrics` list and keep the two existing metrics:

```yaml
  cumulativetodelta:
    include:
      match_type: strict
      metrics:
        - jvm.gc.duration
        - http.server.request.duration
        - commerce.order.amount
```

Then reload the Gateway:

```bash
cd /opt/otel-lab
docker compose -f compose.yaml up -d --force-recreate elastic-agent-gateway
```

### Build and start the application

```bash
cd /opt/otel-lab/commerce-case-study
chmod +x run-otel-app.sh
./run-otel-app.sh
```

The script selects Java 17, attaches the OpenTelemetry agent installed at `/opt/otel-lab/opentelemetry-javaagent.jar`, sends OTLP to the Collector at `localhost:4317`, and sets the service name to `commerce-api` in the `lab` environment.

It also enables OTLP log export and the Java Agent's Logback appender. Spring startup and request logs can then be sent to the Collector and appear in the `logs-generic.otel-default` stream. After restarting the application, verify that the stream appears in Elasticsearch before importing the dashboard:

```bash
curl -s 'http://127.0.0.1:9200/_cat/indices?v' | grep 'logs-'
```

If no log stream appears after an HTTP request, check that the Gateway receives logs and its pipeline has an OTLP receiver and an Elasticsearch exporter for the `logs` signal.

## Importable Kibana dashboard

The `elastic-commerce-observability.ndjson` file contains the **CommerceLab - Advanced APM and Metrics** dashboard, its Discover views for traces, logs, and metrics, its Lens visualizations, and data views for native OTel streams. It shows HTTP request volume, the HTTP 5xx error rate, p95 latency, Heap, Non-Heap, average GC duration, CPU, and JVM threads. In Kibana, open **Stack Management -> Saved Objects -> Import**, select the file, then open **CommerceLab - Advanced APM and Metrics** under Dashboards. Choose a time range that includes recent traffic.

Application panels filter on `service.name: commerce-api`. Throughput is calculated from HTTP server spans. The error rate is the share of HTTP calls with 5xx responses. The p95 latency uses `span.duration.us`.

JVM charts use metrics from the Java agent. The current configuration does not collect Ubuntu host resources. The Collector needs the `hostmetrics` receiver, which the Java agent does not provide. The `hostmetrics-receiver.snippet.yaml` fragment is for an `otel/opentelemetry-collector-contrib` distribution. Mount the host root read-only at `/hostfs` and add `hostmetrics` to the existing `metrics` pipeline that exports to the Elastic Agent Gateway. Once `system.cpu.utilization` and `system.memory.usage` points appear in Elasticsearch, system panels can be added to the dashboard.

The logs panel stays empty until application logs are exported. Aggregated APM metrics and detailed service views remain available under **Applications -> Service Inventory**.

## Demo scenario

In another Ubuntu terminal:

```bash
curl -s http://localhost:8082/api/products
curl -s http://localhost:8082/api/inventory/book-otel
```

Create an order:

```bash
curl -s -X POST http://localhost:8082/api/orders \
  -H 'Content-Type: application/json' \
  -d '{"sku":"book-otel","quantity":2,"customerEmail":"learner@example.test"}'
```

Copy the response `id`, then replace `<ORDER_ID>` below:

```bash
curl -s -X POST 'http://localhost:8082/api/orders/<ORDER_ID>/pay?delayMs=700'
curl -s -X POST 'http://localhost:8082/api/orders/<ORDER_ID>/ship?delayMs=350'
curl -s http://localhost:8082/api/orders/<ORDER_ID>
```

To observe a payment failure, create another order and call:

```bash
curl -i -X POST 'http://localhost:8082/api/orders/<ORDER_ID>/pay?simulateFailure=true&delayMs=500'
```

In Kibana -> **Applications -> Service Inventory**, select `commerce-api` and the `lab` environment, then inspect traces, transactions, errors, and JVM metrics. Order traces should show business spans and PostgreSQL calls.

## Generate one hour of activity

The `generate-activity.sh` script first checks `/actuator/health`, then runs for at least 3,600 seconds by default. It queries the catalog and inventory, creates and pays orders, creates shipments, and generates payment failures (`502`), inventory conflicts (`409`), and unknown products (`404`). The default interval is 15 seconds, and request volume is limited to preserve lab inventory.

```bash
cd /opt/otel-lab/commerce-case-study
chmod +x generate-activity.sh
./generate-activity.sh
```

To run for longer than one hour, pass the duration in seconds. This example runs for two hours:

```bash
./generate-activity.sh 7200
```

Set `INTERVAL_SECONDS=20` to change the cadence. Set `BASE_URL=http://localhost:8082` to change the API URL. The script writes HTTP statuses to `/tmp/commerce-activity-<timestamp>.log` and prints a summary every three minutes. Requests reduce PostgreSQL inventory. A one-hour session creates about 30 paid orders and 6 declined payment attempts.

## Local lab configuration

The PostgreSQL credentials and Elastic password in this lab are demonstration values. The application and PostgreSQL are bound to local ports.

## CI/CD path: Step 1 - containerize the application

The `Dockerfile` builds the JAR in a Maven image, then copies it into a Java runtime image. `compose.yaml` starts PostgreSQL and the API. Compose waits for PostgreSQL to be ready before starting the API. Spring receives the database URL through an environment variable, which lets the Compose network use `db` as the hostname.

From the project root, with Docker Desktop or Docker Engine running:

```bash
docker compose up --build -d
docker compose ps
curl http://localhost:8082/actuator/health
curl http://localhost:8082/api/products
```

To follow the logs and then stop the environment:

```bash
docker compose logs -f api
docker compose down
```

`docker compose down` keeps the PostgreSQL volume. To reset all lab data, run `docker compose down -v`.

Key points: `Dockerfile` describes how to build an image. `compose.yaml` describes the services that start together. Environment variables move configuration out of the code. Compose credentials here are for the local lab only.
