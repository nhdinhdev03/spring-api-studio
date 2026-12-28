#!/usr/bin/env node
import { createHash } from "node:crypto";
import { cpSync, existsSync, mkdirSync, readFileSync, rmSync, statSync, writeFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(__dirname, "..");

const STARTER_ASSETS_DIR = path.join(
  ROOT,
  "spring-api-studio-autoconfigure",
  "src",
  "main",
  "resources",
  "META-INF",
  "spring-api-studio"
);
const PLAYGROUND_DIR = path.join(ROOT, "playground");
const SOCIAL_PREVIEW_SRC = path.join(ROOT, "docs", "assets", "social-preview.png");

const PLAYGROUND_URL = "https://nhdinhdev03.github.io/spring-api-studio/";
const PLAYGROUND_TITLE = "Spring API Studio — Interactive Playground";

function parseOutDir(argv) {
  const idx = argv.indexOf("--out");
  if (idx >= 0 && argv[idx + 1]) {
    return path.resolve(process.cwd(), argv[idx + 1]);
  }
  return path.join(ROOT, "_site");
}

function sha256Prefix12(buffer) {
  return createHash("sha256").update(buffer).digest("hex").slice(0, 12);
}

function escapeHtml(value) {
  return String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function escapeJsonForScriptTag(json) {
  return json
    .replace(/</g, "\\u003c")
    .replace(/>/g, "\\u003e")
    .replace(/&/g, "\\u0026")
    .replace(/\u2028/g, "\\u2028")
    .replace(/\u2029/g, "\\u2029");
}

function copyHashedAsset(srcPath, destDir, fileName) {
  if (!existsSync(srcPath)) {
    throw new Error(`Missing required source asset: ${srcPath}`);
  }
  const bytes = readFileSync(srcPath);
  const hash = sha256Prefix12(bytes);
  const destPath = path.join(destDir, fileName);
  cpSync(srcPath, destPath);
  return { fileName, hash, size: bytes.byteLength, destPath };
}

function main() {
  const outDir = parseOutDir(process.argv.slice(2));
  const assetsOutDir = path.join(outDir, "assets");

  rmSync(outDir, { recursive: true, force: true });
  mkdirSync(assetsOutDir, { recursive: true });

  // Zero-drift copy of starter UI assets + playground runtime & social preview
  const assets = {
    favicon: copyHashedAsset(path.join(STARTER_ASSETS_DIR, "favicon.svg"), assetsOutDir, "favicon.svg"),
    appCss: copyHashedAsset(path.join(STARTER_ASSETS_DIR, "app.css"), assetsOutDir, "app.css"),
    appJs: copyHashedAsset(path.join(STARTER_ASSETS_DIR, "app.js"), assetsOutDir, "app.js"),
    playgroundCss: copyHashedAsset(path.join(PLAYGROUND_DIR, "playground.css"), assetsOutDir, "playground.css"),
    playgroundJs: copyHashedAsset(path.join(PLAYGROUND_DIR, "playground-runtime.js"), assetsOutDir, "playground-runtime.js"),
    socialPreview: copyHashedAsset(SOCIAL_PREVIEW_SRC, assetsOutDir, "social-preview.png")
  };

  const config = {
    title: "Spring API Studio",
    contextPath: "",
    studioPath: "/api-studio",
    basePath: "/api-studio",
    openApiPath: "/v3/api-docs",
    sqlProfilerEnabled: true,
    captureParameters: true,
    nPlusOneThreshold: 3,
    duplicateQueryThreshold: 2,
    largeResultThreshold: 500,
    slowQueryMs: 100,
    explainEnabled: true,
    productionProfileWarning: false,
    playgroundMode: true
  };
  const safeConfigJson = escapeJsonForScriptTag(JSON.stringify(config));

  const templatePath = path.join(STARTER_ASSETS_DIR, "index.html");
  if (!existsSync(templatePath)) {
    throw new Error(`Missing starter HTML template: ${templatePath}`);
  }
  let html = readFileSync(templatePath, "utf8");

  const metaTags = [
    `<meta http-equiv="Content-Security-Policy" content="default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; base-uri 'self'; object-src 'none'" />`,
    `<meta name="referrer" content="no-referrer" />`,
    `<meta name="description" content="Interactive browser sandbox for Spring API Studio v0.3.0 — try 17 API routes, 7 guided SQL/N+1 &amp; JWT labs, trace compare (-85.7%), slow SQL, batch inserts, and EXPLAIN plan directly on GitHub Pages." />`,
    `<meta property="og:type" content="website" />`,
    `<meta property="og:title" content="${escapeHtml(PLAYGROUND_TITLE)}" />`,
    `<meta property="og:description" content="Try Spring API Studio v0.3.0 in 3 seconds: N+1 (7 SQL) vs Batched (2 SQL) vs JOIN FETCH (1 SQL), RBAC JWT switching, refresh rotation, Slow SQL, and EXPLAIN." />`,
    `<meta property="og:url" content="${PLAYGROUND_URL}" />`,
    `<meta property="og:image" content="${PLAYGROUND_URL}assets/social-preview.png" />`,
    `<meta name="twitter:card" content="summary_large_image" />`,
    `<meta name="twitter:title" content="${escapeHtml(PLAYGROUND_TITLE)}" />`,
    `<meta name="twitter:image" content="${PLAYGROUND_URL}assets/social-preview.png" />`
  ].join("\n  ");

  const replacements = [
    {
      from: `<title>{{STUDIO_TITLE}}</title>`,
      to: `<title>${escapeHtml(PLAYGROUND_TITLE)}</title>\n  ${metaTags}`
    },
    {
      from: `{{STUDIO_BASE_PATH}}/assets/favicon.svg`,
      to: `./assets/favicon.svg?v=${assets.favicon.hash}`
    },
    {
      from: `<link rel="stylesheet" href="{{STUDIO_BASE_PATH}}/assets/app.css" />`,
      to: `<link rel="stylesheet" href="./assets/app.css?v=${assets.appCss.hash}" />\n  <link rel="stylesheet" href="./assets/playground.css?v=${assets.playgroundCss.hash}" />`
    },
    {
      from: `{{STUDIO_CONFIG_JSON}}`,
      to: safeConfigJson
    },
    {
      from: `{{STUDIO_TITLE}}`,
      to: escapeHtml(PLAYGROUND_TITLE)
    },
    {
      from: `<script src="{{STUDIO_BASE_PATH}}/assets/app.js"></script>`,
      to: `<script src="./assets/playground-runtime.js?v=${assets.playgroundJs.hash}"></script>\n  <script src="./assets/app.js?v=${assets.appJs.hash}"></script>`
    }
  ];

  for (const r of replacements) {
    if (!html.includes(r.from)) {
      throw new Error(`Starter index.html template drifted; expected snippet not found: ${r.from}`);
    }
    html = html.split(r.from).join(r.to);
  }

  if (html.includes("{{STUDIO_")) {
    throw new Error("Unreplaced {{STUDIO_*}} template token remained in generated index.html");
  }

  const indexOutPath = path.join(outDir, "index.html");
  writeFileSync(indexOutPath, html, "utf8");
  writeFileSync(path.join(outDir, ".nojekyll"), "", "utf8");

  // Verify all local ./assets/* references exist and are non-empty
  const assetRefs = [...html.matchAll(/\.\/assets\/([A-Za-z0-9._-]+)(?:\?v=[0-9a-f]+)?/g)].map((m) => m[1]);
  const uniqueRefs = [...new Set(assetRefs)];
  if (uniqueRefs.length < 5) {
    throw new Error(`Expected at least 5 asset references in index.html, found: ${uniqueRefs.join(", ")}`);
  }
  for (const ref of uniqueRefs) {
    const refPath = path.join(assetsOutDir, ref);
    if (!existsSync(refPath) || statSync(refPath).size === 0) {
      throw new Error(`Referenced output asset missing or empty: ${refPath}`);
    }
  }

  const coreBytes =
    statSync(indexOutPath).size +
    assets.appCss.size +
    assets.appJs.size +
    assets.playgroundCss.size +
    assets.playgroundJs.size +
    assets.favicon.size;

  console.log(`Built Interactive Playground -> ${outDir}`);
  console.log(`  index.html               ${(statSync(indexOutPath).size / 1024).toFixed(1)} KB`);
  for (const asset of Object.values(assets)) {
    console.log(`  assets/${asset.fileName.padEnd(22)} ${(asset.size / 1024).toFixed(1)} KB  (?v=${asset.hash})`);
  }
  console.log(`  Total core app payload:  ${(coreBytes / 1024).toFixed(1)} KB (excl. OG preview PNG)`);
}

main();
