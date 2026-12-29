# Docker and Kubernetes

Run commands from **D:\M-TraceForgeAI\traceforge-commerce** in PowerShell 7. Use one runtime at a time on loopback ports 8281–8283. IntelliJ, Compose and Kubernetes use separate databases. Starting one does not migrate data from another.

Five telemetry services, Alertmanager, Kafka and a Spring webhook receiver run alongside commerce. See [alerting](ALERTING.md) for the webhook and drill. See [observability](OBSERVABILITY.md) for their ports and tests.

## Architecture

```mermaid
flowchart LR
    C[Client] -->|8281| O[order-service]
    C -->|8283| I[inventory-service]
    C -->|8282| P[payment-service]
    O -->|HTTP 8080| I
    O -->|HTTP 8080| P
    O -->|orderdb| DB[(PostgreSQL 16)]
    I -->|inventorydb| DB
    P -->|paymentdb| DB
    R[alert-receiver] -->|alertdb| DB
    R -->|incident events| K[Kafka]
    DB --> V[Persistent volume]
```

Each service has its own Dockerfile. The Maven build runs on the host. The image contains the executable JAR, OpenTelemetry agent and Java 21 runtime and runs as UID 10001. The container profile binds to port 8080. Compose DNS and Kubernetes Services provide the same hostnames. PostgreSQL stays internal.

## Upgrading an existing PostgreSQL volume

New volumes initialize all four databases automatically. For an older volume missing `alertdb`, run only the command for your active runtime once before upgrading the receiver. Keep the existing volume and commerce tables.

- Compose uses `docker compose exec postgres createdb -U commerce alertdb`.
- Kubernetes uses `kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce exec deployment/postgres -- createdb -U commerce alertdb`.

## Build and verify with Docker Compose

Install JDK 21 or newer, Maven 3.9, Docker Desktop in Linux mode, kubectl and kind. A fresh checkout needs an ignored **k8s/db.env**. It already exists on the original workstation. Create it only if missing. Use two lines, POSTGRES_USER=commerce and POSTGRES_PASSWORD followed by an equals sign and a unique local password. A random hexadecimal value avoids escaping differences between Compose and Kustomize.

```powershell
if (!(Test-Path k8s/db.env)) {
    $password = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
    @('POSTGRES_USER=commerce', "POSTGRES_PASSWORD=$password") | Set-Content -Encoding utf8NoBOM k8s/db.env
    Remove-Variable password
}
if (!(Test-Path k8s/alert-token)) {
    [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)) | Set-Content -NoNewline -Encoding utf8NoBOM k8s/alert-token
}
mvn -f ../traceforge-ai clean verify
mvn clean verify
docker compose up -d --build --wait --wait-timeout 160
docker compose ps
mvn -pl order-service test "-Dcommerce.live=true" "-Dtest=CheckoutLiveTest"
docker compose down
```

Compose keeps its named volume on shutdown. The PostgreSQL image runs k8s/init.sql only on an empty data directory. Each application initializes its own tables. Changing the password file alone will not rotate a database password on an existing volume. Keep db.env and the kubeconfig private. Local IntelliJ launches still use db-local.properties.

## Publish commerce releases to Docker Hub

The three public repositories are tanishmohanta/traceforge-order, tanishmohanta/traceforge-inventory and tanishmohanta/traceforge-payment. To deploy the published release, skip this section. For new code, choose a fresh version tag in compose.yaml and the matching k8s/*-service.yaml files. Sign in to Docker Desktop with push access, then run from traceforge-commerce:

~~~powershell
mvn clean verify
docker compose build order-service payment-service inventory-service
docker compose push order-service payment-service inventory-service
~~~

Confirm each step succeeds before deploying. Keep credentials in external runtime files. Public images include the compiled JARs and packaged resources.

## Deploy to kind

This project uses the local **traceforge** cluster in the dedicated **m-commerce** namespace. The following commands scope kubectl to a local kubeconfig and explicit context. If the cluster already exists, they reuse it.

```powershell
New-Item -ItemType Directory -Force .kube | Out-Null
$env:KUBECONFIG = "$PWD\.kube\config"
if (@(kind get clusters) -notcontains 'traceforge') {
    kind create cluster --name traceforge --image kindest/node:v1.34.3 --kubeconfig $env:KUBECONFIG
}
kind get kubeconfig --name traceforge | Set-Content -Encoding utf8NoBOM .kube/config
$k = @('--context=kind-traceforge','-n','m-commerce')
$env:TEMP = "$PWD\.kube"
$env:TMP = $env:TEMP
mvn -f ../traceforge-ai clean verify
docker compose build alert-receiver
docker pull postgres:16-alpine
docker pull apache/kafka:4.1.1
kind load docker-image apache/kafka:4.1.1 postgres:16-alpine m-traceforge/alert-receiver:v4.1 --name traceforge
foreach ($image in "prom/prometheus:v3.2.1 grafana/loki:3.4.2 grafana/tempo:2.7.2 otel/opentelemetry-collector-contrib:0.128.0 grafana/grafana:11.6.1 prom/alertmanager:v0.28.1".Split(" ")) {
    docker pull $image
    kind load docker-image $image --name traceforge
}
kubectl @k apply -k k8s
foreach ($name in 'postgres','kafka','inventory-service','payment-service','order-service','otel-collector','loki','tempo','prometheus','grafana','alertmanager','alert-receiver') {
    kubectl @k rollout status deployment/$name --timeout=210s
}
kubectl @k get pods,services,pvc
```

The cluster needs a default storage class. Kustomize creates the namespace, Secrets from db.env and alert-token, ConfigMaps for JVM settings and database initialization, twelve internal Services, twelve Deployments and separate 1 GiB claims for PostgreSQL and Kafka. Order, payment and inventory use imagePullPolicy Always. Each container start resolves its tag through Docker Hub and can reuse cached layers. The kind node needs registry access. Public pulls need no imagePullSecret, but anonymous pulls can be rate limited. The alert receiver remains local.

### Access and test

The local deployment already has port forwards. If you restart Docker or replace an app pod, reopen its port forward. Run each command in a separate terminal from the commerce directory. Stop a foreground forward with Ctrl+C.

```powershell
kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce port-forward service/order-service 8281:8080
kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce port-forward service/payment-service 8282:8080
kubectl --kubeconfig=.kube/config --context=kind-traceforge -n m-commerce port-forward service/inventory-service 8283:8080
```

```powershell
Invoke-RestMethod http://127.0.0.1:8281/actuator/health/readiness
mvn -pl order-service test "-Dcommerce.live=true" "-Dtest=CheckoutLiveTest"
```

The test writes a new SKU and real orders. It verifies a 700-cent payment, request replay, conflicting quantities, invalid input and two buyers competing for one unit. Check all application logs with `kubectl @k logs deployment/order-service --tail=50` and substitute the other deployment names as needed.

### Deployment behavior

- The init container waits for the PostgreSQL Service. The startup probe allows up to three minutes for the Spring context. Readiness checks the connection to the application's database. Liveness checks the JVM application state independently so a database outage does not trigger mass restarts.
- Each app requests 100 millicores and 192 MiB and has a limit of one CPU and 512 MiB. Rolling updates keep the existing pod available until the replacement is ready. Port forwards are tied to a single pod and may disconnect during updates.
- After publishing a new commerce tag, apply the updated manifests with `kubectl @k apply -k k8s` and check rollout status. A changed image tag triggers a rollout. Check pulls with `kubectl @k get events --field-selector reason=Pulled`. For changes to the local receiver, rebuild and reload its image into kind and restart its deployment.
- PostgreSQL uses one replica and the Recreate strategy to prevent concurrent writers to its volume. Replacing the pod interrupts database access briefly. Local storage survives pod replacement but does not protect against deleting the cluster or namespace. This is a development deployment with one shared database account.
- To pause the apps and release their forwarded ports without deleting data, run `kubectl @k scale deployment/order-service deployment/payment-service deployment/inventory-service --replicas=0`. Reapply the manifests to restore one replica per service. Reopen the port forwards afterward.
