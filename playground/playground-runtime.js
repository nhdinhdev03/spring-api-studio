(() => {
  "use strict";

  const STORAGE_AUTH_STATE = "spring_api_studio_sandbox_auth_v1";
  const GITHUB_QUICKSTART_URL = "https://github.com/nhdinhdev03/spring-api-studio#60-second-quick-start";
  const JWT_ISSUER = "spring-api-studio-demo";
  const JWT_TTL_SECONDS = 3600;
  const REFRESH_TTL_SECONDS = 86400 * 7;
  const MAX_TRACES = 200;
  const N_PLUS_ONE_THRESHOLD = 3;
  const DUPLICATE_QUERY_THRESHOLD = 2;
  const SLOW_QUERY_MS = 100;
  const LARGE_RESULT_THRESHOLD = 500;

  const originalFetch = window.fetch.bind(window);
  const textEncoder = new TextEncoder();
  const textDecoder = new TextDecoder();

  // ---------------- Pure-JS SHA-256 & HMAC-SHA256 fallback (works on HTTP & HTTPS) ----------------

  const SHA256_K = new Uint32Array([
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
  ]);

  function rotr(x, n) {
    return (x >>> n) | (x << (32 - n));
  }

  function sha256Bytes(messageBytes) {
    const len = messageBytes.length;
    const bitLenHi = Math.floor((len * 8) / 0x100000000);
    const bitLenLo = (len * 8) >>> 0;
    const padLen = ((len + 9 + 63) & ~63);
    const padded = new Uint8Array(padLen);
    padded.set(messageBytes);
    padded[len] = 0x80;
    const view = new DataView(padded.buffer);
    view.setUint32(padLen - 8, bitLenHi, false);
    view.setUint32(padLen - 4, bitLenLo, false);

    let h0 = 0x6a09e667;
    let h1 = 0xbb67ae85;
    let h2 = 0x3c6ef372;
    let h3 = 0xa54ff53a;
    let h4 = 0x510e527f;
    let h5 = 0x9b05688c;
    let h6 = 0x1f83d9ab;
    let h7 = 0x5be0cd19;
    const w = new Uint32Array(64);

    for (let offset = 0; offset < padLen; offset += 64) {
      for (let i = 0; i < 16; i++) {
        w[i] = view.getUint32(offset + i * 4, false);
      }
      for (let i = 16; i < 64; i++) {
        const s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3);
        const s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10);
        w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
      }

      let a = h0, b = h1, c = h2, d = h3, e = h4, f = h5, g = h6, h = h7;
      for (let i = 0; i < 64; i++) {
        const S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
        const ch = (e & f) ^ (~e & g);
        const temp1 = (h + S1 + ch + SHA256_K[i] + w[i]) >>> 0;
        const S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
        const maj = (a & b) ^ (a & c) ^ (b & c);
        const temp2 = (S0 + maj) >>> 0;
        h = g; g = f; f = e;
        e = (d + temp1) >>> 0;
        d = c; c = b; b = a;
        a = (temp1 + temp2) >>> 0;
      }
      h0 = (h0 + a) >>> 0; h1 = (h1 + b) >>> 0; h2 = (h2 + c) >>> 0; h3 = (h3 + d) >>> 0;
      h4 = (h4 + e) >>> 0; h5 = (h5 + f) >>> 0; h6 = (h6 + g) >>> 0; h7 = (h7 + h) >>> 0;
    }

    const out = new Uint8Array(32);
    const outView = new DataView(out.buffer);
    outView.setUint32(0, h0, false);
    outView.setUint32(4, h1, false);
    outView.setUint32(8, h2, false);
    outView.setUint32(12, h3, false);
    outView.setUint32(16, h4, false);
    outView.setUint32(20, h5, false);
    outView.setUint32(24, h6, false);
    outView.setUint32(28, h7, false);
    return out;
  }

  function hmacSha256Sync(keyBytes, messageBytes) {
    let key = keyBytes;
    if (key.length > 64) key = sha256Bytes(key);
    const block = new Uint8Array(64);
    block.set(key);
    const ipad = new Uint8Array(64 + messageBytes.length);
    const opad = new Uint8Array(64 + 32);
    for (let i = 0; i < 64; i++) {
      ipad[i] = block[i] ^ 0x36;
      opad[i] = block[i] ^ 0x5c;
    }
    ipad.set(messageBytes, 64);
    const inner = sha256Bytes(ipad);
    opad.set(inner, 64);
    return sha256Bytes(opad);
  }

  async function hmacSha256(keyBytes, dataStr) {
    const msgBytes = textEncoder.encode(dataStr);
    if (window.crypto && window.crypto.subtle) {
      try {
        const key = await window.crypto.subtle.importKey(
          "raw",
          keyBytes,
          { name: "HMAC", hash: "SHA-256" },
          false,
          ["sign"]
        );
        const sig = await window.crypto.subtle.sign("HMAC", key, msgBytes);
        return new Uint8Array(sig);
      } catch (_) {
        // Fallback to pure-JS HMAC-SHA256
      }
    }
    return hmacSha256Sync(keyBytes, msgBytes);
  }

  function bytesToBase64Url(bytes) {
    let bin = "";
    for (let i = 0; i < bytes.length; i++) {
      bin += String.fromCharCode(bytes[i]);
    }
    return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }

  function base64UrlToBytes(b64u) {
    const pad = "=".repeat((4 - (b64u.length % 4)) % 4);
    const b64 = (b64u + pad).replace(/-/g, "+").replace(/_/g, "/");
    const bin = atob(b64);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }

  function randomBytes(len) {
    const out = new Uint8Array(len);
    if (window.crypto && window.crypto.getRandomValues) {
      window.crypto.getRandomValues(out);
    } else {
      for (let i = 0; i < len; i++) out[i] = Math.floor(Math.random() * 256);
    }
    return out;
  }

  function uuidv4() {
    if (window.crypto && typeof window.crypto.randomUUID === "function") {
      return window.crypto.randomUUID();
    }
    const b = randomBytes(16);
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    const hex = Array.from(b, (x) => x.toString(16).padStart(2, "0")).join("");
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
  }

  function timingSafeEqual(a, b) {
    if (a.length !== b.length) return false;
    let diff = 0;
    for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
    return diff === 0;
  }

  function round2(value) {
    return Math.round(Number(value) * 100) / 100;
  }

  function roundMoney(value) {
    return Math.round(Number(value) * 100) / 100;
  }

  function cleanDisplay(sql) {
    return String(sql || "").trim().replace(/\s+/g, " ");
  }

  function sqlLiteral(val) {
    if (val === null || val === undefined) return "NULL";
    if (typeof val === "number") return String(val);
    return `'${String(val).replace(/'/g, "''")}'`;
  }

  function abortableSleep(ms, signal) {
    return new Promise((resolve, reject) => {
      if (signal && signal.aborted) {
        const err = new DOMException("The operation was aborted.", "AbortError");
        reject(err);
        return;
      }
      const timer = setTimeout(() => {
        if (signal) signal.removeEventListener("abort", onAbort);
        resolve();
      }, ms);
      const onAbort = () => {
        clearTimeout(timer);
        const err = new DOMException("The operation was aborted.", "AbortError");
        reject(err);
      };
      if (signal) signal.addEventListener("abort", onAbort, { once: true });
    });
  }

  // ---------------- Tab-scoped Auth Store (sessionStorage survives F5) ----------------

  const DEMO_USERS = {
    "alex@springstudio.dev": {
      email: "alex@springstudio.dev",
      name: "Alex Rivera",
      password: "studio123",
      roles: ["USER"]
    },
    "admin@springstudio.dev": {
      email: "admin@springstudio.dev",
      name: "Taylor Chen",
      password: "admin123",
      roles: ["USER", "ADMIN"]
    }
  };

  function loadAuthState() {
    try {
      const raw = sessionStorage.getItem(STORAGE_AUTH_STATE);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (parsed && typeof parsed.secretB64 === "string") {
          return {
            secretB64: parsed.secretB64,
            refreshTokens: parsed.refreshTokens && typeof parsed.refreshTokens === "object" ? parsed.refreshTokens : {},
            revokedJtis: parsed.revokedJtis && typeof parsed.revokedJtis === "object" ? parsed.revokedJtis : {}
          };
        }
      }
    } catch (_) {}
    const fresh = {
      secretB64: bytesToBase64Url(randomBytes(32)),
      refreshTokens: {},
      revokedJtis: {}
    };
    saveAuthState(fresh);
    return fresh;
  }

  function saveAuthState(st) {
    try {
      sessionStorage.setItem(STORAGE_AUTH_STATE, JSON.stringify(st));
    } catch (_) {}
  }

  const authStore = loadAuthState();
  const jwtSecretBytes = base64UrlToBytes(authStore.secretB64);

  function evictExpiredAuthEntries() {
    const nowSec = Math.floor(Date.now() / 1000);
    let dirty = false;
    for (const [k, v] of Object.entries(authStore.refreshTokens)) {
      if (!v || v.expiresAt <= nowSec) {
        delete authStore.refreshTokens[k];
        dirty = true;
      }
    }
    for (const [k, exp] of Object.entries(authStore.revokedJtis)) {
      if (!exp || exp <= nowSec) {
        delete authStore.revokedJtis[k];
        dirty = true;
      }
    }
    if (dirty) saveAuthState(authStore);
  }

  async function issueAccessToken(user) {
    const nowSec = Math.floor(Date.now() / 1000);
    const header = { alg: "HS256", typ: "JWT" };
    const payload = {
      sub: user.email,
      name: user.name,
      roles: user.roles,
      iss: JWT_ISSUER,
      jti: uuidv4(),
      iat: nowSec,
      exp: nowSec + JWT_TTL_SECONDS
    };
    const headerB64 = bytesToBase64Url(textEncoder.encode(JSON.stringify(header)));
    const payloadB64 = bytesToBase64Url(textEncoder.encode(JSON.stringify(payload)));
    const signingInput = `${headerB64}.${payloadB64}`;
    const sig = await hmacSha256(jwtSecretBytes, signingInput);
    return `${signingInput}.${bytesToBase64Url(sig)}`;
  }

  function issueRefreshToken(email) {
    evictExpiredAuthEntries();
    const token = "rt_" + bytesToBase64Url(randomBytes(32));
    authStore.refreshTokens[token] = {
      email: email.toLowerCase(),
      expiresAt: Math.floor(Date.now() / 1000) + REFRESH_TTL_SECONDS
    };
    saveAuthState(authStore);
    return token;
  }

  function consumeRefreshToken(token) {
    if (!token || typeof token !== "string") return null;
    evictExpiredAuthEntries();
    const key = token.trim();
    const entry = authStore.refreshTokens[key];
    delete authStore.refreshTokens[key];
    saveAuthState(authStore);
    if (!entry || entry.expiresAt <= Math.floor(Date.now() / 1000)) return null;
    return DEMO_USERS[entry.email] || null;
  }

  function revokeRefreshToken(token) {
    if (!token || typeof token !== "string") return;
    delete authStore.refreshTokens[token.trim()];
    saveAuthState(authStore);
  }

  function revokeAccessJti(jti, expSec) {
    if (!jti) return;
    evictExpiredAuthEntries();
    const fallbackExp = Math.floor(Date.now() / 1000) + JWT_TTL_SECONDS;
    authStore.revokedJtis[String(jti)] = Number(expSec) > 0 ? Number(expSec) : fallbackExp;
    saveAuthState(authStore);
  }

  function isAccessJtiRevoked(jti) {
    if (!jti) return false;
    evictExpiredAuthEntries();
    const exp = authStore.revokedJtis[String(jti)];
    return typeof exp === "number" && exp > Math.floor(Date.now() / 1000);
  }

  function extractBearerToken(headerVal) {
    if (!headerVal || typeof headerVal !== "string") return null;
    const trimmed = headerVal.trim();
    if (trimmed.length > 7 && /^bearer\s+/i.test(trimmed)) {
      const tok = trimmed.slice(7).trim();
      return tok || null;
    }
    return null;
  }

  async function verifyAndParseJwt(token) {
    if (!token || typeof token !== "string") return null;
    const parts = token.trim().split(".");
    if (parts.length !== 3 || parts.some((p) => !p)) return null;
    try {
      const signingInput = `${parts[0]}.${parts[1]}`;
      const expected = await hmacSha256(jwtSecretBytes, signingInput);
      const actual = base64UrlToBytes(parts[2]);
      if (!timingSafeEqual(expected, actual)) return null;

      const header = JSON.parse(textDecoder.decode(base64UrlToBytes(parts[0])));
      if (!header || header.alg !== "HS256") return null;
      if (header.typ !== undefined && header.typ !== "JWT") return null;

      const payload = JSON.parse(textDecoder.decode(base64UrlToBytes(parts[1])));
      if (!payload || payload.iss !== JWT_ISSUER) return null;
      if (typeof payload.exp !== "number") return null;
      if (Math.floor(Date.now() / 1000) >= payload.exp) return null;
      return payload;
    } catch (_) {
      return null;
    }
  }

  async function authenticateRequest(headers) {
    const token = extractBearerToken(headers.get("authorization"));
    if (!token) return null;
    const claims = await verifyAndParseJwt(token);
    if (!claims) return null;
    if (isAccessJtiRevoked(claims.jti)) return null;
    return claims;
  }

  function hasRole(claims, role) {
    return Boolean(claims && Array.isArray(claims.roles) && claims.roles.includes(role));
  }

  // ---------------- In-Memory Database (exact seed from DemoDataSeeder.java) ----------------

  function createSeedDb() {
    const baseMs = Date.now() - 6 * 24 * 3600 * 1000;
    const dayIso = (offsetDays) => new Date(baseMs + offsetDays * 24 * 3600 * 1000).toISOString();

    const products = [
      { id: 1, sku: "KEY-MECH-75", name: "Nimbus 75 Mechanical Keyboard", category: "Keyboards", price: 129.0, stock: 34 },
      { id: 2, sku: "KEY-CAP-PBT", name: "Emerald Wave PBT Keycaps", category: "Keyboards", price: 49.0, stock: 60 },
      { id: 3, sku: "KEY-LOW-65", name: "Drift 65 Low-Profile Board", category: "Keyboards", price: 149.0, stock: 6 },
      { id: 4, sku: "MOU-ERGO-PRO", name: "ArcLift Wireless Mouse", category: "Peripherals", price: 79.5, stock: 42 },
      { id: 5, sku: "MON-4K-27", name: "StudioView 27 4K Monitor", category: "Monitors", price: 449.0, stock: 5 },
      { id: 6, sku: "HUB-USB4-11", name: "DockCore USB4 11-Port Hub", category: "Accessories", price: 119.0, stock: 28 },
      { id: 7, sku: "AUD-ANC-02", name: "Pulse Quiet ANC Headset", category: "Audio", price: 199.0, stock: 8 },
      { id: 8, sku: "MIC-USB-CARD", name: "VoiceClear Cardioid Mic", category: "Audio", price: 89.0, stock: 30 },
      { id: 9, sku: "PAD-WOOL-XL", name: "DeskMat Merino Felt XL", category: "Accessories", price: 39.0, stock: 75 },
      { id: 10, sku: "CAM-4K-PRO", name: "LensPro 4K Desk Webcam", category: "Peripherals", price: 169.0, stock: 4 }
    ];

    let nextOrderItemId = 1;
    function mkOrder(id, orderNumber, customerEmail, status, createdAt, items) {
      const totalAmount = roundMoney(items.reduce((sum, i) => sum + i.unitPrice * i.quantity, 0));
      return {
        id,
        version: 0,
        orderNumber,
        customerEmail,
        status,
        totalAmount,
        createdAt,
        items: items.map((i) => ({ id: nextOrderItemId++, ...i }))
      };
    }

    const orders = [
      mkOrder(1, "ORD-2026-1001", "alex@springstudio.dev", "PAID", dayIso(0), [
        { sku: "KEY-MECH-75", productName: "Nimbus 75 Mechanical Keyboard", quantity: 1, unitPrice: 129.0 },
        { sku: "KEY-CAP-PBT", productName: "Emerald Wave PBT Keycaps", quantity: 1, unitPrice: 49.0 },
        { sku: "PAD-WOOL-XL", productName: "DeskMat Merino Felt XL", quantity: 1, unitPrice: 39.0 }
      ]),
      mkOrder(2, "ORD-2026-1002", "maya@acme.dev", "SHIPPED", dayIso(1), [
        { sku: "MON-4K-27", productName: "StudioView 27 4K Monitor", quantity: 1, unitPrice: 449.0 },
        { sku: "HUB-USB4-11", productName: "DockCore USB4 11-Port Hub", quantity: 1, unitPrice: 119.0 },
        { sku: "MOU-ERGO-PRO", productName: "ArcLift Wireless Mouse", quantity: 1, unitPrice: 79.5 }
      ]),
      mkOrder(3, "ORD-2026-1003", "daniel@cloudops.io", "DELIVERED", dayIso(2), [
        { sku: "AUD-ANC-02", productName: "Pulse Quiet ANC Headset", quantity: 1, unitPrice: 199.0 },
        { sku: "MIC-USB-CARD", productName: "VoiceClear Cardioid Mic", quantity: 1, unitPrice: 89.0 },
        { sku: "PAD-WOOL-XL", productName: "DeskMat Merino Felt XL", quantity: 2, unitPrice: 39.0 }
      ]),
      mkOrder(4, "ORD-2026-1004", "linh@devworks.vn", "PAID", dayIso(3), [
        { sku: "KEY-MECH-75", productName: "Nimbus 75 Mechanical Keyboard", quantity: 2, unitPrice: 129.0 },
        { sku: "MOU-ERGO-PRO", productName: "ArcLift Wireless Mouse", quantity: 1, unitPrice: 79.5 },
        { sku: "KEY-CAP-PBT", productName: "Emerald Wave PBT Keycaps", quantity: 1, unitPrice: 49.0 }
      ]),
      mkOrder(5, "ORD-2026-1005", "sam@javastack.org", "PENDING", dayIso(4), [
        { sku: "HUB-USB4-11", productName: "DockCore USB4 11-Port Hub", quantity: 1, unitPrice: 119.0 },
        { sku: "MON-4K-27", productName: "StudioView 27 4K Monitor", quantity: 1, unitPrice: 449.0 },
        { sku: "AUD-ANC-02", productName: "Pulse Quiet ANC Headset", quantity: 1, unitPrice: 199.0 }
      ]),
      mkOrder(6, "ORD-2026-1006", "claire@springcraft.dev", "SHIPPED", dayIso(5), [
        { sku: "MIC-USB-CARD", productName: "VoiceClear Cardioid Mic", quantity: 1, unitPrice: 89.0 },
        { sku: "PAD-WOOL-XL", productName: "DeskMat Merino Felt XL", quantity: 1, unitPrice: 39.0 },
        { sku: "MOU-ERGO-PRO", productName: "ArcLift Wireless Mouse", quantity: 1, unitPrice: 79.5 }
      ])
    ];

    return {
      products,
      orders,
      nextProductId: products.length + 1,
      nextOrderId: orders.length + 1,
      nextOrderItemId
    };
  }

  const db = createSeedDb();

  const ALLOWED_TRANSITIONS = {
    PENDING: ["PAID", "CANCELLED"],
    PAID: ["SHIPPED", "CANCELLED"],
    SHIPPED: ["DELIVERED"],
    DELIVERED: [],
    CANCELLED: []
  };

  function toOrderDto(order) {
    return {
      id: order.id,
      orderNumber: order.orderNumber,
      customerEmail: order.customerEmail,
      status: order.status,
      totalAmount: order.totalAmount,
      createdAt: order.createdAt,
      items: order.items.map((i) => ({
        sku: i.sku,
        productName: i.productName,
        quantity: i.quantity,
        unitPrice: i.unitPrice
      }))
    };
  }

  // ---------------- Studio Metadata: 17 Routes, OpenAPI 3 & 7 Guided Labs ----------------

  const ENDPOINTS = [
    {
      id: "GET /api/admin/dashboard",
      tag: "AdminAndReport",
      method: "GET",
      path: "/api/admin/dashboard",
      summary: "Admin Dashboard",
      handlerClass: "AdminAndReportController",
      handlerMethod: "adminDashboard",
      requiresAuth: true,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "GET /api/reports/duplicate-queries",
      tag: "AdminAndReport",
      method: "GET",
      path: "/api/reports/duplicate-queries",
      summary: "Duplicate Queries Report",
      handlerClass: "AdminAndReportController",
      handlerMethod: "duplicateQueriesReport",
      requiresAuth: false,
      pathParams: [],
      queryParams: [{ name: "category", type: "String", required: false, defaultValue: "Keyboards", sampleValue: "Keyboards" }],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "GET /api/reports/revenue-slow",
      tag: "AdminAndReport",
      method: "GET",
      path: "/api/reports/revenue-slow",
      summary: "Slow Revenue Report",
      handlerClass: "AdminAndReportController",
      handlerMethod: "slowRevenueReport",
      requiresAuth: false,
      pathParams: [],
      queryParams: [{ name: "delayMs", type: "int", required: false, defaultValue: "135", sampleValue: "135" }],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "POST /api/auth/login",
      tag: "Auth",
      method: "POST",
      path: "/api/auth/login",
      summary: "Login",
      handlerClass: "AuthController",
      handlerMethod: "login",
      requiresAuth: false,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: JSON.stringify({ email: "alex@springstudio.dev", password: "studio123" }, null, 2),
      headerParams: [],
      multipart: false,
      consumes: "application/json"
    },
    {
      id: "POST /api/auth/logout",
      tag: "Auth",
      method: "POST",
      path: "/api/auth/logout",
      summary: "Logout",
      handlerClass: "AuthController",
      handlerMethod: "logout",
      requiresAuth: false,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: JSON.stringify({ refreshToken: "rt_sample_refresh_token" }, null, 2),
      headerParams: [],
      multipart: false,
      consumes: "application/json"
    },
    {
      id: "POST /api/auth/refresh",
      tag: "Auth",
      method: "POST",
      path: "/api/auth/refresh",
      summary: "Refresh",
      handlerClass: "AuthController",
      handlerMethod: "refresh",
      requiresAuth: false,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: JSON.stringify({ refreshToken: "rt_sample_refresh_token" }, null, 2),
      headerParams: [],
      multipart: false,
      consumes: "application/json"
    },
    {
      id: "POST /api/orders",
      tag: "Orders",
      method: "POST",
      path: "/api/orders",
      summary: "Create Order",
      handlerClass: "OrderController",
      handlerMethod: "createOrder",
      requiresAuth: true,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: JSON.stringify({
        customerEmail: "alex@springstudio.dev",
        items: [{ sku: "KEY-MECH-75", productName: "Nimbus 75 Mechanical Keyboard", quantity: 2, unitPrice: 129.0 }]
      }, null, 2),
      headerParams: [],
      multipart: false,
      consumes: "application/json"
    },
    {
      id: "GET /api/orders/batched",
      tag: "Orders",
      method: "GET",
      path: "/api/orders/batched",
      summary: "List Orders Batched",
      handlerClass: "OrderController",
      handlerMethod: "listOrdersBatched",
      requiresAuth: true,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "GET /api/orders/n-plus-one",
      tag: "Orders",
      method: "GET",
      path: "/api/orders/n-plus-one",
      summary: "List Orders NPlus One",
      handlerClass: "OrderController",
      handlerMethod: "listOrdersNPlusOne",
      requiresAuth: true,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "GET /api/orders/optimized",
      tag: "Orders",
      method: "GET",
      path: "/api/orders/optimized",
      summary: "List Orders Optimized",
      handlerClass: "OrderController",
      handlerMethod: "listOrdersOptimized",
      requiresAuth: true,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "DELETE /api/orders/{id}",
      tag: "Orders",
      method: "DELETE",
      path: "/api/orders/{id}",
      summary: "Delete Order",
      handlerClass: "OrderController",
      handlerMethod: "deleteOrder",
      requiresAuth: true,
      pathParams: [{ name: "id", type: "Long", required: true, defaultValue: null, sampleValue: "1" }],
      queryParams: [],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "GET /api/orders/{id}",
      tag: "Orders",
      method: "GET",
      path: "/api/orders/{id}",
      summary: "Get Order",
      handlerClass: "OrderController",
      handlerMethod: "getOrder",
      requiresAuth: true,
      pathParams: [{ name: "id", type: "Long", required: true, defaultValue: null, sampleValue: "1" }],
      queryParams: [],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "PATCH /api/orders/{id}/status",
      tag: "Orders",
      method: "PATCH",
      path: "/api/orders/{id}/status",
      summary: "Update Status",
      handlerClass: "OrderController",
      handlerMethod: "updateStatus",
      requiresAuth: true,
      pathParams: [{ name: "id", type: "Long", required: true, defaultValue: null, sampleValue: "1" }],
      queryParams: [],
      sampleRequestBody: JSON.stringify({ status: "PAID" }, null, 2),
      headerParams: [],
      multipart: false,
      consumes: "application/json"
    },
    {
      id: "GET /api/products",
      tag: "Products",
      method: "GET",
      path: "/api/products",
      summary: "List Products",
      handlerClass: "ProductController",
      handlerMethod: "listProducts",
      requiresAuth: false,
      pathParams: [],
      queryParams: [
        { name: "category", type: "String", required: false, defaultValue: null, sampleValue: "Keyboards" },
        { name: "maxPrice", type: "BigDecimal", required: false, defaultValue: null, sampleValue: "150" },
        { name: "q", type: "String", required: false, defaultValue: null, sampleValue: "4K" },
        { name: "page", type: "int", required: false, defaultValue: "0", sampleValue: "0" },
        { name: "size", type: "int", required: false, defaultValue: "5", sampleValue: "5" },
        { name: "sort", type: "String", required: false, defaultValue: "price,asc", sampleValue: "price,asc" }
      ],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "POST /api/products",
      tag: "Products",
      method: "POST",
      path: "/api/products",
      summary: "Create Product",
      handlerClass: "ProductController",
      handlerMethod: "createProduct",
      requiresAuth: true,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: JSON.stringify({
        sku: "KEY-PRO-98",
        name: "Aurora 98 Tactile Keyboard",
        category: "Keyboards",
        price: 189.0,
        stock: 18
      }, null, 2),
      headerParams: [],
      multipart: false,
      consumes: "application/json"
    },
    {
      id: "GET /api/products/{id}",
      tag: "Products",
      method: "GET",
      path: "/api/products/{id}",
      summary: "Get Product",
      handlerClass: "ProductController",
      handlerMethod: "getProduct",
      requiresAuth: false,
      pathParams: [{ name: "id", type: "Long", required: true, defaultValue: null, sampleValue: "1" }],
      queryParams: [],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    },
    {
      id: "GET /api/users/me",
      tag: "Users",
      method: "GET",
      path: "/api/users/me",
      summary: "Me",
      handlerClass: "UserController",
      handlerMethod: "me",
      requiresAuth: true,
      pathParams: [],
      queryParams: [],
      sampleRequestBody: null,
      headerParams: [],
      multipart: false,
      consumes: null
    }
  ];

  const OPENAPI_SPEC = {
    openapi: "3.0.1",
    info: {
      title: "Spring API Studio — Interactive Sandbox API",
      version: "0.3.0",
      description: "Client-side simulated commerce API mirroring spring-api-studio-demo."
    },
    components: {
      securitySchemes: {
        bearerAuth: { type: "http", scheme: "bearer", bearerFormat: "JWT" }
      }
    },
    paths: {
      "/api/admin/dashboard": {
        get: { tags: ["Admin"], summary: "Admin KPI dashboard (returns 403 for USER tokens)", security: [{ bearerAuth: [] }] }
      },
      "/api/reports/revenue-slow": {
        get: { tags: ["Reports"], summary: "Simulated slow SQL aggregation sleeping once (triggers SLOW badge)", security: [{ bearerAuth: [] }] }
      },
      "/api/reports/duplicate-queries": {
        get: { tags: ["Reports"], summary: "Intentional duplicate exact SELECT demo (triggers DUP badge & supports EXPLAIN)", security: [{ bearerAuth: [] }] }
      },
      "/api/auth/login": {
        post: { tags: ["Auth"], summary: "Sign in with BCrypt account (USER or ADMIN)" }
      },
      "/api/auth/refresh": {
        post: { tags: ["Auth"], summary: "Rotate access JWT using a valid refresh token" }
      },
      "/api/auth/logout": {
        post: { tags: ["Auth"], summary: "Revoke current access JWT (jti) and optional refresh token" }
      },
      "/api/orders/n-plus-one": {
        get: { tags: ["Orders"], summary: "List orders — Lazy N+1 anti-pattern (7 SQL queries)", security: [{ bearerAuth: [] }] }
      },
      "/api/orders/batched": {
        get: { tags: ["Orders"], summary: "List orders — Batched IN clause (2 SQL queries)", security: [{ bearerAuth: [] }] }
      },
      "/api/orders/optimized": {
        get: { tags: ["Orders"], summary: "List orders — Optimized JOIN FETCH (1 SQL query)", security: [{ bearerAuth: [] }] }
      },
      "/api/orders": {
        post: { tags: ["Orders"], summary: "Create order with Bean Validation (400 ProblemDetail on error)", security: [{ bearerAuth: [] }] }
      },
      "/api/orders/{id}": {
        get: { tags: ["Orders"], summary: "Fetch order by ID (returns RFC 7807 404 if missing)", security: [{ bearerAuth: [] }] },
        delete: { tags: ["Orders"], summary: "Delete an order by ID (returns 204 No Content)", security: [{ bearerAuth: [] }] }
      },
      "/api/orders/{id}/status": {
        patch: { tags: ["Orders"], summary: "Transition order status (PENDING→PAID→SHIPPED→DELIVERED)", security: [{ bearerAuth: [] }] }
      },
      "/api/products": {
        get: { tags: ["Products"], summary: "Search products with pagination, filter & sort" },
        post: { tags: ["Products"], summary: "Create product (ADMIN role required — 403 for USER)", security: [{ bearerAuth: [] }] }
      },
      "/api/products/{id}": {
        get: { tags: ["Products"], summary: "Fetch single product by ID" }
      },
      "/api/users/me": {
        get: { tags: ["Users"], summary: "Inspect authenticated user claims", security: [{ bearerAuth: [] }] }
      }
    }
  };

  const SCENARIOS = [
    {
      id: "n-plus-one-lab",
      title: "N+1 vs Batched vs JOIN FETCH",
      category: "SQL Performance",
      difficulty: "Core Lab",
      description: "Execute all three order endpoints and compare 7 SQL → 2 SQL → 1 SQL side-by-side.",
      steps: [
        {
          label: "1. Login as USER",
          method: "POST",
          path: "/api/auth/login",
          body: "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
          useAuth: false,
          expected: "200 OK + JWT auto-captured",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "2. Run N+1 anti-pattern",
          method: "GET",
          path: "/api/orders/n-plus-one",
          body: null,
          useAuth: true,
          expected: "200 OK · 7 SQL · N+1 alert on order_items",
          assertions: { status: 200, expectNPlusOne: true },
          captureVars: {}
        },
        {
          label: "3. Run Batched IN query",
          method: "GET",
          path: "/api/orders/batched",
          body: null,
          useAuth: true,
          expected: "200 OK · ≤2 SQL · optimal batched fetch",
          assertions: { status: 200, maxSqlCount: 2, expectNPlusOne: false },
          captureVars: {}
        },
        {
          label: "4. Run JOIN FETCH",
          method: "GET",
          path: "/api/orders/optimized",
          body: null,
          useAuth: true,
          expected: "200 OK · 1 SQL · single join query",
          assertions: { status: 200, maxSqlCount: 1, expectNPlusOne: false },
          captureVars: {}
        }
      ]
    },
    {
      id: "rbac-jwt-lab",
      title: "RBAC, Refresh Rotation & Revocation",
      category: "Security",
      difficulty: "Intermediate",
      description: "Verify 403 Forbidden as USER, switch to ADMIN for 200 OK, rotate tokens via refresh, then revoke via logout.",
      steps: [
        {
          label: "1. Login as USER",
          method: "POST",
          path: "/api/auth/login",
          body: "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
          useAuth: false,
          expected: "200 OK · role: [USER]",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "2. Hit Admin Dashboard (USER)",
          method: "GET",
          path: "/api/admin/dashboard",
          body: null,
          useAuth: true,
          expected: "403 Forbidden (ProblemDetail)",
          assertions: { status: 403 },
          captureVars: {}
        },
        {
          label: "3. Switch to ADMIN",
          method: "POST",
          path: "/api/auth/login",
          body: "{\"email\":\"admin@springstudio.dev\",\"password\":\"admin123\"}",
          useAuth: false,
          expected: "200 OK · role: [USER, ADMIN]",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "4. Hit Admin Dashboard (ADMIN)",
          method: "GET",
          path: "/api/admin/dashboard",
          body: null,
          useAuth: true,
          expected: "200 OK · ≤6 SQL KPI aggregations",
          assertions: { status: 200, maxSqlCount: 6 },
          captureVars: {}
        },
        {
          label: "5. Refresh token rotation",
          method: "POST",
          path: "/api/auth/refresh",
          body: "{\"refreshToken\":\"{{refreshToken}}\"}",
          useAuth: false,
          expected: "200 OK · rotated accessToken & refreshToken",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "6. Logout & revoke JWT + refresh",
          method: "POST",
          path: "/api/auth/logout",
          body: "{\"refreshToken\":\"{{refreshToken}}\"}",
          useAuth: true,
          expected: "200 OK · jti blacklisted & refresh revoked",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "7. Re-try /api/users/me",
          method: "GET",
          path: "/api/users/me",
          body: null,
          useAuth: true,
          expected: "401 Unauthorized (revoked token)",
          assertions: { status: 401 },
          captureVars: {}
        }
      ]
    },
    {
      id: "slow-sql-lab",
      title: "Slow SQL Detection",
      category: "SQL Performance",
      difficulty: "Beginner",
      description: "Trigger a real >100ms JDBC query (sleeping once) and inspect bound parameters & SLOW badge.",
      steps: [
        {
          label: "1. Login first",
          method: "POST",
          path: "/api/auth/login",
          body: "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
          useAuth: false,
          expected: "200 OK + Bearer JWT",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "2. Slow revenue report",
          method: "GET",
          path: "/api/reports/revenue-slow?delayMs=135",
          body: null,
          useAuth: true,
          expected: "200 OK · SLOW badge (>100ms, single sleep)",
          assertions: { status: 200, expectSlowQuery: true, maxLatencyMs: 600 },
          captureVars: {}
        }
      ]
    },
    {
      id: "validation-errors-lab",
      title: "Validation & RFC 7807 Errors",
      category: "API Contracts",
      difficulty: "Beginner",
      description: "Test Bean Validation field errors (400) and resource missing handling (404).",
      steps: [
        {
          label: "1. Login first",
          method: "POST",
          path: "/api/auth/login",
          body: "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
          useAuth: false,
          expected: "200 OK + Bearer JWT",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "2. Invalid order payload",
          method: "POST",
          path: "/api/orders",
          body: "{\"customerEmail\":\"not-an-email\",\"items\":[{\"sku\":\"\",\"productName\":\"\",\"quantity\":0,\"unitPrice\":-5}]}",
          useAuth: true,
          expected: "400 Bad Request · ProblemDetail with errors",
          assertions: { status: 400, bodyContains: "errors" },
          captureVars: {}
        },
        {
          label: "3. Missing order ID",
          method: "GET",
          path: "/api/orders/9999",
          body: null,
          useAuth: true,
          expected: "404 Not Found · ProblemDetail",
          assertions: { status: 404 },
          captureVars: {}
        }
      ]
    },
    {
      id: "pagination-filter-lab",
      title: "Pagination, Filter & Sort",
      category: "Catalog",
      difficulty: "Beginner",
      description: "Practice Criteria Specification filtering against a public catalog endpoint with zero auth required.",
      steps: [
        {
          label: "1. Filter Keyboards <= $150",
          method: "GET",
          path: "/api/products?category=Keyboards&maxPrice=150&page=0&size=5&sort=price,asc",
          body: null,
          useAuth: false,
          expected: "200 OK · ≤3 SQL · PageResponse JSON",
          assertions: { status: 200, maxSqlCount: 3 },
          captureVars: {}
        },
        {
          label: "2. Search by keyword '4K'",
          method: "GET",
          path: "/api/products?q=4K&sort=price,desc",
          body: null,
          useAuth: false,
          expected: "200 OK · ≤3 SQL · 2 matching items",
          assertions: { status: 200, maxSqlCount: 3 },
          captureVars: {}
        }
      ]
    },
    {
      id: "crud-lifecycle-lab",
      title: "Order CRUD, Batch Inserts & Status Machine",
      category: "Transactions",
      difficulty: "Intermediate",
      description: "Inspect batched INSERT, UPDATE, conflict validation, and DELETE SQL across a self-cleaning order lifecycle.",
      steps: [
        {
          label: "1. Login first",
          method: "POST",
          path: "/api/auth/login",
          body: "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
          useAuth: false,
          expected: "200 OK + Bearer JWT",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "2. Create multi-item order (BATCH INSERT)",
          method: "POST",
          path: "/api/orders",
          body: "{\"customerEmail\":\"alex@springstudio.dev\",\"items\":[{\"sku\":\"KEY-MECH-75\",\"productName\":\"Nimbus 75 Mechanical Keyboard\",\"quantity\":1,\"unitPrice\":129.00},{\"sku\":\"PAD-WOOL-XL\",\"productName\":\"DeskMat Merino Felt XL\",\"quantity\":2,\"unitPrice\":39.00}]}",
          useAuth: true,
          expected: "201 Created · batched INSERT SQL",
          assertions: { status: 201 },
          captureVars: { createdOrderId: "$.id" }
        },
        {
          label: "3. Mark created order PAID",
          method: "PATCH",
          path: "/api/orders/{{createdOrderId}}/status",
          body: "{\"status\":\"PAID\"}",
          useAuth: true,
          expected: "200 OK · UPDATE SQL",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "4. Invalid rollback attempt",
          method: "PATCH",
          path: "/api/orders/{{createdOrderId}}/status",
          body: "{\"status\":\"PENDING\"}",
          useAuth: true,
          expected: "409 Conflict · state machine enforced",
          assertions: { status: 409 },
          captureVars: {}
        },
        {
          label: "5. Delete created order",
          method: "DELETE",
          path: "/api/orders/{{createdOrderId}}",
          body: null,
          useAuth: true,
          expected: "204 No Content · DELETE SQL cleanup",
          assertions: { status: 204 },
          captureVars: {}
        }
      ]
    },
    {
      id: "duplicate-explain-lab",
      title: "Duplicate Exact Query & EXPLAIN Plan",
      category: "SQL Performance",
      difficulty: "Intermediate",
      description: "Trigger identical repeated SELECTs to see DUP detection, then inspect the query execution plan with 1-click EXPLAIN.",
      steps: [
        {
          label: "1. Login first",
          method: "POST",
          path: "/api/auth/login",
          body: "{\"email\":\"alex@springstudio.dev\",\"password\":\"studio123\"}",
          useAuth: false,
          expected: "200 OK + Bearer JWT",
          assertions: { status: 200 },
          captureVars: {}
        },
        {
          label: "2. Duplicate query & EXPLAIN demo",
          method: "GET",
          path: "/api/reports/duplicate-queries",
          body: null,
          useAuth: true,
          expected: "200 OK · DUP badge · click Run EXPLAIN",
          assertions: { status: 200, expectDuplicateQuery: true },
          captureVars: {}
        }
      ]
    }
  ];

  // ---------------- SQL Analyzer (ported from NPlusOneAnalyzer.java) ----------------

  function isDml(op) {
    return op === "INSERT" || op === "UPDATE" || op === "DELETE";
  }

  function analyzeSqlEvents(rawEvents) {
    const selectByNormalized = new Map();
    const selectByRendered = new Map();
    const unbatchedDmlByNormalized = new Map();
    const osivByNormalized = new Map();

    let totalSqlMs = 0;
    let slowQueryCount = 0;
    let osivQueryCount = 0;

    for (const ev of rawEvents) {
      totalSqlMs += ev.durationMs;
      if (round2(ev.durationMs) >= SLOW_QUERY_MS) slowQueryCount++;

      if (ev.osivTriggered) {
        osivQueryCount++;
        const k = ev.normalizedSql || cleanDisplay(ev.renderedSql || ev.sql);
        if (!osivByNormalized.has(k)) osivByNormalized.set(k, []);
        osivByNormalized.get(k).push(ev);
      }

      if (ev.operation === "SELECT") {
        if (ev.normalizedSql) {
          if (!selectByNormalized.has(ev.normalizedSql)) selectByNormalized.set(ev.normalizedSql, []);
          selectByNormalized.get(ev.normalizedSql).push(ev);
        }
        const rk = cleanDisplay(ev.renderedSql || ev.sql);
        if (rk) {
          if (!selectByRendered.has(rk)) selectByRendered.set(rk, []);
          selectByRendered.get(rk).push(ev);
        }
      } else if (isDml(ev.operation) && ev.batchSize === 0 && ev.normalizedSql) {
        if (!unbatchedDmlByNormalized.has(ev.normalizedSql)) unbatchedDmlByNormalized.set(ev.normalizedSql, []);
        unbatchedDmlByNormalized.get(ev.normalizedSql).push(ev);
      }
    }

    const duplicateRenderedKeys = new Set();
    const duplicateFindings = [];
    let duplicateQueryCount = 0;

    for (const [renderedKey, group] of selectByRendered.entries()) {
      if (group.length >= DUPLICATE_QUERY_THRESHOLD) {
        duplicateRenderedKeys.add(renderedKey);
        duplicateQueryCount += group.length - 1;
        const table = group[0].tableName;
        const totalDur = round2(group.reduce((s, e) => s + e.durationMs, 0));
        duplicateFindings.push({
          renderedSql: renderedKey,
          tableName: table,
          executionCount: group.length,
          totalDurationMs: totalDur,
          origin: group.find((e) => e.origin)?.origin || null,
          suggestion: `Executed identical SELECT query ${group.length} times on '${table}'. Consider caching, memoizing, or reusing the loaded result within the request.`
        });
      }
    }

    const suspectNPlusOne = new Set();
    const nPlusOneFindings = [];

    for (const [norm, group] of selectByNormalized.entries()) {
      if (group.length < N_PLUS_ONE_THRESHOLD) continue;
      const distinct = new Set(group.map((e) => cleanDisplay(e.renderedSql || e.sql)));
      if (distinct.size < 2) continue;
      suspectNPlusOne.add(norm);
      const table = group[0].tableName;
      const totalDur = round2(group.reduce((s, e) => s + e.durationMs, 0));
      nPlusOneFindings.push({
        normalizedSql: norm,
        tableName: table,
        executionCount: group.length,
        totalDurationMs: totalDur,
        suggestion: `Detected ${group.length} repeated SELECT queries (${distinct.size} distinct parameter sets) on '${table}'. Consider JOIN FETCH, @EntityGraph, or @BatchSize.`,
        origin: group.find((e) => e.origin)?.origin || null,
        category: "N_PLUS_ONE"
      });
    }

    for (const [norm, group] of unbatchedDmlByNormalized.entries()) {
      if (group.length < N_PLUS_ONE_THRESHOLD) continue;
      const op = group[0].operation;
      const table = group[0].tableName;
      const totalDur = round2(group.reduce((s, e) => s + e.durationMs, 0));
      nPlusOneFindings.push({
        normalizedSql: norm,
        tableName: table,
        executionCount: group.length,
        totalDurationMs: totalDur,
        suggestion: `Detected ${group.length} unbatched ${op} statements on '${table}'. Enable hibernate.jdbc.batch_size or use JDBC addBatch()/executeBatch().`,
        origin: group.find((e) => e.origin)?.origin || null,
        category: "UNBATCHED_DML"
      });
    }

    const queries = rawEvents.map((ev) => {
      const dur = round2(ev.durationMs);
      return {
        index: ev.index,
        sql: ev.sql,
        renderedSql: ev.renderedSql,
        parameters: ev.parameters || [],
        normalizedSql: ev.normalizedSql,
        operation: ev.operation,
        tableName: ev.tableName,
        durationMs: dur,
        batchSize: ev.batchSize || 0,
        slow: dur >= SLOW_QUERY_MS,
        nPlusOneSuspect: ev.operation === "SELECT" && suspectNPlusOne.has(ev.normalizedSql),
        duplicateExact: ev.operation === "SELECT" && duplicateRenderedKeys.has(cleanDisplay(ev.renderedSql || ev.sql)),
        rowCount: ev.rowCount !== undefined ? ev.rowCount : -1,
        origin: ev.origin || null,
        stackFrames: ev.stackFrames || [],
        osivTriggered: Boolean(ev.osivTriggered),
        failed: Boolean(ev.failed),
        errorMessage: ev.errorMessage || null
      };
    });

    return {
      queries,
      nPlusOneFindings,
      duplicateFindings,
      totalSqlMs: round2(totalSqlMs),
      slowQueryCount,
      nPlusOneDetected: suspectNPlusOne.size > 0,
      duplicateQueryCount,
      osivQueryCount
    };
  }

  // ---------------- In-Memory Ring-Buffer Trace Store ----------------

  const traceStore = new Map();

  function recordTrace(trace) {
    traceStore.delete(trace.traceId);
    traceStore.set(trace.traceId, trace);
    while (traceStore.size > MAX_TRACES) {
      const oldestKey = traceStore.keys().next().value;
      traceStore.delete(oldestKey);
    }
  }

  function listRecentTraces(limit = 50) {
    const safeLimit = Math.max(1, Math.min(Number(limit) || 50, MAX_TRACES));
    return Array.from(traceStore.values()).reverse().slice(0, safeLimit);
  }

  function explainSimulatedQuery(traceId, qIndex) {
    const trace = traceStore.get(traceId);
    if (!trace) return { status: 404, body: { error: `Trace not found: ${traceId}` } };
    const q = (trace.sqlQueries || []).find((item) => item.index === Number(qIndex));
    if (!q) return { status: 404, body: { error: `Query ${qIndex} not found in trace ${traceId}` } };

    const candidate = cleanDisplay(q.renderedSql || q.sql);
    if (!candidate) return { status: 400, body: { error: "Captured SQL query is empty." } };
    if (candidate.includes("***REDACTED***")) {
      return { status: 400, body: { error: "Cannot EXPLAIN a query containing redacted parameters." } };
    }
    if (q.operation !== "SELECT") {
      return { status: 400, body: { error: `Only SELECT queries can be explained (got ${q.operation}).` } };
    }
    const noTrailingSemi = candidate.replace(/;\s*$/, "");
    if (noTrailingSemi.includes(";")) {
      return { status: 400, body: { error: "Multi-statement SQL is not allowed for EXPLAIN." } };
    }
    if (/\?/.test(noTrailingSemi.replace(/'(?:''|[^'])*'/g, ""))) {
      return { status: 400, body: { error: "Cannot EXPLAIN a query with unbound '?' placeholders. Enable capture-parameters." } };
    }

    const lower = noTrailingSemi.toLowerCase();
    let rawPlan = "";
    let fullTableScanDetected = false;
    const warnings = [];

    if (lower.includes("from products") && /where\s+(?:[a-z0-9_]+\.)?category\s*=\s*'([^']+)'/i.test(noTrailingSemi)) {
      const cat = noTrailingSemi.match(/where\s+(?:[a-z0-9_]+\.)?category\s*=\s*'([^']+)'/i)[1];
      rawPlan = [
        "SELECT",
        '    "ID",',
        '    "SKU",',
        '    "NAME",',
        '    "CATEGORY",',
        '    "PRICE",',
        '    "STOCK"',
        'FROM "PUBLIC"."PRODUCTS"',
        `    /* PUBLIC.IDX_PRODUCTS_CATEGORY: CATEGORY = '${cat.replace(/'/g, "''")}' */`,
        `WHERE "CATEGORY" = '${cat.replace(/'/g, "''")}'`,
        "ORDER BY 5"
      ].join("\n");
    } else if (lower.includes("from order_items") && /order_id\s*=\s*(\d+)/i.test(noTrailingSemi)) {
      const oid = noTrailingSemi.match(/order_id\s*=\s*(\d+)/i)[1];
      rawPlan = [
        "SELECT",
        '    "I1_0"."ORDER_ID",',
        '    "I1_0"."ID",',
        '    "I1_0"."PRODUCT_NAME",',
        '    "I1_0"."QUANTITY",',
        '    "I1_0"."SKU",',
        '    "I1_0"."UNIT_PRICE"',
        'FROM "PUBLIC"."ORDER_ITEMS" "I1_0"',
        `    /* PUBLIC.IDX_ORDER_ITEMS_ORDER_ID: ORDER_ID = CAST(${oid} AS BIGINT) */`,
        `WHERE "I1_0"."ORDER_ID" = CAST(${oid} AS BIGINT)`
      ].join("\n");
    } else if (lower.includes("from order_items") && /order_id\s+in\s*\(/i.test(noTrailingSemi)) {
      rawPlan = [
        "SELECT",
        '    "OI1_0"."ID",',
        '    "OI1_0"."ORDER_ID",',
        '    "OI1_0"."PRODUCT_NAME",',
        '    "OI1_0"."QUANTITY",',
        '    "OI1_0"."SKU",',
        '    "OI1_0"."UNIT_PRICE"',
        'FROM "PUBLIC"."ORDER_ITEMS" "OI1_0"',
        "    /* PUBLIC.IDX_ORDER_ITEMS_ORDER_ID: ORDER_ID IN (...) */",
        "ORDER BY 2, 1"
      ].join("\n");
    } else if (lower.includes("from customer_orders") && /where\s+co1_0\.id\s*=\s*(\d+)/i.test(noTrailingSemi)) {
      const oid = noTrailingSemi.match(/where\s+co1_0\.id\s*=\s*(\d+)/i)[1];
      rawPlan = [
        "SELECT",
        '    "CO1_0"."ID", "CO1_0"."ORDER_NUMBER", "CO1_0"."STATUS", "CO1_0"."TOTAL_AMOUNT"',
        'FROM "PUBLIC"."CUSTOMER_ORDERS" "CO1_0"',
        `    /* PUBLIC.PRIMARY_KEY_ORDERS: ID = CAST(${oid} AS BIGINT) */`,
        "LEFT OUTER JOIN \"PUBLIC\".\"ORDER_ITEMS\" \"I1_0\"",
        "    /* PUBLIC.IDX_ORDER_ITEMS_ORDER_ID: ORDER_ID = CO1_0.ID */",
        '    ON "CO1_0"."ID" = "I1_0"."ORDER_ID"',
        `WHERE "CO1_0"."ID" = CAST(${oid} AS BIGINT)`
      ].join("\n");
    } else if (lower.includes("from products") && /where\s+p1_0\.id\s*=\s*(\d+)/i.test(noTrailingSemi)) {
      const pid = noTrailingSemi.match(/where\s+p1_0\.id\s*=\s*(\d+)/i)[1];
      rawPlan = [
        "SELECT",
        '    "P1_0"."ID", "P1_0"."SKU", "P1_0"."NAME", "P1_0"."CATEGORY", "P1_0"."PRICE", "P1_0"."STOCK"',
        'FROM "PUBLIC"."PRODUCTS" "P1_0"',
        `    /* PUBLIC.PRIMARY_KEY_PRODUCTS: ID = CAST(${pid} AS BIGINT) */`,
        `WHERE "P1_0"."ID" = CAST(${pid} AS BIGINT)`
      ].join("\n");
    } else if (lower.includes("from customer_orders")) {
      rawPlan = [
        "SELECT",
        '    "CO1_0"."ID",',
        '    "CO1_0"."CREATED_AT",',
        '    "CO1_0"."CUSTOMER_EMAIL",',
        '    "CO1_0"."ORDER_NUMBER",',
        '    "CO1_0"."STATUS",',
        '    "CO1_0"."TOTAL_AMOUNT",',
        '    "CO1_0"."VERSION"',
        'FROM "PUBLIC"."CUSTOMER_ORDERS" "CO1_0"',
        "    /* PUBLIC.CUSTOMER_ORDERS.tableScan */"
      ].join("\n");
      fullTableScanDetected = true;
      warnings.push("Full table scan detected in H2 execution plan.");
    } else {
      rawPlan = [
        noTrailingSemi,
        `    /* PUBLIC.${(q.tableName || "TABLE").toUpperCase()}.tableScan */`
      ].join("\n");
      fullTableScanDetected = true;
      warnings.push("Full table scan detected in H2 execution plan.");
    }

    return {
      status: 200,
      body: {
        dialect: "h2",
        format: "text",
        rawPlan,
        fullTableScanDetected,
        warnings,
        estimatedCost: null,
        estimatedRows: null,
        explainDurationMs: round2(0.7 + Math.random() * 1.4)
      }
    };
  }

  // ---------------- Response Builders ----------------

  function makeJsonResponse(status, body, extraHeaders = {}, statusText = "") {
    const headers = new Headers({
      "Content-Type": "application/json;charset=UTF-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      ...extraHeaders
    });
    const text = status === 204 ? null : JSON.stringify(body);
    return new Response(text, { status, statusText: statusText || httpStatusText(status), headers });
  }

  function problemDetail(status, typeSlug, title, detail, instance, errors = null) {
    const body = {
      type: `https://spring-api-studio.dev/errors/${typeSlug}`,
      title,
      status,
      detail,
      instance,
      timestamp: new Date().toISOString()
    };
    if (errors) body.errors = errors;
    return { status, contentType: "application/problem+json;charset=UTF-8", body };
  }

  function httpStatusText(status) {
    const map = {
      200: "OK",
      201: "Created",
      204: "No Content",
      400: "Bad Request",
      401: "Unauthorized",
      403: "Forbidden",
      404: "Not Found",
      409: "Conflict",
      500: "Internal Server Error"
    };
    return map[status] || "";
  }

  function makeTraceRecord(traceId, method, path, queryString, status, durationMs, rawSqlEvents, meta = {}) {
    const analysis = analyzeSqlEvents(rawSqlEvents);
    return {
      traceId,
      method,
      path,
      queryString: queryString || null,
      status,
      durationMs: round2(durationMs),
      startedAt: new Date().toISOString(),
      sqlCount: analysis.queries.length,
      totalSqlMs: analysis.totalSqlMs,
      slowQueryCount: analysis.slowQueryCount,
      nPlusOneDetected: analysis.nPlusOneDetected,
      nPlusOneFindings: analysis.nPlusOneFindings,
      sqlQueries: analysis.queries,
      duplicateQueryCount: analysis.duplicateQueryCount,
      duplicateFindings: analysis.duplicateFindings,
      totalExecutedSqlCount: analysis.queries.length,
      sqlTruncated: false,
      totalConnectionWaitMs: analysis.queries.length > 0 ? round2(meta.connWaitMs ?? 0.08) : 0.0,
      connectionAcquisitions: analysis.queries.length > 0 ? (meta.connAcq ?? 1) : 0,
      transactionCommits: meta.txCommits ?? 0,
      transactionRollbacks: meta.txRollbacks ?? 0,
      osivQueryCount: analysis.osivQueryCount,
      failed: status >= 500
    };
  }

  function isValidEmail(val) {
    return typeof val === "string" && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(val.trim());
  }

  // ---------------- Demo API Router (17 Routes) ----------------

  async function handleDemoApi(method, path, url, headers, bodyText, signal) {
    const started = performance.now();
    const rawTraceHeader = headers.get("x-api-studio-trace");
    const explicitTrace = Boolean(rawTraceHeader && rawTraceHeader.trim());
    const traceId = explicitTrace && /^[A-Za-z0-9_-]{1,64}$/.test(rawTraceHeader.trim())
      ? rawTraceHeader.trim()
      : `st-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`;
    const queryString = url.search ? url.search.slice(1) : "";

    const sqlEvents = [];
    const txMeta = { connAcq: 0, connWaitMs: 0, txCommits: 0, txRollbacks: 0 };
    const pushSql = (ev) => {
      sqlEvents.push({
        index: sqlEvents.length + 1,
        batchSize: 0,
        rowCount: -1,
        parameters: [],
        durationMs: round2(0.18 + Math.random() * 0.42),
        stackFrames: [],
        osivTriggered: false,
        failed: false,
        errorMessage: null,
        ...ev
      });
    };

    const parseJsonBody = () => {
      if (!bodyText || !bodyText.trim()) return { ok: false, malformed: true, value: null };
      try {
        return { ok: true, value: JSON.parse(bodyText) };
      } catch (_) {
        return { ok: false, malformed: true, value: null };
      }
    };

    let status = 404;
    let respBody = null;
    let contentType = "application/json;charset=UTF-8";

    const setResult = (res) => {
      status = res.status;
      respBody = res.body;
      if (res.contentType) contentType = res.contentType;
    };

    const requireAuth = async () => {
      const claims = await authenticateRequest(headers);
      if (!claims) {
        setResult(problemDetail(
          401,
          "unauthorized",
          "Unauthorized",
          "Missing, expired, or revoked Bearer JWT. Call POST /api/auth/login first.",
          path
        ));
        return null;
      }
      return claims;
    };

    const requireAdmin = async () => {
      const claims = await requireAuth();
      if (!claims) return null;
      if (!hasRole(claims, "ADMIN")) {
        setResult(problemDetail(
          403,
          "forbidden",
          "Forbidden",
          "ADMIN role required. Switch account to admin@springstudio.dev / admin123.",
          path
        ));
        return null;
      }
      return claims;
    };

    // Route matching
    if (method === "POST" && path === "/api/auth/login") {
      const parsed = parseJsonBody();
      if (!parsed.ok) {
        setResult(problemDetail(400, "malformed-json", "Malformed JSON Request", "Request body is missing or contains malformed JSON.", path));
      } else {
        const { email, password } = parsed.value || {};
        const errors = {};
        if (!email || !String(email).trim()) errors.email = ["must not be blank"];
        else if (!isValidEmail(email)) errors.email = ["must be a well-formed email address"];
        if (!password || !String(password).trim()) errors.password = ["must not be blank"];
        if (Object.keys(errors).length > 0) {
          setResult(problemDetail(400, "validation", "Validation Error", "Request validation failed. Check the 'errors' property for field-level details.", path, errors));
        } else {
          const user = DEMO_USERS[String(email).trim().toLowerCase()];
          if (!user || user.password !== String(password)) {
            setResult(problemDetail(
              401,
              "invalid-credentials",
              "Authentication Failed",
              "Invalid credentials. Try alex@springstudio.dev / studio123 (USER) or admin@springstudio.dev / admin123 (ADMIN).",
              path
            ));
          } else {
            const accessToken = await issueAccessToken(user);
            const refreshToken = issueRefreshToken(user.email);
            setResult({
              status: 200,
              body: {
                tokenType: "Bearer",
                accessToken,
                refreshToken,
                expiresInSeconds: JWT_TTL_SECONDS,
                user: { email: user.email, name: user.name, roles: user.roles }
              }
            });
          }
        }
      }
    } else if (method === "POST" && path === "/api/auth/refresh") {
      const parsed = parseJsonBody();
      if (!parsed.ok) {
        setResult(problemDetail(400, "malformed-json", "Malformed JSON Request", "Request body is missing or contains malformed JSON.", path));
      } else {
        const rt = parsed.value && parsed.value.refreshToken;
        if (!rt || !String(rt).trim()) {
          setResult(problemDetail(400, "validation", "Validation Error", "Request validation failed. Check the 'errors' property for field-level details.", path, {
            refreshToken: ["must not be blank"]
          }));
        } else {
          const user = consumeRefreshToken(String(rt));
          if (!user) {
            setResult(problemDetail(401, "invalid-refresh", "Invalid Refresh Token", "Refresh token is invalid, expired, or already rotated.", path));
          } else {
            const accessToken = await issueAccessToken(user);
            const refreshToken = issueRefreshToken(user.email);
            setResult({
              status: 200,
              body: {
                tokenType: "Bearer",
                accessToken,
                refreshToken,
                expiresInSeconds: JWT_TTL_SECONDS,
                user: { email: user.email, name: user.name, roles: user.roles }
              }
            });
          }
        }
      }
    } else if (method === "POST" && path === "/api/auth/logout") {
      let accessRevoked = false;
      const token = extractBearerToken(headers.get("authorization"));
      if (token) {
        const claims = await verifyAndParseJwt(token);
        if (claims && claims.jti) {
          revokeAccessJti(claims.jti, claims.exp);
          accessRevoked = true;
        }
      }
      if (bodyText && bodyText.trim()) {
        const parsed = parseJsonBody();
        if (parsed.ok && parsed.value && parsed.value.refreshToken) {
          revokeRefreshToken(String(parsed.value.refreshToken));
        }
      }
      setResult({ status: 200, body: { status: "logged_out", accessTokenRevoked: accessRevoked } });
    } else if (method === "GET" && path === "/api/users/me") {
      const claims = await requireAuth();
      if (claims) {
        setResult({
          status: 200,
          body: {
            email: claims.sub,
            name: claims.name || claims.sub,
            roles: claims.roles || [],
            issuer: claims.iss || JWT_ISSUER,
            authenticated: true
          }
        });
      }
    } else if (method === "GET" && path === "/api/admin/dashboard") {
      const claims = await requireAdmin();
      if (claims) {
        txMeta.connAcq = 4;
        const totalOrders = db.orders.length;
        const grossRevenue = roundMoney(db.orders.filter((o) => o.status !== "CANCELLED").reduce((s, o) => s + o.totalAmount, 0));
        const grouped = new Map();
        for (const o of db.orders) {
          const cur = grouped.get(o.status) || { STATUS: o.status, ORDERS_COUNT: 0, REVENUE: 0 };
          cur.ORDERS_COUNT++;
          cur.REVENUE = roundMoney(cur.REVENUE + o.totalAmount);
          grouped.set(o.status, cur);
        }
        const ordersByStatus = Array.from(grouped.values()).sort((a, b) => a.STATUS.localeCompare(b.STATUS));
        const lowStockProducts = db.products.filter((p) => p.stock < 10).sort((a, b) => a.stock - b.stock);

        pushSql({
          sql: "SELECT COUNT(*) FROM customer_orders",
          renderedSql: "SELECT COUNT(*) FROM customer_orders",
          normalizedSql: "select count(*) from customer_orders",
          operation: "SELECT",
          tableName: "customer_orders",
          rowCount: 1,
          origin: "AdminAndReportController.java:71",
          stackFrames: [
            "io.github.nhdinhdev03.apistudio.demo.controller.AdminAndReportController#adminDashboard(AdminAndReportController.java:71)",
            "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
          ]
        });
        pushSql({
          sql: "SELECT COALESCE(SUM(total_amount), 0) FROM customer_orders WHERE status <> 'CANCELLED'",
          renderedSql: "SELECT COALESCE(SUM(total_amount), 0) FROM customer_orders WHERE status <> 'CANCELLED'",
          normalizedSql: "select coalesce(sum(total_amount), ?) from customer_orders where status <> ?",
          operation: "SELECT",
          tableName: "customer_orders",
          rowCount: 1,
          origin: "AdminAndReportController.java:72",
          stackFrames: [
            "io.github.nhdinhdev03.apistudio.demo.controller.AdminAndReportController#adminDashboard(AdminAndReportController.java:72)",
            "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
          ]
        });
        pushSql({
          sql: "SELECT status, COUNT(*) AS orders_count, COALESCE(SUM(total_amount), 0) AS revenue FROM customer_orders GROUP BY status ORDER BY status",
          renderedSql: "SELECT status, COUNT(*) AS orders_count, COALESCE(SUM(total_amount), 0) AS revenue FROM customer_orders GROUP BY status ORDER BY status",
          normalizedSql: "select status, count(*) as orders_count, coalesce(sum(total_amount), ?) as revenue from customer_orders group by status order by status",
          operation: "SELECT",
          tableName: "customer_orders",
          rowCount: ordersByStatus.length,
          origin: "AdminAndReportController.java:76",
          stackFrames: [
            "io.github.nhdinhdev03.apistudio.demo.controller.AdminAndReportController#adminDashboard(AdminAndReportController.java:76)",
            "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
          ]
        });
        pushSql({
          sql: "select p1_0.id,p1_0.category,p1_0.name,p1_0.price,p1_0.sku,p1_0.stock from products p1_0 where p1_0.stock<? order by p1_0.stock",
          renderedSql: "select p1_0.id,p1_0.category,p1_0.name,p1_0.price,p1_0.sku,p1_0.stock from products p1_0 where p1_0.stock<10 order by p1_0.stock",
          parameters: ["10"],
          normalizedSql: "select p1_0.id, p1_0.category, p1_0.name, p1_0.price, p1_0.sku, p1_0.stock from products p1_0 where p1_0.stock < ? order by p1_0.stock",
          operation: "SELECT",
          tableName: "products",
          rowCount: lowStockProducts.length,
          origin: "AdminAndReportController.java:79",
          stackFrames: [
            "io.github.nhdinhdev03.apistudio.demo.controller.AdminAndReportController#adminDashboard(AdminAndReportController.java:79)",
            "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
          ]
        });

        setResult({ status: 200, body: { totalOrders, grossRevenue, ordersByStatus, lowStockProducts } });
      }
    } else if (method === "GET" && path === "/api/orders/n-plus-one") {
      const claims = await requireAuth();
      if (claims) {
        txMeta.connAcq = 1;
        pushSql({
          sql: "select co1_0.id,co1_0.created_at,co1_0.customer_email,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0",
          renderedSql: "select co1_0.id,co1_0.created_at,co1_0.customer_email,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0",
          normalizedSql: "select co1_0.id, co1_0.created_at, co1_0.customer_email, co1_0.order_number, co1_0.status, co1_0.total_amount, co1_0.version from customer_orders co1_0",
          operation: "SELECT",
          tableName: "customer_orders",
          rowCount: db.orders.length,
          durationMs: 0.42,
          origin: "OrderController.java:98",
          stackFrames: [
            "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#listOrdersNPlusOne(OrderController.java:98)",
            "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
          ]
        });
        for (const order of db.orders) {
          pushSql({
            sql: "select i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price from order_items i1_0 where i1_0.order_id=?",
            renderedSql: `select i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price from order_items i1_0 where i1_0.order_id=${order.id}`,
            parameters: [String(order.id)],
            normalizedSql: "select i1_0.order_id, i1_0.id, i1_0.product_name, i1_0.quantity, i1_0.sku, i1_0.unit_price from order_items i1_0 where i1_0.order_id = ?",
            operation: "SELECT",
            tableName: "order_items",
            rowCount: order.items.length,
            durationMs: round2(0.24 + Math.random() * 0.28),
            origin: "OrderController.java:201",
            stackFrames: [
              "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#toDto(OrderController.java:201)",
              "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#listOrdersNPlusOne(OrderController.java:99)",
              "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
            ]
          });
        }
        setResult({ status: 200, body: db.orders.map(toOrderDto) });
      }
    } else if (method === "GET" && path === "/api/orders/batched") {
      const claims = await requireAuth();
      if (claims) {
        txMeta.connAcq = 1;
        pushSql({
          sql: "select co1_0.id,co1_0.created_at,co1_0.customer_email,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0",
          renderedSql: "select co1_0.id,co1_0.created_at,co1_0.customer_email,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0",
          normalizedSql: "select co1_0.id, co1_0.created_at, co1_0.customer_email, co1_0.order_number, co1_0.status, co1_0.total_amount, co1_0.version from customer_orders co1_0",
          operation: "SELECT",
          tableName: "customer_orders",
          rowCount: db.orders.length,
          durationMs: 0.31,
          origin: "OrderController.java:106",
          stackFrames: [
            "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#listOrdersBatched(OrderController.java:106)",
            "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
          ]
        });
        if (db.orders.length > 0) {
          const ids = db.orders.map((o) => String(o.id));
          const placeholders = ids.map(() => "?").join(",");
          const totalItems = db.orders.reduce((s, o) => s + o.items.length, 0);
          pushSql({
            sql: `select oi1_0.id,oi1_0.order_id,oi1_0.product_name,oi1_0.quantity,oi1_0.sku,oi1_0.unit_price from order_items oi1_0 where oi1_0.order_id in (${placeholders}) order by oi1_0.order_id,oi1_0.id`,
            renderedSql: `select oi1_0.id,oi1_0.order_id,oi1_0.product_name,oi1_0.quantity,oi1_0.sku,oi1_0.unit_price from order_items oi1_0 where oi1_0.order_id in (${ids.join(",")}) order by oi1_0.order_id,oi1_0.id`,
            parameters: ids,
            normalizedSql: "select oi1_0.id, oi1_0.order_id, oi1_0.product_name, oi1_0.quantity, oi1_0.sku, oi1_0.unit_price from order_items oi1_0 where oi1_0.order_id in (?) order by oi1_0.order_id, oi1_0.id",
            operation: "SELECT",
            tableName: "order_items",
            rowCount: totalItems,
            durationMs: 0.34,
            origin: "OrderController.java:111",
            stackFrames: [
              "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#listOrdersBatched(OrderController.java:111)",
              "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
            ]
          });
        }
        setResult({ status: 200, body: db.orders.map(toOrderDto) });
      }
    } else if (method === "GET" && path === "/api/orders/optimized") {
      const claims = await requireAuth();
      if (claims) {
        txMeta.connAcq = 1;
        const totalRows = db.orders.reduce((s, o) => s + Math.max(1, o.items.length), 0);
        pushSql({
          sql: "select distinct co1_0.id,co1_0.created_at,co1_0.customer_email,i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0 left join order_items i1_0 on co1_0.id=i1_0.order_id order by co1_0.id",
          renderedSql: "select distinct co1_0.id,co1_0.created_at,co1_0.customer_email,i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0 left join order_items i1_0 on co1_0.id=i1_0.order_id order by co1_0.id",
          normalizedSql: "select distinct co1_0.id, co1_0.created_at, co1_0.customer_email, i1_0.order_id, i1_0.id, i1_0.product_name, i1_0.quantity, i1_0.sku, i1_0.unit_price, co1_0.order_number, co1_0.status, co1_0.total_amount, co1_0.version from customer_orders co1_0 left join order_items i1_0 on co1_0.id = i1_0.order_id order by co1_0.id",
          operation: "SELECT",
          tableName: "customer_orders",
          rowCount: totalRows,
          durationMs: 0.38,
          origin: "OrderController.java:136",
          stackFrames: [
            "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#listOrdersOptimized(OrderController.java:136)",
            "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
          ]
        });
        setResult({ status: 200, body: db.orders.map(toOrderDto) });
      }
    } else if (method === "POST" && path === "/api/orders") {
      const claims = await requireAuth();
      if (claims) {
        const parsed = parseJsonBody();
        if (!parsed.ok) {
          setResult(problemDetail(400, "malformed-json", "Malformed JSON Request", "Request body is missing or contains malformed JSON.", path));
        } else {
          const req = parsed.value || {};
          const errors = {};
          if (!req.customerEmail || !String(req.customerEmail).trim()) errors.customerEmail = ["must not be blank"];
          else if (!isValidEmail(req.customerEmail)) errors.customerEmail = ["must be a well-formed email address"];
          if (!Array.isArray(req.items) || req.items.length === 0) {
            errors.items = ["must not be empty"];
          } else {
            req.items.forEach((it, idx) => {
              if (!it || !String(it.sku || "").trim()) errors[`items[${idx}].sku`] = ["must not be blank"];
              if (!it || !String(it.productName || "").trim()) errors[`items[${idx}].productName`] = ["must not be blank"];
              if (!it || !Number.isInteger(Number(it.quantity)) || Number(it.quantity) < 1) {
                errors[`items[${idx}].quantity`] = ["must be greater than or equal to 1"];
              }
              if (!it || it.unitPrice === null || it.unitPrice === undefined || Number.isNaN(Number(it.unitPrice)) || Number(it.unitPrice) < 0.01) {
                errors[`items[${idx}].unitPrice`] = ["must be greater than or equal to 0.01"];
              }
            });
          }
          if (Object.keys(errors).length > 0) {
            setResult(problemDetail(400, "validation", "Validation Error", "Request validation failed. Check the 'errors' property for field-level details.", path, errors));
          } else {
            txMeta.connAcq = 1;
            txMeta.txCommits = 1;
            const orderId = db.nextOrderId++;
            const orderNumber = "ORD-" + uuidv4().slice(0, 8).toUpperCase();
            const createdAt = new Date().toISOString();
            const items = req.items.map((i) => ({
              id: db.nextOrderItemId++,
              sku: String(i.sku).trim(),
              productName: String(i.productName).trim(),
              quantity: Number(i.quantity),
              unitPrice: roundMoney(i.unitPrice)
            }));
            const totalAmount = roundMoney(items.reduce((s, i) => s + i.unitPrice * i.quantity, 0));
            const order = {
              id: orderId,
              version: 0,
              orderNumber,
              customerEmail: String(req.customerEmail).trim(),
              status: "PENDING",
              totalAmount,
              createdAt,
              items
            };
            db.orders.push(order);

            pushSql({
              sql: "insert into customer_orders (created_at,customer_email,order_number,status,total_amount,version,id) values (?,?,?,?,?,?,?)",
              renderedSql: `insert into customer_orders (created_at,customer_email,order_number,status,total_amount,version,id) values (${sqlLiteral(createdAt)},${sqlLiteral(order.customerEmail)},${sqlLiteral(orderNumber)},'PENDING',${totalAmount},0,${orderId})`,
              parameters: [createdAt, order.customerEmail, orderNumber, "PENDING", String(totalAmount), "0", String(orderId)],
              normalizedSql: "insert into customer_orders (created_at, customer_email, order_number, status, total_amount, version, id) values (?, ?, ?, ?, ?, ?, ?)",
              operation: "INSERT",
              tableName: "customer_orders",
              batchSize: 1,
              rowCount: 1,
              origin: "OrderController.java:162",
              stackFrames: [
                "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#createOrder(OrderController.java:162)",
                "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
              ]
            });

            const firstItem = items[0];
            pushSql({
              sql: "insert into order_items (order_id,product_name,quantity,sku,unit_price,id) values (?,?,?,?,?,?)",
              renderedSql: `insert into order_items (order_id,product_name,quantity,sku,unit_price,id) values (${orderId},${sqlLiteral(firstItem.productName)},${firstItem.quantity},${sqlLiteral(firstItem.sku)},${firstItem.unitPrice},${firstItem.id})`,
              parameters: [String(orderId), firstItem.productName, String(firstItem.quantity), firstItem.sku, String(firstItem.unitPrice), String(firstItem.id)],
              normalizedSql: "insert into order_items (order_id, product_name, quantity, sku, unit_price, id) values (?, ?, ?, ?, ?, ?)",
              operation: "INSERT",
              tableName: "order_items",
              batchSize: items.length,
              rowCount: items.length,
              origin: "OrderController.java:162",
              stackFrames: [
                "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#createOrder(OrderController.java:162)",
                "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
              ]
            });

            setResult({ status: 201, body: toOrderDto(order) });
          }
        }
      }
    } else if (method === "GET" && /^\/api\/orders\/[^/]+$/.test(path)) {
      const claims = await requireAuth();
      if (claims) {
        const rawId = decodeURIComponent(path.slice("/api/orders/".length));
        if (!/^\d+$/.test(rawId)) {
          setResult(problemDetail(400, "type-mismatch", "Invalid Parameter Type", "Parameter 'id' must be a valid Long.", path));
        } else {
          const id = Number(rawId);
          txMeta.connAcq = 1;
          const order = db.orders.find((o) => o.id === id);
          pushSql({
            sql: "select co1_0.id,co1_0.created_at,co1_0.customer_email,i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0 left join order_items i1_0 on co1_0.id=i1_0.order_id where co1_0.id=?",
            renderedSql: `select co1_0.id,co1_0.created_at,co1_0.customer_email,i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0 left join order_items i1_0 on co1_0.id=i1_0.order_id where co1_0.id=${id}`,
            parameters: [String(id)],
            normalizedSql: "select co1_0.id, co1_0.created_at, co1_0.customer_email, i1_0.order_id, i1_0.id, i1_0.product_name, i1_0.quantity, i1_0.sku, i1_0.unit_price, co1_0.order_number, co1_0.status, co1_0.total_amount, co1_0.version from customer_orders co1_0 left join order_items i1_0 on co1_0.id = i1_0.order_id where co1_0.id = ?",
            operation: "SELECT",
            tableName: "customer_orders",
            rowCount: order ? order.items.length : 0,
            origin: "OrderController.java:144",
            stackFrames: [
              "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#getOrder(OrderController.java:144)",
              "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
            ]
          });
          if (!order) {
            setResult(problemDetail(404, "not-found", "Resource Not Found", `Order #${id} was not found.`, path));
          } else {
            setResult({ status: 200, body: toOrderDto(order) });
          }
        }
      }
    } else if (method === "PATCH" && /^\/api\/orders\/[^/]+\/status$/.test(path)) {
      const claims = await requireAuth();
      if (claims) {
        const rawId = decodeURIComponent(path.split("/")[3]);
        if (!/^\d+$/.test(rawId)) {
          setResult(problemDetail(400, "type-mismatch", "Invalid Parameter Type", "Parameter 'id' must be a valid Long.", path));
        } else {
          const parsed = parseJsonBody();
          if (!parsed.ok) {
            setResult(problemDetail(400, "malformed-json", "Malformed JSON Request", "Request body is missing or contains malformed JSON.", path));
          } else if (!parsed.value || !String(parsed.value.status || "").trim()) {
            setResult(problemDetail(400, "validation", "Validation Error", "Request validation failed. Check the 'errors' property for field-level details.", path, {
              status: ["must not be blank"]
            }));
          } else {
            const id = Number(rawId);
            const target = String(parsed.value.status).trim().toUpperCase();
            txMeta.connAcq = 1;
            const order = db.orders.find((o) => o.id === id);
            pushSql({
              sql: "select co1_0.id,co1_0.created_at,co1_0.customer_email,i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0 left join order_items i1_0 on co1_0.id=i1_0.order_id where co1_0.id=?",
              renderedSql: `select co1_0.id,co1_0.created_at,co1_0.customer_email,i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0 left join order_items i1_0 on co1_0.id=i1_0.order_id where co1_0.id=${id}`,
              parameters: [String(id)],
              normalizedSql: "select co1_0.id, co1_0.created_at, co1_0.customer_email, i1_0.order_id, i1_0.id, i1_0.product_name, i1_0.quantity, i1_0.sku, i1_0.unit_price, co1_0.order_number, co1_0.status, co1_0.total_amount, co1_0.version from customer_orders co1_0 left join order_items i1_0 on co1_0.id = i1_0.order_id where co1_0.id = ?",
              operation: "SELECT",
              tableName: "customer_orders",
              rowCount: order ? order.items.length : 0,
              origin: "OrderController.java:173",
              stackFrames: [
                "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#updateStatus(OrderController.java:173)",
                "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
              ]
            });
            if (!order) {
              setResult(problemDetail(404, "not-found", "Resource Not Found", `Order #${id} was not found.`, path));
            } else {
              const allowed = ALLOWED_TRANSITIONS[order.status] || [];
              if (!allowed.includes(target)) {
                txMeta.txRollbacks = 1;
                setResult(problemDetail(
                  409,
                  "conflict",
                  "Business Rule Conflict",
                  `Invalid status transition from '${order.status}' to '${target}'. Allowed: ${allowed.length === 0 ? "none (terminal state)" : "[" + allowed.join(", ") + "]"}`,
                  path
                ));
              } else {
                const prevVersion = order.version;
                order.status = target;
                order.version = prevVersion + 1;
                txMeta.txCommits = 1;
                pushSql({
                  sql: "update customer_orders set created_at=?,customer_email=?,order_number=?,status=?,total_amount=?,version=? where id=? and version=?",
                  renderedSql: `update customer_orders set created_at=${sqlLiteral(order.createdAt)},customer_email=${sqlLiteral(order.customerEmail)},order_number=${sqlLiteral(order.orderNumber)},status='${target}',total_amount=${order.totalAmount},version=${order.version} where id=${order.id} and version=${prevVersion}`,
                  parameters: [order.createdAt, order.customerEmail, order.orderNumber, target, String(order.totalAmount), String(order.version), String(order.id), String(prevVersion)],
                  normalizedSql: "update customer_orders set created_at = ?, customer_email = ?, order_number = ?, status = ?, total_amount = ?, version = ? where id = ? and version = ?",
                  operation: "UPDATE",
                  tableName: "customer_orders",
                  batchSize: 0,
                  rowCount: 1,
                  origin: "OrderController.java:184",
                  stackFrames: [
                    "io.github.nhdinhdev03.apistudio.demo.controller.OrderController#updateStatus(OrderController.java:184)",
                    "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
                  ]
                });
                setResult({ status: 200, body: toOrderDto(order) });
              }
            }
          }
        }
      }
    } else if (method === "DELETE" && /^\/api\/orders\/[^/]+$/.test(path)) {
      const claims = await requireAuth();
      if (claims) {
        const rawId = decodeURIComponent(path.slice("/api/orders/".length));
        if (!/^\d+$/.test(rawId)) {
          setResult(problemDetail(400, "type-mismatch", "Invalid Parameter Type", "Parameter 'id' must be a valid Long.", path));
        } else {
          const id = Number(rawId);
          txMeta.connAcq = 1;
          const idx = db.orders.findIndex((o) => o.id === id);
          const order = idx >= 0 ? db.orders[idx] : null;
          pushSql({
            sql: "select co1_0.id,co1_0.created_at,co1_0.customer_email,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0 where co1_0.id=?",
            renderedSql: `select co1_0.id,co1_0.created_at,co1_0.customer_email,co1_0.order_number,co1_0.status,co1_0.total_amount,co1_0.version from customer_orders co1_0 where co1_0.id=${id}`,
            parameters: [String(id)],
            normalizedSql: "select co1_0.id, co1_0.created_at, co1_0.customer_email, co1_0.order_number, co1_0.status, co1_0.total_amount, co1_0.version from customer_orders co1_0 where co1_0.id = ?",
            operation: "SELECT",
            tableName: "customer_orders",
            rowCount: order ? 1 : 0,
            origin: "OrderController.java:192",
            stackFrames: ["io.github.nhdinhdev03.apistudio.demo.controller.OrderController#deleteOrder(OrderController.java:192)"]
          });
          if (!order) {
            setResult(problemDetail(404, "not-found", "Resource Not Found", `Order #${id} was not found.`, path));
          } else {
            txMeta.txCommits = 1;
            pushSql({
              sql: "select i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price from order_items i1_0 where i1_0.order_id=?",
              renderedSql: `select i1_0.order_id,i1_0.id,i1_0.product_name,i1_0.quantity,i1_0.sku,i1_0.unit_price from order_items i1_0 where i1_0.order_id=${id}`,
              parameters: [String(id)],
              normalizedSql: "select i1_0.order_id, i1_0.id, i1_0.product_name, i1_0.quantity, i1_0.sku, i1_0.unit_price from order_items i1_0 where i1_0.order_id = ?",
              operation: "SELECT",
              tableName: "order_items",
              rowCount: order.items.length,
              origin: "OrderController.java:194"
            });
            pushSql({
              sql: "delete from order_items where id=?",
              renderedSql: `delete from order_items where id=${order.items[0] ? order.items[0].id : 0}`,
              parameters: [String(order.items[0] ? order.items[0].id : 0)],
              normalizedSql: "delete from order_items where id = ?",
              operation: "DELETE",
              tableName: "order_items",
              batchSize: order.items.length,
              rowCount: order.items.length,
              origin: "OrderController.java:194"
            });
            pushSql({
              sql: "delete from customer_orders where id=? and version=?",
              renderedSql: `delete from customer_orders where id=${order.id} and version=${order.version}`,
              parameters: [String(order.id), String(order.version)],
              normalizedSql: "delete from customer_orders where id = ? and version = ?",
              operation: "DELETE",
              tableName: "customer_orders",
              batchSize: 0,
              rowCount: 1,
              origin: "OrderController.java:194"
            });
            db.orders.splice(idx, 1);
            setResult({ status: 204, body: null });
          }
        }
      }
    } else if (method === "GET" && path === "/api/products") {
      const cat = (url.searchParams.get("category") || "").trim();
      const maxPriceRaw = (url.searchParams.get("maxPrice") || "").trim();
      const q = (url.searchParams.get("q") || "").trim();
      const page = Math.max(0, parseInt(url.searchParams.get("page") || "0", 10) || 0);
      const size = Math.min(Math.max(1, parseInt(url.searchParams.get("size") || "5", 10) || 5), 50);
      const sortRaw = (url.searchParams.get("sort") || "price,asc").trim();
      const sortParts = sortRaw.split(",");
      const sortField = ["price", "name", "stock", "id"].includes(sortParts[0].trim()) ? sortParts[0].trim() : "id";
      const sortDir = sortParts.length > 1 && sortParts[1].trim().toLowerCase() === "desc" ? "desc" : "asc";
      const maxPrice = maxPriceRaw && !Number.isNaN(Number(maxPriceRaw)) ? Number(maxPriceRaw) : null;

      let filtered = db.products.slice();
      const whereParts = [];
      const params = [];
      if (cat) {
        filtered = filtered.filter((p) => p.category.toLowerCase() === cat.toLowerCase());
        whereParts.push("lower(p1_0.category)=?");
        params.push(cat.toLowerCase());
      }
      if (maxPrice !== null) {
        filtered = filtered.filter((p) => p.price <= maxPrice);
        whereParts.push("p1_0.price<=?");
        params.push(String(maxPrice));
      }
      if (q) {
        const ql = q.toLowerCase();
        // Literal substring match (matches escaped LIKE behavior for % and _)
        filtered = filtered.filter((p) => p.name.toLowerCase().includes(ql) || p.sku.toLowerCase().includes(ql));
        const escaped = "%" + ql.replace(/\\/g, "\\\\").replace(/%/g, "\\%").replace(/_/g, "\\_") + "%";
        whereParts.push("(lower(p1_0.name) like ? escape '\\' or lower(p1_0.sku) like ? escape '\\')");
        params.push(escaped, escaped);
      }

      filtered.sort((a, b) => {
        const av = a[sortField];
        const bv = b[sortField];
        const cmp = typeof av === "string" ? av.localeCompare(bv) : av - bv;
        return sortDir === "desc" ? -cmp : cmp;
      });

      const totalElements = filtered.length;
      const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / size);
      const offset = page * size;
      const content = filtered.slice(offset, offset + size);

      const whereSql = whereParts.length ? ` where ${whereParts.join(" and ")}` : "";
      const sql = `select p1_0.id,p1_0.category,p1_0.name,p1_0.price,p1_0.sku,p1_0.stock from products p1_0${whereSql} order by p1_0.${sortField}${sortDir === "desc" ? " desc" : ""} offset ? rows fetch first ? rows only`;
      let rendered = sql;
      const allParams = [...params, String(offset), String(size)];
      for (const p of allParams) {
        rendered = rendered.replace("?", /^\d+(\.\d+)?$/.test(p) ? p : sqlLiteral(p));
      }

      txMeta.connAcq = 1;
      pushSql({
        sql,
        renderedSql: rendered,
        parameters: allParams,
        normalizedSql: cleanDisplay(sql),
        operation: "SELECT",
        tableName: "products",
        rowCount: content.length,
        origin: "ProductController.java:85",
        stackFrames: ["io.github.nhdinhdev03.apistudio.demo.controller.ProductController#listProducts(ProductController.java:85)"]
      });
      if (offset + content.length >= totalElements && page > 0) {
        pushSql({
          sql: `select count(p1_0.id) from products p1_0${whereSql}`,
          renderedSql: `select count(p1_0.id) from products p1_0${whereSql}`,
          parameters: params,
          normalizedSql: cleanDisplay(`select count(p1_0.id) from products p1_0${whereSql}`),
          operation: "SELECT",
          tableName: "products",
          rowCount: 1,
          origin: "ProductController.java:85"
        });
      }

      setResult({
        status: 200,
        body: { content, page, size, totalElements, totalPages, sort: `${sortField},${sortDir}` }
      });
    } else if (method === "GET" && /^\/api\/products\/[^/]+$/.test(path)) {
      const rawId = decodeURIComponent(path.slice("/api/products/".length));
      if (!/^\d+$/.test(rawId)) {
        setResult(problemDetail(400, "type-mismatch", "Invalid Parameter Type", "Parameter 'id' must be a valid Long.", path));
      } else {
        const id = Number(rawId);
        const prod = db.products.find((p) => p.id === id);
        txMeta.connAcq = 1;
        pushSql({
          sql: "select p1_0.id,p1_0.category,p1_0.name,p1_0.price,p1_0.sku,p1_0.stock from products p1_0 where p1_0.id=?",
          renderedSql: `select p1_0.id,p1_0.category,p1_0.name,p1_0.price,p1_0.sku,p1_0.stock from products p1_0 where p1_0.id=${id}`,
          parameters: [String(id)],
          normalizedSql: "select p1_0.id, p1_0.category, p1_0.name, p1_0.price, p1_0.sku, p1_0.stock from products p1_0 where p1_0.id = ?",
          operation: "SELECT",
          tableName: "products",
          rowCount: prod ? 1 : 0,
          origin: "ProductController.java:101"
        });
        if (!prod) {
          setResult(problemDetail(404, "not-found", "Resource Not Found", `Product #${id} was not found.`, path));
        } else {
          setResult({ status: 200, body: prod });
        }
      }
    } else if (method === "POST" && path === "/api/products") {
      const claims = await requireAdmin();
      if (claims) {
        const parsed = parseJsonBody();
        if (!parsed.ok) {
          setResult(problemDetail(400, "malformed-json", "Malformed JSON Request", "Request body is missing or contains malformed JSON.", path));
        } else {
          const req = parsed.value || {};
          const errors = {};
          if (!req.sku || !String(req.sku).trim()) errors.sku = ["must not be blank"];
          if (!req.name || !String(req.name).trim()) errors.name = ["must not be blank"];
          if (!req.category || !String(req.category).trim()) errors.category = ["must not be blank"];
          if (req.price === null || req.price === undefined || Number.isNaN(Number(req.price)) || Number(req.price) < 1) {
            errors.price = ["must be greater than or equal to 1.00"];
          }
          if (!Number.isInteger(Number(req.stock)) || Number(req.stock) < 0) {
            errors.stock = ["must be greater than or equal to 0"];
          }
          if (Object.keys(errors).length > 0) {
            setResult(problemDetail(400, "validation", "Validation Error", "Request validation failed. Check the 'errors' property for field-level details.", path, errors));
          } else {
            const sku = String(req.sku).trim().toUpperCase();
            txMeta.connAcq = 1;
            const exists = db.products.some((p) => p.sku.toLowerCase() === sku.toLowerCase());
            pushSql({
              sql: "select p1_0.id from products p1_0 where upper(p1_0.sku)=upper(?) fetch first ? rows only",
              renderedSql: `select p1_0.id from products p1_0 where upper(p1_0.sku)=upper(${sqlLiteral(sku)}) fetch first 1 rows only`,
              parameters: [sku, "1"],
              normalizedSql: "select p1_0.id from products p1_0 where upper(p1_0.sku) = upper(?) fetch first ? rows only",
              operation: "SELECT",
              tableName: "products",
              rowCount: exists ? 1 : 0,
              origin: "ProductController.java:110"
            });
            if (exists) {
              setResult(problemDetail(409, "conflict", "Business Rule Conflict", `Product SKU '${req.sku}' already exists.`, path));
            } else {
              const prod = {
                id: db.nextProductId++,
                sku,
                name: String(req.name).trim(),
                category: String(req.category).trim(),
                price: roundMoney(req.price),
                stock: Number(req.stock)
              };
              db.products.push(prod);
              txMeta.txCommits = 1;
              pushSql({
                sql: "insert into products (category,name,price,sku,stock,id) values (?,?,?,?,?,?)",
                renderedSql: `insert into products (category,name,price,sku,stock,id) values (${sqlLiteral(prod.category)},${sqlLiteral(prod.name)},${prod.price},${sqlLiteral(prod.sku)},${prod.stock},${prod.id})`,
                parameters: [prod.category, prod.name, String(prod.price), prod.sku, String(prod.stock), String(prod.id)],
                normalizedSql: "insert into products (category, name, price, sku, stock, id) values (?, ?, ?, ?, ?, ?)",
                operation: "INSERT",
                tableName: "products",
                batchSize: 1,
                rowCount: 1,
                origin: "ProductController.java:113"
              });
              setResult({ status: 201, body: prod });
            }
          }
        }
      }
    } else if (method === "GET" && path === "/api/reports/revenue-slow") {
      const claims = await requireAuth();
      if (claims) {
        const rawDelay = parseInt(url.searchParams.get("delayMs") || "135", 10);
        const clamped = Math.min(Math.max(Number.isFinite(rawDelay) ? rawDelay : 135, 20), 600);
        const sqlStarted = performance.now();
        await abortableSleep(clamped, signal);
        const sqlDur = round2(performance.now() - sqlStarted);

        const grouped = new Map();
        for (const o of db.orders) {
          const cur = grouped.get(o.status) || { STATUS: o.status, ORDER_COUNT: 0, TOTAL_REVENUE: 0, SIMULATED_MS: clamped };
          cur.ORDER_COUNT++;
          cur.TOTAL_REVENUE = roundMoney(cur.TOTAL_REVENUE + o.totalAmount);
          grouped.set(o.status, cur);
        }
        const rows = Array.from(grouped.values()).sort((a, b) => b.TOTAL_REVENUE - a.TOTAL_REVENUE);

        txMeta.connAcq = 1;
        pushSql({
          sql: "SELECT r.status, r.order_count, r.total_revenue, s.simulated_ms FROM (SELECT STUDIO_SLEEP(?) AS simulated_ms LIMIT 1) s CROSS JOIN (SELECT status, COUNT(*) AS order_count, SUM(total_amount) AS total_revenue FROM customer_orders GROUP BY status) r ORDER BY r.total_revenue DESC",
          renderedSql: `SELECT r.status, r.order_count, r.total_revenue, s.simulated_ms FROM (SELECT STUDIO_SLEEP(${clamped}) AS simulated_ms LIMIT 1) s CROSS JOIN (SELECT status, COUNT(*) AS order_count, SUM(total_amount) AS total_revenue FROM customer_orders GROUP BY status) r ORDER BY r.total_revenue DESC`,
          parameters: [String(clamped)],
          normalizedSql: "select r.status, r.order_count, r.total_revenue, s.simulated_ms from (select studio_sleep(?) as simulated_ms limit ?) s cross join (select status, count(*) as order_count, sum(total_amount) as total_revenue from customer_orders group by status) r order by r.total_revenue desc",
          operation: "SELECT",
          tableName: "customer_orders",
          rowCount: rows.length,
          durationMs: sqlDur,
          origin: "AdminAndReportController.java:97",
          stackFrames: [
            "io.github.nhdinhdev03.apistudio.demo.controller.AdminAndReportController#slowRevenueReport(AdminAndReportController.java:97)",
            "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
          ]
        });

        setResult({
          status: 200,
          body: {
            report: "revenue-by-status",
            dialect: "H2",
            simulatedDbDelayMs: clamped,
            rows
          }
        });
      }
    } else if (method === "GET" && path === "/api/reports/duplicate-queries") {
      const claims = await requireAuth();
      if (claims) {
        const rawCat = (url.searchParams.get("category") || "").trim();
        const safeCategory = rawCat || "Keyboards";
        const matches = db.products
          .filter((p) => p.category === safeCategory)
          .sort((a, b) => a.price - b.price);

        const sql = "SELECT id, sku, name, category, price, stock FROM products WHERE category = ? ORDER BY price ASC";
        const rendered = `SELECT id, sku, name, category, price, stock FROM products WHERE category = ${sqlLiteral(safeCategory)} ORDER BY price ASC`;
        txMeta.connAcq = 2;
        for (const line of [141, 142]) {
          pushSql({
            sql,
            renderedSql: rendered,
            parameters: [safeCategory],
            normalizedSql: "select id, sku, name, category, price, stock from products where category = ? order by price asc",
            operation: "SELECT",
            tableName: "products",
            rowCount: matches.length,
            durationMs: round2(0.18 + Math.random() * 0.14),
            origin: `AdminAndReportController.java:${line}`,
            stackFrames: [
              `io.github.nhdinhdev03.apistudio.demo.controller.AdminAndReportController#duplicateQueriesReport(AdminAndReportController.java:${line})`,
              "io.github.nhdinhdev03.apistudio.demo.security.DemoJwtAuthFilter#doFilterInternal(DemoJwtAuthFilter.java:43)"
            ]
          });
        }

        setResult({
          status: 200,
          body: {
            report: "duplicate-exact-query-demo",
            category: safeCategory,
            firstPassCount: matches.length,
            secondPassCount: matches.length,
            products: matches,
            tip: "Inspect the SQL waterfall for the DUP badge, then click Run EXPLAIN on the SELECT."
          }
        });
      }
    } else {
      setResult(problemDetail(404, "not-found", "Endpoint Not Found", `No simulated handler for ${method} ${path}.`, path));
    }

    const totalMs = round2(performance.now() - started);
    const trace = makeTraceRecord(traceId, method, path, queryString, status, totalMs, sqlEvents, txMeta);
    recordTrace(trace);

    const responseHeaders = { "Content-Type": contentType };
    if (explicitTrace) {
      responseHeaders["X-Api-Studio-Trace-Id"] = trace.traceId;
      // Match StudioTraceFilter suppress-headers-on-auth-failure=true
      if (status !== 401 && status !== 403) {
        responseHeaders["X-Api-Studio-Duration-Ms"] = String(trace.durationMs);
        responseHeaders["X-Api-Studio-Sql-Count"] = String(trace.sqlCount);
        responseHeaders["X-Api-Studio-Sql-Time-Ms"] = String(trace.totalSqlMs);
        responseHeaders["X-Api-Studio-NPlusOne"] = String(trace.nPlusOneDetected);
      }
    }

    return makeJsonResponse(status, respBody, responseHeaders);
  }

  // ---------------- Fetch Interception ----------------

  function normalizeSandboxPath(pathname) {
    let p = pathname || "/";
    // Strip GitHub Pages repo subpath (e.g. /spring-api-studio/api/...) if relative URLs ever resolve under it
    const knownPrefixes = ["/api-studio/internal/", "/v3/api-docs", "/api/"];
    for (const prefix of knownPrefixes) {
      const idx = p.indexOf(prefix);
      if (idx > 0 && (p.startsWith("/spring-api-studio/") || !p.startsWith(prefix))) {
        const candidate = p.slice(idx);
        if (candidate.startsWith(prefix)) return candidate;
      }
    }
    return p;
  }

  window.fetch = async function sandboxFetch(input, init) {
    const rawUrl = typeof input === "string"
      ? input
      : (input instanceof URL ? input.toString() : input.url);
    const method = ((init && init.method) || (input instanceof Request ? input.method : "GET")).toUpperCase();

    let urlObj;
    try {
      urlObj = new URL(rawUrl, window.location.href);
    } catch (_) {
      return originalFetch(input, init);
    }

    if (urlObj.origin !== window.location.origin) {
      return originalFetch(input, init);
    }

    const path = normalizeSandboxPath(urlObj.pathname);
    const isInternal = path.startsWith("/api-studio/internal/");
    const isOpenApi = path === "/v3/api-docs";
    const isDemoApi = path === "/api" || path.startsWith("/api/");

    if (!isInternal && !isOpenApi && !isDemoApi) {
      return originalFetch(input, init);
    }

    // Internal Studio endpoints
    if (isInternal) {
      if (method === "GET" && path === "/api-studio/internal/info") {
        return makeJsonResponse(200, {
          title: "Spring API Studio",
          path: "/api-studio",
          openApiPath: "/v3/api-docs",
          appName: "spring-api-studio-demo",
          springBootVersion: "3.4.5",
          javaVersion: "21",
          activeProfiles: ["sandbox"],
          productionProfileWarning: false,
          sqlProfilerEnabled: true,
          captureParameters: true,
          dataSourceDetected: true,
          nPlusOneThreshold: N_PLUS_ONE_THRESHOLD,
          slowQueryMs: SLOW_QUERY_MS,
          traceAllRequests: false,
          contextPath: "",
          basePath: "/api-studio",
          explainEnabled: true,
          duplicateQueryThreshold: DUPLICATE_QUERY_THRESHOLD,
          largeResultThreshold: LARGE_RESULT_THRESHOLD
        });
      }
      if (method === "GET" && path === "/api-studio/internal/endpoints") {
        return makeJsonResponse(200, ENDPOINTS);
      }
      if (method === "GET" && path === "/api-studio/internal/scenarios") {
        return makeJsonResponse(200, SCENARIOS);
      }
      if (method === "GET" && path === "/api-studio/internal/traces") {
        return makeJsonResponse(200, listRecentTraces(urlObj.searchParams.get("limit") || 50));
      }
      if (method === "DELETE" && path === "/api-studio/internal/traces") {
        traceStore.clear();
        return makeJsonResponse(204, null);
      }
      if (method === "GET" && path === "/api-studio/internal/traces/compare") {
        const bId = urlObj.searchParams.get("baseline") || "";
        const cId = urlObj.searchParams.get("candidate") || "";
        const b = traceStore.get(bId);
        const c = traceStore.get(cId);
        if (!b || !c) return makeJsonResponse(404, { error: "Trace not found." });
        const sqlCountDelta = c.sqlCount - b.sqlCount;
        const sqlCountReductionPct = b.sqlCount > 0 ? round2(((b.sqlCount - c.sqlCount) * 100.0) / b.sqlCount) : 0.0;
        return makeJsonResponse(200, {
          baseline: b,
          candidate: c,
          sqlCountDelta,
          sqlCountReductionPct,
          sqlTimeDeltaMs: round2(c.totalSqlMs - b.totalSqlMs),
          durationDeltaMs: round2(c.durationMs - b.durationMs),
          nPlusOneResolved: b.nPlusOneDetected && !c.nPlusOneDetected,
          nPlusOneRegressed: !b.nPlusOneDetected && c.nPlusOneDetected
        });
      }
      const explainMatch = path.match(/^\/api-studio\/internal\/traces\/([^/]+)\/queries\/(\d+)\/explain$/);
      if (method === "POST" && explainMatch) {
        const res = explainSimulatedQuery(decodeURIComponent(explainMatch[1]), Number(explainMatch[2]));
        return makeJsonResponse(res.status, res.body);
      }
      const traceMatch = path.match(/^\/api-studio\/internal\/traces\/([^/]+)$/);
      if (method === "GET" && traceMatch) {
        const trace = traceStore.get(decodeURIComponent(traceMatch[1]));
        if (!trace) return makeJsonResponse(404, { error: "Trace not found." });
        return makeJsonResponse(200, trace);
      }
      return makeJsonResponse(404, { error: `Unknown internal route: ${method} ${path}` });
    }

    if (isOpenApi && method === "GET") {
      return makeJsonResponse(200, OPENAPI_SPEC);
    }

    // Demo API routes
    const reqHeaders = new Headers(init && init.headers ? init.headers : (input instanceof Request ? input.headers : undefined));
    let bodyText = "";
    if (init && typeof init.body === "string") {
      bodyText = init.body;
    } else if (input instanceof Request && !["GET", "HEAD"].includes(method)) {
      try { bodyText = await input.clone().text(); } catch (_) {}
    }

    return handleDemoApi(method, path, urlObj, reqHeaders, bodyText, init && init.signal);
  };

  // ---------------- Topbar Sandbox Badge & Real Spring Boot Link ----------------

  function injectSandboxChrome() {
    const brandCluster = document.querySelector(".brand-cluster");
    if (brandCluster && !document.getElementById("sandbox-pill")) {
      const pill = document.createElement("span");
      pill.id = "sandbox-pill";
      pill.className = "status-pill sandbox-pill";
      pill.title = "Runs 100% client-side via Fetch interception with real HS256 JWTs, SQL analyzer, and in-memory DB. Run Maven or Docker for real JDBC/Hibernate/PostgreSQL profiling.";
      const mainLabel = document.createElement("span");
      mainLabel.textContent = "Interactive Sandbox";
      const detailLabel = document.createElement("span");
      detailLabel.className = "sandbox-pill-detail";
      detailLabel.textContent = " (GitHub Pages)";
      pill.appendChild(mainLabel);
      pill.appendChild(detailLabel);

      const profilerPill = document.getElementById("profiler-pill");
      if (profilerPill && profilerPill.nextSibling) {
        brandCluster.insertBefore(pill, profilerPill.nextSibling);
      } else {
        brandCluster.appendChild(pill);
      }
    }

    const topbarRight = document.querySelector(".topbar-right");
    if (topbarRight && !document.getElementById("btn-run-spring-boot")) {
      const link = document.createElement("a");
      link.id = "btn-run-spring-boot";
      link.className = "sandbox-gh-link";
      link.href = GITHUB_QUICKSTART_URL;
      link.target = "_blank";
      link.rel = "noopener noreferrer";
      link.title = "Clone or run Docker for real Spring Boot 3, JDBC Proxy, H2/PostgreSQL & JUnit 5 CI Gate";

      const full = document.createElement("span");
      full.className = "sandbox-gh-full";
      full.textContent = "Run Spring Boot ↗";
      const short = document.createElement("span");
      short.className = "sandbox-gh-short";
      short.textContent = "Docs ↗";
      link.appendChild(full);
      link.appendChild(short);

      const themeBtn = document.getElementById("btn-theme-toggle");
      if (themeBtn) {
        topbarRight.insertBefore(link, themeBtn);
      } else {
        topbarRight.appendChild(link);
      }
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", injectSandboxChrome, { once: true });
  } else {
    injectSandboxChrome();
  }
})();
