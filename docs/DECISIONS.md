# Batchwise decisions

## Reservation

Two buyers can both see the last pack before either commits. Submit locks eligible lots in product, expiry and ID order and reserves the entire basket atomically. A hot lot makes other buyers wait. The lastFifty test starts 100 buyers against 50 units and reconciles the resulting balance.

## Retries

A dropped response after commit leaves the browser uncertain. A unique organisation and request key serialises concurrent attempts. The stored command fingerprint prevents a key from being reused for different content. Keeping the original result consumes space. The retries test checks duplicate and conflicting submissions.

## Tenant isolation

A guessed order ID must reveal nothing about a different pharmacy. Services check the participant and PostgreSQL enforces row policies with a transaction-local capability. Cross-organisation operations need narrowly scoped owner functions. The foreignCommandsDeniedInSql test uses the actual restricted role.

## Partial fulfilment

Two packers can read the same remaining quantity. Independent decrements could ship more units than the customer reserved. Lock the order first, then its remaining source lots in product, expiry and UUID order. Require a positive quantity per distinct allocated lot. Update allocation.shipped, immutable shipment lines, ledger and state together. A single order serialises packers, and the outstanding quantity after first dispatch needs explicit closure. The concurrentDispatch test races eight requests for three units against eight held units and checks that closure frees the final two.

## Recall tracing

A receipt that copies a stale ACTIVE value could create usable recalled stock. A separately maintained recipient list could miss a dispatch. All three writers lock the source batch. The recall trigger blocks derived stock and registers every committed recipient while holding that lock. A later receipt copies RECALLED. Trace totals come from actual shipment lines. A computed flag on open holds avoids acquiring order locks in reverse order. This keeps stock unavailable until cancellation, rejection, expiry or close. The recallRaces test repeats a three-way collision twelve times, checks outstanding quantities and blocked stock, and retries acknowledgement.

## Messaging

Writing directly to RabbitMQ can create a notification for a rolled-back order or lose a committed change during an outage. Database triggers insert versioned facts in the same transaction. A leased relay publishes persistent version and event ID envelopes, with mandatory routing and publisher confirms. The consumer resolves the canonical event inside PostgreSQL and commits one notification per event before acknowledging. Duplicate delivery costs another lookup. A hot backlog drains slowly under the free-tier budget. The durableNotifications test stops and restarts a real broker, repeats an event, and checks poison delivery. lateFailureRollsBackEveryWrite checks the event and audit counts after an injected failure.

### Operations and replay

Provision the bw_publisher and bw_consumer LOGIN roles before V8. Use unique passwords, no memberships, no ownership and no BYPASSRLS. Store PUBLISHER_PASSWORD, CONSUMER_PASSWORD and AMQP_URL in the service environment. Set BROKER_ENABLED=true for delivery. Use an amqps URI with encoded credentials and vhost for hosted brokers. With delivery disabled, business transactions still write outbox rows.

One instance holds one connection and two channels. Every minute the publisher checks queue depth, pauses at 900 ready messages combined, then leases at most six rows. This bounds normal publishing to 267,840 messages per 31 days on a single continuously running instance. Allow headroom for deliveries, replay and failures. Review the [CloudAMQP plan](https://www.cloudamqp.com/plans/) before scaling. A missed confirm leaves the row eligible after a delay rising from one minute to thirty. Outages can last indefinitely. Application sleep pauses work. Confirmed queued messages use persistent delivery and durable queues.

Each delivery gets three processing attempts. The consumer publishes failures to batchwise.notifications.v1.dead and waits for confirmation before acknowledging the original. Use the broker management console to inspect dead letters. After correcting the cause, use a shovel with on-confirm acknowledgement from that queue to batchwise.notifications.v1 in the same vhost, or replay a single known event as follows. With operator credentials confirm its notification is absent, then run the following with the UUID bound to the psql variable event.

    UPDATE outbox SET published=NULL, retry_at=now(), attempts=0
    WHERE id=:'event' AND NOT EXISTS (SELECT FROM notification WHERE event_id=outbox.id);

Check notification.event_id and remove the matching dead letter only after confirming delivery. Never replay a malformed envelope blindly. Watch the Micrometer gauges batchwise.outbox.lag.seconds and batchwise.dead.letters when the relay is enabled. The latter samples ready dead letters at each tick. Keep metrics behind internal monitoring.
