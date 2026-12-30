type Context = {
  request: Request;
  env: { API_ORIGIN?: string; PROXY_SECRET?: string };
};
export async function onRequest({ request, env }: Context) {
  const url = new URL(request.url);
  const origin = env.API_ORIGIN || "https://batchwise-9u5i.onrender.com";
  if (
    !["https://batchwise-9u5i.onrender.com", "http://127.0.0.1:18084"].includes(
      origin,
    )
  )
    return new Response(null, { status: 503 });
  if (!["GET", "POST"].includes(request.method))
    return new Response(null, { status: 405 });
  if (request.method === "POST" && request.headers.get("origin") !== url.origin)
    return new Response(null, { status: 403 });
  const headers = new Headers();
  for (const name of [
    "authorization",
    "content-type",
    "idempotency-key",
    "x-xsrf-token",
    "x-correlation-id",
  ]) {
    const value = request.headers.get(name);
    if (value) headers.set(name, value);
  }
  const path = url.pathname.slice(4);
  if (!/^\/[a-zA-Z0-9_/-]+$/.test(path))
    return new Response(null, { status: 400 });
  if (path.startsWith("/auth/")) {
    const cookies = request.headers
      .get("cookie")
      ?.split(/;\s*/)
      .filter((c) => /^(refresh|XSRF-TOKEN)=/.test(c));
    if (cookies?.length) headers.set("cookie", cookies.join("; "));
  }
  if (env.PROXY_SECRET) {
    headers.set("X-Batchwise-Proxy", env.PROXY_SECRET);
    headers.set(
      "X-Batchwise-Visitor",
      request.headers.get("CF-Connecting-IP") || "127.0.0.1",
    );
  }
  const response = await fetch(origin + path + url.search, {
    method: request.method,
    headers,
    body: request.body,
    redirect: "manual",
  });
  const result = new Headers(response.headers);
  result.set("Cache-Control", "no-store");
  result.delete("set-cookie");
  const cookies = response.headers as Headers & {
    getAll?: (name: string) => string[];
  };
  for (const cookie of cookies.getAll?.("Set-Cookie") ??
    cookies.getSetCookie()) {
    result.append(
      "set-cookie",
      cookie.replace(/Path=\/auth(?=;|$)/i, "Path=/api/auth"),
    );
  }
  return new Response(response.body, {
    status: response.status,
    headers: result,
  });
}
