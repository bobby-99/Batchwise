# Batchwise | procurement API

Pharmacies submit a complete order against one distributor. Immediate all-or-nothing reservation gives the buyer a firm answer and a bounded hold. The seller alone sees lots, allocations and balances. Buyers can discover distributors and products. We avoid exposing rejection details that would reveal inventory counts.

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
```

## State machines

* Submit → RESERVED for 30 minutes. RESERVED → SHIPPED by seller, REJECTED by seller, CANCELLED by buyer or EXPIRED at deadline. All destinations terminal. Release holds except on shipment, which also reduces on-hand. No implied receipt at buyer. Recheck eligibility on shipment. After a recall the seller can reject the order. A sweep releases overdue reservations, and transitions check deadlines independently.
* ACTIVE ↔ QUARANTINED, either → RECALLED (terminal). Eligible through printed expiry date in India. Receipt creates a distinct lot. No adjustments, pricing, partial fulfillment, duplicate products or split shipments in v1.
* Login → active family → rotate single-use token until absolute seven-day expiry. Logout or token replay revokes the family. Access JWT lasts five minutes.

## HTTP surface

GET /auth/csrf, POST /auth/{login,refresh,logout}, GET /me, /products, /distributors, /batches, /orders, /orders/{id}, /actuator/health. POST /batches, /batches/{id}/{status}, /orders, /orders/{id}/{action}. Require Idempotency-Key on order mutations. Retain successful results per organisation indefinitely. Lists use zero-based page and size. Accounts, role assignments, organisations and products are operator provisioned. BUYER orders for a pharmacy, SELLER manages distributor inventory and fulfillment, VIEWER reads within its organisation.

## Isolation and access paths

Use separate migration, authentication and request credentials. Request role passes an opaque session capability transaction-locally. RLS resolves it against live sessions. Narrow owner functions mediate cross-tenant fulfillment and expiry. No arbitrary SQL from HTTP. PostgreSQL READ COMMITTED with blocking locks, no SKIP LOCKED on stock. A unique request key serializes retries. Order indexes support each participant's history and a partial deadline index supports cleanup. Batch owner/product/expiry/id supports ordered FEFO. Foreign key and unique indexes support allocation lookup, token rotation and catalog identity. Keep timestamps as timestamptz and API times UTC. Synthetic records only.
