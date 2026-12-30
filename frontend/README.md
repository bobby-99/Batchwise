# Batchwise browser

Use Node 24. Run npm ci, npm run types and npm test from this directory. The last command builds the strict TypeScript client and starts a disposable stack for Playwright, axe and the real Pages Function. See [deployment](../docs/DEPLOY.md) to use a persistent local database.

The public examples load sample.ts. Workspace.tsx and Challenges.tsx use the HTTP client and [generated schemas](src/api.d.ts). Regenerate after editing [OpenAPI](../docs/openapi.yaml). The browser keeps bearer tokens in memory. Cookie mutations share a Web Lock across tabs and the proxy scopes the refresh cookie to /api/auth. Reads refresh on demand. The UI does no interval polling.
