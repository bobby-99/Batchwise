import { useState } from "react";
import { useQuery, useMutation } from "@tanstack/react-query";
import { auth, request, Failure, type Schema } from "./client";
import { Waiting, ErrorBox } from "./common";

const cases = [
  [
    "Last 50 units",
    "Twenty requests each ask for five units.",
    "Row locks let only ten orders take the last fifty units.",
    "lastFifty",
    "reservation",
  ],
  [
    "Replay a request",
    "Send one order three times with the same key.",
    "The stored response points to one order and one reservation.",
    "retries",
    "retries",
  ],
  [
    "Cross a tenant boundary",
    "A second pharmacy requests the first pharmacy’s order.",
    "The service and database keep the order hidden with a 404.",
    "foreignCommandsDeniedInSql",
    "tenant-isolation",
  ],
  [
    "Trace a recall",
    "Ship from one batch to two pharmacies and confirm one receipt.",
    "Recall blocks received stock and identifies units still in transit.",
    "recallRaces",
    "recall-tracing",
  ],
];
const base = "https://github.com/bobby-99/Batchwise/blob/main/";
type Event = {
  role: string;
  path: string;
  method: string;
  status: number;
  body?: unknown;
  result: unknown;
  key?: string;
};
async function run(index: number, log: (event: Event) => void) {
  const session = await auth<Schema["Run"]>("challenge");
  const order = {
    sellerId: session.sellerId,
    lines: [{ productId: "facade00-0000-4000-8000-000000000001", units: 5 }],
  };
  type Role = "buyer" | "other" | "seller";
  async function call<T>(
    role: Role,
    path: string,
    post = false,
    body?: unknown,
    key = crypto.randomUUID(),
    expected: number[] = [],
  ) {
    const method = post ? "POST" : "GET";
    const event = { role, path, method, body, key: post ? key : undefined };
    try {
      let status = 0;
      const result = await request<T>(
        path,
        {
          method,
          headers: post ? { "Idempotency-Key": key } : {},
          body: JSON.stringify(body),
        },
        session[role],
        (code) => (status = code),
      );
      log({ ...event, result, status });
      return result;
    } catch (e) {
      if (e instanceof Failure) {
        log({ ...event, result: e.response ?? e.message, status: e.code });
        if (expected.includes(e.code)) return null;
      }
      throw e;
    }
  }
  const stocks = () => call<Schema["Lot"][]>("seller", "/batches");
  const start = (await stocks())![0];
  const submit = (role: Role = "buyer", key = crypto.randomUUID()) =>
    call<Schema["Result"]>(
      role,
      "/orders",
      true,
      order,
      key,
      index === 0 ? [409] : [],
    );
  let passed = false;
  if (index === 0) {
    const answers = await Promise.all(
      Array.from({ length: 20 }, () => submit()),
    );
    passed = answers.filter(Boolean).length === 10;
  } else if (index === 1) {
    const key = crypto.randomUUID();
    const answers = await Promise.all([
      submit("buyer", key),
      submit("buyer", key),
      submit("buyer", key),
    ]);
    passed = new Set(answers.map((a) => a?.id)).size === 1;
  } else if (index === 2) {
    const existing = await submit();
    passed =
      (await call(
        "other",
        "/orders/" + existing!.id,
        false,
        undefined,
        undefined,
        [404],
      )) === null;
  } else {
    for (const role of ["buyer", "other"] as const) {
      const existing = await submit(role);
      const path = "/orders/" + existing!.id;
      const sent = await call<Schema["Result"]>("seller", path + "/ship", true);
      if (role === "buyer")
        await call(
          role,
          path + "/shipments/" + sent!.shipmentId + "/receive",
          true,
        );
    }
    await call("seller", "/batches/" + start.id + "/RECALLED", true);
    const affected = await call<Schema["Trace"][]>("seller", "/recalls");
    const held = await call<Schema["Lot"][]>("buyer", "/batches");
    passed =
      affected?.length === 2 &&
      affected.some((t) => t.received === 5) &&
      affected.some((t) => t.in_transit === 5) &&
      held?.[0].status === "RECALLED";
  }
  const orders = await call<Schema["Order"][]>("seller", "/orders");
  const after = (await stocks())![0];
  const count = orders!.length;
  const ok =
    passed &&
    start.on_hand === 50 &&
    start.reserved === 0 &&
    count === [10, 1, 1, 2][index] &&
    after.reserved === [50, 5, 5, 0][index] &&
    after.on_hand === (index === 3 ? 40 : 50) &&
    (index !== 3 || after.status === "RECALLED");
  return { ok, count, after };
}
export function Challenges() {
  const [index, set] = useState(0);
  const [events, record] = useState<Event[]>([]);
  const feature = useQuery({
    queryKey: ["features"],
    queryFn: () => request<{ demo: boolean }>("/auth/features"),
    retry: false,
  });
  const trial = useMutation({
    mutationFn: () => run(index, (e) => record((previous) => [...previous, e])),
  });
  const [title, first, second, test, decision] = cases[index];
  return (
    <section className="wrap detail work">
      <div className="eyebrow">Engineering checks</div>
      <h1>Try to break it</h1>
      <div className="workspaceNav">
        {cases.map(([label], i) => (
          <button
            key={label}
            disabled={trial.isPending}
            aria-pressed={i === index}
            onClick={() => {
              set(i);
              trial.reset();
              record([]);
            }}
          >
            {label}
          </button>
        ))}
      </div>
      <h2>{title}</h2>
      <p>
        {first}
        <br />
        {second}
      </p>
      <div className="flex flex-wrap gap-5">
        <a
          href={
            base +
            "backend/src/test/java/com/batchwise/ProcurementTest.java#:~:text=" +
            test
          }
        >
          Test · {test} ↗
        </a>
        <a href={base + "docs/DECISIONS.md#" + decision}>Decision record ↗</a>
      </div>
      {feature.isPending ? (
        <Waiting />
      ) : feature.error ? (
        <ErrorBox error={feature.error} retry={feature.refetch} />
      ) : feature.data?.demo ? (
        <button
          className="solid"
          disabled={trial.isPending}
          onClick={() => {
            record([]);
            trial.mutate();
          }}
        >
          Run check
        </button>
      ) : (
        <p className="blank">
          Public runs are switched off. You can still inspect the test and
          decision record.
        </p>
      )}
      {trial.isPending && <Waiting />}
      <ErrorBox error={trial.error} />
      {trial.data && (
        <div role="status" className="notice">
          <strong>
            {trial.data.ok ? "Check passed" : "Unexpected result"}
          </strong>{" "}
          · {trial.data.count} orders · {trial.data.after.on_hand} on hand ·{" "}
          {trial.data.after.reserved} held · {trial.data.after.status}
        </div>
      )}
      {events.length > 0 && (
        <section>
          <h2>Request log</h2>
          {events.map((event, i) => (
            <details key={i}>
              <summary>
                {event.method} {event.path} · {event.role} · {event.status}
              </summary>
              <pre>{JSON.stringify(event, null, 2)}</pre>
            </details>
          ))}
        </section>
      )}
    </section>
  );
}
