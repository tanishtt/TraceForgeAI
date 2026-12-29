# Checkout evidence and correlation

Start the [local deployment](CONTAINERS.md) and use the [monitoring](OBSERVABILITY.md) and [alerting](ALERTING.md) port forwards. The existing alert-receiver application runs one Kafka consumer. No additional service or credentials are needed.

~~~mermaid
flowchart LR
  K[Kafka tf.workflow.v1] --> C[EvidenceConsumer]
  C --> S[EvidenceService]
  S -->|load event| D[(PostgreSQL alertdb)]
  S --> T[TelemetryClient]
  T -->|rule measurements| P[Prometheus]
  T -->|checkout logs| L[Loki]
  T -->|trace IDs from Loki| A[Tempo]
  S -->|save snapshot| D
  R[Evidence API] --> S
~~~

## How it works

1. The consumer group traceforge-evidence-v1 reads one notification at a time. It allows eight seconds for telemetry to arrive. It reloads the matching event and incident from PostgreSQL. No values from Kafka are inserted into query strings.
2. Each opening and clearing event gets its own snapshot. The end of the observation window is the time the receiver recorded that event, even for a delayed Kafka delivery. Lookback is two minutes. Checkout error ratio uses one minute, and the log search excludes entries more than a minute before the alert started.
3. Prometheus supplies current and minimum scrape availability. For other rules, ruleValue is the checkout 5xx fraction, checkout p99 in seconds, heap fraction or pending connection count, depending on the alert. Measurements at notification time can differ from the triggering evaluation. Undefined values are omitted.
4. Loki supplies up to ten recent checkout messages with time, service, order ID, trace ID and exception class when available. For availability and error openings, the query searches for failed checkouts in Order and the affected service. Tempo supplies selected HTTP spans for at most three of the observed trace IDs. The stored snapshot excludes raw telemetry payloads, SQL and stack traces.
5. PostgreSQL stores the snapshot under the original event ID. After saving, the consumer commits its offset. Redelivery skips an existing snapshot. Kafka or database failures resume from the committed position. Malformed notifications are skipped. Source failures are stored as coverage gaps and do not trigger endless retries.
6. When reading opening snapshots, the API checks for CheckoutErrors on Order and ServiceUnavailable on Inventory or Payment starting within 90 seconds. Both snapshots must contain the same trace ID, with an errored call from Order to that specific dependency in at least one of them. A link appears once both snapshots exist. This is evidence of a related failure. Incidents remain separate and OPEN. Timing alone never creates a link.

## Inspect a real checkout failure

Run the [inventory outage drill](ALERTING.md) on the isolated local cluster. It creates real orders and briefly interrupts inventory. Wait for delivery and allow at least eight seconds after each Kafka event. In PowerShell:

~~~powershell
$api = 'http://127.0.0.1:8380/api/v1/incidents'
$rows = Invoke-RestMethod "$($api)?application=order-service"
$incident = $rows | Where-Object rule -eq CheckoutErrors | Select-Object -First 1
if ($incident) {
    $evidence = Invoke-RestMethod "$api/$($incident.id)/evidence"
    $evidence | ConvertTo-Json -Depth 10
    $evidence[0].data.traces | ForEach-Object spans | Format-Table
}
~~~

Look for a checkout 502 and an errored span with peer inventory-service, then open the linked UUID using the same endpoint. Compare the opening and clearing snapshots. A cleared condition does not prove a permanent fix. A successful checkout after recovery is a separate check.

## Limits

GET /api/v1/incidents/{id}/evidence returns 404 for an unknown incident and an empty array while collection is pending. Check data.sources for empty, unavailable, partial or no trace IDs. Old events can outlive telemetry retention. Snapshots are best effort and are not automatically refreshed. The small sample can miss related requests. Keep these read APIs on loopback because evidence contains operational identifiers. There is no AI analysis, code change or automatic incident closure here.

Run `mvn -f ../traceforge-ai clean verify` from traceforge-commerce for the receiver tests. The container profile configures all three telemetry addresses and Kafka. Local Java runs require a reachable Kafka bootstrap address to enable the consumer.
