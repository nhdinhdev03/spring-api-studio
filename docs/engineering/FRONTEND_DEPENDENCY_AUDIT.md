# Frontend Dependency Audit — Spring API Studio (`v0.3.0`)

## Inventory

| Asset | Lines | Size | SHA-256 (12) | Role |
| :--- | ---: | ---: | :--- | :--- |
| `META-INF/spring-api-studio/index.html` | 520 | 31.5 KB (built) | — | Zero-build UI shell template with `{{STUDIO_*}}` tokens |
| `META-INF/spring-api-studio/app.css` | 2,684 | 55.7 KB | `343b67c75106` | Embedded styles (dark/light theme tokens) |
| `META-INF/spring-api-studio/app.js` | 2,871 | 122.8 KB | `d65e48d9b503` | Vanilla ES2020 IIFE console logic |
| `META-INF/spring-api-studio/favicon.svg` | — | 0.3 KB | `f8a1317bae34` | SVG favicon |
| `playground/playground.css` | 95 | 1.7 KB | `c69899ca3045` | Topbar sandbox pill & responsive overrides |
| `playground/playground-runtime.js` | 2,599 | 111.8 KB | `e7614fbe853d` | Browser-side `window.fetch` sandbox runtime |

**Total core playground payload:** `323.8 KB` (excluding `social-preview.png` at `418.2 KB`).

## Static Checks

| Check | Result | Notes |
| :--- | :--- | :--- |
| JS syntax (`node --check`) | PASS | Checked `playground/playground-runtime.js` and `scripts/build-playground.mjs` |
| ES `import`/`export` statements | 0 | Zero-build IIFE architecture; no circular module graph possible |
| CSS `@import` statements | 0 | No external stylesheet chains |
| External CDN / `http(s)://` URLs in `index.html` | 0 | Air-gap safe |
| Inline event handlers (`on*=`) in `index.html` | 0 | Strict CSP `script-src 'self'` compatible |
| Duplicate top-level CSS selectors in `app.css` | 0 | Clean |
| Unused CSS classes in `app.css` | 0 | Sole regex flag `m-` corresponds to dynamic HTTP method badges `.m-GET`, `.m-POST`, `.m-PUT`, `.m-PATCH`, `.m-DELETE`, `.m-HEAD`, `.m-OPTIONS` |
| Global namespace assignments | 1 (intentional) | `window.fetch` override in `playground/playground-runtime.js` only; `app.js` writes `0` globals |
| `innerHTML` sinks in `app.js` | 45 | Spot-checked rendering paths use `escHtml()` / `highlightJson()` (which escapes above `MAX_HIGHLIGHT_CHARS`). Recommend keeping a manual review rule for any new `innerHTML` template. |
| Browser storage | Scoped | JWT/refresh sessions stored in tab-scoped `sessionStorage`; only theme, history, split height, and variables use `localStorage` |
| Playground synchronization (`scripts/build-playground.mjs`) | PASS | Built cleanly to scratch `_site_baseline`; all `{{STUDIO_*}}` tokens replaced, all asset refs verified non-empty with `?v=<sha256>` hashes |

## Applied Changes

None required — zero dead assets, zero drift, zero external dependencies.

## Remaining Risks

- **Playwright E2E (`scripts/verify-e2e.py`)** could not be executed locally because Python/Playwright are not installed on this machine; run via GitHub Actions `playground-verify` job.
- `app.js` (`2,871` LOC) and `playground-runtime.js` (`2,599` LOC) are single-file scripts; splitting them is intentionally deferred while zero-build simplicity outweighs bundler complexity.
