import { useState, type ReactNode } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import {
  api,
  cache,
  list,
  login,
  logout,
  short,
  state,
  when,
  request,
  type Schema,
} from "./client";
import {
  ErrorBox,
  Feedback,
  Waiting,
  Records,
  Cells,
  useCommand,
} from "./common";
import {
  ArrowRight,
  PackageOpen,
  Store,
  Truck,
  ShieldCheck,
} from "lucide-react";

type Actor = Schema["Actor"];
type Lot = Schema["Lot"];
type Detail = Schema["Detail"];
const sku = (products: Schema["Named"][], id: string) =>
  products.find((p) => p.id === id)?.name ?? short(id);
const formatDate = (v: string) =>
  new Date(v + "T00:00:00Z").toLocaleDateString("en-GB", {
    timeZone: "UTC",
    dateStyle: "medium",
  });
const pages: Record<string, string> = {
  orders: "Orders",
  new: "Create order",
  catalogue: "Catalogue",
  inventory: "Inventory",
  risk: "Expiry risk",
  recalls: "Recalls",
  notifications: "Notifications",
  audit: "Audit history",
};

export function Login() {
  const feature = useQuery({
    queryKey: ["features"],
    queryFn: () => request<{ demo: boolean }>("/auth/features"),
  });
  const session = useMutation({
    mutationFn: login,
    onSuccess: (me) => {
      cache.setQueryData(["identity"], me);
      location.hash = "work/orders";
    },
  });
  return (
    <div className="wrap work detail signin">
      <div>
        <div className="eyebrow">Secure workspace</div>
        <h1>Sign in</h1>
        <p>
          Use your pharmacy or distributor account. Your organisation determines
          which orders and stock you can access.
        </p>
        <form
          onSubmit={(e) => {
            e.preventDefault();
            const data = new FormData(e.currentTarget);
            session.mutate({
              email: String(data.get("email")),
              password: String(data.get("password")),
            });
          }}
        >
          <label>
            Email
            <input name="email" type="email" autoComplete="username" required />
          </label>
          <label>
            Password
            <input
              name="password"
              type="password"
              required
              autoComplete="current-password"
            />
          </label>
          <button className="solid" disabled={session.isPending}>
            Sign in <ArrowRight size={17} />
          </button>
          {session.isPending && <Waiting />}
          {session.error && (
            <p role="alert">
              {session.error.message.includes("sign in again")
                ? "Email or password was not recognised."
                : session.error.message}
            </p>
          )}
        </form>
        {feature.data?.demo && (
          <section>
            <h2>Shared practice workspace</h2>
            <div className="flex gap-4">
              {(["BUYER", "SELLER"] as const).map((role) => (
                <button
                  key={role}
                  className="outline"
                  disabled={session.isPending}
                  onClick={() => session.mutate(role)}
                >
                  Try {state(role)}
                </button>
              ))}
            </div>
          </section>
        )}
      </div>
      <figure>
        <img alt="" src="/apothecary.png" />
      </figure>
    </div>
  );
}

export function Workspace({ hash }: { hash: string }) {
  const [, section = "orders", id] = hash.split("/");
  const me = useQuery({
    queryKey: ["identity"],
    queryFn: () => api<Actor>("/me"),
  });
  const end = useMutation({
    mutationFn: logout,
    onSuccess: () => {
      location.hash = "login";
    },
  });
  if (me.isPending)
    return (
      <div className="wrap detail">
        <Waiting />
      </div>
    );
  if (me.error)
    return (
      <div className="wrap detail">
        <ErrorBox error={me.error} retry={me.refetch} />
      </div>
    );
  const actor = me.data;
  const canBuy = actor.permission === "BUYER";
  const title =
    section === "inventory" && actor.kind === "PHARMACY"
      ? "Pharmacy stock"
      : pages[section];
  return (
    <div className="wrap detail work">
      <div className="flex items-center justify-between gap-3">
        <span className="eyebrow">
          {actor.kind} · {state(actor.permission)} · {short(actor.org)}
        </span>
        <button onClick={() => end.mutate()} disabled={end.isPending}>
          Sign out
        </button>
      </div>
      <ErrorBox error={end.error} />
      <div className="workspaceNav">
        {Object.entries(pages).map(([key, name]) =>
          key === "new" && !canBuy ? null : (
            <a
              key={key}
              href={"#work/" + key}
              aria-current={section === key ? "page" : undefined}
            >
              {key === "inventory" && actor.kind === "PHARMACY"
                ? "Pharmacy stock"
                : name}
            </a>
          ),
        )}
      </div>
      <div className="sectionhead">
        <h1>{id ? "Order " + short(id) : title}</h1>
        <button
          className="outline"
          onClick={() => cache.invalidateQueries({ queryKey: ["workspace"] })}
        >
          Refresh
        </button>
      </div>
      {section === "new" && !canBuy ? (
        <p role="alert">Only pharmacy buyers can create orders.</p>
      ) : (
        <Screen actor={actor} section={section} id={id} />
      )}
    </div>
  );
}

type ViewProps = { actor: Actor; section: string; id?: string };
function Screen({ actor, section, id }: ViewProps) {
  const [page, setPage] = useState(0);
  const [days, horizon] = useState(30);
  const query = useQuery({
    queryKey: ["workspace", actor.user, section, id, page, days],
    queryFn: async () => {
      const paged = "?page=" + page + "&size=20";
      if (section === "audit")
        return { audit: await api<Schema["Audit"][]>("/audit" + paged) };
      if (section === "notifications")
        return {
          messages: await api<Schema["Notification"][]>(
            "/notifications" + paged,
          ),
        };
      if (section === "orders" && !id)
        return { orders: await api<Schema["Order"][]>("/orders" + paged) };
      const products = await list<Schema["Named"]>("/products");
      if (section === "catalogue" || section === "new")
        return {
          products,
          distributors: await list<Schema["Named"]>("/distributors"),
        };
      const lots = await list<Lot>(
        section === "risk" ? "/expiry-risk?days=" + days : "/batches",
      );
      if (id)
        return { products, lots, order: await api<Detail>("/orders/" + id) };
      if (section === "recalls")
        return {
          lots,
          products,
          traces: await list<Schema["Trace"]>("/recalls"),
        };
      return { lots, products };
    },
  });
  if (query.isPending) return <Waiting />;
  if (query.error)
    return <ErrorBox error={query.error} retry={query.refetch} />;
  const d = query.data;
  function table(headers: string[], rows: ReactNode[][], empty: string) {
    return (
      <>
        <Records headers={headers} empty={empty}>
          {rows.map((values, i) => (
            <Cells key={i} names={headers} values={values} />
          ))}
        </Records>
        {(page > 0 || rows.length === 20) && (
          <div className="actions flex gap-4">
            <button disabled={!page} onClick={() => setPage(page - 1)}>
              Previous
            </button>
            Page {page + 1}
            <button
              disabled={rows.length < 20}
              onClick={() => setPage(page + 1)}
            >
              Next
            </button>
          </div>
        )}
      </>
    );
  }
  if (d.audit)
    return table(
      ["Time", "Action", "Record", "Actor", "Change"],
      d.audit.map((r) => [
        when(r.occurred_at),
        state(r.action_name.replace(".", " · ")),
        short(r.subject),
        r.actor_uuid ? short(r.actor_uuid) : "System",
        [r.previous, r.current_value].filter(Boolean).join(" → ") || "Recorded",
      ]),
      "No activity for this organisation.",
    );
  if (d.messages)
    return table(
      ["Time", "Notification", "Record"],
      d.messages.map((m) => [
        when(m.created),
        state(m.kind.replace(".", " · ")),
        m.kind.startsWith("order.") ? (
          <a href={"#work/orders/" + m.subject}>{short(m.subject)}</a>
        ) : (
          short(m.subject)
        ),
      ]),
      "No notifications yet.",
    );
  if (d.orders)
    return table(
      ["Order", "Placed", "Status", "Counterparty"],
      d.orders.map((o) => [
        <a href={"#work/orders/" + o.id}>{short(o.id)} →</a>,
        when(o.created),
        <span className={"tag " + (o.recall_blocked ? "danger" : "")}>
          {state(o.state)}
          {o.recall_blocked ? " · recall" : ""}
        </span>,
        short(actor.org === o.buyer_org_id ? o.seller_org_id : o.buyer_org_id),
      ]),
      "No orders yet.",
    );
  const products = d.products ?? [];
  if (d.distributors) {
    if (!products.length)
      return <p className="blank">The catalogue is empty.</p>;
    if (section === "new")
      return <Create products={products} distributors={d.distributors} />;
    return (
      <div>
        {products.map((p) => (
          <div key={p.id} className="rule">
            <strong>{p.name}</strong>
            <span>{short(p.id)}</span>
          </div>
        ))}
      </div>
    );
  }
  const lots = d.lots ?? [];
  if (d.order)
    return (
      <LiveOrder
        actor={actor}
        order={d.order}
        lots={lots}
        products={products}
      />
    );
  if (d.traces) return <Trace actor={actor} traces={d.traces} lots={lots} />;
  return (
    <Stock
      lots={lots}
      products={products}
      actor={actor}
      risk={section === "risk"}
      days={days}
      horizon={horizon}
    />
  );
}

type Named = Schema["Named"];
function Create({
  products,
  distributors,
}: {
  products: Named[];
  distributors: Named[];
}) {
  const cmd = useCommand();
  const [lines, set] = useState(1);
  if (!distributors.length)
    return <p className="blank">No distributors available.</p>;
  return (
    <form
      className="panel"
      onSubmit={(e) => {
        e.preventDefault();
        const data = new FormData(e.currentTarget);
        const rows = data
          .getAll("sku")
          .map((productId, i) => ({
            productId: String(productId),
            units: Number(data.getAll("units")[i]),
          }));
        if (new Set(rows.map((r) => r.productId)).size !== rows.length) {
          window.alert("Combine duplicate products into one line.");
          return;
        }
        const body: Schema["Submit"] = {
          sellerId: String(data.get("seller")),
          lines: rows,
        };
        cmd.mutate(
          { path: "/orders", body },
          { onSuccess: (r) => (location.hash = "work/orders/" + r.id) },
        );
      }}
    >
      <label>
        Distributor
        <select name="seller">
          {distributors.map((x) => (
            <option value={x.id} key={x.id}>
              {x.name}
            </option>
          ))}
        </select>
      </label>
      {Array.from({ length: lines }, (_, i) => (
        <div key={i} className="inputs">
          <label>
            Product {i + 1}
            <select defaultValue={products[i].id} name="sku">
              {products.map((p) => (
                <option value={p.id} key={p.id}>
                  {p.name}
                </option>
              ))}
            </select>
          </label>
          <label>
            Units
            <input
              type="number"
              name="units"
              min={1}
              max={Number.MAX_SAFE_INTEGER}
              required
            />
          </label>
        </div>
      ))}
      <div className="flex gap-4">
        {lines < Math.min(100, products.length) && (
          <button type="button" onClick={() => set(lines + 1)}>
            + Add line
          </button>
        )}
        {lines > 1 && (
          <button type="button" onClick={() => set(lines - 1)}>
            Remove last line
          </button>
        )}
      </div>
      <p>
        All lines must be available. The first shipment is due within 30
        minutes.
      </p>
      <button className="solid" disabled={cmd.isPending}>
        Reserve order
      </button>
      <Feedback command={cmd} />
    </form>
  );
}

function Stock({
  lots,
  products,
  actor,
  risk,
  days,
  horizon,
}: {
  lots: Lot[];
  products: Named[];
  actor: Actor;
  risk: boolean;
  days: number;
  horizon: (d: number) => void;
}) {
  const seller = actor.permission === "SELLER" && !risk;
  const cmd = useCommand();
  const [skuId, choose] = useState("");
  const names = [
    "Batch",
    "Product",
    "Expiry",
    "On hand",
    "Held",
    "Status",
    ...(seller ? ["Actions"] : []),
  ];
  const today = new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Asia/Kolkata",
  }).format(new Date());
  const eligible = lots.filter(
    (b) => b.status === "ACTIVE" && b.expiry >= today && b.on_hand > b.reserved,
  );
  const ids = [...new Set(eligible.map((b) => b.product_id))];
  const series = eligible.filter(
    (b) => b.product_id === (ids.includes(skuId) ? skuId : ids[0]),
  );
  const age = (b: Lot) => (Date.parse(b.expiry) - Date.parse(today)) / 86400000;
  const end = Math.max(1, ...series.map(age));
  return (
    <>
      {risk && (
        <label>
          Include expired stock and lots expiring within
          <select value={days} onChange={(e) => horizon(+e.target.value)}>
            {[7, 30, 60, 90, 180, 365].map((x) => (
              <option key={x} value={x}>
                {x} days
              </option>
            ))}
          </select>
        </label>
      )}
      {seller && products.length > 0 && (
        <details>
          <summary>+ Add batch</summary>
          <form
            className="panel"
            onSubmit={(e) => {
              e.preventDefault();
              const form = e.currentTarget;
              const data = new FormData(form);
              cmd.mutate(
                {
                  path: "/batches",
                  body: {
                    ...Object.fromEntries(data),
                    units: Number(data.get("units")),
                  },
                },
                { onSuccess: () => form.reset() },
              );
            }}
          >
            <label>
              Product
              <select name="productId">
                {products.map((x) => (
                  <option key={x.id} value={x.id}>
                    {x.name}
                  </option>
                ))}
              </select>
            </label>
            <label>
              Batch number
              <input name="number" maxLength={80} required />
            </label>
            <label>
              Expiry
              <input name="expiry" min={today} type="date" required />
            </label>
            <label>
              Units
              <input
                name="units"
                type="number"
                min={1}
                max={Number.MAX_SAFE_INTEGER}
                required
              />
            </label>
            <button disabled={cmd.isPending} className="solid">
              Save batch
            </button>
          </form>
        </details>
      )}
      <Feedback command={cmd} />
      {series.length > 0 && !risk && (
        <div className="shelf">
          <div className="shelfhead">
            <h2>Shelf-life timeline</h2>
            <select
              aria-label="Timeline product"
              value={series[0].product_id}
              onChange={(e) => choose(e.target.value)}
            >
              {ids.map((id) => (
                <option value={id} key={id}>
                  {sku(products, id)}
                </option>
              ))}
            </select>
          </div>
          {series.map((b, i) => (
            <div className="plot" key={b.id}>
              <span>{b.number}</span>
              <span className="ruler">
                <span
                  className={"life " + (age(b) <= 30 ? "amber" : "")}
                  style={{ width: Math.max(1, (age(b) * 85) / end) + "%" }}
                />
              </span>
              <span>
                {age(b)}d {i === 0 ? "· First" : ""}
              </span>
            </div>
          ))}
        </div>
      )}
      <Records
        headers={names}
        empty={
          risk ? "No stock in this expiry window." : "No batches in stock."
        }
      >
        {lots.map((b) => (
          <Cells
            key={b.id}
            names={names}
            values={[
              b.number,
              sku(products, b.product_id),
              <span className={age(b) <= 30 ? "soon" : ""}>
                {formatDate(b.expiry)}
              </span>,
              b.on_hand,
              b.reserved,
              <span
                className={"tag " + (b.status === "RECALLED" ? "danger" : "")}
              >
                {state(b.status)}
              </span>,
              ...(seller
                ? [
                    b.status === "RECALLED" ? (
                      <a href="#work/recalls">Trace</a>
                    ) : (
                      <div className="flex flex-wrap gap-3">
                        {[
                          b.status === "ACTIVE" ? "QUARANTINED" : "ACTIVE",
                          "RECALLED",
                        ].map((status) => (
                          <button
                            className={
                              status === "RECALLED" ? "destructive" : ""
                            }
                            disabled={cmd.isPending}
                            key={status}
                            onClick={() => {
                              if (
                                status !== "RECALLED" ||
                                confirm(
                                  "Recall " +
                                    b.number +
                                    " permanently and block all derived stock?",
                                )
                              )
                                cmd.mutate({
                                  path: "/batches/" + b.id + "/" + status,
                                });
                            }}
                          >
                            {status === "ACTIVE"
                              ? "Release"
                              : status === "RECALLED"
                                ? "Recall"
                                : "Quarantine"}
                          </button>
                        ))}
                      </div>
                    ),
                  ]
                : []),
            ]}
          />
        ))}
      </Records>
    </>
  );
}

function LiveOrder({
  actor,
  order,
  lots,
  products,
}: {
  actor: Actor;
  order: Detail;
  lots: Lot[];
  products: Named[];
}) {
  const cmd = useCommand();
  const shipments = order.shipments ?? [];
  const total = order.lines.reduce((n, x) => n + x.units, 0);
  const shipped = shipments.reduce((n, x) => n + (x.units ?? 0), 0);
  const path = "/orders/" + order.id;
  const seller = actor.permission === "SELLER",
    buyer = actor.permission === "BUYER";
  const partial = order.state === "PARTIALLY_SHIPPED";
  const active = partial || order.state === "RESERVED";
  const allocation = order.allocations ?? [];
  const lot = (id?: string) =>
    lots.find((b) => b.id === id || b.source_batch_id === id);
  const names = ["Batch", "Expiry", "Shipped", "Held"];
  const ids = [...new Set(shipments.map((x) => x.id))];
  return (
    <>
      <div className="flex flex-wrap items-center gap-4">
        <span className="tag">{state(order.state)}</span>Placed{" "}
        {when(order.created)}
        {order.state === "RESERVED" && (
          <span>Reserve until {when(order.deadline)}</span>
        )}
      </div>
      <div className="route">
        <div>
          <PackageOpen />
          <div>
            <small>Distributor</small>
            {short(order.seller_org_id)}
          </div>
        </div>
        <span className="dashes">
          <ArrowRight />
        </span>
        <div>
          <Store />
          <div>
            <small>Pharmacy</small>
            {short(order.buyer_org_id)}
          </div>
        </div>
      </div>
      {order.recall_blocked && (
        <p className="tag danger">Recalled stock blocks this order</p>
      )}
      <Feedback command={cmd} />
      <div className="ordergrid">
        <section>
          <h2>Order lines</h2>
          {order.lines.map((x) => (
            <div className="sectionhead" key={x.product_id}>
              <strong>{sku(products, x.product_id)}</strong>
              <span>{x.units} units</span>
            </div>
          ))}
          {allocation.length > 0 && (
            <>
              <h2>Batch allocation</h2>
              <Records headers={names}>
                {allocation.map((x) => (
                  <Cells
                    names={names}
                    key={x.batch_id}
                    values={[
                      lot(x.batch_id)?.number ?? short(x.batch_id),
                      lot(x.batch_id)?.expiry ?? "—",
                      x.shipped,
                      active ? x.units - (x.shipped ?? 0) : 0,
                    ]}
                  />
                ))}
              </Records>
            </>
          )}
          {active && seller && (
            <form
              onSubmit={(e) => {
                e.preventDefault();
                const form = e.currentTarget;
                const values = new FormData(form);
                const lines = allocation
                  .map((a) => ({
                    batchId: a.batch_id,
                    units: Number(values.get(a.batch_id)),
                  }))
                  .filter((x) => x.units > 0);
                if (!lines.length) {
                  window.alert("Enter a quantity for at least one batch.");
                  return;
                }
                cmd.mutate(
                  { path: path + "/shipments", body: { lines } },
                  { onSuccess: () => form.reset() },
                );
              }}
            >
              <h3>New shipment</h3>
              {allocation.map((a) => {
                const b = lot(a.batch_id);
                const held = a.units - (a.shipped ?? 0);
                return (
                  held > 0 && (
                    <label key={a.batch_id}>
                      Ship from {b?.number ?? short(a.batch_id)}
                      <input
                        type="number"
                        min={0}
                        max={held}
                        placeholder={"Up to " + held}
                        name={a.batch_id}
                        disabled={b?.status !== "ACTIVE"}
                      />
                    </label>
                  )
                );
              })}
              <div className="flex flex-wrap gap-4">
                <button disabled={cmd.isPending} className="solid">
                  Ship selected
                </button>
                <button
                  disabled={cmd.isPending || order.recall_blocked}
                  type="button"
                  onClick={() => cmd.mutate({ path: path + "/ship" })}
                >
                  Ship all remaining
                </button>
              </div>
            </form>
          )}
          {active && (buyer || seller) && (
            <button
              className="destructive"
              disabled={cmd.isPending}
              onClick={() => {
                if (confirm("Release the remaining hold?"))
                  cmd.mutate({
                    path:
                      path +
                      "/" +
                      (buyer ? "cancel" : partial ? "close" : "reject"),
                  });
              }}
            >
              {buyer ? "Cancel" : partial ? "Close remainder" : "Reject"}
            </button>
          )}
        </section>
        <aside>
          <h2>Fulfilment</h2>
          <b>
            {shipped} <span>of {total} shipped</span>
          </b>
          <progress max={total} value={shipped} aria-label="Units shipped" />
          {!ids.length && <p>No shipments yet.</p>}
          {ids.map((id) => {
            const lines = shipments.filter((s) => s.id === id);
            return (
              <div key={id}>
                <h3 className="shipment">
                  <Truck />
                  Shipment {short(id)}
                </h3>
                <p>
                  {lines[0].received
                    ? "Received " + when(lines[0].received)
                    : "In transit · " + when(lines[0].sent)}
                </p>
                {lines.map((l) => (
                  <p key={l.batch_id}>
                    {lot(l.batch_id)?.number ?? short(l.batch_id)} · {l.units}{" "}
                    units
                  </p>
                ))}
                {buyer && !lines[0].received && (
                  <button
                    disabled={cmd.isPending}
                    className="solid"
                    onClick={() =>
                      cmd.mutate({
                        path: path + "/shipments/" + id + "/receive",
                      })
                    }
                  >
                    Confirm receipt
                  </button>
                )}
              </div>
            );
          })}
          {partial && (
            <p className="note">
              <ShieldCheck />
              The remainder stays held until shipment, closure or cancellation.
            </p>
          )}
        </aside>
      </div>
    </>
  );
}

function Trace({
  actor,
  traces,
  lots,
}: {
  actor: Actor;
  traces: Schema["Trace"][];
  lots: Lot[];
}) {
  const [pending, set] = useState(false);
  const command = useCommand();
  const ids = [...new Set(traces.map((t) => t.batch_id))];
  return (
    <>
      <Feedback command={command} />
      {!ids.length ? (
        <p className="blank">No recall notices for this organisation.</p>
      ) : (
        <label className="flex items-center gap-3">
          <input
            type="checkbox"
            checked={pending}
            onChange={(e) => set(e.target.checked)}
          />{" "}
          Pending acknowledgements only
        </label>
      )}
      {ids.map((id) => {
        const batch = lots.find((b) => b.source_batch_id === id || b.id === id);
        const group = traces.filter((t) => t.batch_id === id);
        const total = group.reduce((n, t) => n + t.shipped, 0);
        const received = group.reduce((n, t) => n + t.received, 0);
        return (
          <section className="tree" key={id}>
            <div className="source">
              Recalled batch<h3>{batch?.number ?? short(id)}</h3>
              <div className="split">
                <span style={{ width: (received * 100) / total + "%" }} />
              </div>
              <div className="amount">
                Received <span>{received}</span>
              </div>
              <div className="amount">
                In transit <span>{total - received}</span>
              </div>
              <div className="amount">
                Total shipped <span>{total}</span>
              </div>
            </div>
            <div>
              {pending && group.every((t) => t.acknowledged) && (
                <p>All acknowledged.</p>
              )}
              {group
                .filter((t) => !pending || !t.acknowledged)
                .map((t) => (
                  <div className="branch" key={t.recipient}>
                    <div className="recipient">
                      <span>
                        <Store />
                        Pharmacy {short(t.recipient)}
                      </span>
                      <span>
                        {t.shipped} units
                        <small>
                          {t.received} received · {t.in_transit} in transit
                        </small>
                      </span>
                      <span>
                        {t.acknowledged ? (
                          "Acknowledged"
                        ) : actor.permission === "BUYER" ? (
                          <button
                            disabled={command.isPending}
                            onClick={() =>
                              command.mutate({
                                path: "/recalls/" + id + "/acknowledge",
                              })
                            }
                          >
                            Acknowledge
                          </button>
                        ) : (
                          "Pending"
                        )}
                      </span>
                    </div>
                  </div>
                ))}
            </div>
          </section>
        );
      })}
    </>
  );
}
