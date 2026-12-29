# Hosting on a Synology DS923+

The DS923+ has an x86-64 AMD Ryzen CPU, so standard `linux/amd64` images (Temurin, Postgres) run unchanged in **Container Manager**.

## 1. Build the image (only to run your own build)

Skip this to run the released server: the compose file pulls `ghcr.io/guturner/longbox-server:latest`. To run your own build, on your PC:

```bash
./scripts/synology-package.sh
```

This builds the fat jar, the web distribution, the Docker image, and saves it as `longbox-server-<version>.tar.gz`. Then in Container Manager: **Image → Add → Add from file** → select the `.tar.gz`. In the NAS's `docker-compose.yml`, change the server's `image:` to `longbox-server:<version>`, and remove its Watchtower label so nothing tries to update it.

Manual equivalent:
```bash
./gradlew :server:buildFatJar :webApp:wasmJsBrowserDistribution
docker build -f server/Dockerfile -t longbox-server:<version> .
docker save longbox-server:<version> | gzip > longbox-server-<version>.tar.gz
```

## 2. Folders and secrets on the NAS

File Station or SSH:
```
/volume1/docker/longbox/
  pgdata/            (Postgres data)
  backups/           (a pg_dump every 24 hours; include in Hyper Backup)
  secrets/db_password       one line, random 32+ chars
  secrets/metron_password   your Metron password
  secrets/google_client_secret  your Google client secret (SIGN-IN.md)
  secrets/ebay_client_secret    may be empty, but must exist (MARKETPLACE.md)
  secrets/comicvine_api_key     may be empty, but must exist (INTEGRATIONS.md)
  docker-compose.yml        from deploy/synology/
  .env                      from deploy/synology/.env.example
  integrations.yml          from deploy/synology/; the server won't start without it
```
`chmod 600 secrets/*`.

## 3. Start the project

Container Manager → **Project → Create**, path `/volume1/docker/longbox`, using the existing `docker-compose.yml`. This starts four containers: `db`, `server`, `backup` and `watchtower`. Watchtower polls GHCR hourly and updates the server automatically when a new image is pushed. It's no longer maintained; [SECURITY.md](SECURITY.md#known-gaps-deliberate-for-a-single-user-app) says what that means and how to do without it.

## 4. HTTPS on your home network

The server only listens on `127.0.0.1:8080` on the NAS. Put DSM's reverse proxy in front of it:
1. **Control Panel → Login Portal → Advanced → Reverse Proxy → Create**: source `HTTPS`, host `longbox.<your-domain>`, port 443 → destination `HTTP`, `localhost`, `8080`.
2. **Control Panel → Security → Certificate**: add a Let's Encrypt certificate for that hostname and assign it to the reverse-proxy entry. With Tailscale (below), `tailscale cert` issues a trusted cert for the NAS's `*.ts.net` name without exposing anything to the public internet.
3. Point the hostname at the NAS's LAN IP in your router's DNS (or a local DNS override).

HTTPS is required, not cosmetic: cookies are `Secure`, and Android blocks cleartext traffic.

## 5. Configure the clients

Install the apps from the [latest release](https://github.com/guturner/longbox/releases/latest), and type your server's address when they ask: `longbox.<your-domain>`, or its `ts.net` name. For the web app, open that address.

Signing in needs a Google client of your own on the server: see [SIGN-IN.md](SIGN-IN.md). To build the Android app with your server already filled in, set `longbox.serverUrl` in `~/.gradle/gradle.properties`.

## Roaming

Away from home, `/healthz` doesn't route, so the apps switch to the cached library plus the outbox automatically. When you're back on Wi-Fi, the outbox drains within about 30 seconds, or immediately when the app is reopened.

**Optional:** install the **Tailscale** package on the NAS and on your phone. The phone can then reach the NAS from anywhere over WireGuard, with no router port-forward, so changes sync immediately even while roaming. The offline outbox still covers dead zones. Avoid forwarding ports 80/443 to the NAS just for this app; the VPN route keeps the NAS off the public internet.
