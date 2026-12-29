# TraceForge Commerce

Three Spring Boot 4.2.1 applications use Java 21, Spring Data JPA (Hibernate) and PostgreSQL. Open the aggregator pom.xml in IntelliJ, or use each existing service project independently.

[Docker Compose and Kubernetes setup](CONTAINERS.md) includes local image builds, deployment, health checks and the checkout test.

[Observability and trace verification](OBSERVABILITY.md) covers metrics, logs, traces and the Grafana dashboard.

[Automated alert detection](ALERTING.md) covers PromQL, Alertmanager, webhook delivery and a reproducible local outage drill.

[Automatic incident intake](INCIDENTS.md) covers the incident API, PostgreSQL timeline and Kafka notifications.

[Evidence collection and correlation](EVIDENCE.md) shows how the receiver links a failed checkout to a downstream service using actual telemetry.

[AI root cause analysis](ANALYSIS.md) explains key setup, evidence filtering, token usage and the incident analysis endpoint.

## Run locally

1. Create the databases below in PostgreSQL on localhost port 5432. Use separate statements outside a transaction. Give your application user permission to create tables in the public schema of each database. If these names are already in use, choose empty databases and change each service's src/main/resources/application.properties URL.

~~~sql
CREATE DATABASE inventorydb;
CREATE DATABASE paymentdb;
CREATE DATABASE orderdb;
CREATE DATABASE alertdb; -- Only needed for the Phase 4 webhook receiver
~~~

2. Enter your PostgreSQL login in db-local.properties beside this README. The file is ignored and stays outside the JARs. Create it if missing.

~~~properties
spring.datasource.username=
spring.datasource.password=
~~~

3. Run InventoryServiceApplication, PaymentServiceApplication and OrderServiceApplication from IntelliJ. Use the commerce directory as the working directory. The services also check for the configuration when launched from their module or the M-TraceForgeAI workspace. Each service creates its tables on startup using schema.sql.
4. Run Maven commands from traceforge-commerce. The first command runs unit tests without a database. The second exercises all three running services and creates real test orders using a unique SKU.

~~~shell
mvn clean verify
mvn -pl order-service test "-Dcommerce.live=true" "-Dtest=CheckoutLiveTest"
~~~

Run `mvn -f ../traceforge-ai/pom.xml verify` for the receiver tests with H2. Use the [live outage drill](ALERTING.md) to check delivery with PostgreSQL.

## Follow one checkout

| Port | Request | Purpose |
| --- | --- | --- |
| 8283 | PUT /inventory | Set stock and unit price |
| 8283 | GET /inventory/{sku} | Check remaining stock |
| 8283 | POST /checkout | Reserve stock by orderId, sku and quantity |
| 8282 | POST /checkout | Record orderId and amountCents |
| 8282 | GET /payment/{orderId} | Read a ledger entry |
| 8281 | POST /checkout | Place an order with an Idempotency-Key header |
| 8281 | GET /order/{id} | Retrieve order state |

Use a fresh SKU and request key for each purchase. The supply endpoint sets the absolute balance. Example requests for an HTTP client follow.

~~~http
PUT http://localhost:8283/inventory
Content-Type: application/json

{"sku":"pen-01","quantity":5,"priceCents":350}

###
POST http://localhost:8281/checkout
Idempotency-Key: purchase-01
Content-Type: application/json

{"sku":"pen-01","quantity":2}
~~~

Expect COMPLETED, a total of 700 cents and three units left. Repeat only the order request with its original key to read the same result. Reusing that key for a different quantity returns 409.

## Read the code bottom up

Each repository extends `JpaRepository`. Controllers return DTOs. Hibernate validates the tables initialized by `schema.sql`. PostgreSQL-specific repository queries handle atomic inserts with `ON CONFLICT` and the transaction lock for concurrent reservation retries.

- Start with inventory's schema, entity, repository, service and controller. A transaction serializes reservations by order ID. A pessimistic write lock protects the stock row while the service checks availability and decrements the managed entity. Hibernate flushes the change in the same transaction as the reservation. The reservation stores the price at checkout.
- Payment stores one ledger row per order. Identical requests are safe to repeat. Different amounts for the same order return 409. No external payment provider is involved.
- Order saves PENDING with a unique request key, calls inventory through CheckoutClient, saves RESERVED with the computed amount, calls payment and commits COMPLETED. Each write commits separately to avoid holding a database transaction over HTTP.
- Insufficient stock results in REJECTED. An uncertain remote failure results in REVIEW and HTTP 502. Check the payment and reservation before intervening. A process crash can leave PENDING or RESERVED. Automatic compensation and reconciliation are outside this build.
