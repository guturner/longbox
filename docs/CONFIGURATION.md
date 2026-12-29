# Server settings

Everything the server reads from its environment. Both Docker Compose setups set some of these themselves; the rest go in the `.env` beside the compose file.

- **Changing one:** run `docker compose up -d --force-recreate server` beside the compose file.
- **`_FILE`:** the settings marked † can also be read from a file, by adding `_FILE` to the name: `METRON_PASSWORD_FILE=/run/secrets/metron_password`. The file wins if both are set.
- **Outside Docker:** set them in your shell or your IDE's run configuration, with full paths. No `.env` is read.

## Required

| Setting | What it is | In Docker |
|---|---|---|
| `DATABASE_URL` † | `jdbc:postgresql://host:5432/longbox` | set for you |
| `DATABASE_USER` † | the Postgres role | set for you |
| `DATABASE_PASSWORD` † | its password | `secrets/db_password` |
| `METRON_USERNAME` † | your Metron account | `.env` |
| `METRON_PASSWORD` † | its password | `secrets/metron_password` |
| `GOOGLE_CLIENT_ID` † | the server's Google client ([SIGN-IN.md](SIGN-IN.md)) | `.env` |
| `GOOGLE_CLIENT_SECRET` † | its secret | `secrets/google_client_secret` |
| `ALLOWED_GOOGLE_EMAILS` | who may sign in, comma-separated | `.env` |

## Optional

| Setting | Default | What it does |
|---|---|---|
| `BEHIND_PROXY` | `true` | Trusts the proxy's `X-Forwarded-*` headers. Set it to `false` when there's no proxy |
| `PUBLIC_URL` | from each request | The server's one address, if the proxy hides it ([SIGN-IN.md](SIGN-IN.md)) |
| `GOOGLE_CLIENT_IDS` | none | Client ids of apps from before FIX-103, comma-separated |
| `INTEGRATIONS_FILE` | none: Metron, and eBay for prices | Which provider does each job ([INTEGRATIONS.md](INTEGRATIONS.md)). Set for you in Docker |
| `COMICVINE_API_KEY` † | none: ComicVine is off | `secrets/comicvine_api_key` in Docker |
| `EBAY_CLIENT_ID` †, `EBAY_CLIENT_SECRET` † | none: Price Check is off | The secret is `secrets/ebay_client_secret` in Docker ([MARKETPLACE.md](MARKETPLACE.md)) |
| `EBAY_MARKETPLACE_ID` | `EBAY_US` | Which eBay site to search |
| `EBAY_SANDBOX` | `false` | Uses eBay's sandbox, with sandbox keys |
| `METRON_USER_AGENT`, `COMICVINE_USER_AGENT` | `Longbox/0.1 (github.com/guturner)` | Who the server says it is. Put your own contact address in |
| `METRON_REQUESTS_PER_MINUTE`, `METRON_REQUESTS_PER_DAY`, `EBAY_REQUESTS_PER_DAY` | 18; 4,500; 4,500 | Where Longbox stops. **Ignored** when `integrations.yml` sets `limits` for that provider, as the ones in `deploy/` do |
| `PORT` | `8080` | The Docker image's health check expects 8080 |
| `WEB_DIST_DIR` | none | The built web app to serve. Set in the Docker image |
| `WEB_ORIGINS` | none | Other origins the web app may call from, for development |
| `IMAGE_HOSTS` | Metron's, ComicVine's and eBay's | Hosts the web app's image proxy may fetch from. Each one added is one more place the server can be made to call |
