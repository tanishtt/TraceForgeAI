# Commerce observability

The three Spring applications expose runtime and business metrics through Micrometer and Actuator. The Java agent exports application logs and distributed traces over OTLP/HTTP. Disabling its metrics exporter gives Prometheus a single source for each metric. The Collector batches logs and spans and routes them to separate backends.

```mermaid
flowchart LR
  Order -->|HTTP with trace context| Inventory & Payment
  Prometheus -->|GET /actuator/prometheus every 5s| Order & Inventory & Payment
  Order & Inventory & Payment -->|Java agent OTLP HTTP 4318| Collector
  Collector -->|OTLP logs| Loki
  Collector -->|OTLP gRPC 4317| Tempo
  Grafana -->|PromQL| Prometheus
  Grafana -->|LogQL| Loki
  Grafana -->|TraceQL| Tempo
```

## Start

[Container instructions](CONTAINERS.md) cover building the JARs, creating the database configuration, image loading and deployment. Maven stages the pinned agent in each target directory. The Dockerfiles attach it at JVM startup. IntelliJ's ordinary local run exposes metrics and emits JSON logs but does not attach that agent automatically.

- **Compose** starts all twelve containers with the same local command as before. The monitoring ports below bind to loopback.
- **Kubernetes** runs the same twelve workloads inside m-commerce. Use the three app forwards from the container instructions. Open these four additional forwards in separate terminals from the commerce directory. They are only needed for host access. Traffic within the cluster uses Kubernetes DNS.

```powershell
kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce port-forward svc/grafana 3300:3000
kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce port-forward svc/prometheus 9390:9090
kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce port-forward svc/loki 3310:3100
kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce port-forward svc/tempo 3320:3200
```

## Verify a real checkout

Open [Prometheus targets](http://127.0.0.1:9390/targets) and confirm the three commerce services are up. Then run the live tests against an isolated development database. They create real stock, orders and ledger entries.

```powershell
mvn -pl order-service test "-Dcommerce.live=true" "-Dcommerce.telemetry=true"
```

CheckoutLiveTest checks business invariants. ObservabilityLiveTest creates a separate single-unit purchase with a unique W3C traceparent. It prints the order ID and trace ID, then polls for up to 90 seconds. It checks checkout counters for all three services, the completed order counter, all three services' log entries with the same order and trace ID, the three service names in Tempo and the provisioned dashboard in Grafana. If these flags are absent, Maven skips both live tests.

Open [the Grafana dashboard](http://127.0.0.1:3300/d/commerce) and expand a checkout event to inspect trace_id and span_id. Use **Open trace** or paste the trace ID into Tempo. Expect one order request with inventory and payment children. The agent handles HTTP context propagation and JDBC instrumentation. The business metric counts recorded outcomes. A retry returning an existing order increases request counts without increasing the completed order counter.

## Query examples

| Source | Query |
|---|---|
| Prometheus | `sum by (application) (rate(http_server_requests_seconds_count{uri="/checkout"}[2m]))` |
| Prometheus | `sum by (status) (commerce_orders_total)` |
| Loki | `{service_name="order-service"} |= "Checkout finished"` |
| Tempo | `{ resource.service.name = "order-service" && span.http.route = "/checkout" }` |

Rate panels need two scrapes and ongoing requests. A quiet system may show no latency or error percentage. No synthetic rate is substituted. Percentiles are histogram estimates. IDs belong in logs and traces and are excluded from metric labels.

## Operational limits

The dashboard, data sources and backend settings are under [k8s/observability](k8s/observability). Kustomize mounts the settings via generated ConfigMaps. Compose uses the same files. Grafana allows anonymous viewing for this loopback lab. Keep all endpoints private. App logs and trace metadata can contain sensitive data. The Collector receives application events only, so platform events and pre-JVM container failures still require kubectl logs and events.

Telemetry uses disposable local storage. Replacing a monitoring pod can erase its history. PostgreSQL retains its own persistent storage. The lab uses one replica per application and one scrape target per Service. Before scaling replicas, switch to per-pod target discovery. High trace sampling and the absence of durable telemetry queues suit a local exercise. See [automated alert detection](ALERTING.md) for rule evaluation and delivery.
