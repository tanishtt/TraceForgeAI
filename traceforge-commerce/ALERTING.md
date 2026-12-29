# Automated alert detection

The commerce applications expose real HTTP, JVM and pool metrics. Prometheus scrapes every five seconds, evaluates the rules every five seconds and sends firing or resolved changes to Alertmanager. Alertmanager groups notifications and sends them to the Spring Boot receiver in the sibling traceforge-ai project. No model runs in this pipeline. The optional Maven profile named ai is inactive by default.

```mermaid
flowchart LR
    P[Prometheus] -->|scrape| C[Commerce Actuator]
    P -->|firing and resolved| A[Alertmanager]
    A -->|authenticated POST| W[Spring webhook]
    W --> E[(PostgreSQL alerts and incidents)]
    E -->|pending events| K[Kafka]
    G[Grafana] -->|PromQL| P
```

See [automatic incident intake](INCIDENTS.md) for the timeline, Kafka delivery and recovery checks.

## Where to look

| Local view | What it tells you |
|---|---|
| [Prometheus rules](http://127.0.0.1:9390/rules) | Current evaluation and rule health |
| [Prometheus alerts](http://127.0.0.1:9390/alerts) | Inactive, pending and firing states |
| [Alertmanager](http://127.0.0.1:9393) | Active notifications and groups |
| [Receiver inbox](http://127.0.0.1:8380/api/v1/alerts) | Most recent state of each incoming episode, including resolved events |
| [Grafana](http://127.0.0.1:3300/d/commerce) | Checkout traffic, latency, error rate and correlated logs |

For Kubernetes use the [container guide](CONTAINERS.md) and [monitoring forwards](OBSERVABILITY.md). If a forward disconnects after a pod replacement, run the affected command again. These two additional forwards run in separate terminals.

```powershell
kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce port-forward svc/alertmanager 9393:9093
kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce port-forward svc/alert-receiver 8380:8080
```

## Rules

| Alert | Condition | Sustained for |
|---|---|---|
| CheckoutErrors | More than 5% of checkout calls return 5xx in a rolling minute | 15 s |
| CheckoutLatency | Estimated p99 above 500 ms with at least 20 checkout calls in two minutes | 1 min |
| ServiceUnavailable | The configured application scrape fails | 20 s |
| DatabasePoolWaiting | At least one HikariCP pool reports a pending connection | 30 s |
| HighHeapUsage | Used heap exceeds 85% of positive maximum heap pool sizes | 2 min |

Client errors such as 409 do not contribute to the server-error numerator. Low traffic can make the percentage noisy. The first sample of a new counter establishes its baseline. A failing scrape can indicate network or instrumentation problems as well as an application outage. These thresholds are lab defaults.

[Alertmanager](k8s/observability/alertmanager.yml) groups by environment, application and alert name. It waits five seconds for the first group, checks changes every ten seconds and repeats ongoing notifications hourly. The receiver uses fingerprint and start time to distinguish episodes, ignores repeated deliveries and prevents late firing events from reopening resolved episodes. Mixed groups use each member's status.

Kubernetes mounts an ignored random token from k8s/alert-token as a Secret. Compose mounts the same file. Alertmanager reads the bearer token from disk. Spring reads the config tree and rejects requests without valid authentication. Keep the local viewers private. The receiver persists episodes in the alert_episodes table in PostgreSQL (alertdb). The inbox returns the latest 200 across restarts. A unique fingerprint and start time pair identifies each episode, and JPA @Version detects concurrent updates. Older in-memory events cannot be recovered after a restart. A resolved alert means the rule cleared. A durable incident, its root cause and verified remediation are separate concerns.

## Repeat the local drill

Only use this in the isolated m-commerce development namespace during a test window. Inventory briefly becomes unavailable. Requests write real REVIEW orders to PostgreSQL. This sends ordinary HTTP traffic through order-service. There is no call to the webhook from the drill.

```powershell
$k = @('--kubeconfig=.kube/config','--context=kind-traceforge','-n','m-commerce')
$sku = "drill-$([guid]::NewGuid())"
$stock = @{sku=$sku;quantity=30;priceCents=125} | ConvertTo-Json
$cart = @{sku=$sku;quantity=1} | ConvertTo-Json
Invoke-RestMethod http://127.0.0.1:8283/inventory -Method Put -ContentType application/json -Body $stock
kubectl @k scale deployment/inventory-service --current-replicas=1 --replicas=0
if ($LASTEXITCODE) { throw 'Scale down failed' }
try {
    Start-Sleep 4
    foreach ($i in 1..13) {
        $response = Invoke-WebRequest http://127.0.0.1:8281/checkout -Method Post -ContentType application/json -Body $cart -Headers @{'Idempotency-Key'="$sku-$i"} -TimeoutSec 12 -SkipHttpErrorCheck
        $response.StatusCode
        Start-Sleep 3
    }
} finally {
    kubectl @k scale deployment/inventory-service --replicas=1
    kubectl @k rollout status deployment/inventory-service --timeout=180s
}
Invoke-RestMethod http://127.0.0.1:8281/checkout -Method Post -ContentType application/json -Body $cart -Headers @{'Idempotency-Key'="$sku-recovery"}
Invoke-RestMethod http://127.0.0.1:8380/api/v1/alerts
kubectl @k logs deployment/alert-receiver --since=10m
```

Watch ServiceUnavailable on inventory and CheckoutErrors on orders. After recovery, allow the rolling minute and notification interval to elapse. Check the inbox again for both resolved states. Restart the inventory port forward for direct access to port 8283.

## Automated checks

Run from the commerce directory. The promtool test data is read only by the isolated test command. The deployed Prometheus configuration loads alerts.yml alone.

```powershell
mvn -f ../traceforge-ai clean verify
docker run --rm --entrypoint /bin/promtool -w /rules -v "${PWD}/k8s/observability:/rules:ro" prom/prometheus:v3.2.1 test rules alerts.test.yml
docker run --rm --entrypoint /bin/amtool -v "${PWD}/k8s/observability:/etc/commerce:ro" prom/alertmanager:v0.28.1 check-config /etc/commerce/alertmanager.yml
```
