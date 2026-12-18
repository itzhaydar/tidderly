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

This first version uses username, email, and password sign-up with password hashing and expiring HTTP-only sessions. Email verification and password recovery are outside this build.

## Mingle

The planned voice backend uses a Worker and a Durable Object for the matchmaking queue and WebSocket signaling. WebRTC carries one-to-one audio, with TURN for connections that need a relay. D1 can keep durable block and report records. This release does not collect microphone access or offer calls.
