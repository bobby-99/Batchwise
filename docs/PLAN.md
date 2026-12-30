# Batchwise | procurement API

Pharmacies submit a complete order against one distributor. Immediate all-or-nothing reservation gives the buyer a firm answer and a bounded hold. Each organisation sees its own inventory. Sellers see planned allocations. Both participants see dispatched batch IDs. Buyers can discover distributors and products. We avoid exposing rejection details that would reveal inventory counts.

## Entity relationships

```mermaid
erDiagram
 org ||--o{ account : employs
 account ||--o{ session_family : opens
 session_family ||--|{ refresh_token : rotates
 org ||--o{ purchase_order : buys
 org ||--o{ purchase_order : sells
 org ||--o{ request_key : scopes
 org ||--o{ batch : owns
 product ||--o{ batch : identifies
 batch ||--o{ ledger : records
 batch ||--o{ allocation : supplies
 purchase_order ||--|{ allocation : reserves
 purchase_order ||--|{ order_line : requests
 product ||--o{ order_line : specifies
 purchase_order ||--o{ shipment : dispatches
 shipment ||--|{ shipment_line : contains
 batch ||--o{ shipment_line : supplies
 batch o|--o{ batch : derived
 batch ||--o{ recall_recipient : traces
 org ||--o{ recall_recipient : acknowledges
 org ||--o{ outbox : addressed
 outbox ||--o| notification : delivered
```

## State machines

* Submit reserves every requested unit or fails atomically. Before first dispatch, RESERVED expires after 30 minutes. Buyer cancellation, seller rejection or expiry releases the hold. The seller can dispatch all remaining units via /ship or specify distinct allocated batches and positive quantities via /shipments. No backorders.
* A partial dispatch enters PARTIALLY_SHIPPED. Further shipments can exhaust the hold and enter SHIPPED. The original deadline is historical after first shipment. Seller close enters CLOSED, buyer cancellation enters CANCELLED. Both release only the remainder. Prior shipments remain receivable in either state. Legacy SHIPPED orders use the order UUID and creation timestamp as a synthetic shipment because dispatch timestamps were unavailable.
* Buyer confirmation is once per whole shipment. Repeat the same key for a replay. A different key after confirmation conflicts. Distinct supplier lots stay distinct even with identical printed numbers. Repeated receipts of a source lot aggregate at that pharmacy. No returns or credit notes.
* ACTIVE and QUARANTINED can switch or enter terminal RECALLED. Eligibility includes the printed expiry date in India. Recall blocks shipments of that lot and flags remaining holds. Receive even after recall into blocked inventory. Acknowledgement is once per recipient and source, independent of receipt. The risk list includes expired and blocked lots with positive stock.
* Login → active family → rotate single-use token until absolute seven-day expiry. Logout or token replay revokes the family. Access JWT lasts five minutes.

## HTTP surface

See [OpenAPI](openapi.yaml) for payloads. POST /orders/{id}/shipments, /orders/{id}/shipments/{sid}/receive and /orders/{id}/close use the existing order key rules. GET /recalls, /notifications and /expiry-risk are paginated. POST /recalls/{id}/acknowledge uses the source UUID. Demo mode enables POST /auth/demo/{role} with CSRF and POST /demo/reset with a demo bearer token. One active shared scenario per database rotates on reset. Old demo records remain for audit. The per-process limit is twenty combined sessions and resets per rolling-start 60-second window.

GET /auth/csrf, POST /auth/{login,refresh,logout}, GET /me, /products, /distributors, /batches, /orders, /orders/{id}, /actuator/health. POST /batches, /batches/{id}/{status}, /orders, /orders/{id}/{action}. Require Idempotency-Key on order mutations. Retain successful results per organisation indefinitely. Lists use zero-based page and size. Accounts, role assignments, organisations and products are operator provisioned. BUYER orders for a pharmacy, SELLER manages distributor inventory and fulfillment, VIEWER reads within its organisation.

## Isolation and access paths

Use separate migration, authentication and request credentials. Request role passes an opaque session capability transaction-locally. RLS resolves it against live sessions. Narrow owner functions mediate cross-tenant fulfillment and expiry. No arbitrary SQL from HTTP. PostgreSQL READ COMMITTED with blocking locks, no SKIP LOCKED on stock. A unique request key serializes retries. Order indexes support each participant's history and a partial deadline index supports cleanup. Batch owner/product/expiry/id supports ordered FEFO. Foreign key and unique indexes support allocation lookup, token rotation and catalog identity. Keep timestamps as timestamptz and API times UTC. Synthetic records only.


The shipment order index supports history. The reverse shipment-line index locates recall recipients. The source and owner constraint serialises accumulated pharmacy receipts. Partial indexes cover expiry risk and unpublished work. The tenant inbox index supports descending time pagination. Domain triggers capture before and after JSON for business rows. Background operations have a null actor. Authentication credentials are excluded.

See [decisions and replay](DECISIONS.md), [authorisation review](AUTHORIZATION.md) and [local measurements](LOAD.md).

## Browser and reviewer runs

The public landing, order and trace examples are labelled fixtures. Signed-in screens and the four checks use real HTTP calls through a same-origin Pages Function. No background polling. The workspace caches reads for 30 seconds, refreshes on command success and provides manual refresh. Access tokens stay in memory. Tabs coordinate cookie mutations with Web Locks. A page reload needs the original actor ID in session storage and a successful cookie rotation.

GET /audit pages a limited change projection using audit_history for organisation, descending time and ID. GET /auth/features advertises the demo flag. POST /auth/challenge creates one challenge_run with a distinct distributor and two pharmacies, one lot and three five-minute credentials. Each run has independent stock. At 200 runs or 150 counted writes per run the system refuses further work. The shared practice pair is separate and capped at 100 scenarios with 600 counted writes per pair. These are lifetime limits on retained examples. Retire the isolated demo database when exhausted. No scheduled deletion of audit records.
