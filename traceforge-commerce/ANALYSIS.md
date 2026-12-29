# AI root cause analysis

The existing Spring Boot alert receiver runs the analysis. The path is Prometheus → Alertmanager → incident → Kafka → evidence → analysis → PostgreSQL. No separate AI deployment is required.

## Configure a key

Create an [OpenAI project API key](https://platform.openai.com/api-keys) with access to the Responses API and API billing enabled. From the commerce directory create the Git-ignored file `k8s/openai.env` and fill in this line locally.

```dotenv
OPENAI_API_KEY=
```

Keep it out of source control, shared output and Docker build contexts. Only the receiver uses it. Compose reads this optional file when you recreate the receiver with `docker compose up -d --force-recreate alert-receiver`. For Kubernetes, after [cluster setup](CONTAINERS.md), run the following in PowerShell 7 when adding or rotating the key.

```powershell
$env:KUBECONFIG = "$PWD\.kube\config"
$k = @('--context=kind-traceforge','-n','m-commerce')
kubectl @k create secret generic openai-login --from-env-file=k8s/openai.env --dry-run=client -o yaml | kubectl @k apply --server-side -f - -o name
kubectl @k rollout restart deployment/alert-receiver
kubectl @k rollout status deployment/alert-receiver
kubectl @k port-forward svc/alert-receiver 8380:8080
```

## Verify with live traffic

Follow the [Inventory outage drill](ALERTING.md). In another terminal, inspect the latest checkout failure. Alert resolution and incident closure are separate. Analysis never closes an incident or runs commands.

```powershell
$base = 'http://127.0.0.1:8380/api/v1/incidents'
$incident = Invoke-RestMethod "${base}?application=order-service" | ForEach-Object { $_ } |
    Where-Object rule -eq CheckoutErrors | Select-Object -First 1
$id = $incident.id
curl.exe -s "$base/$id/evidence"
curl.exe -s "$base/$id/analysis"
```

Match `eventId` to the opening snapshot. Read `report.result.finding` and check its evidence keys against `report.facts`. A checkout 502 can originate at Order while the failed Inventory call has no recorded HTTP response. Check pod readiness and endpoints before attributing it to a specific Kubernetes action.

## Execution and cost

- Every three seconds the worker checks for a pending opening snapshot when a key is configured. A database update claims one row before the API call. Reads, Kafka replays, historical pre-upgrade snapshots and alert clearances do not queue more requests. Two correlated incidents can produce two paid reports.
- GPT-5.4 mini receives bounded metrics, service and alert names, source availability, sampled log counts, selected exception types, failed call summaries and any correlation known at analysis time. Raw log lines, free-form alert text, order IDs and trace IDs stay local. The request sets `store=false`, low reasoning effort, a 1,000 output token cap and a strict response schema. Token counts are saved with each result.
- `AWAITING_EVIDENCE` means collection has not finished. `NOT_QUEUED` covers historical rows. Without a key new openings show `WAITING_FOR_KEY`. Configuring one processes that backlog and can incur charges. `PENDING` and `RUNNING` precede `COMPLETED`. Missing measurements, logs and failed spans yield `INSUFFICIENT_EVIDENCE`.
- Failed calls show `FAILED` or a status such as `FAILED_HTTP_401` or `FAILED_HTTP_429`. Check the key, model access and billing. There is no automatic paid retry. If the receiver stops during a request the row can remain `RUNNING`. Inspect provider usage before considering any manual retry.
