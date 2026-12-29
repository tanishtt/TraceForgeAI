# Automatic incident intake

The existing Spring Boot receiver in traceforge-ai owns the incident API. Run the [container setup](CONTAINERS.md) and [alerting forwards](ALERTING.md) first. The receiver and Kafka stay inside the local deployment. Keep the unauthenticated read endpoints on loopback. The Alertmanager webhook still requires its bearer token.

~~~mermaid
flowchart LR
  A[Alertmanager] -->|authenticated webhook| R[AlertInbox]
  R --> S[IncidentService]
  S -->|same transaction| D[(alertdb)]
  D -->|unpublished timeline rows| P[IncidentPublisher]
  P -->|key = incident UUID| K[Kafka tf.workflow.v1]
  P -->|record acknowledgement| D
  C[Incident API] --> D
~~~

## Lifecycle

* The first firing delivery for a fingerprint and start time opens one incident. Each episode has a unique incident link. Two different rules can describe one outage and will produce separate incidents. [Evidence collection](EVIDENCE.md) links related checkout and availability incidents through traces. Root cause analysis is deferred.
* Matching repeats leave the timeline unchanged. A new start time creates a new episode. A resolved-only delivery is stored in the alert inbox. Old resolved episodes are never backfilled as incidents.
* A resolution records ALERT_CLEARED. The incident remains OPEN pending investigation and verification. To find alerts still firing, filter by alertStatus=firing. There is no manual creation endpoint, automatic fix or model call.
* PostgreSQL stores alert_episodes, incidents and incident_events in alertdb. The existing schema initializer adds the two tables on startup. An alert and its events commit together before returning HTTP 202. A concurrent unique-key or version conflict rolls back the batch so Alertmanager can retry.
* The timeline doubles as a transactional outbox. The single receiver checks up to 30 pending rows every two seconds. It publishes in ID order and stops on failure. It records published_at only after acknowledgement. Consumers must deduplicate by eventId because a crash after acknowledgement can repeat a send. The topic carries eventId, incidentId, type and recordedAt. The database keeps the full history.
* Compose and kind use a single internal KRaft broker with a dedicated volume and plaintext traffic for local development. Broker storage is separate from PostgreSQL. Outside the container profile, set incidents.kafka.bootstrap to a reachable broker to enable delivery. Without this property pending rows remain in PostgreSQL.

## Inspect real incidents

Follow the [inventory outage drill](ALERTING.md) on the local development cluster. It creates real checkout requests and briefly interrupts inventory. After recovery, inspect the new incidents in PowerShell.

~~~powershell
$api = 'http://127.0.0.1:8380/api/v1/incidents'
$incidents = Invoke-RestMethod "$($api)?status=OPEN&page=0&size=50"
$incidents | Format-Table id, application, rule, status, alertStatus
if ($incidents.Count) {
    Invoke-RestMethod "$api/$($incidents[0].id)" | ConvertTo-Json -Depth 5
}
Invoke-RestMethod "$($api)?application=order-service&alertStatus=firing"
~~~

GET /api/v1/incidents accepts zero-based page and size 1 to 200. Detail returns the incident plus its ordered timeline. Unknown IDs return 404. The list is empty until a firing alert reaches this receiver.

From traceforge-commerce with the local cluster selected as in CONTAINERS.md:

~~~powershell
kubectl @k exec deployment/postgres -- psql -U commerce -d alertdb -c 'SELECT id, incident_id, event_type, published_at FROM incident_events ORDER BY id DESC LIMIT 10'
kubectl @k exec deployment/kafka -- /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic tf.workflow.v1 --from-beginning --max-messages 4 --timeout-ms 20000
mvn -f ../traceforge-ai clean verify
~~~

The consumer reads the earliest retained events. Match eventId to the timeline. Maven runs the receiver suite with H2 and a test producer. The live drill uses PostgreSQL and Kafka.
