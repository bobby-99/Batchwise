# Authorisation review

All business endpoints require bearer authentication. Tenants.run binds the capability and checks subject, revocation, organisation and expiry within the transaction. The request pool uses bw_app. Table owners alone bypass row policies in the following trusted routines. The tests functionAndTableGrants and foreignCommandsDeniedInSql check the definer allowlist, trusted search paths and forbidden operations against PostgreSQL.

## HTTP

| Method and resource | Enforcement |
|---|---|
| GET /actuator/health and /auth/csrf | Public health summary and cookie-bound masked token |
| POST /auth/login, /auth/refresh, /auth/logout | CSRF, bcrypt or possession of refresh cookie, family lock on rotation and replay revocation |
| POST /auth/demo/{role} | Disabled by default, CSRF, fixed role enum, shared rate budget, active demo accounts only |
| POST /demo/reset | Feature flag, demo bearer, current scenario membership and rate budget |
| GET /me, /products, /distributors | Own identity, shared products, scenario-filtered distributor directory |
| GET /batches, /expiry-risk, /notifications | Explicit organisation filter plus owner policies, including viewer reads |
| POST /batches and /batches/{id}/{status} | Distributor seller, owner check and terminal recall |
| GET /orders and /orders/{id} | Either participant, allocations limited to seller |
| POST /orders | Pharmacy buyer, matching scenario, all-or-nothing reservation |
| POST /orders/{id}/ship and /shipments | Seller participant, allocated lots only, live eligibility and remaining balance |
| POST /orders/{id}/reject and /close | Seller participant, respectively before and after partial shipment |
| POST /orders/{id}/cancel and /shipments/{sid}/receive | Buyer participant, shipment must belong to the order |
| GET /recalls | Seller sees recipients of its batches, pharmacy sees its own notices |
| POST /recalls/{id}/acknowledge | Buyer named on recipient row, duplicate acknowledgements produce no further writes |

## SQL execution

| Security definer functions | Authority and checks |
|---|---|
| actor, identity_info, tenant | actor is internal. Only projected identity and tenant are callable by requests. Capability hash and live deadlines gate both. |
| directory, compatible, check_scenario | Filter suppliers and reject cross-scenario orders at insert. Only directory exposed. |
| receive, mark | Seller membership, own lot and date or state checks. Intake clears any supplied order context. |
| reserve, reserve_internal | Public request entry rejects SQL null and nonarrays. Owner-only implementation checks buyer, supplier and FEFO under locks. |
| dispatch, confirm_receipt | Authorised order side and row lock. Shipment identity and line constraints prevent excess dispatch or duplicate receipt. |
| finish, expire_one | Party-specific transitions. Expiry is system-wide maintenance limited to overdue untouched orders. No caller-selected premature expiry. |
| propagate_recall, recall_flag, acknowledge | Trigger only, participant-only aggregate flag, recipient-only acknowledgement respectively. |
| record_delta, audit_change, emit_event | Trigger only. No application DML grants on ledger, audit, outbox or notification. |
| claim_events, confirmed, lag_seconds | Publisher only. Lease pending IDs, mark broker confirmation and report aggregate age. |
| deliver | Consumer only, known version and ID required. Canonical tenant from database and unique effect. |
| start_scenario, demo_account | Owner-only creation, bw_auth alone resolves the two fixed demo roles. |
| is_demo, reset_demo | Active scenario membership, explicit buyer or seller on reset. Revokes only those sessions. |
| open_challenge | bw_auth only. Fixed fake data, advisory lock and lifetime limit. No direct application grants on challenge_run. |
| compatible | Internal directory and order validation. Challenge pharmacies may order only from the supplier assigned to their run. |
| limit_examples | Trigger only. Charges session, refresh and audit inserts to the owning example under a row lock. |
| history | bw_app only. Filters by tenant() before projecting change metadata. Raw audit JSON stays private. |

GET /audit requires an authenticated account and applies a second organisation predicate in the service. GET /auth/features exposes a boolean. POST /auth/challenge requires CSRF and demo mode and permits eight starts per minute per address. It issues no refresh cookie. The Pages Function forwards only selected headers, requires a matching Origin on POST and overwrites visitor identity using the edge address. Configure PROXY_SECRET on both ends before public use. With it set, direct requests cannot select another bucket. Untrusted demo traffic is refused and direct login uses the connection peer. Limits reset at restart and apply per instance.

V11 restricts updates to pending request keys, removes public execution of legacy trigger helpers, prevents arbitrary intake ledger attribution and makes acknowledgement retries side-effect free. Treat migration and authentication credentials as privileged. The consumer and publisher have separate logins and no business table access. Demo data is shared by demo visitors. Reset archives the old pair and old records continue to consume storage.
