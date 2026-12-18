# Tidderly web

Tidderly’s responsive app lives in this directory. The repository’s root landing page is deployed separately.

The app includes account creation and sign-in, curated community discovery and membership, a feed, text posts, replies, and upvotes. D1 stores accounts, sessions, memberships, posts, replies, and votes.

## Local development

Use Node.js 22 or later.

```sh
cd web
npm ci
npm run db:local
npm run dev
```

Open the URL Wrangler prints. Its local Worker serves the same static frontend as Vercel and uses a local D1 database. Create an account and join a community to publish a post.

## Deploy with Cloudflare and Vercel

Tidderly production uses the Worker and D1 binding in `wrangler.jsonc`. The Vercel gateway defaults to the deployed Tidderly Worker. Set `TIDDERLY_WORKER_URL` on Vercel only when targeting a different Worker.

1. Authenticate Wrangler to the intended Cloudflare account and run `npx wrangler d1 create tidderly` from this directory. Use the resulting database UUID in `wrangler.jsonc` for the `DB` binding.
2. Add a top-level `vars` entry to `wrangler.jsonc` with `APP_ORIGIN` set to the app’s Vercel URL or custom domain, including `https://` and without a trailing slash. The Worker accepts writes from this origin and its own origin. Give the web project a stable address so the browser’s origin matches.
3. Run `npm run db:remote` and `npm run deploy` to apply the schema and deploy the Worker.
4. In Vercel, create a separate project from the same repository with **Root Directory** set to `web`, **Framework Preset** set to **Other**, and, if using a different Worker, `TIDDERLY_WORKER_URL` set to its HTTPS origin. `vercel.json` serves `public/` and routes `/api/*` to the gateway function. The gateway forwards the session cookie between the browser and Worker so API requests stay same-origin from the browser’s perspective.

Sign-up uses a username, email, and password. Sign-in uses username and password. Sessions expire and use HTTP-only cookies.

## Profiles, suggestions, and email verification

Profile URLs use `/#profile/username`. Photos, bios, and website links are public. Country and gender are self-selected and shown to a Mingle partner only. A bio is required to reply. Mingle requires a country and a gender choice, including “Prefer not to say”.

Community suggestions become communities automatically on the tenth distinct vote. A D1 trigger makes the threshold atomic, and a database constraint limits each account to one vote per suggestion.

Resend is configured for low-volume verification mail. Verify a sender domain you control in Resend, then set `RESEND_API_KEY` and `EMAIL_FROM` as Worker secrets. Keep `APP_ORIGIN` set to the public web app URL. Once configured, new sign-ups receive a verification link and need verification to reply, vote on suggestions, or use Mingle. Earlier accounts retain access. Until the sender is configured, sign-up and sign-in work without verification.

## Mingle

Mingle uses the `MINGLE` SQLite Durable Object binding for a shared matchmaking queue and WebSocket signaling. The Worker issues one-use signaling tickets to signed-in users. Audio uses WebRTC, and D1 stores blocks and reports. No media is recorded. Reports are stored in `mingle_reports` for moderator review.

Apply the D1 migration before deploying this Worker version. The Vercel gateway serves the ticket API, and browsers connect directly to the Worker for WebSockets. If you run a different Worker hostname, add its secure WebSocket origin to `connect-src` in `vercel.json`.

For reliable cross-network calls and relay-only media, provision a Cloudflare Realtime TURN key and set the Worker secrets `MINGLE_TURN_KEY_ID` and `MINGLE_TURN_API_TOKEN`. The Worker exchanges these for short-lived browser credentials. Without both secrets the app uses Cloudflare STUN and direct peer connections. Some networks require TURN, and a direct call may expose network addresses to the other participant.
