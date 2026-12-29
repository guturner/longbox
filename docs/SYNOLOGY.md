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
  secrets/db_password       one line, random, 32+ letters and digits
  secrets/metron_password   your Metron password
  secrets/google_client_secret  your Google client secret (SIGN-IN.md)
  secrets/ebay_client_secret    may be empty, but must exist (MARKETPLACE.md)
  secrets/comicvine_api_key     may be empty, but must exist (INTEGRATIONS.md)
  docker-compose.yml        from deploy/synology/
  .env                      from deploy/synology/.env.example, filled in (CONFIGURATION.md)
  integrations.yml          from deploy/synology/; the server won't start without it
```
Then, over SSH:
```bash
cd /volume1/docker/longbox
chmod 700 secrets && chmod 644 secrets/*
```
Compose hands the files to the containers with the permissions they have here, and the server doesn't run as root, so with `600` it can't read them and won't start. The closed folder is what keeps other NAS users out.

You need the Google client before the first start: see [SIGN-IN.md](SIGN-IN.md).

## 3. Start the project

Container Manager → **Project → Create**, path `/volume1/docker/longbox`, using the existing `docker-compose.yml`. This starts four containers: `db`, `server`, `backup` and `watchtower`. Watchtower polls GHCR hourly and updates the server automatically when a new image is pushed. It's no longer maintained; [SECURITY.md](SECURITY.md#known-gaps-deliberate-for-a-single-user-app) says what that means and how to do without it.

If the server doesn't come up, its log says why: Container Manager → **Container** → `server` → **Log**, or `docker compose logs server`.

## 4. HTTPS on your home network

The server only listens on `127.0.0.1:8080` on the NAS. Put DSM's reverse proxy in front of it:
1. **Control Panel → Login Portal → Advanced → Reverse Proxy → Create**: source `HTTPS`, host `longbox.<your-domain>`, port 443 → destination `HTTP`, `localhost`, `8080`.
2. **Control Panel → Security → Certificate**: add a certificate for that hostname and assign it to the reverse-proxy entry. Where it comes from:
   - **Tailscale** (below): `tailscale cert` on the NAS issues one for its `ts.net` name, with nothing open to the internet. Import it here, and again before it runs out: Tailscale doesn't renew the ones you import.
   - **Your own domain, through DSM's Let's Encrypt:** DSM needs port 80 open to the internet, now and at each renewal.
   - **Your own domain, with nothing open:** get a certificate by DNS validation, with a tool such as [acme.sh](https://github.com/acmesh-official/acme.sh/wiki/Synology-NAS-Guide), and import it.
3. Point the hostname at the NAS's LAN IP in your router's DNS (or a local DNS override).

HTTPS is required, not cosmetic: cookies are `Secure`, and Android blocks cleartext traffic.

## 5. Configure the clients

Install the apps from the [latest release](https://github.com/guturner/longbox/releases/latest), and type your server's address when they ask: `longbox.<your-domain>`, or its `ts.net` name. For the web app, open that address.

Signing in needs a Google client of your own on the server: see [SIGN-IN.md](SIGN-IN.md). To build the Android app with your server already filled in, set `longbox.serverUrl` in `~/.gradle/gradle.properties`.

## Roaming

Away from home, `/healthz` doesn't route, so the apps switch to the cached library plus the outbox automatically. When you're back on Wi-Fi, the outbox drains within about 30 seconds, or immediately when the app is reopened.

**Optional:** install the **Tailscale** package on the NAS and on your phone. The phone can then reach the NAS from anywhere over WireGuard, with no router port-forward, so changes sync immediately even while roaming. The offline outbox still covers dead zones. Avoid forwarding ports 80/443 to the NAS just for this app; the VPN route keeps the NAS off the public internet.

## Backups

`backup` dumps the database when the stack starts and every 24 hours after that, one file a day, and deletes dumps over 30 days old.

A dump that fails is tried again every 5 minutes, and never replaces one that worked. To take one now, before an update for example, and see that it works:

```bash
cd /volume1/docker/longbox
docker compose restart backup && sleep 30
docker compose logs --since 1m backup       # says "Backed up to …"
ls -l backups/
```

**If you set this up in 2026,** your `docker-compose.yml` may have the older script, which could leave an empty dump in place of a good one. Watchtower updates the server, not that file: copy the current one over yours, keeping any changes you made, and run `docker compose up -d`.

Keep copies off the NAS too, with Hyper Backup for example, along with `.env`, `integrations.yml` and `secrets/`, which aren't in the dump.

### Restoring one

This loads the dump into a new database and then swaps it in, so the one you have stays until you're sure. Changes still waiting on a phone aren't in any dump; they sync afterwards.

```bash
cd /volume1/docker/longbox
docker compose stop server backup watchtower     # leave out watchtower if you've removed it

# Work on a copy: `backup` may overwrite today's file. Then save things as they are now.
cp backups/longbox-2026-12-29.dump backups/restoring.dump
docker compose exec -T db pg_dump -U longbox -Fc longbox > backups/before-restore.dump

docker compose exec -T db createdb -U longbox longbox_restored
docker compose exec -T db pg_restore -U longbox -d longbox_restored --exit-on-error < backups/restoring.dump
```

If either of those last two reports an error, stop: nothing has changed yet. Otherwise swap them and start again:

```bash
docker compose exec -T db psql -U longbox -d postgres \
  -c 'alter database longbox rename to longbox_old' \
  -c 'alter database longbox_restored rename to longbox'
docker compose up -d
```

Sign in and look through your boxes. Once you're happy, `docker compose exec -T db dropdb -U longbox longbox_old` removes the old one.

## Choosing when to update

The compose file runs `latest`, and Watchtower replaces it within the hour of a release. To stay on a version, name it in `docker-compose.yml`, as `ghcr.io/guturner/longbox-server:1.10.2`, and remove the `com.centurylinklabs.watchtower.enable` label. To move to another, take a backup, change the version, and run `docker compose up -d server`.

Going back isn't only a matter of an older version: a newer server may have changed the database when it started. Restore the backup you took before the update as well.
