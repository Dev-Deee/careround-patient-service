# careround-patient-service

Patients and their next-of-kin. HTTP 8084, gRPC 9090, DB `careround_patient_db`. Publishes `PATIENT_DISCHARGED`.

- **REST:** `/api/v1/patients` (create / status: DOCTOR or ADMIN; reads: any authenticated user),
  `/api/v1/patients/{patientPublicId}/next-of-kin`.
  - `GET /api/v1/patients?wardId=&status=&includeDischarged=false&page=0&size=20` → `{items, page, size, total}`; DISCHARGED
    excluded unless `status=DISCHARGED` or `includeDischarged=true`; sorted by bed number, last name, first name; size max 100.
    Without `page`/`size` the old bare array is returned (**deprecated**; same filters, capped at 100).
  - `GET /api/v1/patients?ids=<publicId,...>` → batch lookup (max 100, any status, unknown ids omitted).
  - PRD path `GET /wards/{wardId}/patients` → built as `GET /api/v1/patients?wardId=` (the gateway sends `/api/v1/wards/**`
    to ward-service).
  - Photo: `photo` is a free-text field stored as given (no upload or serving endpoint).
  - `POST /api/v1/patients` refuses `status: DISCHARGED` (400). `PATCH …/status` refuses `DISCHARGED` (409: use `/discharge`), and a discharged patient's status cannot change.
- **Discharge (FR-4.1, Phase 10c):** `POST /api/v1/patients/{publicId}/discharge`, no body. Only a DOCTOR whose token
  `assignedWardId` is the patient's ward (nurse, admin, another ward's doctor → 403).
  - patient-service asks round-service (gRPC `DischargeNoteService.HasCommittedDischargeNote`, port 9096) for a
    COMMITTED note with context DISCHARGE for this patient, committed at or after `admittedAt`. A draft, a note of
    another context or of another patient never counts. round-service unreachable or slow (deadline
    `app.grpc.deadline-ms`) → **503** and nothing changes: it fails closed.
  - No such note → 409. An active emergency episode (the patient is EMERGENCY, not RECOVERY) → 409. A status other
    than ADMITTED (e.g. TRANSFERRED) → 409. Already DISCHARGED → 200 with the stored result and no new event.
  - In one transaction, with the patient row locked (a concurrent second call waits, then returns the stored result):
    `status=DISCHARGED`, `dischargedAt`, `dischargedBy` (token sub), `dischargedFromWardId`, `dischargeNoteId`;
    `wardId` and `bedNumber` become null (the bed is released); one outbox row `PATIENT_DISCHARGED`.
  - Known limitation: the emergency check is answered by round-service before the row is locked, so an emergency
    declared in the milliseconds between that answer and the commit does not block the discharge.
  - `admittedAt` is set when a patient is created. Patients created before Phase 10c have none: any committed
    discharge note counts for them.
  - Afterwards the patient leaves the ward list and the staffing census; `GET /patients/{id}`, `?ids=` and
    `?wardId=&includeDischarged=true` (or `status=DISCHARGED`, matched on `dischargedFromWardId`) still return it.
- **Events (transactional outbox → Kafka, record key = outbox idempotency key, relay every 5 s, marked SENT after the
  broker's ack):** `PATIENT_DISCHARGED`, `schemaVersion` 1: `patientPublicId`, `wardId` (the ward discharged from),
  `dischargedAt`, `dischargedBy`, `dischargeNoteId`. Ids and times only. Key
  `patient-discharged:{patientPublicId}:{dischargedAt}`. Consumed by round-service (closes open reviews),
  care-task-service (cancels open tasks) and notification-service (stops overdue-task and
  medication alert ladders; an emergency alert keeps climbing).
- **Admission verifies the ward** with ward-service `WardExists`: unknown ward → 404, ward-service unreachable → 503
  (fails closed).
- **gRPC server (9090):** `PatientCensusService` — `GetAdmittedCount` (ADMITTED only), `PatientExists` (also returns
  the patient's `ward_id`, empty once discharged, and `status`), `GetPrimaryNextOfKin` (notification-service).
- **gRPC client:** round-service `localhost:9096` (`grpc.client.round-service.address`), the discharge gate.

## Errors

Every error uses the body `{"status", "error", "message", "timestamp"}`.

- A path no endpoint maps (e.g. a collection root with a trailing slash, or a wrong sub-path) → **404**
  `No endpoint <METHOD> <path>`. A wrong HTTP method on a mapped path → 405, unsupported content type → 415,
  malformed JSON → 400.
- Anything unexpected → 500 with a generic message; the exception is logged at ERROR with its stack trace.

## Audit log and access outside the ward (11b)

- **Another ward needs a reason.** Opening or changing a patient whose ward is not the caller's takes the header
  `X-Access-Reason` (5 to 500 characters). Without it: 403 with `"code": "REASON_REQUIRED"`, and nothing is read or changed; ask for
  a reason and repeat the request. With it the access is immediate and flagged for admins. Do not put clinical details in it.
  Admins have no ward, so they always need one. `app.break-glass.require-reason=false` only stops asking; flagging stays.
- A discharged patient is judged by the ward they left. If the ward cannot be found out, the access goes on and is flagged as
  "ward unknown".
- Creating a patient needs no reason; it is recorded as outside the ward if it is. Discharge is still refused (403) to a doctor of another ward.
- **Every change** leaves an entry in `audit_log_entries`, in the same transaction: no entry, no change. Reads inside the own ward
  leave one entry per person, ward and kind of data every 15 minutes; every read outside it leaves its own.
- Entries are chained by SHA-256 and numbered without gaps. The chain is checked every night (`app.audit.verify-cron`); its newest entry goes to
  the Kafka topic `audit.checkpoints` (kept for ever) every 5 minutes. A break is logged at ERROR with `AUDIT the chain is broken`.
- Admins: `GET /api/v1/patients/audit?flagged=true&patientId&actorId&from&to&page&size` and `GET /api/v1/patients/audit/verify`.
- `GET /api/v1/patients/audit/missed` and `missedWaiting` in the check are there as in round- and care-task-service, but stay empty: nothing in this service goes ahead without its entry.
- Entries hold ids only: no names, note text, phone numbers or codes.
- The database user the service uses should only be able to add rows to that table: `infra/up.sh` in the gateway repository creates it (`careround_patient_app`, see
  `infra/full/audit-user.sql`). Its tables then belong to the owner, who runs the migrations (`DB_MIGRATION_USERNAME`).

## Environment variables

Copy `.env.example` to `.env` (gitignored) and fill in real values. `main()` loads `.env` into system properties;
plain environment variables work too.

| Variable | Purpose |
|---|---|
| `DB_USERNAME` | Postgres user (infra of careround-api-gateway: careround-postgres) |
| `DB_PASSWORD` | Postgres password |
| `JWT_PUBLIC_KEY` | RSA public key used to verify access tokens; same value in every service. PEM on one line, `|` for newlines |
| `NOTIFICATION_GRPC_KEY` | Proves that notification-service is calling (activation links, one-time codes, family contacts). Random, 32+ characters, the same in auth-, patient- and notification-service; the service does not start without it |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka (infra of careround-api-gateway: careround-kafka) |
| `PATIENT_GRPC_BIND_ADDRESS` | address the gRPC server (9090) listens on; default `127.0.0.1`, this machine only. The calls carry no login: never publish the port |

## Run

Needs the infrastructure of careround-api-gateway (`infra/bootstrap.sh`: Postgres, Kafka, Redis) and a `.env`.

```bash
./mvnw clean package -DskipTests && java -XX:+ExitOnOutOfMemoryError -jar target/careround-patient-service-0.0.1-SNAPSHOT.jar
```

The whole system in containers: `careround-api-gateway/infra/up.sh`. After an `OutOfMemoryError` the service exits; its container is then started again.

**Database schema.** Flyway owns it (`src/main/resources/db/migration`); Hibernate only checks that it fits and the service does not start if it does not.
Change it with a new `V<n>__<what>.sql`, never by editing one that has run. A database from before Flyway is taken over as version 1 at the first start. Missing columns are no longer added by themselves: first run the last
version without Flyway once (`git log` before phase 12), with the manual SQL this README names, then this one.
If the service runs as a user who may not alter tables, set `DB_MIGRATION_USERNAME` and `DB_MIGRATION_PASSWORD` to the owner. Before the first start on an
empty database the owner has to run `ALTER DEFAULT PRIVILEGES GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO <service user>`. After that first start the owner
has to run `infra/full/audit-user.sql` from the gateway repository: without it the service user could change or remove audit entries.


Clients reach the REST API through the gateway on `http://localhost:8080`; the service port also works directly.

## Next-of-kin consent and verification (11a)

Family messages go only to the first contact, by priority, who is `VERIFIED` and has not revoked. Contacts from before 11a
are `PENDING`, so they are not messaged until they are verified. Endpoints for NURSE, DOCTOR and ADMIN:

| Endpoint | Does |
|---|---|
| `POST .../next-of-kin` | `phone` is stored as E.164 (`0803…` gets `app.phone.default-country-code`). The contact starts `PENDING`. |
| `POST .../next-of-kin/{id}/verification-code` | 202: sends a 6-digit code by SMS. 409 if already verified or the stored number is not E.164; 429 after one a minute, five a day per contact or ten a day per phone number; 503 if Redis is down. |
| `POST .../next-of-kin/{id}/verify` `{"code": "…"}` | The code the contact read back, which is their opt-in: `VERIFIED`. 400 when wrong; 409 after five wrong codes, ten minutes or one use. |
| `POST .../next-of-kin/{id}/revoke` | `REVOKED`: messages stop at once and an open code is void. The contact can be verified again later. |

Each opt-in is a row in `consent_records` (`subject`, `purpose`, `grantedAt`, `revokedAt`, `method`), kept after the contact
is removed. `NOK_VERIFICATION_REQUESTED` carries ids only. The code waits in Redis for at most ten minutes, notification-service
fetches it over gRPC (`GetNextOfKinVerification`), and only a BCrypt hash is stored here. It is never logged or returned.
