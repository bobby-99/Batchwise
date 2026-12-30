import { useEffect, useState, type ReactNode } from "react";
import { Failure, api, cache } from "./client";
import { useMutation } from "@tanstack/react-query";

export function Waiting() {
  const [slow, setSlow] = useState(false);
  useEffect(() => {
    const timer = setTimeout(() => setSlow(true), 3000);
    return () => clearTimeout(timer);
  }, []);
  return (
    <p className="waiting" role="status">
      {slow
        ? "The server may be waking up. Keep this page open while it connects…"
        : "Loading…"}
    </p>
  );
}
export function ErrorBox({
  error,
  retry,
}: {
  error: Error | null;
  retry?: () => unknown;
}) {
  if (!error) return null;
  return (
    <div role="alert" className="error">
      {error instanceof Failure
        ? error.message
        : "Connection interrupted. Check your network and retry."}{" "}
      {error instanceof Failure && error.code === 401 ? (
        <a href="#login">Sign in</a>
      ) : (
        retry && <button onClick={retry}>Retry</button>
      )}
    </div>
  );
}
export function Records({
  headers,
  children,
  empty,
}: {
  headers: string[];
  children: ReactNode;
  empty?: string;
}) {
  if (!Array.isArray(children) || !children.length)
    return <p className="blank">{empty || "No records yet."}</p>;
  return (
    <table className="records">
      <thead>
        <tr>
          {headers.map((x) => (
            <th key={x}>{x}</th>
          ))}
        </tr>
      </thead>
      <tbody>{children}</tbody>
    </table>
  );
}
export function Cells({
  names,
  values,
}: {
  names: string[];
  values: ReactNode[];
}) {
  return (
    <tr>
      {values.map((v, i) => (
        <td key={names[i]} data-label={names[i]}>
          {v}
        </td>
      ))}
    </tr>
  );
}
export function useCommand() {
  const [keys] = useState(() => new Map<string, string>());
  return useMutation({
    mutationFn: async ({ path, body }: { path: string; body?: unknown }) => {
      const data = JSON.stringify(body);
      const id = path + "|" + data;
      const key = keys.get(id) ?? crypto.randomUUID();
      keys.set(id, key);
      try {
        const result = await api<{ id: string }>(path, {
          method: "POST",
          headers: { "Idempotency-Key": key },
          body: data,
        });
        keys.delete(id);
        return result;
      } catch (error) {
        if (error instanceof Failure && error.code >= 400 && error.code < 500)
          keys.delete(id);
        throw error;
      }
    },
    onSuccess: async () => {
      await cache.invalidateQueries({ queryKey: ["workspace"] });
    },
  });
}
export function Feedback({
  command,
}: {
  command: ReturnType<typeof useCommand>;
}) {
  if (command.isPending) return <Waiting />;
  if (command.error) return <ErrorBox error={command.error} />;
  return command.isSuccess ? (
    <p className="notice" role="status">
      Saved successfully.
    </p>
  ) : null;
}
