# FluidMessages Web REST API

FluidMessages Web is driven by a JSON API over HTTP; the web app itself uses it. You can script against it too. These
are the endpoints that are useful from scripts. Everything else under `/api/` is the web app's own and may change
between versions.

## Signing in

Send one of:

- **A token:** `Authorization: Bearer <token>`. Use the pairing token from **Settings → Phone and other devices**, or
  the `FLUID_TOKEN` you set. A token is what your phone uses: it can read and send messages, but it can't change your
  password, sessions or security settings.
- **A browser session:** the cookie from signing in. Requests that change something also need the header
  `X-Fluid-Request: 1` (protection against other websites sending requests in your name).

Wrong tokens are slowed down and limited per client. Use HTTPS for anything that leaves your computer.

## Health

| Method and path | Sign-in | Answer |
|---|---|---|
| `GET /healthz` | none | `200 {"status": "ok"}` while the server answers |
| `GET /readyz` | none | `200 {"status": "ready"}` when it can read its database, else `503` |

## Messages

| Method and path | What it does |
|---|---|
| `GET /api/inbox` | Your conversations and messages: texts synced from your phone and internet chats |
| `POST /api/schedule` | Sends a text through your phone: `{"address": "+15555550123", "body": "Hi", "due": <ms since 1970>}`, with `due` now or within the next year. Returns `{"id": …}`. The phone sends it at `due`, on its next sync |
| `GET /api/jobs` | Texts waiting for your phone, with their state |
| `POST /api/cancel` | Cancels a waiting text: `{"id": …}` |
| `POST /api/protocols/send` | Sends an internet chat message: `{"address": "<chat>", "protocol": "matrix"\|"xmpp"\|"email"\|"irc", "body": "Hi", "request": "<unique id>"}`. Sending the same `request` id again doesn't send twice |
| `GET /api/protocols/accounts` | Your chat accounts, without passwords |

## The server

| Method and path | What it does |
|---|---|
| `GET /api/running` | What the server keeps running right now (Settings → Running on this server) |
| `GET /api/update` | This copy's version and how it was installed. `?check=1` also asks GitHub for the newest release (browser sessions only) |

## Errors

Errors are JSON, `{"error": "What went wrong, in plain words"}`, with the usual status codes: `400` for a bad request,
`401` when you need to sign in, `403` when that sign-in can't do this, `429` when you've been rate limited.

## Example

```bash
TOKEN=...   # your pairing token
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/jobs
curl -s -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d "{\"address\": \"+15555550123\", \"body\": \"Running late, 10 minutes\", \"due\": $(date +%s)000}" \
  http://localhost:8080/api/schedule
```
