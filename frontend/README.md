# Client integration

This delivery exposes an HTTP API. See [OpenAPI](../docs/openapi.yaml) for its schemas. A browser client should use a same-origin reverse proxy and keep bearer tokens in memory. Fetch GET /auth/csrf with cookies before login. Send the returned token as X-XSRF-TOKEN on login, refresh and logout. Serialize refresh calls across tabs to prevent replay revocation. Use one new random Idempotency-Key per order command and reuse it for retries of the same command.
