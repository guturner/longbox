# Security decisions and their sources

No best practice here is assumed: each control below names the standard it implements; .org, .gov and .edu sources are preferred. Where only a vendor document exists (Android, Google Identity), that's marked **[vendor]**.

## Authentication

| Decision | Where | Source |
|---|---|---|
| Sign in with Google (OIDC) and never store passwords. The server verifies the ID token's **signature, `aud`, `iss`, `exp`** and also requires `email_verified`. | `GoogleIdentity.kt` | Google, *Authenticate with a backend server* **[vendor]**: verify the token's integrity on the server rather than trusting user ids sent by the client. |
| Allow-list of Google accounts; the server refuses to start with an empty list. | `AppConfig.kt` | OWASP API Security Top 10 2023, API2 *Broken Authentication* / API5 *Broken Function Level Authorization* ([owasp.org](https://owasp.org/projects/api-security-project)) |
| Every app signs in through its server, in the **browser** the user already has (never an embedded web view), as an OAuth client of the server: **authorization code with PKCE S256** and a client secret that stays on the server ([how](SIGN-IN.md)). | `BrowserSignInService.kt`, `GoogleOAuthClient.kt` | RFC 8252 §8.12 (*native apps MUST NOT use embedded user-agents*) ([rfc-editor.org/rfc/rfc8252](https://www.rfc-editor.org/rfc/rfc8252)); RFC 9700 §2.1.1 ([rfc-editor.org/rfc/rfc9700](https://www.rfc-editor.org/rfc/rfc9700)) |
| The browser goes back to the app through a **loopback IP redirect** (desktop) or the app's own link (Android), with a one-time code bound to the app's own PKCE challenge, so whoever intercepts it can't use it. | `BrowserSignInService.kt`, `LoopbackSignIn.kt` | RFC 8252 §7.1, §7.3, §8.1 |
| The browser is sent back **only to the apps' own addresses**, and only the browser that started a sign-in can finish it (`state` in a `SameSite=Lax`, `HttpOnly` cookie). | `SignInReturn.kt`, `BrowserSignInRoutes.kt` | RFC 9700 §4.11 (open redirectors); RFC 6749 §10.12 (CSRF) |
| A device moved to a **different server** first forgets the last one's tokens, library and unsynced changes. Servers have an id of their own, so a new address for the same one isn't mistaken for another. | `ConnectToServerUseCase.kt` | RFC 6750 §5.2 (don't send bearer tokens to the wrong server) |

## Sessions and tokens

| Decision | Where | Source |
|---|---|---|
| Server-issued **opaque** tokens of 256 random bits from `SecureRandom`. | `TokenService.kt` | OWASP Session Management Cheat Sheet: at least 64 bits of entropy from a CSPRNG ([cheatsheetseries.owasp.org](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)) |
| Only **SHA-256 hashes** of tokens are stored, so a DB leak ≠ session leak. | `V1__init.sql` | same cheat sheet (protect session IDs at rest) |
| 15-minute access tokens plus **rotating, single-use refresh tokens with replay detection**. Reusing a refresh token more than 30 seconds after its first use revokes the whole token family; within that, it's taken as one client's parallel requests and refreshed, so a stolen token used in those seconds isn't caught (FIX-66). | `TokenService.refresh` | RFC 9700 §2.2.2 / §4.14: *refresh tokens for public clients MUST be sender-constrained or use refresh token rotation* |
| New token family on every sign-in (no session fixation). | `TokenService.startSession` | OWASP Session Mgmt: renew the session ID after a privilege level change (authentication) |
| Web: tokens live only in **`Secure; HttpOnly; SameSite=Strict`** cookies with narrow `Path`s; JS never sees them. | `AuthRoutes.kt` | OWASP Session Mgmt (Secure and HttpOnly *mandatory*; SameSite=Strict preferred) |
| CSRF: cookie-authenticated unsafe requests must carry `X-Longbox-Client`; CORS is closed by default. | `Security.kt` | OWASP CSRF Prevention Cheat Sheet, *custom request headers* defence ([cheatsheetseries.owasp.org](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html)) |
| Android: tokens encrypted with **AES-256-GCM using a non-exportable Android Keystore key**; stored in `noBackupFilesDir`; `allowBackup=false`. | `Storage.kt` | OWASP MASVS-STORAGE / MASVS-CRYPTO ([mas.owasp.org](https://mas.owasp.org/)); Android *Hardcoded cryptographic secrets* **[vendor]** |
| Windows: tokens in **Windows Credential Manager** (per-user, DPAPI) via java-keyring. | `WindowsCredentialTokenStore` | MASVS-STORAGE principle (use platform secure storage) |

## API hardening (OWASP API Security Top 10, 2023)

| Risk | Control |
|---|---|
| API1 Broken Object Level Authorization | Every collection query filters on the **authenticated** `user_id`; deleting another user's entry returns 404 (`JdbcCollectionStore`). |
| API4 Unrestricted Resource Consumption | Ktor rate limits (10/min on auth endpoints and 40/min on browser sign-in per IP, 600/min API per user; the image proxy, `me` and `logout` aren't limited), 2,000 scans/day cap, length limits on sign-in tokens, names and searches, and the release range limited to 14 days. |
| API7 SSRF | The image proxy fetches only `https` on port 443 from an allow-listed host, **does not follow redirects**, accepts only `image/*` and caps size at 8 MB. |
| API8 Security Misconfiguration | HSTS, `nosniff`, `X-Frame-Options: DENY`, restrictive CSP (`'wasm-unsafe-eval'` only because WebAssembly needs it), and generic error bodies (no stack traces). |
| API10 Unsafe Consumption of APIs | Metron pagination links are followed only if they stay on `https://metron.cloud`; responses are parsed into typed DTOs with unknown fields ignored. |

## Data, secrets and logging

| Decision | Source |
|---|---|
| Parameterised JDBC statements only; no string-built SQL. Cache table names come from a fixed allow-list. | OWASP SQL Injection Prevention Cheat Sheet |
| Secrets (DB password, Metron password) come from **Docker secrets files** (`*_FILE`) or env vars, never from source control or client apps. Metron credentials exist only on the server. | OWASP Secrets Management Cheat Sheet; OWASP Docker Security Cheat Sheet RULE #12 (*Utilize Docker Secrets*) |
| `toString()` on config masks secrets. Access logs record method, path and status only (never headers, cookies or bodies). | OWASP Logging Cheat Sheet (don't log session tokens or credentials) |
| The apps' own log keeps each request's headers and bodies in memory, for the Logs page and debug dumps (#155). Only listed headers are kept, sign-in bodies never are, and `LogRedactor` takes out any JSON field or query parameter named like a token, password, key, cookie or email. Copied `curl` commands take the session from a variable. | OWASP Logging Cheat Sheet, *Data to exclude* |
| `GET /api/v1/diagnostics` answers signed-in users only, with fields named one by one in `ServerDiagnostics`: counts, times and states. No addresses, names, keys, settings or exception text. | OWASP Error Handling Cheat Sheet |
| An app's `X-Request-Id` is only taken up if it's letters, digits and dashes, 64 at most, so it can't forge a log line. | OWASP Logging Cheat Sheet (log injection) |
| Android cleartext traffic disabled (`network_security_config.xml`). Debug builds allow it to `localhost` only, for `adb reverse`. | MASVS-NETWORK |

## What leaves your network

| To | From | What, and when |
|---|---|---|
| Google | the server and your browser | Signing in |
| Metron | the server | Barcodes, searches, weekly releases and issues, under your Metron account |
| ComicVine, if you gave it a key | the server | The issues in your collection, and the ones and arcs you look up |
| eBay, if you gave it keys | the server | Price checks and preferred seller lookups. **Find on eBay** opens eBay in your browser |
| Metron's, ComicVine's and eBay's image hosts | the Android and Windows apps | Covers and listing photos, so they see that device's address. The web app gets them through the server |
| GitHub | the Android and Windows apps | A check for a newer release. It says nothing about you or your collection |

## Containers on the NAS

The `server` container in `deploy/synology/docker-compose.yml` follows the OWASP Docker Security Cheat Sheet ([cheatsheetseries.owasp.org](https://cheatsheetseries.owasp.org/cheatsheets/Docker_Security_Cheat_Sheet.html)):
- RULE #2: run as an unprivileged user (`USER longbox`).
- RULE #3: drop capabilities (`cap_drop: [ALL]`).
- RULE #4: `no-new-privileges`.
- RULE #5: Postgres sits on an `internal: true` network with no published port.
- RULE #8: read-only root filesystem with a `tmpfs` for `/tmp`.
- RULE #12: Docker secrets.
- RULE #0: keep DSM and Container Manager updated.

## Known gaps (deliberate, for a single-user app)

- **No certificate pinning.** Pinning is optional in MASVS, and a home NAS cert rotates through Let's Encrypt.

- **The offline library cache isn't encrypted at rest.** It holds comic metadata, not credentials, and sits inside the app sandbox or user profile. Encrypt it with the same Keystore key if you disagree.

- **The other containers aren't hardened as `server` is.** `db`, `backup` and `watchtower` keep their images' default user, capabilities and writable filesystem. Watchtower also mounts the Docker socket, which its updates need, and which RULE #1 advises against: whoever controls that container controls the NAS's Docker.

- **Watchtower is no longer maintained.** `containrrr/watchtower` was [archived in December 2025](https://github.com/containrrr/watchtower/releases), so it gets no more fixes, security ones included. Longbox still uses it to update the server. To do without it, remove `watchtower` from the compose file and update by hand with `docker compose pull server && docker compose up -d server`.

- **Limits by address can be dodged behind a proxy.** With `BEHIND_PROXY` on, the default, the server takes a caller's address from the first entry in `X-Forwarded-For`. A caller can put that there itself, unless the proxy replaces the header rather than adding to it. That only gets round the sign-in rate limits: signing in still takes an allow-listed Google account. Set `BEHIND_PROXY=false` when there's no proxy.

- **No overall limit on a request's size.** Fields are checked once a body is read, but nothing caps the body itself. The sign-in endpoints read one before knowing who's asking, though at most 10 a minute per address, or 40 for browser sign-in; everything else needs an allow-listed account first.
