import type { components } from "./api";
type Schema = components["schemas"];

export const lots = [
  { number: "AMX-2408", units: 80, expiry: "28 Jan 2027", days: 18 },
  { number: "AMX-2416", units: 100, expiry: "16 Apr 2027", days: 96 },
  { number: "AMX-2421", units: 60, expiry: "14 Jul 2027", days: 185 },
];
export const order = {
  id: "BW-1048",
  buyer_org_id: "ph-01",
  seller_org_id: "ds-01",
  state: "PARTIALLY_SHIPPED",
  created: "2027-01-10T03:45:00Z",
  deadline: "2027-01-10T04:15:00Z",
  lines: [{ product_id: "amx", units: 240 }],
  allocations: lots.map((lot, i) => ({
    batch_id: lot.number,
    units: lot.units,
    shipped: [80, 40, 0][i],
  })),
  shipments: lots
    .slice(0, 2)
    .map((lot, i) => ({
      id: "SH-0312",
      batch_id: lot.number,
      units: [80, 40][i],
      sent: "2027-01-10T04:04:00Z",
      received: null,
    })),
} satisfies Schema["Detail"];

const recipients = [
  ["Cedar Pharmacy", "Indiranagar", 120, 0, true],
  ["Lakeview Chemists", "Koramangala", 90, 30, false],
  ["Orchard Pharmacy", "Jayanagar", 60, 0, true],
  ["Pinecrest Medical", "Whitefield", 0, 60, false],
] as const;
export const trace = recipients.map(
  ([name, area, received, in_transit, ack], i) =>
    ({
      recipient: "ph-" + i,
      name,
      area,
      received,
      in_transit,
      shipped: received + in_transit,
      acknowledged: ack ? "2027-01-10T05:00:00Z" : null,
      batch_id: "AZT-2419",
      seller_org_id: "ds-01",
    }) satisfies Schema["Trace"] & { name: string; area: string },
);
export const samples = { order, trace, lots };
