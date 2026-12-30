import { cache } from "./client";
import { Challenges } from "./Challenges";
import { Login, Workspace } from "./Workspace";
import { createRoot } from "react-dom/client";
import { useEffect, useState } from "react";
import { QueryClientProvider, useQuery } from "@tanstack/react-query";
import {
  ArrowRight,
  ArrowUpRight,
  ArrowLeft,
  Layers,
  Sun,
  Moon,
  Package,
  ChevronRight,
  Clock3,
  Truck,
  ShieldCheck,
  ScanBarcode,
  Store,
  CircleAlert,
  CircleCheck,
  ChevronDown,
  PackageOpen,
} from "lucide-react";
import "@fontsource-variable/dm-sans";
import "@fontsource-variable/source-serif-4";
import "@fontsource-variable/source-serif-4/wght-italic.css";
import "./style.css";
import "./work.css";

const repo = "https://github.com/bobby-99/Batchwise";
const pages = ["Overview", "Order detail", "Recall trace", "Try to break it"];
const links = ["#overview", "#order", "#recall", "#checks"];
const client = cache;
function useSamples() {
  return useQuery({
    queryKey: ["design-review"],
    queryFn: async () => (await import("./sample")).samples,
    staleTime: Infinity,
    refetchOnWindowFocus: false,
  });
}
type Samples = NonNullable<ReturnType<typeof useSamples>["data"]>;
function App() {
  const [hash, setHash] = useState(location.hash);
  const [dark, setDark] = useState(localStorage.theme === "dark");
  const screen = Math.max(0, links.indexOf(hash));
  const work = hash.startsWith("#work");
  const signed = !!sessionStorage.getItem("actor");
  const { data, isError, refetch } = useSamples();
  useEffect(() => {
    const change = () => {
      setHash(location.hash);
      window.scrollTo(0, 0);
      document.getElementById("main")?.focus();
    };
    window.addEventListener("hashchange", change);
    return () => window.removeEventListener("hashchange", change);
  }, []);
  useEffect(() => {
    document.title =
      (work ? "Workspace" : hash === "#login" ? "Sign in" : pages[screen]) +
      " · Batchwise";
  }, [screen, hash]);
  return (
    <div className="app" data-theme={dark ? "dark" : "light"}>
      <a
        href="#main"
        className="skip"
        onClick={(e) => {
          e.preventDefault();
          document.getElementById("main")?.focus();
        }}
      >
        Skip to content
      </a>
      <header>
        <div className="wrap bar">
          <a href="#overview" className="brand">
            <Layers size={32} strokeWidth={2.2} />
            Batchwise
          </a>
          <nav>
            {links.map((link, i) => (
              <a
                key={link}
                aria-current={
                  screen === i && !work && hash !== "#login"
                    ? "page"
                    : undefined
                }
                href={link}
              >
                {pages[i]}
              </a>
            ))}
          </nav>
          <div className="tools">
            <button
              aria-label={dark ? "Use light mode" : "Use dark mode"}
              onClick={() => {
                localStorage.theme = dark ? "light" : "dark";
                setDark(!dark);
              }}
            >
              {dark ? <Sun /> : <Moon />}
            </button>
            <a className="code" href={signed ? "#work/orders" : "#login"}>
              {signed ? "Workspace" : "Sign in"} <ArrowUpRight size={16} />
            </a>
          </div>
        </div>
      </header>
      <main id="main" key={screen} tabIndex={-1}>
        {work ? (
          <Workspace hash={hash} />
        ) : hash === "#login" ? (
          <Login />
        ) : screen === 3 ? (
          <Challenges />
        ) : isError ? (
          <div className="wrap py-20" role="alert">
            Couldn’t load the example.{" "}
            <button onClick={() => refetch()}>Retry</button>
          </div>
        ) : !data ? (
          <div className="wrap py-20" role="status">
            Loading example…
          </div>
        ) : screen === 0 ? (
          <Landing {...data} />
        ) : screen === 1 ? (
          <Order {...data} />
        ) : (
          <Recall {...data} />
        )}
      </main>
      <footer className="wrap flex flex-wrap items-center justify-between gap-4">
        <span>Batchwise &nbsp; / &nbsp; Fictional portfolio data</span>
        <a href={repo + "/tree/main/backend/src/test"}>
          Browse backend tests <ArrowUpRight size={16} />
        </a>
      </footer>
    </div>
  );
}

function Landing({ lots }: Samples) {
  return (
    <>
      <section className="wrap hero">
        <div>
          <div className="eyebrow">Pharmaceutical procurement</div>
          <h1>
            Every batch,
            <br />
            <em>accounted for.</em>
          </h1>
          <p>
            Follow medicines from purchase order to pharmacy shelf. See which
            batches ship first and where every recalled unit went.
          </p>
          <div className="actions flex flex-wrap items-center gap-4">
            <a href="#order" className="solid">
              Explore an order <ArrowRight size={18} />
            </a>
            <a href="#recall" className="outline">
              Trace a recall <ScanBarcode size={19} />
            </a>
          </div>
        </div>
        <figure>
          <img src="/apothecary.png" width="1536" height="1024" alt="" />
        </figure>
      </section>
      <section className="band">
        <div className="wrap">
          <div className="sectionhead">
            <div>
              <div className="eyebrow">First expiry, first out</div>
              <h2>Shelf-life timeline</h2>
            </div>
            <a href="#order">
              See allocation <ArrowRight size={17} />
            </a>
          </div>
          <Shelf lots={lots} />
        </div>
      </section>
      <section className="wrap engineering">
        <div className="sectionhead">
          <h2>Under the hood</h2>
          <a href="#checks">
            Try to break it <ArrowRight />
          </a>
        </div>
        {[
          [
            "No overselling",
            "PostgreSQL locks eligible batches in expiry order. A shortage rolls back the entire reservation.",
          ],
          [
            "Safe retries",
            "One key per organisation and request keeps a retry from creating a second order.",
          ],
          [
            "Private inventory",
            "Service checks and database row policies restrict stock to its owner.",
          ],
          [
            "Recall coverage",
            "Receipts and recalls lock the same source batch so affected stock stays blocked.",
          ],
        ].map(([name, desc]) => (
          <div className="rule" key={name}>
            <h3>{name}</h3>
            <p>{desc}</p>
          </div>
        ))}
      </section>
    </>
  );
}

function Shelf({ lots }: { lots: Samples["lots"] }) {
  const [index, setIndex] = useState(0);
  const selected = lots[index];
  return (
    <div className="shelf">
      <div className="shelfhead">
        <span className="flex items-center gap-3">
          <Package size={21} />
          Amoxicillin 500 mg
        </span>
        <span className="muted">Sample stock · 10 Jan 2027</span>
      </div>
      <div className="scale">
        <span>Batch</span>
        <div>
          {["Jan", "Mar", "May", "Jul"].map((m) => (
            <span key={m}>{m}</span>
          ))}
        </div>
        <span>Expiry</span>
      </div>
      {lots.map((lot, i) => (
        <button
          key={lot.number}
          className="plot"
          aria-pressed={index === i}
          onClick={() => setIndex(i)}
        >
          <span>{lot.number}</span>
          <span className="ruler">
            <span
              className={"life " + (i === 0 ? "amber" : "")}
              style={{ width: (lot.days / 202) * 100 + "%" }}
            />
            <span className="days">{lot.days}d</span>
          </span>
          <span>{lot.expiry}</span>
        </button>
      ))}
      <p aria-live="polite">
        <span className="tag">
          {index === 0 ? "First pick" : "Pick " + (index + 1)}
        </span>{" "}
        {selected.units} units from {selected.number} · {selected.days} days of
        shelf life remaining
      </p>
    </div>
  );
}

function Back({ label }: { label: string }) {
  return (
    <div className="crumb">
      <a href="#overview">
        <ArrowLeft size={16} /> Overview
      </a>
      <span>/</span>
      {label}
      <span className="example">Sample record</span>
    </div>
  );
}

function Order({ order, lots }: Samples) {
  const [open, setOpen] = useState(true);
  const total = order.lines[0].units;
  const sent = order.allocations.reduce((n, l) => n + l.shipped, 0);
  return (
    <div className="wrap detail">
      <Back label="Order detail" />
      <div className="title">
        <h1>Order {order.id}</h1>
        <span className="tag">
          <Truck /> Partially shipped
        </span>
      </div>
      <p className="muted">
        Placed 10 Jan 2027, 9:15 am IST &nbsp; · &nbsp; Distributor view
      </p>
      <div className="route">
        <div>
          <PackageOpen />
          <div>
            <small>Distributor</small>Meridian Supply
          </div>
        </div>
        <span className="dashes">
          <ArrowRight />
        </span>
        <div>
          <Store />
          <div>
            <small>Pharmacy</small>Cedar Pharmacy
          </div>
        </div>
      </div>
      <div className="ordergrid">
        <section>
          <h2>Batch allocation</h2>
          <div className="sectionhead">
            <strong>Amoxicillin 500 mg</strong>
            <span className="muted">{total} units</span>
          </div>
          <table>
            <thead>
              <tr>
                <th>Batch</th>
                <th>Expiry</th>
                <th>Shipped</th>
                <th>Held</th>
              </tr>
            </thead>
            <tbody>
              {order.allocations.map((a, i) => (
                <tr key={a.batch_id}>
                  <td>{a.batch_id}</td>
                  <td>{lots[i].expiry}</td>
                  <td>{a.shipped}</td>
                  <td>{a.units - a.shipped}</td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr>
                <th colSpan={2}>Total units</th>
                <td>{sent}</td>
                <td>{total - sent}</td>
              </tr>
            </tfoot>
          </table>
          <details>
            <summary>
              Why these batches? <ChevronDown />
            </summary>
            <p>
              First expiry, first out. Eligible batches are reserved in expiry
              order. Expired, quarantined and recalled stock is excluded.
            </p>
            <Shelf lots={lots} />
          </details>
        </section>
        <aside>
          <h2>Fulfilment</h2>
          <div className="flex justify-between items-end">
            <b>
              {sent} <span>of {total}</span>
            </b>
            <span>{(100 * sent) / total}% shipped</span>
          </div>
          <progress aria-label="Units shipped" value={sent} max={total} />
          <button
            className="shipment"
            aria-expanded={open}
            onClick={() => setOpen(!open)}
          >
            <Truck size={19} />
            Shipment SH-0312 <ChevronDown size={18} />
          </button>
          {open && (
            <div className="shipmentlines">
              <p>In transit · 10 Jan, 9:34 am IST</p>
              {order.shipments.map((s) => (
                <div className="flex justify-between" key={s.batch_id}>
                  {s.batch_id}
                  <span>{s.units} units</span>
                </div>
              ))}
            </div>
          )}
          <p className="note">
            <ShieldCheck size={19} />
            The remaining {total - sent} units stay reserved until shipment,
            closure or cancellation.
          </p>
        </aside>
      </div>
    </div>
  );
}

function Recall({ trace }: Samples) {
  const [filter, setFilter] = useState(false);
  const [expanded, toggle] = useState("");
  const rows = trace.filter((t) => !filter || !t.acknowledged);
  const total = trace.reduce((n, t) => n + t.shipped, 0);
  const received = trace.reduce((n, t) => n + t.received, 0);
  const pending = trace.filter((t) => !t.acknowledged).length;
  return (
    <div className="wrap detail">
      <Back label="Recall trace" />
      <div className="title">
        <h1>Batch {trace[0].batch_id}</h1>
        <span className="tag danger">
          <CircleAlert /> Recalled
        </span>
      </div>
      <p className="muted">
        Azithromycin 250 mg &nbsp; · &nbsp; Recall issued 10 Jan 2027, 10:00 am
        IST
      </p>
      <div className="tracehead sectionhead">
        <h2>Distribution trace</h2>
        <div className="seg">
          {["All recipients", "Pending"].map((s, i) => (
            <button
              key={s}
              aria-pressed={filter === !!i}
              onClick={() => {
                setFilter(!!i);
                toggle("");
              }}
            >
              {s} {i ? pending : trace.length}
            </button>
          ))}
        </div>
      </div>
      <div className="tree">
        <div className="source">
          <div className="flex gap-2 items-center">
            <ScanBarcode />
            Source batch
          </div>
          <h3>{trace[0].batch_id}</h3>
          <p>Meridian Supply</p>
          <div className="split">
            <span style={{ width: (100 * received) / total + "%" }} />
          </div>
          <div className="amount">
            <span>Received</span>
            {received}
          </div>
          <div className="amount">
            <span>In transit</span>
            {total - received}
          </div>
          <div className="amount">
            <strong>Total shipped</strong>
            {total}
          </div>
        </div>
        <div className="branches">
          {rows.map((t) => (
            <div className="branch" key={t.name}>
              <button
                className="recipient"
                onClick={() => toggle(t.name === expanded ? "" : t.name)}
                aria-expanded={expanded === t.name}
              >
                <span className="pharm">
                  <Store />
                  <span>
                    {t.name}
                    <small>{t.area}</small>
                  </span>
                </span>
                <span>
                  {t.shipped} units
                  <small>
                    {t.received} received · {t.in_transit} in transit
                  </small>
                </span>
                <span className={"status " + (t.acknowledged ? "" : "muted")}>
                  {t.acknowledged ? (
                    <>
                      <CircleCheck />
                      Acknowledged
                    </>
                  ) : (
                    <>
                      <Clock3 />
                      Pending
                    </>
                  )}
                </span>
                <ChevronRight />
              </button>
              {expanded === t.name && (
                <p className="extra">
                  {t.acknowledged
                    ? "Acknowledged 10 Jan at 10:30 am IST."
                    : "Awaiting pharmacy acknowledgement."}{" "}
                  {t.received > 0 && t.received + " received units blocked."}{" "}
                  {t.in_transit > 0 &&
                    "Incoming units will be blocked on receipt."}
                </p>
              )}
            </div>
          ))}
        </div>
      </div>
      <p className="note">
        <ShieldCheck />
        All stock from this batch is blocked, including units received after the
        recall.
      </p>
    </div>
  );
}
createRoot(document.getElementById("root")!).render(
  <QueryClientProvider client={client}>
    <App />
  </QueryClientProvider>,
);
