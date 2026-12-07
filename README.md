# Payment gateway

A Spring Boot API that validates a merchant's request, asks the acquiring bank for an authorisation decision and stores a masked payment for later lookup. Based on the [Checkout.com Java starter](https://github.com/cko-recruitment/payment-gateway-challenge-java) and its [assessment brief](https://github.com/cko-recruitment#assessment).

## Run locally

Use JDK 25. The project uses Spring Boot 4.2.0, springdoc 3.2.1 and Gradle 9.9.3. The Gradle wrapper downloads the build tools on first use. From the extracted project directory:

```sh
./gradlew check
docker compose up -d
./gradlew bootRun
```

Tests run independently of Docker. The gateway listens on port 8090. The supplied simulator listens on port 8080. Set `BANK_PAYMENTS_URL` to override its full endpoint URL. Interactive API documentation is available at <http://localhost:8090/swagger-ui/index.html>. Stop the application with Ctrl-C and the simulator with `docker compose down`. Use `gradlew.bat` on Windows.

## Tests

| Command | Runs |
|---|---|
| `./gradlew test` | Unit tests without Spring |
| `./gradlew integrationTest` | Spring and HTTP integration tests |
| `./gradlew check` | Both suites |

`./gradlew build` also runs both suites and packages the application. Unit tests live in `src/test/java`; integration tests live in `src/integrationTest/java`. Each task compiles and runs its own source set. Gradle writes separate reports under `build/reports/tests/test` and `build/reports/tests/integrationTest`.

## Try a payment

Use synthetic card data. The example submits GBP 25.00. Expiry is a future month.

```sh
curl -i http://localhost:8090/api/v1/payments \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, application/problem+json' \
  -d '{"card_number":"2222405343240001","expiry_month":4,"expiry_year":2099,"currency":"GBP","amount":2500,"cvv":"012"}'
```

A completed decision returns HTTP 201 and a `Location` header pointing to `http://localhost:8090/api/v1/payments/{paymentId}`. Copy the UUID from the response:

```sh
curl http://localhost:8090/api/v1/payments/16f88b94-719a-43a5-95b8-918393036640
```

Replace the example UUID with the one returned by your POST. A successful lookup returns HTTP 200 with the same seven fields shown below.

```json
{"id":"16f88b94-719a-43a5-95b8-918393036640","status":"Authorized","card_number_last_four":"0001","expiry_month":4,"expiry_year":2099,"currency":"GBP","amount":2500}
```

| Scenario | Gateway response |
|---|---|
| Card ends in an odd digit | 201, Authorized, retrievable by ID |
| Card ends in 2, 4, 6 or 8 | 201, Declined, retrievable by ID |
| Invalid merchant request | 400, problem details with payment_status Rejected. No bank call or payment ID |
| Bank unavailable (including card ending in 0), refused connection, or bank 429 | 503, outcome unknown |
| Bank connection/read timeout, or bank 504 | 504, outcome unknown |
| Bank responds with an invalid decision or another unexpected HTTP error | 502, outcome unknown |
| Unknown payment ID | 404 |
| Malformed payment ID | 400 |
| Unsupported HTTP method | 405, with an Allow header |
| Unsupported response media type | 406 |
| Unsupported request Content-Type | 415 |
| Unexpected internal failure | 500, with a generic safe explanation |

## Error responses

Application and Spring MVC errors use [RFC 9457 Problem Details](https://www.rfc-editor.org/rfc/rfc9457.html) with `Content-Type: application/problem+json`. Successful payment responses use `application/json`. Clients can advertise both media types in `Accept`.

Every problem contains `type`, `title`, numeric HTTP `status`, a human-readable `detail` and a stable application `code`. Invalid payment submissions also contain `payment_status: "Rejected"`. Lookup and bank errors omit this extension. The successful payment's `status` remains `Authorized` or `Declined`.

For example, submitting a zero amount returns HTTP 400:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "amount must be a positive integer in minor units",
  "code": "INVALID_PAYMENT",
  "payment_status": "Rejected"
}
```

Client error codes are `INVALID_PAYMENT`, `INVALID_REQUEST_BODY`, `INVALID_PAYMENT_ID` and `PAYMENT_NOT_FOUND`. Bank errors use `BANK_INVALID_RESPONSE`, `BANK_UNAVAILABLE` and `BANK_TIMEOUT`. Framework errors use HTTP status names such as `METHOD_NOT_ALLOWED`, `UNSUPPORTED_MEDIA_TYPE`, `NOT_ACCEPTABLE` and `NOT_FOUND`. Unexpected failures use `INTERNAL_SERVER_ERROR` without exposing exception details.

Field validation returns one failure in deterministic field-name order, identifying the missing field or invalid value. Once field constraints pass, expiry is checked against the UTC clock. JSON type errors identify a known field where Jackson provides its path; otherwise they explain the expected request-body format. Submitted values, raw bank responses and stack traces are excluded from problem details. Spring response headers, including `Allow` for 405 errors, are preserved.

## Design decisions

* **Request flow.** Payments are processed synchronously so the response includes the bank's decision. The controller handles HTTP, the service coordinates validation and storage, and the bank client handles the simulator's request format.
* **Validation.** Bean Validation defines the field rules. Both MVC and the service enforce them so direct service callers are also checked. Expiry must be strictly after the current UTC month, following the exercise wording. An injected `Clock` makes this rule testable.
* **Data types.** Card numbers and CVVs are strings to preserve leading zeroes. Amounts use integer minor units. Supported currencies are GBP, EUR and USD.
* **Storage.** Payments are kept in memory, as permitted by the brief. Stored records contain the last four card digits; full card numbers and CVVs are never retained.
* **Bank calls.** The client uses a two-second connection timeout and a three-second read timeout. Each submission makes one application-level authorisation attempt, with no automatic retries.
* **Logging.** Logs record payment IDs, decisions and bank failure categories. Full card numbers, CVVs and request/response bodies are excluded.

## Production limitations and future improvements

Payment history is lost on restart and is not shared between instances. The API assumes a single trusted merchant and has no authentication or access controls.

If the bank authorises a payment but its response is lost, or the gateway crashes before saving it, there may be no local record. Retrying can authorise the payment again because there is no idempotency support.

Before production, I would focus on:

* **Storage and retries.** Store attempts in a shared database before calling the bank, with idempotency keys scoped to the merchant. Use the bank's idempotency and reconciliation support to resolve uncertain results. A database transaction alone cannot make the bank call atomic with storage.
* **Diagnostics.** Add request IDs, metrics, tracing, health checks and alerts. Start by monitoring bank latency, timeouts and payments that need reconciliation.
* **Bank outages.** Use a circuit breaker to stop repeated calls to an unhealthy bank and fail quickly. Keep existing payment lookups available. A bank decline should be treated as a normal decision.
* **Access and overload.** Authenticate merchants and restrict access to their own payments. Use stateless API instances, shared storage and limits on incoming traffic, queued work and concurrent bank calls. Queues help absorb bursts, but processing still depends on the bank's capacity.

Background processing is an option if merchants can accept a delayed decision. A future API version could save the attempt and an outbox event in one transaction, then return 202 Accepted with a status URL in `Location`. GET would return 200 with `Pending` while work is queued or running, and `Unknown` when the bank outcome needs reconciliation. Workers must handle duplicate deliveries safely. Queue bank-supported payment tokens so raw card numbers and CVVs stay out of durable messages. Signed webhooks or controlled polling would report completion.

Load tests should cover normal traffic, bursts, slow bank responses and outages. Measure response times, completed payments and queue delays, and check recovery when dependencies return.

## Review the code

Start at `PaymentController`, then follow `PaymentService` into `HttpBankClient`. `Payment` is the masked record stored by `InMemoryPaymentRepository` and returned by both endpoints. `ApiExceptionHandler` maps validation and bank failures to HTTP errors.

Java sources were formatted with [google-java-format](https://github.com/google/google-java-format).

Unit tests cover validation and service behaviour. `PaymentControllerIntegrationTest` covers the API flow with a stubbed bank transport. `HttpBankClientIntegrationTest` checks the real HTTP client and read timeout against a local server. Both suites run without Docker.
