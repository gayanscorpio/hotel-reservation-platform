# payment-service

Takes the guest's payment for a booking, tells booking-service the result, and gives money back when asked.
Port **9300**, database **payment_db**, Eureka name **payment-service**.

## What is in here
| File | Job |
|---|---|
| `web/InternalPaymentController` | booking-service creates / reads a payment (`/internal/payments`) |
| `web/PaymentController` | the guest pays (`POST /payments/{id}/confirm`) and looks at his payment |
| `web/WebhookController` | the provider says "this one finally settled" (signed) |
| `service/PaymentService` | the rules: idempotent create, claim, call provider, settle |
| `service/RefundService` | refunds, one per payment |
| `service/PaymentEvents` | the only place that writes outgoing events (outbox) |
| `messaging/BookingEventsListener` | reads `RefundRequested` from `booking.events` |
| `jobs/ReconciliationJob` | resolves UNKNOWN payments, retries stuck refunds |
| `provider/PaymentProvider` + `SimulatedProvider` | the door to the money world (fake for now) |
| `repository/*` | SQL, only conditional UPDATEs for status changes |
| `db/migration/V1__payment_tables.sql` | `payment` and `refund` tables |

## Set up (once)
1. `payment_db` and user `payment_user` already come from `infra/mysql/init/01-create-databases.sh`.
   Running MySQL started before that script existed? Create them by hand (see README-DEPLOY.md, databases).
2. **Outbox table.** Copy the migration that creates the `outbox` table from booking-service
   (`booking-service/src/main/resources/db/migration/`, the file that has `CREATE TABLE outbox`) into
   `payment-service/src/main/resources/db/migration/V2__outbox.sql`. platform-common's relay needs it in every service database.
3. **Auth client.** Not needed: payment-service never calls auth-service, it only verifies tokens (JWKS).
   booking-service already has the client `booking-service`; its token subject must equal `payment.security.internal-callers` in the yml.
4. **Gateway route** (guest door only, never `/internal`). In api-gateway `application.yml` routes:
   ```yaml
   - id: payment-service
     uri: lb://payment-service
     predicates:
       - Path=/api/payments/**
     filters:
       - StripPrefix=1        # /api/payments/x/confirm -> /payments/x/confirm
   ```
   Use the same pattern/filters as your hotel and booking routes; the point is that `/api/payments/**` reaches `/payments/**`.
5. Make sure the main class scans `com.hotel.common` (already done in `PaymentServiceApplication`).

## Run locally (IDE or terminal)
```bash
cd platform-common && mvn -q install -DskipTests && cd ..          # once, and after every change in platform-common
cd payment-service && mvn -q package -DskipTests
java -jar target/payment-service-1.0.0.jar
curl -s localhost:9300/actuator/health                             # {"status":"UP"}
```
Start order: MySQL, Kafka, config-server, discovery-server, auth-service, hotel-service, booking-service, **payment-service**, api-gateway, UI.

## Run in Docker (the `later` profile)
```bash
cp -n .env.example .env                                            # once
docker compose --profile later up -d --build payment-service
docker compose logs -f payment-service
curl -s localhost:9300/actuator/health
```
Kubernetes: `kubectl apply -k k8s/` already contains `35-payment-service.yaml`.

## Try it end to end (UI)
1. Search, book a room, press **Pay**.
2. Pick the test card: `tok_success` (booking becomes CONFIRMED), `tok_declined` (back to payment, try again),
   `tok_timeout` (status UNKNOWN; about 60 s later the reconciliation job asks the provider and the booking confirms by itself).
3. Look at the data:
```bash
docker compose exec mysql mysql -uroot -p"$MYSQL_ROOT_PASSWORD" payment_db \
  -e "SELECT id,booking_ref,attempt,status,failure_code FROM payment ORDER BY created_at DESC LIMIT 5; SELECT * FROM refund;"
```
Cancel a paid booking inside the free-cancellation window to see a refund row go REQUESTED -> SUCCEEDED.

## Test tokens
`tok_success` paid, `tok_declined` CARD_DECLINED, `tok_insufficient` INSUFFICIENT_FUNDS, `tok_expired` EXPIRED_CARD,
`tok_error` PROVIDER_ERROR, `tok_timeout` unknown at first, success later.

## Going live with a real provider (later)
Write one class implementing `PaymentProvider` for the provider's SDK, set `payment.provider.type` to its name, add a matching
`@ConditionalOnProperty`, and set `PAYMENT_WEBHOOK_SECRET`. Keep card data on the provider's hosted form: only tokens reach this service.

## Troubleshooting
- `no bean of type OutboxRepository` -> main class must scan `com.hotel.common`.
- `Table 'payment_db.outbox' doesn't exist` -> step 2 above.
- booking says payment 404/403 -> token subject not in `payment.security.internal-callers`.
- Pay button returns 404 -> gateway route (step 4) missing, or the payment belongs to another user.
- `Unknown column` / Flyway checksum error after editing V1 -> never edit an applied migration; add `V3__...sql`, or for a throw-away dev DB drop `payment_db` and restart.
