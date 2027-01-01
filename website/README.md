# Mubasheer Technologies — Static Official Website

Mobile-friendly, zero-dependency static HTML/CSS website with SEO metadata, Open Graph tags, JSON-LD structured data, `sitemap.xml`, `robots.txt`, and `manifest.webmanifest`.

## Files
- `index.html` — Mubasheer Technologies brand hub
- `mubasheer-browser.html` — Official Mubasheer Browser v7.0 page, permissions table, and SHA-256 verification guide
- `faq.html` — Background download, Android 11+ battery saver, VPN, and Music Discovery 2.0 FAQ
- `privacy.html` — Plain-language privacy policy
- `styles.css` — Responsive dark/light CSS (no external CDNs or tracking scripts)
- `sitemap.xml`, `robots.txt`, `manifest.webmanifest` — SEO and crawl metadata

## Free Deployment (Simplest: Cloudflare Pages Direct Upload)
**No GitHub or credit card required:**
1. Sign up for a free Cloudflare account and open **Workers &amp; Pages &rarr; Create &rarr; Pages &rarr; Upload assets**.
2. Name the project `mubasheertech` (gives you `https://mubasheertech.pages.dev/` with automatic HTTPS and unlimited static bandwidth).
3. Drag and drop the contents of this `website/` folder and click **Deploy site**.

*Optional Git auto-deploy:* Connect a GitHub repository instead, set **Build output directory** to `website` (no build command needed), or run `npx wrangler pages deploy website --project-name=mubasheertech`.

Update canonical URLs, `sitemap.xml`, `robots.txt`, and `AppShareHelper.OFFICIAL_WEBSITE_URL` if you connect a custom domain later.

## Google Search Console Indexing Steps
1. Open Google Search Console and add `https://mubasheertech.pages.dev/` as a **URL prefix** property.
2. Verify ownership using the HTML meta tag or DNS TXT record.
3. Submit `https://mubasheertech.pages.dev/sitemap.xml` under **Sitemaps**.
4. Request indexing for `/` and `/mubasheer-browser.html` via **URL Inspection**.

## Publishing a Signed Release APK
Do **not** upload debug APKs. Once you build and sign `app-release.apk` using your private upload keystore (`my-upload-key.jks`):
```bash
sha256sum app-release.apk
```
Then add the verified download link and exact SHA-256 checksum inside `mubasheer-browser.html`.

## Free Services & Hosting Audit (Verify Before Commercial Launch)
| Service | Free Tier Limits | Card Required? | Expiration | Commercial Use Notes |
| --- | --- | --- | --- | --- |
| **Cloudflare Pages** | Unlimited bandwidth &amp; static requests; 500 builds/month | No | Permanent free plan | Allowed on free plan (subject to Cloudflare terms) |
| **GitHub Pages** | Public repos, 1 GB site limit, 100 GB/month soft bandwidth | No | Permanent | Public repo only on free plan; check ToS for heavy commercial traffic |
| **Cloudflare Workers** | 100,000 requests/day | No | Permanent free plan | Allowed; store API keys as encrypted Worker secrets |
| **MusicBrainz WS/2 API** | 1 req/sec with descriptive `User-Agent` | No | Ongoing | Free for non-commercial; commercial use requires respecting rate limits/MetaBrainz licensing |
| **iTunes Search API** | Rate-limited public search (no key) | No | Ongoing | Public metadata lookup; do not cache/redistribute copyrighted media |
| **AudD Music Recognition** | Limited free trial requests (separate account needed) | Check current AudD pricing | Trial/quota-based | Commercial production requires an active AudD API plan + Worker secret |
| **Google Safe Browsing** | Free quota per Google Cloud project | Usually billing account not required for basic free quota; verify in Cloud Console | Ongoing | Subject to Google Safe Browsing API terms |
