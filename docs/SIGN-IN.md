# Signing in

Everyone signs in to a Longbox server with Google, through that server. The apps are told only the server's address; the
server has its own Google client, from its owner's Google Cloud project, and an allow-list of accounts.

## Setting it up

One client covers Android, Windows and the web.

1. In the [Google Cloud Console](https://console.cloud.google.com), make a project (or pick one), and fill in the **OAuth
   consent screen**: type *External*, with your email. You can leave it in *Testing*: Longbox asks only who you are, and Google
   [doesn't limit that](https://support.google.com/cloud/answer/15549945) to test users.
2. On the [**Clients**](https://console.cloud.google.com/auth/clients) page, choose **Create client**, of type **Web application**. Copy its secret when it's made: Google shows it only once.
3. Under **Authorized redirect URIs**, add one for every address you reach the server at:
   ```
   https://longbox.<your-domain>/api/v1/auth/sign-in/google
   https://<nas-name>.<tailnet>.ts.net/api/v1/auth/sign-in/google
   http://localhost:8080/api/v1/auth/sign-in/google          ← for running it on your own computer
   ```
   Google takes a name under a public domain, with `https`, or `localhost`. It doesn't take IP addresses, or names like `nas.local`.
4. Give the server the client's id and secret, then run `docker compose up -d --force-recreate server` beside the compose file:

   | Setting | Value |
   |---|---|
   | `GOOGLE_CLIENT_ID` | the client id, ending in `.apps.googleusercontent.com` |
   | `GOOGLE_CLIENT_SECRET`, or `GOOGLE_CLIENT_SECRET_FILE` naming a file that holds it | the client secret, starting with `GOCSPX-` |
   | `ALLOWED_GOOGLE_EMAILS` | the accounts that may sign in, comma-separated |
   | `PUBLIC_URL` | only if your reverse proxy doesn't pass on the `Host` header, or an `X-Forwarded-Host`: the server's address. It's then used for everyone, so a server with two addresses can sign people in at only this one |

Then install an app, type the server's address, and sign in.

## Updating a server from before this (FIX-103)

Until then, the web and Android apps had Longbox's author's own client id built in, and Windows asked for one.

- **Do the setup above.** If you already have a *Web application* client, add the redirect URIs to it and use its id and secret.
- **Keep `GOOGLE_CLIENT_IDS`** until every app is updated: it's what lets older ones sign in. After that it can go.
- Whoever is signed in stays signed in, whether or not the server is set up yet. Until it is, only apps from before this can sign in anew.

## When it doesn't work

| What you see | Why |
|---|---|
| Google: `redirect_uri_mismatch` | The address in the error isn't among the client's redirect URIs. Add it exactly as shown, unless it isn't an address you use: then the proxy is changing the `Host` header. |
| The server stops at once: "GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET aren't both set" | One is missing, and there's no `GOOGLE_CLIENT_IDS` from before FIX-103 to go on with. |
| "This server isn't set up for signing in yet" | `GOOGLE_CLIENT_ID` or `GOOGLE_CLIENT_SECRET` is missing while `GOOGLE_CLIENT_IDS` is set, or Google refused them. The server's log says which. It asks Google again only after a restart. |
| "That Google account isn't allowed on this server" | The account isn't in `ALLOWED_GOOGLE_EMAILS`. |
| "This sign-in link has expired" | It took over 10 minutes, or the server restarted meanwhile. Start again from the app. |

## How it works

```
app ──① open /auth/sign-in?challenge&state&return_to──► browser ──► server ──② redirect──► Google
app ◄─⑤ longbox://signed-in?code&state ── browser ◄──④ redirect── server ◄──③ code ── Google
app ──⑥ POST /auth/sign-in {code, verifier} ──► server ──► session
```

- The code in ⑤ lasts two minutes, works once, and only together with the secret behind the challenge in ① (PKCE), which never
  leaves the app until ⑥. Another app that catches the link has nothing.
- The server sends the browser back only to the apps: `longbox://signed-in`, a port on `127.0.0.1`, or its own web page.
- A cookie ties ② to ③, so nobody can have someone else's browser finish their sign-in.
- The server tells the apps an id of its own (`GET /api/v1/server`), so a device that's given a new address knows whether it's the
  same server. If it isn't, the device forgets the last one's session, library and unsynced changes first, after asking.
