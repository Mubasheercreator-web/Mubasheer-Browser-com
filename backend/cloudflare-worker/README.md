# Mubasheer Browser — Optional Proxy Backend (Cloudflare Worker)

This optional proxy keeps your **AudD** and **Google Safe Browsing** API keys off the Android APK so they cannot be extracted by reverse-engineering the app.

Normal web browsing, offline page saving, and novel downloading stay **100% direct** on the user's Android device and never pass through this Worker.

## Endpoints
- `POST /api/music/recognize` — forwards a short recorded audio clip (`multipart/form-data`, field `file`, max 10 MB) to `https://api.audd.io/`.
- `POST /api/safebrowsing/check` — checks a sanitized URL (query, fragment, and credentials stripped) against Google Safe Browsing v4 `threatMatches:find`.
- `GET /health` — reports whether secrets are configured without exposing their values.

## Free Tier Limits
- Cloudflare Workers Free plan includes **100,000 requests/day** (no credit card required for `*.workers.dev` subdomain).

## Deploy from a Browser (Android-phone friendly)
1. Go to https://dash.cloudflare.com/sign-up and create a free account.
2. Open **Workers & Pages** → **Create** → **Create Worker** → name it `mubasheer-browser-proxy` → **Deploy**.
3. Click **Edit code**, paste the contents of `worker.js`, and click **Deploy**.
4. Go to **Settings** → **Variables and Secrets** → **Add**:
   - Type **Secret**, Name `AUDD_API_KEY`, Value = your AudD API token.
   - Type **Secret**, Name `SAFE_BROWSING_API_KEY`, Value = your Google Safe Browsing API key.
5. Copy your Worker URL (for example `https://mubasheer-browser-proxy.<your-subdomain>.workers.dev`).
6. In AI Studio **Secrets**, set:
   - `MUBASHEER_BACKEND_URL` = your Worker URL
   - Do **not** set real `AUDD_API_KEY` or `SAFE_BROWSING_API_KEY` values in AI Studio Secrets for production APKs. Keep the placeholder strings (`YOUR_AUDD_API_KEY`, `YOUR_SAFE_BROWSING_API_KEY`) in `.env.example` so the Secrets Gradle Plugin generates valid `BuildConfig` strings; `ApiConfigHelper` automatically ignores those placeholders at runtime.

## Deploy via Wrangler CLI (Desktop alternative)
```bash
cd backend/cloudflare-worker
npx wrangler deploy
npx wrangler secret put AUDD_API_KEY
npx wrangler secret put SAFE_BROWSING_API_KEY
```

## Verify Deployment
Open `https://<your-worker-url>/health` in a browser. Expected JSON response:
```json
{ "ok": true, "musicConfigured": true, "safeBrowsingConfigured": true }
```
(No secret values are ever returned by `/health`.)

## Rate Limiting Recommendation
Before sharing an APK publicly, add a Cloudflare WAF Rate Limiting rule (Dashboard → **Security** → **WAF** → **Rate limiting rules**) on `/api/music/recognize` and `/api/safebrowsing/check` so third parties cannot exhaust your API quota.

