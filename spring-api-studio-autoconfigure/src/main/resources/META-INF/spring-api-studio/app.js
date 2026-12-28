(() => {
  "use strict";

  function readBootstrapConfig() {
    const fallback = {
      title: "Spring API Studio",
      contextPath: "",
      studioPath: "/api-studio",
      basePath: "/api-studio",
      openApiPath: "/v3/api-docs",
      sqlProfilerEnabled: false,
      captureParameters: true,
      nPlusOneThreshold: 3,
      duplicateQueryThreshold: 2,
      largeResultThreshold: 500,
      slowQueryMs: 100,
      explainEnabled: false,
      productionProfileWarning: false
    };
    const node = document.getElementById("studio-config");
    if (!node || !node.textContent) return fallback;
    try {
      const parsed = JSON.parse(node.textContent);
      return { ...fallback, ...(parsed && typeof parsed === "object" ? parsed : {}) };
    } catch (_) {
      return fallback;
    }
  }

  const CFG = readBootstrapConfig();

  const STORAGE_THEME = "spring_api_studio_theme";
  const STORAGE_SESSIONS = "spring_api_studio_sessions_v3";
  const STORAGE_ACTIVE_SESSION = "spring_api_studio_active_session_v3";
  const STORAGE_HISTORY = "spring_api_studio_history_v3";
  const STORAGE_VARS = "spring_api_studio_vars_v3";
  const STORAGE_SPLIT_H = "spring_api_studio_split_h_v1";
  const DEFAULT_SPLIT_H = 228;
  const MAX_HISTORY = 40;
  const MAX_HIGHLIGHT_CHARS = 200_000;

  const SENSITIVE_KEYS = new Set([
    "password", "passwd", "pwd", "secret", "token",
    "refreshtoken", "refresh_token", "accesstoken", "access_token",
    "apikey", "api_key", "authorization", "credential", "credentials"
  ]);

  const state = {
    info: null,
    endpoints: [],
    scenarios: [],
    completedLabSteps: {},
    labStepStatuses: {},
    activeLabStep: null,
    labRunner: { scId: null, abort: false, running: false, current: 0, total: 0 },
    selectedId: null,
    lastTraceByEndpoint: {},
    currentTrace: null,
    recentTraces: [],
    expandedSqlIdx: null,
    explainResults: {},
    explainLoading: {},
    sqlFilter: "ALL",
    inlineParams: true,
    compareBaselineId: null,
    compareCandidateId: null,
    lastResponseText: "",
    lastResponseStatus: null,
    lastResponseLatency: null,
    lastHeaders: [],
    sessions: {},
    activeSessionKey: null,
    jwtToken: "",
    jwtSource: "—",
    jwtPayload: null,
    refreshToken: "",
    snippetLang: "curl",
    activeInspectorTab: "response",
    customHeaders: [
      { key: "Content-Type", value: "application/json" },
      { key: "Accept", value: "application/json" }
    ],
    variables: [{ key: "baseUrl", value: window.location.origin }],
    history: [],
    paramValues: {},
    paramDescriptors: { pathParams: [], queryParams: [] },
    cmdItems: [],
    cmdIndex: 0,
    cmdReturnFocus: null,
    helpReturnFocus: null,
    expTimer: null,
    inFlight: false,
    activeAbortController: null
  };

  const $ = (id) => document.getElementById(id);

  function debounce(fn, waitMs) {
    let timer = null;
    return (...args) => {
      if (timer) clearTimeout(timer);
      timer = setTimeout(() => { timer = null; fn(...args); }, waitMs);
    };
  }

  function escHtml(value) {
    return String(value ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function fmtMs(value, digits = 2) {
    const n = Number(value);
    return Number.isFinite(n) ? n.toFixed(digits) : (0).toFixed(digits);
  }

  function statusBadgeClass(status) {
    const s = Number(status);
    if (s >= 500 || s === 0) return "s5xx";
    if (s >= 400) return "s4xx";
    if (s >= 300) return "s3xx";
    return "s2xx";
  }

  function normalizeContextPath(raw) {
    if (!raw || typeof raw !== "string") return "";
    let p = raw.trim();
    if (!p) return "";
    if (!p.startsWith("/")) p = "/" + p;
    while (p.length > 1 && p.endsWith("/")) p = p.slice(0, -1);
    return p === "/" ? "" : p;
  }

  function showToast(message, type = "ok") {
    const stack = $("toast-stack");
    const el = document.createElement("div");
    el.className = "toast" + (type === "warn" ? " warn" : "");
    el.textContent = message;
    stack.appendChild(el);
    setTimeout(() => {
      el.style.opacity = "0";
      el.style.transition = "opacity 0.25s ease";
      setTimeout(() => el.remove(), 260);
    }, 3200);
  }

  function isMacPlatform() {
    const plat = (navigator.userAgentData && navigator.userAgentData.platform) || navigator.platform || "";
    return /mac|iphone|ipad|ipod/i.test(plat);
  }

  function initPlatformHints() {
    const mac = isMacPlatform();
    const kbd = $("cmd-kbd");
    if (kbd) kbd.textContent = mac ? "⌘K" : "Ctrl+K";
    const btn = $("btn-cmd-palette");
    if (btn) btn.title = `Quick search endpoints & labs (${mac ? "⌘K" : "Ctrl+K"})`;
  }

  function initTheme() {
    let saved = "dark";
    try { saved = localStorage.getItem(STORAGE_THEME) || "dark"; } catch (_) {}
    applyTheme(saved === "light" ? "light" : "dark");
  }

  function applyTheme(theme) {
    document.documentElement.setAttribute("data-theme", theme);
    const isLight = theme === "light";
    $("theme-icon-sun").hidden = isLight;
    $("theme-icon-moon").hidden = !isLight;
    try { localStorage.setItem(STORAGE_THEME, theme); } catch (_) {}
  }

  function toggleTheme() {
    const cur = document.documentElement.getAttribute("data-theme") || "dark";
    applyTheme(cur === "dark" ? "light" : "dark");
  }

  function applyVars(str) {
    if (!str || typeof str !== "string") return str;
    return str.replace(/\{\{\s*([A-Za-z0-9_.-]+)\s*\}\}/g, (match, name) => {
      if (name === "token" || name === "jwt") return state.jwtToken || match;
      if (name === "refreshToken") return state.refreshToken || match;
      const found = state.variables.find((v) => v.key && v.key.trim() === name);
      return found ? found.value : match;
    });
  }

  function decodeBase64Url(segment) {
    const pad = "=".repeat((4 - (segment.length % 4)) % 4);
    const b64 = (segment + pad).replace(/-/g, "+").replace(/_/g, "/");
    const binary = atob(b64);
    const bytes = Uint8Array.from(binary, (c) => c.charCodeAt(0));
    return new TextDecoder().decode(bytes);
  }

  function parseJwt(token) {
    if (!token || typeof token !== "string") return null;
    const parts = token.trim().split(".");
    if (parts.length !== 3 || parts.some((p) => p.length === 0)) return null;
    try {
      const header = JSON.parse(decodeBase64Url(parts[0]));
      const payload = JSON.parse(decodeBase64Url(parts[1]));
      if (!header || typeof header !== "object" || Array.isArray(header)) return null;
      if (!payload || typeof payload !== "object" || Array.isArray(payload)) return null;
      return { header, payload };
    } catch (_) {
      return null;
    }
  }

  function formatDuration(seconds) {
    if (seconds <= 0) return "Expired";
    const h = Math.floor(seconds / 3600);
    const m = Math.floor((seconds % 3600) / 60);
    const s = Math.floor(seconds % 60);
    if (h > 0) return `${h}h ${String(m).padStart(2, "0")}m ${String(s).padStart(2, "0")}s`;
    return `${m}m ${String(s).padStart(2, "0")}s`;
  }

  function formatTimestamp(epochSec) {
    if (!epochSec || Number.isNaN(Number(epochSec))) return "—";
    try {
      return new Date(Number(epochSec) * 1000).toLocaleTimeString([], {
        hour: "2-digit", minute: "2-digit", second: "2-digit"
      });
    } catch (_) {
      return String(epochSec);
    }
  }

  function roleBadgeLabel(payload) {
    if (!payload) return "";
    const r = payload.roles || payload.role || payload.scope || payload.authorities;
    if (!r) return "";
    const list = Array.isArray(r) ? r : [r];
    if (list.some((x) => String(x).toUpperCase().includes("ADMIN"))) return "ADMIN";
    return String(list[0]).replace(/^ROLE_/i, "");
  }

  function highlightJson(objOrText) {
    let text = typeof objOrText === "string" ? objOrText : JSON.stringify(objOrText, null, 2);
    if (text === undefined) text = "";
    if (text.length > MAX_HIGHLIGHT_CHARS) {
      return escHtml(text);
    }
    const escaped = escHtml(text);
    return escaped.replace(
      /(&quot;(?:\\.|[^&]|&(?!quot;))*&quot;)(\s*:)?|\b(true|false|null)\b|-?\d+(?:\.\d*)?(?:[eE][+\-]?\d+)?/g,
      (match, str, colon, boolOrNull) => {
        if (str) {
          return colon
            ? `<span class="tok-key">${str}</span>${colon}`
            : `<span class="tok-str">${str}</span>`;
        }
        if (boolOrNull === "null") return `<span class="tok-null">${match}</span>`;
        if (boolOrNull) return `<span class="tok-bool">${match}</span>`;
        return `<span class="tok-num">${match}</span>`;
      }
    );
  }

  const SQL_TOKEN_RE = /--[^\n]*|\/\*[\s\S]*?\*\/|'(?:''|\\.|[^'\\])*'|"(?:""|[^"])*"|\b(SELECT|DISTINCT|FROM|WHERE|LEFT|RIGHT|INNER|OUTER|CROSS|FULL|JOIN|FETCH|ON|AND|OR|ORDER|BY|GROUP|HAVING|LIMIT|OFFSET|INSERT|INTO|VALUES|UPDATE|SET|DELETE|CREATE|ALTER|DROP|WITH|UNION|ALL|EXISTS|CASE|WHEN|THEN|ELSE|END|AS|IN|IS|NOT|NULL|ASC|DESC|LIKE|ILIKE|BETWEEN|COALESCE|COUNT|SUM|AVG|MIN|MAX|RETURNING)\b/gi;

  function highlightSql(sql) {
    const src = String(sql ?? "");
    if (!src) return "";
    if (src.length > MAX_HIGHLIGHT_CHARS) return escHtml(src);
    let out = "";
    let last = 0;
    SQL_TOKEN_RE.lastIndex = 0;
    let m;
    while ((m = SQL_TOKEN_RE.exec(src)) !== null) {
      out += escHtml(src.slice(last, m.index));
      const tok = m[0];
      if (tok.startsWith("--") || tok.startsWith("/*")) {
        out += `<span class="tok-comment">${escHtml(tok)}</span>`;
      } else if (tok.startsWith("'")) {
        out += `<span class="tok-str">${escHtml(tok)}</span>`;
      } else if (tok.startsWith("\"")) {
        out += escHtml(tok);
      } else if (m[1]) {
        out += `<span class="tok-kw">${escHtml(tok)}</span>`;
      } else {
        out += escHtml(tok);
      }
      last = SQL_TOKEN_RE.lastIndex;
    }
    out += escHtml(src.slice(last));
    return out;
  }

  function highlightExplainPlan(plan) {
    const lines = String(plan ?? "").split(/\r?\n/);
    return lines.map((line) => {
      const escaped = escHtml(line);
      if (/\b(Seq Scan|TABLE SCAN|SCAN TABLE|Full Table Scan|Table scan on)\b|"access_type"\s*:\s*"ALL"|\bALL\b.*rows/i.test(line)) {
        return `<span class="plan-warn">${escaped}</span>`;
      }
      if (/\b(Index Scan|Index Only Scan|Bitmap Index Scan|INDEX SEARCH|SEARCH TABLE|Covering index)\b|"access_type"\s*:\s*"(const|eq_ref|ref|range|index)"/i.test(line)) {
        return `<span class="plan-ok">${escaped}</span>`;
      }
      return escaped;
    }).join("\n");
  }

  function redactObject(value, seen = new WeakSet()) {
    if (value === null || value === undefined || typeof value !== "object") return value;
    if (seen.has(value)) return "[Circular]";
    seen.add(value);
    if (Array.isArray(value)) return value.map((item) => redactObject(item, seen));
    const out = {};
    for (const [k, v] of Object.entries(value)) {
      const normalized = k.toLowerCase();
      if (SENSITIVE_KEYS.has(normalized)) {
        out[k] = "***REDACTED***";
      } else {
        out[k] = redactObject(v, seen);
      }
    }
    return out;
  }

  function redactBodyForHistory(rawBody) {
    if (!rawBody || typeof rawBody !== "string") return "";
    const trimmed = rawBody.trim();
    if (!trimmed) return "";
    try {
      const parsed = JSON.parse(trimmed);
      return JSON.stringify(redactObject(parsed), null, 2);
    } catch (_) {
      return trimmed.replace(
        /((?:password|passwd|pwd|secret|token|refreshToken|refresh_token|accessToken|apiKey|api_key|authorization|credential)\s*[:=]\s*)([^\s,&"']+)/gi,
        "$1***REDACTED***"
      );
    }
  }

  function updateBodyBadge() {
    const editor = $("req-body");
    const raw = (editor.value || "").trim();
    const badge = $("body-badge");
    if (!raw) {
      badge.textContent = "EMPTY";
      badge.classList.remove("invalid");
      badge.removeAttribute("title");
      editor.classList.remove("invalid");
      return;
    }
    try {
      JSON.parse(applyVars(raw));
      badge.textContent = "JSON";
      badge.classList.remove("invalid");
      badge.removeAttribute("title");
      editor.classList.remove("invalid");
    } catch (err) {
      badge.textContent = "TEXT";
      badge.classList.add("invalid");
      badge.title = `Not valid JSON: ${err.message}`;
      editor.classList.add("invalid");
    }
  }

  function saveSessions() {
    try {
      sessionStorage.setItem(STORAGE_SESSIONS, JSON.stringify(state.sessions));
      if (state.activeSessionKey) sessionStorage.setItem(STORAGE_ACTIVE_SESSION, state.activeSessionKey);
      else sessionStorage.removeItem(STORAGE_ACTIVE_SESSION);
    } catch (_) {}
  }

  function resetJwtDisplay(sourceLabel = "—") {
    $("jwt-raw-input").value = "";
    $("jwt-header-json").innerHTML = `<span class="tok-comment">// Waiting for JWT token...</span>`;
    $("jwt-payload-json").innerHTML = `<span class="tok-comment">// Send a login or token request to auto-capture a JWT.</span>`;
    $("jwt-alg").textContent = "—";
    $("jwt-sub").textContent = "—";
    $("jwt-roles").textContent = "—";
    $("jwt-iat").textContent = "—";
    $("jwt-exp-countdown").textContent = "—";
    $("jwt-source-tag").textContent = sourceLabel;
    $("tab-jwt-chip").hidden = true;
  }

  function clearActiveSession(sourceLabel = "—") {
    if (state.activeSessionKey && state.sessions[state.activeSessionKey]) {
      delete state.sessions[state.activeSessionKey];
    }
    state.activeSessionKey = null;
    state.jwtToken = "";
    state.jwtPayload = null;
    state.jwtSource = sourceLabel;
    setRefreshToken("");
    resetJwtDisplay(sourceLabel);
    updateJwtPill();
    renderSessionSwitchers();
    saveSessions();
    stopJwtTimer();
    renderSnippetsIfActive();
  }

  function setJwtToken(rawToken, sourceLabel = "Manual", refreshTok = null, silent = false) {
    const clean = (rawToken || "").trim().replace(/^Bearer\s+/i, "");
    state.jwtToken = clean;
    state.jwtSource = sourceLabel;
    $("jwt-raw-input").value = clean;

    const parsed = parseJwt(clean);
    state.jwtPayload = parsed ? parsed.payload : null;

    if (!clean) {
      state.activeSessionKey = null;
      resetJwtDisplay(sourceLabel === "Manual" ? "—" : sourceLabel);
      updateJwtPill();
      renderSessionSwitchers();
      saveSessions();
      stopJwtTimer();
      renderSnippetsIfActive();
      return;
    }

    if (parsed) {
      const sub = parsed.payload.sub || parsed.payload.email || "session";
      const role = roleBadgeLabel(parsed.payload) || "USER";
      state.activeSessionKey = sub;
      state.sessions[sub] = {
        key: sub,
        role,
        token: clean,
        refreshToken: refreshTok !== null ? refreshTok : (state.sessions[sub] ? state.sessions[sub].refreshToken : ""),
        source: sourceLabel
      };
      if (refreshTok !== null) setRefreshToken(refreshTok);
      saveSessions();
    }

    $("jwt-source-tag").textContent = sourceLabel;
    $("tab-jwt-chip").hidden = false;
    $("tab-jwt-chip").textContent = parsed ? (roleBadgeLabel(parsed.payload) || "Active") : "Raw";
    $("tab-jwt-chip").className = "tab-chip " + (parsed ? "ok" : "warn");

    if (parsed) {
      $("jwt-header-json").innerHTML = highlightJson(parsed.header);
      $("jwt-payload-json").innerHTML = highlightJson(parsed.payload);
      $("jwt-alg").textContent = parsed.header.alg || "JWT";
      $("jwt-sub").textContent = parsed.payload.sub || parsed.payload.email || "—";
      const roles = parsed.payload.roles || parsed.payload.role || parsed.payload.scope || parsed.payload.authorities;
      $("jwt-roles").textContent = Array.isArray(roles) ? roles.join(", ") : (roles || "—");
      $("jwt-iat").textContent = formatTimestamp(parsed.payload.iat);
    } else {
      $("jwt-header-json").innerHTML = `<span class="tok-comment">// Not a 3-part JWT.</span>`;
      $("jwt-payload-json").innerHTML = `<span class="tok-comment">// Attached verbatim as Bearer token.</span>`;
      $("jwt-alg").textContent = "OPAQUE";
      $("jwt-sub").textContent = "Opaque token";
      $("jwt-roles").textContent = "—";
      $("jwt-iat").textContent = "—";
    }

    updateJwtPill();
    syncJwtTimer();
    renderSessionSwitchers();
    renderSnippetsIfActive();
    if (!silent && parsed) {
      const rLabel = roleBadgeLabel(parsed.payload);
      showToast(`JWT captured: ${parsed.payload.sub || "token"}${rLabel ? " [" + rLabel + "]" : ""}`);
    }
  }

  function setRefreshToken(token) {
    state.refreshToken = (token || "").trim();
    $("refresh-token-input").value = state.refreshToken;
  }

  function renderSessionSwitchers() {
    const list = Object.values(state.sessions);
    const popList = $("auth-session-list");
    if (list.length === 0) {
      popList.innerHTML = `<div class="empty-muted" style="padding:10px">No saved tokens yet. Call a login or token endpoint.</div>`;
    } else {
      popList.innerHTML = list.map((s) => `
        <button class="pop-session-item${s.key === state.activeSessionKey ? " active" : ""}" type="button" role="menuitem" data-sess-key="${escHtml(s.key)}">
          <span class="pop-session-info">
            <span class="pop-session-email">${escHtml(s.key)}</span>
            <span class="pop-session-roles">Role: ${escHtml(s.role)}</span>
          </span>
          <span class="tab-chip ${s.role === "ADMIN" ? "warn" : "ok"}">${escHtml(s.role)}</span>
        </button>
      `).join("");
    }

    const bar = $("jwt-sessions-bar");
    if (list.length <= 1) {
      bar.hidden = true;
      bar.innerHTML = "";
      return;
    }
    bar.hidden = false;
    bar.innerHTML = `<span class="tiny-muted" style="margin-right:4px">Switch session:</span>` + list.map((s) =>
      `<button class="session-chip${s.key === state.activeSessionKey ? " active" : ""}" type="button" data-sess-chip="${escHtml(s.key)}">${escHtml(s.key.split("@")[0])} · ${escHtml(s.role)}</button>`
    ).join("");
  }

  function setAuthPopoverOpen(open) {
    $("auth-popover").hidden = !open;
    $("btn-jwt-pill").setAttribute("aria-expanded", String(open));
  }

  function updateJwtPill() {
    const pill = $("btn-jwt-pill");
    const label = $("jwt-pill-text");
    if (!state.jwtToken) {
      pill.className = "jwt-pill";
      label.textContent = "No Token";
      return;
    }
    const payload = state.jwtPayload;
    if (!payload) {
      pill.className = "jwt-pill active";
      label.textContent = "Bearer Token";
      return;
    }
    const shortSub = (payload.sub || payload.email || "jwt").split("@")[0];
    const role = roleBadgeLabel(payload);
    const display = role ? `${shortSub} [${role}]` : shortSub;
    if (payload.exp) {
      const remaining = payload.exp - Math.floor(Date.now() / 1000);
      $("jwt-exp-countdown").textContent = formatDuration(remaining);
      if (remaining <= 0) {
        pill.className = "jwt-pill expired";
        label.textContent = `${display} · Expired`;
        stopJwtTimer();
      } else {
        pill.className = "jwt-pill active";
        label.textContent = `${display} · ${formatDuration(remaining)}`;
      }
    } else {
      $("jwt-exp-countdown").textContent = "No exp";
      pill.className = "jwt-pill active";
      label.textContent = display;
    }
  }

  function stopJwtTimer() {
    if (state.expTimer) {
      clearInterval(state.expTimer);
      state.expTimer = null;
    }
  }

  function syncJwtTimer() {
    const shouldTick = !document.hidden
      && !!state.jwtToken
      && !!state.jwtPayload
      && !!state.jwtPayload.exp
      && (state.jwtPayload.exp - Math.floor(Date.now() / 1000) > 0);
    if (shouldTick && !state.expTimer) {
      state.expTimer = setInterval(updateJwtPill, 1000);
    } else if (!shouldTick && state.expTimer) {
      stopJwtTimer();
    }
  }

  function findJwtInObject(obj) {
    if (!obj || typeof obj !== "object") return { access: null, refresh: null };
    const candidates = ["accessToken", "access_token", "jwt", "token", "idToken", "id_token"];
    const refreshCandidates = ["refreshToken", "refresh_token"];
    let access = null;
    let refresh = null;
    const seen = new WeakSet();
    const scan = (node, depth) => {
      if (!node || typeof node !== "object" || depth > 3 || seen.has(node)) return;
      seen.add(node);
      for (const k of candidates) {
        if (!access && typeof node[k] === "string" && parseJwt(node[k]) !== null) {
          access = node[k].trim();
        }
      }
      for (const k of refreshCandidates) {
        if (!refresh && typeof node[k] === "string" && node[k].trim().length >= 8) {
          refresh = node[k].trim();
        }
      }
      for (const container of ["data", "result", "tokens"]) {
        if (node[container] && typeof node[container] === "object") {
          scan(node[container], depth + 1);
        }
      }
    };
    scan(obj, 0);
    return { access, refresh };
  }

  function extractJsonPath(root, expr) {
    if (root === null || root === undefined || !expr || typeof expr !== "string") return undefined;
    let path = expr.trim();
    if (path.startsWith("$.")) path = path.slice(2);
    else if (path.startsWith("$")) path = path.slice(1);
    if (!path) return root;
    const tokens = [];
    const re = /([^.[\]]+)|\[(\d+)\]/g;
    let m;
    while ((m = re.exec(path)) !== null) {
      if (m[2] !== undefined) tokens.push(Number(m[2]));
      else tokens.push(m[1]);
    }
    let cur = root;
    for (const tok of tokens) {
      if (cur === null || cur === undefined || typeof cur !== "object") return undefined;
      cur = cur[tok];
    }
    return cur;
  }

  function upsertVariable(key, value) {
    if (!key) return;
    const strVal = String(value);
    const existing = state.variables.find((v) => v.key && v.key.trim() === key);
    if (existing) existing.value = strVal;
    else state.variables.push({ key, value: strVal });
    persistVars();
    renderVarsEditor();
  }

  function persistVars() {
    try { localStorage.setItem(STORAGE_VARS, JSON.stringify(state.variables)); } catch (_) {}
  }

  async function loadBootstrap() {
    try {
      const infoRes = await fetch(`${CFG.basePath}/internal/info`);
      if (infoRes.ok) {
        state.info = await infoRes.json();
        CFG.contextPath = normalizeContextPath(state.info.contextPath ?? CFG.contextPath);
        if (state.info.path) CFG.studioPath = state.info.path;
        if (state.info.basePath) CFG.basePath = state.info.basePath;
        if (state.info.openApiPath) CFG.openApiPath = state.info.openApiPath;
        if (typeof state.info.explainEnabled === "boolean") CFG.explainEnabled = state.info.explainEnabled;
        if (typeof state.info.duplicateQueryThreshold === "number") CFG.duplicateQueryThreshold = state.info.duplicateQueryThreshold;
        if (typeof state.info.largeResultThreshold === "number") CFG.largeResultThreshold = state.info.largeResultThreshold;

        $("studio-title").textContent = state.info.title || CFG.title;
        document.title = state.info.title || CFG.title;
        $("prod-banner").hidden = !state.info.productionProfileWarning;
        const prof = state.info.activeProfiles && state.info.activeProfiles.length
          ? ` · ${state.info.activeProfiles.join(",")}`
          : "";
        $("app-pill").textContent = `${state.info.appName}${prof} · Boot ${state.info.springBootVersion}`;
        const sqlOn = state.info.sqlProfilerEnabled && state.info.dataSourceDetected;
        $("profiler-pill").className = "status-pill profiler-pill" + (sqlOn ? "" : " off");
        $("profiler-pill-text").textContent = sqlOn
          ? `SQL Profiler · N+1 ≥ ${state.info.nPlusOneThreshold}`
          : "SQL Profiler Off";
      }
    } catch (_) {
      $("app-pill").textContent = "connected";
    }

    await Promise.all([loadEndpoints(false), loadScenarios(), refreshTraces()]);
  }

  async function loadScenarios() {
    try {
      const res = await fetch(`${CFG.basePath}/internal/scenarios`);
      if (!res.ok) return;
      state.scenarios = await res.json();
      $("labs-count").textContent = String(state.scenarios.length);
      renderLabs();
    } catch (_) {}
  }

  function renderLabs() {
    const container = $("labs-list");
    if (!state.scenarios || state.scenarios.length === 0) {
      container.innerHTML = `<div class="empty-muted">No scenarios configured. Add <code>StudioScenario</code> beans or <code>spring.api-studio.scenarios</code>.</div>`;
      return;
    }
    container.innerHTML = state.scenarios.map((sc) => {
      const diffCls = String(sc.difficulty || "").toLowerCase().includes("core")
        ? "core"
        : String(sc.difficulty || "").toLowerCase().includes("inter")
          ? "intermediate"
          : "";
      const steps = sc.steps || [];
      const isRunningThis = state.labRunner.running && state.labRunner.scId === sc.id;
      let passCount = 0;
      let hasAnyResult = false;
      const stepsHtml = steps.map((st, idx) => {
        const key = `${sc.id}:${idx}`;
        const status = state.labStepStatuses[key] || (state.completedLabSteps[key] ? "pass" : "");
        if (status === "pass") { passCount++; hasAnyResult = true; }
        else if (status === "fail") { hasAnyResult = true; }
        const rowCls = status === "pass" ? " done" : (status === "fail" ? " failed" : (status === "running" ? " running" : ""));
        const icon = status === "pass" ? "✓ " : (status === "fail" ? "✗ " : (status === "running" ? "↻ " : ""));
        return `
          <div class="lab-step-row${rowCls}">
            <button class="lab-step-load" type="button" data-sc-id="${escHtml(sc.id)}" data-sc-idx="${idx}" data-sc-run="0">
              <span class="lab-step-label">${icon}${escHtml(st.label)}</span>
              <span class="lab-step-expect">${escHtml(st.method)} ${escHtml(st.path)}${st.expected ? " · " + escHtml(st.expected) : ""}</span>
            </button>
            <button class="lab-run-btn" type="button" data-sc-id="${escHtml(sc.id)}" data-sc-idx="${idx}" data-sc-run="1"${isRunningThis ? " disabled" : ""}>Run</button>
          </div>`;
      }).join("");
      const progressText = isRunningThis
        ? `${state.labRunner.current}/${steps.length}`
        : (hasAnyResult ? `${passCount}/${steps.length}` : "");
      const progressBadge = progressText
        ? `<span class="lab-progress${passCount === steps.length && hasAnyResult ? " pass" : ""}">${escHtml(progressText)}</span>`
        : "";
      const runAllBtn = steps.length > 0
        ? `<button class="lab-run-all-btn${isRunningThis ? " stop" : ""}" type="button" data-sc-run-all="${escHtml(sc.id)}">${isRunningThis ? "Stop" : "Run All"}</button>`
        : "";
      return `
        <div class="lab-card">
          <div class="lab-card-head">
            <span class="lab-title">${escHtml(sc.title)}</span>
            <div class="lab-head-actions">
              ${progressBadge}
              <span class="lab-diff ${diffCls}">${escHtml(sc.difficulty || sc.category)}</span>
              ${runAllBtn}
            </div>
          </div>
          <div class="lab-desc">${escHtml(sc.description || "")}</div>
          <div class="lab-steps">${stepsHtml}</div>
        </div>`;
    }).join("");
  }

  async function runLabScenario(scId) {
    if (state.labRunner.running && state.labRunner.scId === scId) {
      state.labRunner.abort = true;
      if (state.activeAbortController) state.activeAbortController.abort();
      showToast("Stopping lab run...", "warn");
      return;
    }
    if (state.labRunner.running || state.inFlight) {
      showToast("Another request or lab run is already active.", "warn");
      return;
    }
    const sc = state.scenarios.find((x) => x.id === scId);
    if (!sc || !Array.isArray(sc.steps) || sc.steps.length === 0) return;

    state.labRunner = { scId, abort: false, running: true, current: 0, total: sc.steps.length };
    for (let i = 0; i < sc.steps.length; i++) {
      delete state.labStepStatuses[`${scId}:${i}`];
      delete state.completedLabSteps[`${scId}:${i}`];
    }
    renderLabs();

    let passedCount = 0;
    for (let i = 0; i < sc.steps.length; i++) {
      if (state.labRunner.abort) break;
      const step = sc.steps[i];
      const key = `${scId}:${i}`;
      state.labRunner.current = i + 1;
      state.labStepStatuses[key] = "running";
      renderLabs();

      loadStepIntoComposer(step, scId, i);
      const result = await sendRequest({ labStep: step, labKey: key, silentToast: true });
      if (!result || result.aborted) {
        delete state.labStepStatuses[key];
        break;
      }
      const ok = Boolean(result.passed);
      state.labStepStatuses[key] = ok ? "pass" : "fail";
      state.completedLabSteps[key] = ok;
      if (ok) passedCount++;
      renderLabs();
      if (state.labRunner.abort) break;
    }

    const total = sc.steps.length;
    const aborted = state.labRunner.abort;
    state.labRunner = { scId: null, abort: false, running: false, current: 0, total: 0 };
    renderLabs();
    if (aborted) showToast(`Lab stopped (${passedCount}/${total} passed)`, "warn");
    else showToast(`Lab finished: ${passedCount}/${total} passed`, passedCount === total ? "ok" : "warn");
  }

  function parseStepParams(rawPath) {
    const str = String(rawPath || "/").trim();
    const hashIdx = str.indexOf("#");
    const withoutHash = hashIdx >= 0 ? str.slice(0, hashIdx) : str;
    const qIdx = withoutHash.indexOf("?");
    const basePath = qIdx >= 0 ? withoutHash.slice(0, qIdx) : withoutHash;
    const qs = qIdx >= 0 ? withoutHash.slice(qIdx + 1) : "";

    const pathParams = [];
    const seenPath = new Set();
    const re = /(?<!\{)\{([A-Za-z0-9_]+)(?::[^}]+)?\}(?!\})/g;
    let m;
    while ((m = re.exec(basePath)) !== null) {
      if (!seenPath.has(m[1])) {
        seenPath.add(m[1]);
        pathParams.push({ name: m[1], type: "string", sampleValue: "1" });
      }
    }

    const queryParams = [];
    const queryValues = {};
    if (qs) {
      const sp = new URLSearchParams(qs);
      for (const [k, v] of sp.entries()) {
        queryParams.push({ name: k, type: "string", sampleValue: v, defaultValue: v });
        queryValues[`query:${k}`] = v;
      }
    }

    return { basePath: basePath || "/", pathParams, queryParams, queryValues };
  }

  function loadStepIntoComposer(step, scId = null, idx = null) {
    state.selectedId = null;
    state.activeLabStep = { scId, idx, step };
    const parsed = parseStepParams(step.path || "/");
    $("req-method").value = (step.method || "GET").toUpperCase();
    $("req-path").value = parsed.basePath;
    $("composer-summary").textContent = step.label || `${step.method} ${step.path}`;
    $("composer-tag").textContent = "Lab Step";
    $("composer-tag").hidden = false;
    $("toggle-auth").checked = step.useAuth !== false;
    $("req-body").value = step.body ? formatJsonSafe(step.body) : "";
    updateBodyBadge();

    state.paramValues = { ...parsed.queryValues };
    for (const p of parsed.pathParams) {
      state.paramValues[`path:${p.name}`] = p.sampleValue || "1";
    }
    state.paramDescriptors = { pathParams: parsed.pathParams, queryParams: parsed.queryParams };
    renderParamsEditor(state.paramDescriptors);
    syncSelectedEndpointClass();
    switchComposerTab(step.body ? "body" : ((parsed.pathParams.length + parsed.queryParams.length) > 0 ? "params" : "body"));
    renderSnippetsIfActive();
  }

  function formatJsonSafe(raw) {
    try { return JSON.stringify(JSON.parse(raw), null, 2); } catch (_) { return raw; }
  }

  async function loadEndpoints(forceRefresh = false) {
    let mvcEndpoints = [];
    try {
      const url = `${CFG.basePath}/internal/endpoints${forceRefresh ? "?refresh=true" : ""}`;
      const res = await fetch(url);
      if (res.ok) mvcEndpoints = await res.json();
    } catch (_) {}

    let enriched = mvcEndpoints;
    let openApiUsed = false;

    try {
      const oaRes = await fetch(CFG.openApiPath);
      if (oaRes.ok) {
        const spec = await oaRes.json();
        if (spec && spec.paths) {
          enriched = mergeOpenApi(mvcEndpoints, spec);
          openApiUsed = true;
        }
      }
    } catch (_) {}

    state.endpoints = enriched;
    $("endpoint-count").textContent = String(enriched.length);
    $("spec-source-badge").textContent = openApiUsed ? "OpenAPI 3 + MVC" : "Spring MVC";

    renderEndpointTree();

    if (!state.selectedId && !state.activeLabStep && enriched.length > 0) {
      const preferred = enriched.find((e) => e.method === "POST" && /\/login$/i.test(e.path)) || enriched[0];
      selectEndpoint(preferred);
    }
  }

  function canonicalPath(path) {
    return String(path || "").replace(/\{([A-Za-z0-9_]+):[^}]+\}/g, "{$1}");
  }

  function isStudioPath(path) {
    const p = String(path || "");
    const checks = [CFG.studioPath, CFG.basePath].filter((x) => x && x !== "/");
    return checks.some((prefix) => p === prefix || p.startsWith(prefix + "/"));
  }

  function normalizeSchemaType(schema) {
    if (!schema || !schema.type) return undefined;
    if (Array.isArray(schema.type)) {
      return schema.type.find((t) => t !== "null") || schema.type[0];
    }
    return schema.type;
  }

  function mergeOpenApi(mvcEndpoints, spec) {
    const map = new Map();
    for (const ep of mvcEndpoints) {
      const key = `${ep.method} ${canonicalPath(ep.path)}`;
      map.set(key, { ...ep });
    }
    const components = spec.components || {};
    const schemas = components.schemas || {};
    const reqBodies = components.requestBodies || {};
    const compParams = components.parameters || {};

    function resolveRef(ref, bucket) {
      if (!ref || typeof ref !== "string") return null;
      const parts = ref.split("/");
      return bucket[parts[parts.length - 1]] || null;
    }

    function resolveExample(rawSchema, visited = new Set(), depth = 0) {
      if (!rawSchema || typeof rawSchema !== "object" || depth > 5) {
        return { value: null, explicit: false };
      }
      if (rawSchema.$ref) {
        if (visited.has(rawSchema.$ref)) return { value: null, explicit: false };
        const target = resolveRef(rawSchema.$ref, schemas);
        if (!target) return { value: null, explicit: false };
        const nextVisited = new Set(visited);
        nextVisited.add(rawSchema.$ref);
        return resolveExample(target, nextVisited, depth + 1);
      }
      if (rawSchema.example !== undefined) return { value: rawSchema.example, explicit: true };
      if (Array.isArray(rawSchema.examples) && rawSchema.examples.length > 0) {
        return { value: rawSchema.examples[0], explicit: true };
      }
      if (rawSchema.default !== undefined) return { value: rawSchema.default, explicit: true };
      if (Array.isArray(rawSchema.enum) && rawSchema.enum.length > 0) {
        return { value: rawSchema.enum[0], explicit: true };
      }
      if (Array.isArray(rawSchema.allOf) && rawSchema.allOf.length > 0) {
        const merged = {};
        let anyExplicit = false;
        for (const sub of rawSchema.allOf) {
          const r = resolveExample(sub, visited, depth + 1);
          if (r.value && typeof r.value === "object" && !Array.isArray(r.value)) {
            Object.assign(merged, r.value);
            if (r.explicit) anyExplicit = true;
          }
        }
        return { value: Object.keys(merged).length > 0 ? merged : null, explicit: anyExplicit };
      }
      const union = rawSchema.oneOf || rawSchema.anyOf;
      if (Array.isArray(union) && union.length > 0) {
        const nonNull = union.find((s) => normalizeSchemaType(s) !== "null") || union[0];
        return resolveExample(nonNull, visited, depth + 1);
      }

      const type = normalizeSchemaType(rawSchema);
      if (type === "array" && rawSchema.items) {
        const item = resolveExample(rawSchema.items, visited, depth + 1);
        return { value: [item.value], explicit: item.explicit };
      }
      if (type === "object" || rawSchema.properties) {
        const obj = {};
        let anyExplicit = false;
        for (const [k, prop] of Object.entries(rawSchema.properties || {})) {
          const r = resolveExample(prop, visited, depth + 1);
          obj[k] = r.value;
          if (r.explicit) anyExplicit = true;
        }
        return { value: obj, explicit: anyExplicit };
      }
      if (type === "integer" || type === "number") return { value: 1, explicit: false };
      if (type === "boolean") return { value: true, explicit: false };
      if (rawSchema.format === "email") return { value: "user@example.com", explicit: false };
      if (rawSchema.format === "date-time") return { value: new Date().toISOString(), explicit: false };
      if (rawSchema.format === "date") return { value: "2026-01-01", explicit: false };
      if (rawSchema.format === "uuid") return { value: "00000000-0000-0000-0000-000000000000", explicit: false };
      if (rawSchema.format === "uri") return { value: "https://example.com", explicit: false };
      return { value: "string", explicit: false };
    }

    function mergeParamLists(baseList, oaParams) {
      const byName = new Map();
      for (const p of baseList || []) byName.set(p.name, { ...p });
      for (const p of oaParams) {
        const ex = p.example !== undefined ? p.example
          : (p.schema && p.schema.example !== undefined ? p.schema.example
            : (p.schema && p.schema.default !== undefined ? p.schema.default : undefined));
        const cur = byName.get(p.name);
        if (cur) {
          if (ex !== undefined && !cur.sampleValue) cur.sampleValue = String(ex);
          if (p.required !== undefined) cur.required = Boolean(p.required);
        } else {
          byName.set(p.name, {
            name: p.name,
            type: normalizeSchemaType(p.schema) || "string",
            required: Boolean(p.required),
            defaultValue: p.schema && p.schema.default !== undefined ? String(p.schema.default) : "",
            sampleValue: ex !== undefined ? String(ex) : ""
          });
        }
      }
      return Array.from(byName.values());
    }

    for (const [path, pathItem] of Object.entries(spec.paths || {})) {
      if (isStudioPath(path) || !pathItem || typeof pathItem !== "object") continue;
      const itemParams = (pathItem.parameters || [])
        .map((p) => (p && p.$ref ? resolveRef(p.$ref, compParams) : p))
        .filter(Boolean);

      for (const method of ["get", "post", "put", "patch", "delete", "head", "options"]) {
        const op = pathItem[method];
        if (!op) continue;
        const mUpper = method.toUpperCase();
        const key = `${mUpper} ${canonicalPath(path)}`;
        const existing = map.get(key);
        const tag = (op.tags && op.tags[0]) || (existing ? existing.tag : "API");
        const summary = op.summary || op.description || (existing ? existing.summary : `${mUpper} ${path}`);
        const requiresAuth = (Array.isArray(op.security) && op.security.length > 0)
          || (Array.isArray(spec.security) && spec.security.length > 0 && op.security === undefined)
          || (existing ? existing.requiresAuth : false);

        const opParams = (op.parameters || [])
          .map((p) => (p && p.$ref ? resolveRef(p.$ref, compParams) : p))
          .filter(Boolean);
        const allParams = [...itemParams, ...opParams];
        const pathParams = mergeParamLists(existing ? existing.pathParams : [], allParams.filter((p) => p.in === "path"));
        const queryParams = mergeParamLists(existing ? existing.queryParams : [], allParams.filter((p) => p.in === "query"));
        const headerParams = mergeParamLists(existing ? existing.headerParams : [], allParams.filter((p) => p.in === "header"));

        let sampleBody = existing ? existing.sampleRequestBody : null;
        let consumes = existing ? existing.consumes : null;
        let multipart = existing ? Boolean(existing.multipart) : false;

        let reqBody = op.requestBody;
        if (reqBody && reqBody.$ref) reqBody = resolveRef(reqBody.$ref, reqBodies);
        const content = reqBody && reqBody.content;
        if (content && typeof content === "object") {
          const contentKeys = Object.keys(content);
          const jsonKey = contentKeys.find((ct) => ct === "application/json" || /\+json$/i.test(ct));
          if (content["multipart/form-data"]) multipart = true;
          if (!consumes && contentKeys.length > 0) consumes = jsonKey || contentKeys[0];

          if (jsonKey) {
            const media = content[jsonKey];
            if (media.example !== undefined) {
              sampleBody = JSON.stringify(media.example, null, 2);
            } else if (media.examples && typeof media.examples === "object") {
              const first = Object.values(media.examples)[0];
              if (first && first.value !== undefined) sampleBody = JSON.stringify(first.value, null, 2);
            } else if (media.schema) {
              const ex = resolveExample(media.schema);
              const hasRichMvcSample = Boolean(sampleBody && sampleBody.trim());
              if (ex.value !== null && (ex.explicit || !hasRichMvcSample)) {
                if (typeof ex.value === "object" && Object.keys(ex.value).length > 0) {
                  sampleBody = JSON.stringify(ex.value, null, 2);
                } else if (!hasRichMvcSample) {
                  sampleBody = JSON.stringify(ex.value, null, 2);
                }
              }
            }
          } else if (!sampleBody && content["text/plain"] && content["text/plain"].example !== undefined) {
            sampleBody = String(content["text/plain"].example);
          }
        }

        const id = existing ? existing.id : `${mUpper} ${path}`;
        map.set(key, {
          id,
          tag,
          method: mUpper,
          path: existing ? existing.path : path,
          summary,
          handlerClass: existing ? existing.handlerClass : "",
          handlerMethod: existing ? existing.handlerMethod : (op.operationId || ""),
          requiresAuth,
          pathParams,
          queryParams,
          headerParams,
          multipart,
          consumes,
          sampleRequestBody: sampleBody
        });
      }
    }
    return Array.from(map.values()).sort((a, b) =>
      a.tag.localeCompare(b.tag) || a.path.localeCompare(b.path) || a.method.localeCompare(b.method)
    );
  }

  function renderEndpointTree() {
    const container = $("endpoint-tree");
    const groups = new Map();

    for (const ep of state.endpoints) {
      if (!groups.has(ep.tag)) groups.set(ep.tag, []);
      groups.get(ep.tag).push(ep);
    }

    if (groups.size === 0) {
      container.innerHTML = `<div class="empty-muted">No routes discovered.</div>`;
      return;
    }

    let html = "";
    for (const [tag, list] of groups.entries()) {
      html += `<div class="tag-group"><div class="tag-heading">${escHtml(tag)}</div>`;
      for (const ep of list) {
        const selected = ep.id === state.selectedId ? " selected" : "";
        const lastTrace = state.lastTraceByEndpoint[ep.id];
        const hasN1 = lastTrace && lastTrace.nPlusOneDetected;
        const lockSvg = ep.requiresAuth
          ? `<span class="lock-ico" title="Bearer JWT required" aria-label="Auth required"><svg viewBox="0 0 16 16" width="11" height="11" fill="currentColor" aria-hidden="true"><path d="M5 7V5a3 3 0 1 1 6 0v2h1a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1h1Zm1.5 0h3V5a1.5 1.5 0 0 0-3 0v2Z"/></svg></span>`
          : "";
        const n1Dot = hasN1 ? `<span class="n1-dot" title="N+1 detected on last run" aria-label="N+1 detected"></span>` : "";
        const hay = `${ep.method} ${ep.path} ${ep.tag} ${ep.summary || ""}`.toLowerCase();
        html += `
          <button class="ep-item${selected}" type="button" data-ep-id="${escHtml(ep.id)}" data-ep-search="${escHtml(hay)}">
            <span class="method-badge m-${escHtml(ep.method)}">${escHtml(ep.method)}</span>
            <span class="ep-path-col">
              <span class="ep-path">${escHtml(ep.path)}</span>
              <span class="ep-summary">${escHtml(ep.summary || ep.handlerMethod)}</span>
            </span>
            <span class="ep-flags">${n1Dot}${lockSvg}</span>
          </button>`;
      }
      html += `</div>`;
    }
    html += `<div class="empty-muted" id="endpoint-no-match" hidden>No matching routes.</div>`;
    container.innerHTML = html;
    filterEndpointTreeInPlace();
  }

  function filterEndpointTreeInPlace() {
    const input = $("endpoint-filter");
    const query = (input.value || "").trim().toLowerCase();
    const clearBtn = $("btn-clear-filter");
    if (clearBtn) clearBtn.hidden = !query;

    const container = $("endpoint-tree");
    let totalVisible = 0;
    container.querySelectorAll(".tag-group").forEach((grp) => {
      let groupVisible = 0;
      grp.querySelectorAll(".ep-item").forEach((btn) => {
        const hay = btn.getAttribute("data-ep-search") || "";
        const match = !query || hay.includes(query);
        btn.hidden = !match;
        if (match) groupVisible++;
      });
      grp.hidden = groupVisible === 0;
      totalVisible += groupVisible;
    });
    const noMatch = $("endpoint-no-match");
    if (noMatch) noMatch.hidden = totalVisible > 0;
  }

  function syncSelectedEndpointClass() {
    $("endpoint-tree").querySelectorAll(".ep-item").forEach((btn) => {
      btn.classList.toggle("selected", btn.getAttribute("data-ep-id") === state.selectedId);
    });
  }

  function updateEndpointN1Dot(epId, hasN1) {
    $("endpoint-tree").querySelectorAll(".ep-item").forEach((btn) => {
      if (btn.getAttribute("data-ep-id") !== epId) return;
      const flags = btn.querySelector(".ep-flags");
      if (!flags) return;
      const existingDot = flags.querySelector(".n1-dot");
      if (hasN1 && !existingDot) {
        flags.insertAdjacentHTML("afterbegin", `<span class="n1-dot" title="N+1 detected on last run" aria-label="N+1 detected"></span>`);
      } else if (!hasN1 && existingDot) {
        existingDot.remove();
      }
    });
  }

  function selectEndpoint(ep) {
    state.selectedId = ep.id;
    state.activeLabStep = null;
    $("req-method").value = ep.method;
    $("req-path").value = ep.path;
    $("composer-summary").textContent = ep.summary || ep.id;
    $("composer-tag").textContent = ep.tag;
    $("composer-tag").hidden = false;
    $("toggle-auth").checked = !!ep.requiresAuth || !!state.jwtToken;

    const bodyText = ep.sampleRequestBody || "";
    $("req-body").value = bodyText;
    updateBodyBadge();

    state.paramValues = {};
    for (const p of ep.pathParams || []) state.paramValues[`path:${p.name}`] = p.sampleValue || "1";
    for (const p of ep.queryParams || []) state.paramValues[`query:${p.name}`] = p.defaultValue || "";
    state.paramDescriptors = { pathParams: ep.pathParams || [], queryParams: ep.queryParams || [] };
    renderParamsEditor(state.paramDescriptors);
    syncSelectedEndpointClass();

    const shouldShowParams = !bodyText && ((ep.pathParams && ep.pathParams.length) || (ep.queryParams && ep.queryParams.length));
    switchComposerTab(shouldShowParams ? "params" : "body");
    renderSnippetsIfActive();
  }

  function renderParamsEditor(ep) {
    const pathParams = ep ? (ep.pathParams || []) : [];
    const queryParams = ep ? (ep.queryParams || []) : [];
    const total = pathParams.length + queryParams.length;
    $("params-count").textContent = String(total);

    if (total === 0) {
      $("params-editor").innerHTML = `<div class="empty-muted" style="padding:10px">No path or query parameters declared.</div>`;
      return;
    }

    let html = "";
    for (const p of pathParams) {
      const k = `path:${p.name}`;
      html += `<div class="kv-row"><input type="text" value="${escHtml(p.name)}" aria-label="Path parameter name" readonly /><input type="text" data-param-key="${escHtml(k)}" value="${escHtml(state.paramValues[k] || "")}" aria-label="Path parameter ${escHtml(p.name)}" placeholder="${escHtml(p.type)}" /><span class="kv-tag">PATH</span></div>`;
    }
    for (const p of queryParams) {
      const k = `query:${p.name}`;
      html += `<div class="kv-row"><input type="text" value="${escHtml(p.name)}" aria-label="Query parameter name" readonly /><input type="text" data-param-key="${escHtml(k)}" value="${escHtml(state.paramValues[k] || "")}" aria-label="Query parameter ${escHtml(p.name)}" placeholder="${escHtml(p.sampleValue || p.type)}" /><span class="kv-tag">QUERY</span></div>`;
    }
    $("params-editor").innerHTML = html;
  }

  function renderHeadersEditor() {
    $("headers-count").textContent = String(state.customHeaders.length);
    $("headers-editor").innerHTML = state.customHeaders.map((h, idx) => `
      <div class="kv-row">
        <input type="text" data-h-idx="${idx}" data-h-field="key" value="${escHtml(h.key)}" aria-label="Header name ${idx + 1}" placeholder="Header name" />
        <input type="text" data-h-idx="${idx}" data-h-field="value" value="${escHtml(h.value)}" aria-label="Header value ${idx + 1}" placeholder="Header value" />
        <button class="tiny-btn danger" type="button" data-h-del="${idx}" aria-label="Remove header ${idx + 1}">×</button>
      </div>`).join("");
  }

  function renderVarsEditor() {
    $("vars-count").textContent = String(state.variables.length);
    $("vars-editor").innerHTML = state.variables.map((v, idx) => `
      <div class="kv-row">
        <input type="text" data-v-idx="${idx}" data-v-field="key" value="${escHtml(v.key)}" aria-label="Variable name ${idx + 1}" placeholder="varName" />
        <input type="text" data-v-idx="${idx}" data-v-field="value" value="${escHtml(v.value)}" aria-label="Variable value ${idx + 1}" placeholder="value" />
        <button class="tiny-btn danger" type="button" data-v-del="${idx}" aria-label="Remove variable ${idx + 1}">×</button>
      </div>`).join("");
  }

  function escapeRegExp(s) {
    return s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  }

  function buildEffectivePath() {
    let raw = applyVars(($("req-path").value || "/").trim()) || "/";
    for (const [k, v] of Object.entries(state.paramValues)) {
      if (k.startsWith("path:")) {
        const name = escapeRegExp(k.slice(5));
        const encoded = encodeURIComponent(applyVars(v) || "1");
        raw = raw.replace(new RegExp(`(?<!\\{)\\{${name}(?::[^}]+)?\\}(?!\\})`, "g"), encoded);
      }
    }

    const queryEntries = Object.entries(state.paramValues)
      .filter(([k, v]) => k.startsWith("query:") && v !== "");

    if (/^https?:\/\//i.test(raw)) {
      try {
        const url = new URL(raw);
        for (const [k, v] of queryEntries) url.searchParams.set(k.slice(6), applyVars(v));
        return url.toString();
      } catch (_) {
        return raw;
      }
    }

    let path = raw.startsWith("/") ? raw : "/" + raw;
    const ctx = normalizeContextPath(CFG.contextPath);
    if (ctx && path !== ctx && !path.startsWith(ctx + "/") && !path.startsWith(ctx + "?")) {
      path = ctx + path;
    }

    const hashIdx = path.indexOf("#");
    const hash = hashIdx >= 0 ? path.slice(hashIdx) : "";
    const noHash = hashIdx >= 0 ? path.slice(0, hashIdx) : path;
    const qIdx = noHash.indexOf("?");
    const basePart = qIdx >= 0 ? noHash.slice(0, qIdx) : noHash;
    const params = new URLSearchParams(qIdx >= 0 ? noHash.slice(qIdx + 1) : "");
    for (const [k, v] of queryEntries) params.set(k.slice(6), applyVars(v));
    const qs = params.toString();
    return basePart + (qs ? "?" + qs : "") + hash;
  }

  function sanitizeHeaderVal(val) {
    return String(val ?? "").replace(/[\r\n]+/g, " ").trim();
  }

  function buildRequestHeaders(traceId, includeBody = true) {
    const headers = {};
    for (const h of state.customHeaders) {
      const k = sanitizeHeaderVal(h.key);
      if (!k) continue;
      if (!includeBody && k.toLowerCase() === "content-type") continue;
      headers[k] = sanitizeHeaderVal(applyVars(h.value));
    }
    if ($("toggle-auth").checked && state.jwtToken) headers["Authorization"] = `Bearer ${state.jwtToken}`;
    if (traceId) headers["X-Api-Studio-Trace"] = traceId;
    return headers;
  }

  function recordHistory(entry) {
    state.history.unshift(entry);
    if (state.history.length > MAX_HISTORY) state.history.length = MAX_HISTORY;
    try { localStorage.setItem(STORAGE_HISTORY, JSON.stringify(state.history)); } catch (_) {}
    renderHistory();
  }

  function renderHistory() {
    $("history-count").textContent = String(state.history.length);
    const el = $("history-list");
    if (state.history.length === 0) {
      el.innerHTML = `<div class="empty-muted">No requests sent yet.</div>`;
      return;
    }
    el.innerHTML = state.history.map((h, idx) => {
      const sCls = statusBadgeClass(h.status);
      return `
        <button class="hist-item" type="button" data-hist-i="${idx}">
          <span class="hist-top">
            <span class="method-badge m-${escHtml(h.method)}" style="min-width:40px">${escHtml(h.method)}</span>
            <span class="hist-path">${escHtml(h.path)}</span>
            <span class="http-badge ${sCls}" style="padding:1px 5px;font-size:10px">${escHtml(h.status)}</span>
          </span>
          <span class="hist-meta">
            <span>${escHtml(h.sqlCount ?? "—")} SQL · ${escHtml(h.latencyMs)} ms</span>
            <span>${escHtml(h.time)}</span>
          </span>
        </button>`;
    }).join("");
  }

  async function sendRequest(options = {}) {
    const { labStep = null, labKey = null, silentToast = false } = options;
    if (state.inFlight) {
      if (!silentToast) showToast("Request already in flight — please wait.", "warn");
      return null;
    }

    const activeLab = labStep
      ? { scId: labKey ? labKey.split(":")[0] : null, idx: labKey ? Number(labKey.split(":")[1]) : null, step: labStep }
      : state.activeLabStep;

    const method = $("req-method").value;
    const path = buildEffectivePath();
    const traceId = `st-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`;
    const hasBody = ["POST", "PUT", "PATCH", "DELETE"].includes(method);
    const rawBody = hasBody ? applyVars($("req-body").value.trim()) : "";
    const sendBody = Boolean(hasBody && rawBody);
    const headers = buildRequestHeaders(traceId, sendBody);

    const fetchOpts = { method, headers };
    if (sendBody) {
      fetchOpts.body = rawBody;
      if (!Object.keys(headers).some((k) => k.toLowerCase() === "content-type")) {
        fetchOpts.headers["Content-Type"] = "application/json";
      }
    }

    const controller = new AbortController();
    state.activeAbortController = controller;
    fetchOpts.signal = controller.signal;

    const btn = $("btn-send");
    const btnLabel = $("btn-send-label");
    btn.disabled = true;
    btn.classList.add("loading");
    if (btnLabel) btnLabel.textContent = "Sending";
    state.inFlight = true;
    const started = performance.now();

    try {
      const res = await fetch(path, fetchOpts);
      const elapsed = Number((performance.now() - started).toFixed(1));
      const text = await res.text();
      state.lastResponseText = text;
      state.lastResponseStatus = res.status;
      state.lastResponseLatency = elapsed;
      state.lastHeaders = Array.from(res.headers.entries());

      renderResponse(res.status, res.statusText, elapsed.toFixed(1), text, state.lastHeaders);

      let parsedJson = null;
      try { parsedJson = text ? JSON.parse(text) : null; } catch (_) {}

      if (res.ok && parsedJson) {
        const found = findJwtInObject(parsedJson);
        if (found.access) {
          setJwtToken(found.access, `${method} ${path}`, found.refresh, silentToast);
        } else if (found.refresh) {
          setRefreshToken(found.refresh);
        }

        if (activeLab && activeLab.step && activeLab.step.captureVars && typeof activeLab.step.captureVars === "object") {
          for (const [varName, jsonExpr] of Object.entries(activeLab.step.captureVars)) {
            const val = extractJsonPath(parsedJson, jsonExpr);
            if (val !== undefined && val !== null && (typeof val !== "object")) {
              upsertVariable(varName, val);
              if (varName === "refreshToken") setRefreshToken(String(val));
            }
          }
        }
      }

      const headerTraceId = res.headers.get("X-Api-Studio-Trace-Id") || traceId;
      const trace = await loadTraceDetail(headerTraceId);
      const { passed } = renderAssertions(res.status, elapsed, trace, text, activeLab ? activeLab.step : null);

      if (activeLab && activeLab.scId !== null && Number.isInteger(activeLab.idx)) {
        const k = `${activeLab.scId}:${activeLab.idx}`;
        state.labStepStatuses[k] = passed ? "pass" : "fail";
        state.completedLabSteps[k] = passed;
        renderLabs();
      }

      recordHistory({
        method,
        path,
        body: sendBody ? redactBodyForHistory(rawBody) : "",
        useAuth: $("toggle-auth").checked,
        status: res.status,
        latencyMs: elapsed.toFixed(1),
        sqlCount: trace ? trace.sqlCount : 0,
        time: new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" })
      });

      await refreshTraces();
      return { ok: res.ok, status: res.status, latencyMs: elapsed, trace, bodyText: text, parsedJson, passed, aborted: false };
    } catch (err) {
      const elapsed = Number((performance.now() - started).toFixed(1));
      const aborted = err && err.name === "AbortError";
      if (!aborted) {
        $("res-status-badge").textContent = "ERROR";
        $("res-status-badge").className = "http-badge s5xx";
        $("res-latency").textContent = elapsed.toFixed(1);
        $("res-size").textContent = "0 B";
        $("res-body").classList.remove("response-empty");
        $("res-body").innerHTML = `<span class="tok-comment">// Network error: ${escHtml(err.message)}</span>`;
        $("assert-strip").innerHTML = `<span class="assert-pill fail">✗ Network Error</span>`;
        if (activeLab && activeLab.scId !== null && Number.isInteger(activeLab.idx)) {
          const k = `${activeLab.scId}:${activeLab.idx}`;
          state.labStepStatuses[k] = "fail";
          state.completedLabSteps[k] = false;
          renderLabs();
        }
        if (!silentToast) showToast(`Request failed: ${err.message}`, "warn");
      } else if (!silentToast) {
        showToast("Request canceled", "warn");
      }
      return { ok: false, status: 0, latencyMs: elapsed, trace: null, bodyText: "", parsedJson: null, passed: false, aborted };
    } finally {
      state.inFlight = false;
      state.activeAbortController = null;
      btn.disabled = false;
      btn.classList.remove("loading");
      if (btnLabel) btnLabel.textContent = "Send";
      renderSnippetsIfActive();
    }
  }

  function parseExpectedHints(expectedText) {
    const text = String(expectedText || "");
    if (!text.trim()) return null;
    const hints = {};
    const statusMatch = text.match(/\b(200|201|202|204|301|302|304|400|401|403|404|405|409|415|422|429|500|502|503)\b/);
    if (statusMatch) hints.status = Number(statusMatch[1]);
    else if (/\b2xx\b/i.test(text)) hints.statusRange = "2xx";

    const sqlMaxMatch = text.match(/\bsql\s*(?:<=|≤|<)\s*(\d+)/i);
    if (sqlMaxMatch) hints.maxSqlCount = Number(sqlMaxMatch[1]);

    if (/\b(?:no|zero|without)\s+n\s*\+\s*1\b/i.test(text)) hints.expectNPlusOne = false;
    else if (/\bn\s*\+\s*1\b/i.test(text)) hints.expectNPlusOne = true;

    if (/\b(?:no|zero|without)\s+slow\b/i.test(text)) hints.expectSlowQuery = false;
    else if (/\bslow\b/i.test(text)) hints.expectSlowQuery = true;

    if (/\b(?:no|zero|without)\s+dup(?:licate)?\b/i.test(text)) hints.expectDuplicateQuery = false;
    else if (/\bdup(?:licate)?\b/i.test(text)) hints.expectDuplicateQuery = true;

    return Object.keys(hints).length > 0 ? hints : null;
  }

  function evaluateAssertions(status, latencyMs, trace, bodyText, labStep) {
    const checks = [];
    const a = labStep && labStep.assertions;
    const hasStructured = a && (
      a.status !== null && a.status !== undefined
      || a.maxSqlCount !== null && a.maxSqlCount !== undefined
      || a.expectNPlusOne !== null && a.expectNPlusOne !== undefined
      || a.expectSlowQuery !== null && a.expectSlowQuery !== undefined
      || a.expectDuplicateQuery !== null && a.expectDuplicateQuery !== undefined
      || a.maxLatencyMs !== null && a.maxLatencyMs !== undefined
      || (a.bodyContains !== null && a.bodyContains !== undefined && a.bodyContains !== "")
    );

    if (hasStructured) {
      if (a.status !== null && a.status !== undefined) {
        checks.push({ label: `HTTP ${a.status}`, pass: status === Number(a.status) });
      }
      if (a.maxSqlCount !== null && a.maxSqlCount !== undefined) {
        checks.push({
          label: `SQL ≤ ${a.maxSqlCount}`,
          pass: trace ? trace.sqlCount <= Number(a.maxSqlCount) : false
        });
      }
      if (a.expectNPlusOne !== null && a.expectNPlusOne !== undefined) {
        const expected = Boolean(a.expectNPlusOne);
        checks.push({
          label: expected ? "N+1 detected" : "No N+1",
          pass: trace ? Boolean(trace.nPlusOneDetected) === expected : false
        });
      }
      if (a.expectSlowQuery !== null && a.expectSlowQuery !== undefined) {
        const expected = Boolean(a.expectSlowQuery);
        checks.push({
          label: expected ? "Slow query" : "No slow SQL",
          pass: trace ? (Number(trace.slowQueryCount || 0) > 0) === expected : false
        });
      }
      if (a.expectDuplicateQuery !== null && a.expectDuplicateQuery !== undefined) {
        const expected = Boolean(a.expectDuplicateQuery);
        checks.push({
          label: expected ? "Duplicate SQL" : "No dup SQL",
          pass: trace ? (Number(trace.duplicateQueryCount || 0) > 0) === expected : false
        });
      }
      if (a.maxLatencyMs !== null && a.maxLatencyMs !== undefined) {
        checks.push({
          label: `≤ ${a.maxLatencyMs}ms`,
          pass: latencyMs <= Number(a.maxLatencyMs)
        });
      }
      if (a.bodyContains) {
        checks.push({
          label: `Body contains "${a.bodyContains}"`,
          pass: String(bodyText || "").includes(a.bodyContains)
        });
      }
    } else if (labStep) {
      const hints = parseExpectedHints(labStep.expected);
      if (hints && hints.status !== undefined) {
        checks.push({ label: `HTTP ${hints.status}`, pass: status === hints.status });
      } else {
        checks.push({ label: "2xx OK", pass: status >= 200 && status < 300 });
      }
      if (hints && hints.maxSqlCount !== undefined) {
        checks.push({ label: `SQL ≤ ${hints.maxSqlCount}`, pass: trace ? trace.sqlCount <= hints.maxSqlCount : false });
      }
      if (hints && hints.expectNPlusOne !== undefined) {
        checks.push({
          label: hints.expectNPlusOne ? "N+1 detected" : "No N+1",
          pass: trace ? Boolean(trace.nPlusOneDetected) === hints.expectNPlusOne : false
        });
      }
      if (hints && hints.expectSlowQuery !== undefined) {
        checks.push({
          label: hints.expectSlowQuery ? "Slow query" : "No slow SQL",
          pass: trace ? (Number(trace.slowQueryCount || 0) > 0) === hints.expectSlowQuery : false
        });
      }
      if (hints && hints.expectDuplicateQuery !== undefined) {
        checks.push({
          label: hints.expectDuplicateQuery ? "Duplicate SQL" : "No dup SQL",
          pass: trace ? (Number(trace.duplicateQueryCount || 0) > 0) === hints.expectDuplicateQuery : false
        });
      }
    } else {
      checks.push({ label: "2xx OK", pass: status >= 200 && status < 300 });
      if (trace) {
        checks.push({ label: "No N+1", pass: !trace.nPlusOneDetected });
        checks.push({ label: "No Dup", pass: !(Number(trace.duplicateQueryCount || 0) > 0) });
        checks.push({ label: "SQL ≤ 3", pass: trace.sqlCount <= 3 });
      }
    }

    const passed = checks.length > 0 && checks.every((c) => c.pass);
    return { checks, passed };
  }

  function renderAssertions(status, latencyMs, trace, bodyText = "", labStep = null) {
    const result = evaluateAssertions(status, latencyMs, trace, bodyText, labStep);
    $("assert-strip").innerHTML = result.checks.map((c) =>
      `<span class="assert-pill ${c.pass ? "pass" : "fail"}">${c.pass ? "✓" : "✗"} ${escHtml(c.label)}</span>`
    ).join("");
    return result;
  }

  function renderResponse(status, statusText, elapsedMs, bodyText, headers) {
    const cls = statusBadgeClass(status);
    $("res-status-badge").textContent = `${status} ${statusText || ""}`.trim();
    $("res-status-badge").className = `http-badge ${cls}`;
    $("res-latency").textContent = elapsedMs;
    const bytes = new Blob([bodyText]).size;
    $("res-size").textContent = bytes >= 1024 ? `${(bytes / 1024).toFixed(1)} KB` : `${bytes} B`;

    const chip = $("tab-res-status");
    chip.hidden = false;
    chip.textContent = String(status);
    chip.className = "tab-chip " + (status < 300 ? "ok" : status < 400 ? "" : status < 500 ? "warn" : "err");

    const resBody = $("res-body");
    resBody.classList.remove("response-empty");
    if (!bodyText) {
      resBody.innerHTML = `<span class="tok-comment">// (Empty response body — ${escHtml(status)})</span>`;
    } else if (bodyText.length > MAX_HIGHLIGHT_CHARS) {
      resBody.textContent = bodyText;
    } else {
      try {
        resBody.innerHTML = highlightJson(JSON.parse(bodyText));
      } catch (_) {
        resBody.textContent = bodyText;
      }
    }

    $("res-headers").innerHTML = headers.map(([k, v]) =>
      `<span class="hk">${escHtml(k)}</span><span class="hv">${escHtml(v)}</span>`
    ).join("");
  }

  async function loadTraceDetail(traceId) {
    try {
      const res = await fetch(`${CFG.basePath}/internal/traces/${encodeURIComponent(traceId)}`);
      if (!res.ok) return null;
      const trace = await res.json();
      state.currentTrace = trace;
      state.expandedSqlIdx = null;
      if (state.selectedId) {
        state.lastTraceByEndpoint[state.selectedId] = trace;
        updateEndpointN1Dot(state.selectedId, Boolean(trace.nPlusOneDetected));
      }
      renderSqlProfiler(trace);
      return trace;
    } catch (_) {
      return null;
    }
  }

  function renderTelemetryStrip(trace) {
    const el = $("sql-telemetry");
    if (!trace) {
      el.hidden = true;
      el.innerHTML = "";
      return;
    }
    const queries = trace.sqlQueries || [];
    const totalRows = queries.reduce((sum, q) => sum + (Number(q.rowCount) >= 0 ? Number(q.rowCount) : 0), 0);
    const parts = [];
    if (Number(trace.connectionAcquisitions || 0) > 0 || Number(trace.totalConnectionWaitMs || 0) > 0) {
      parts.push(`<span class="tel-pill">conn wait: <strong>${escHtml(fmtMs(trace.totalConnectionWaitMs, 2))} ms</strong> (${escHtml(trace.connectionAcquisitions || 0)} acq)</span>`);
    }
    if (Number(trace.transactionCommits || 0) > 0 || Number(trace.transactionRollbacks || 0) > 0) {
      parts.push(`<span class="tel-pill">tx: <strong>${escHtml(trace.transactionCommits || 0)}</strong> commit / <strong>${escHtml(trace.transactionRollbacks || 0)}</strong> rollback</span>`);
    }
    if (totalRows > 0) {
      const cls = totalRows >= CFG.largeResultThreshold ? " warn" : "";
      parts.push(`<span class="tel-pill${cls}">rows: <strong>${escHtml(totalRows)}</strong></span>`);
    }
    if (Number(trace.osivQueryCount || 0) > 0) {
      parts.push(`<span class="tel-pill warn">OSIV: <strong>${escHtml(trace.osivQueryCount)}</strong> lazy-load</span>`);
    }
    if (trace.sqlTruncated) {
      parts.push(`<span class="tel-pill danger">⚠ Truncated: ${escHtml(trace.sqlCount)}/${escHtml(trace.totalExecutedSqlCount)} SQL shown</span>`);
    }
    if (parts.length === 0) {
      el.hidden = true;
      el.innerHTML = "";
    } else {
      el.hidden = false;
      el.innerHTML = parts.join("");
    }
  }

  function buildExplainHtml(traceId, q) {
    if (!CFG.explainEnabled || q.operation !== "SELECT" || q.failed) return "";
    const cacheKey = `${traceId}:${q.index}`;
    const loading = Boolean(state.explainLoading[cacheKey]);
    const res = state.explainResults[cacheKey];

    let body = "";
    if (loading) {
      body = `<div class="explain-status">Running EXPLAIN plan...</div>`;
    } else if (res && res.error) {
      body = `<div class="explain-error">${escHtml(res.error)}</div>`;
    } else if (res) {
      const meta = [];
      meta.push(`<span class="algo-tag">${escHtml(res.dialect || "sql")} · ${escHtml(res.format || "TEXT")}</span>`);
      meta.push(`<span class="tiny-muted">${escHtml(fmtMs(res.explainDurationMs, 2))} ms</span>`);
      if (res.estimatedCost !== null && res.estimatedCost !== undefined) {
        meta.push(`<span class="tiny-muted">cost: <strong>${escHtml(fmtMs(res.estimatedCost, 2))}</strong></span>`);
      }
      if (res.estimatedRows !== null && res.estimatedRows !== undefined) {
        meta.push(`<span class="tiny-muted">est rows: <strong>${escHtml(res.estimatedRows)}</strong></span>`);
      }
      if (res.fullTableScanDetected) {
        meta.push(`<span class="flag-badge flag-slow">⚠ FULL TABLE SCAN</span>`);
      }
      const warnHtml = (res.warnings && res.warnings.length > 0)
        ? `<div class="explain-warnings">${res.warnings.map((w) => `<div>• ${escHtml(w)}</div>`).join("")}</div>`
        : "";
      body = `
        <div class="explain-meta">${meta.join(" ")}</div>
        ${warnHtml}
        <pre class="sql-full-code explain-plan">${highlightExplainPlan(res.rawPlan || "")}</pre>`;
    }

    return `
      <div class="explain-section">
        <div class="sql-detail-head">
          <span>Execution Plan (EXPLAIN)</span>
          <button class="tiny-btn primary-outline" type="button" data-explain-idx="${escHtml(q.index)}"${loading ? " disabled" : ""}>${res && !res.error ? "Re-run EXPLAIN" : "Run EXPLAIN"}</button>
        </div>
        ${body}
      </div>`;
  }

  function buildSqlDrawerHtml(trace, q) {
    const shownSql = (state.inlineParams && q.renderedSql) ? q.renderedSql : q.sql;
    const paramCount = (q.parameters || []).length;
    const paramsHtml = paramCount > 0
      ? `<div class="param-pills">${q.parameters.map((p, i) => `<span class="param-pill"><strong>$${i + 1}</strong>=${escHtml(p)}</span>`).join("")}</div>`
      : `<span class="tiny-muted">No bound parameters.</span>`;
    const errHtml = (q.failed && q.errorMessage)
      ? `<div class="sql-detail-head"><span>Error Message</span></div><div class="sql-error-box">${escHtml(q.errorMessage)}</div>`
      : "";
    const frames = Array.isArray(q.stackFrames) ? q.stackFrames : [];
    const originHtml = (q.origin || frames.length > 0)
      ? `<div class="sql-detail-head"><span>Origin &amp; Call Stack${q.osivTriggered ? " · OSIV" : ""}</span></div>
         <div class="stack-box">
           ${q.origin ? `<div class="stack-origin">${escHtml(q.origin)}</div>` : ""}
           ${frames.map((f) => `<div class="stack-frame">${escHtml(f)}</div>`).join("")}
         </div>`
      : "";
    const explainHtml = buildExplainHtml(trace.traceId, q);

    return `
      <div class="sql-detail-drawer" data-drawer-idx="${escHtml(q.index)}">
        <div class="sql-detail-head">
          <span>Full SQL (${state.inlineParams ? "Inlined Params" : "Parameterized"})</span>
          <button class="tiny-btn" type="button" data-copy-sql="${escHtml(q.index)}">Copy SQL</button>
        </div>
        <pre class="sql-full-code">${highlightSql(shownSql)}</pre>
        ${errHtml}
        ${originHtml}
        <div class="sql-detail-head"><span>Bound Parameters (${paramCount})</span></div>
        ${paramsHtml}
        <div class="sql-detail-head"><span>Normalized Pattern</span></div>
        <pre class="sql-full-code" style="color:var(--ink-soft)">${escHtml(q.normalizedSql)}</pre>
        ${explainHtml}
      </div>`;
  }

  function renderSqlProfiler(trace) {
    const sqlPill = $("btn-sql-pill");
    const sqlChip = $("tab-sql-chip");

    if (!trace) {
      sqlPill.className = "sql-summary-pill idle";
      sqlPill.textContent = "No SQL trace yet";
      sqlChip.hidden = true;
      $("kpi-sql-count").textContent = "0";
      $("kpi-sql-time").textContent = "0.00 ms";
      $("kpi-n1-count").textContent = "0";
      $("kpi-dup-count").textContent = "0";
      $("kpi-slow-count").textContent = "0";
      $("kpi-n1-card").className = "kpi-card";
      $("kpi-dup-card").className = "kpi-card";
      $("kpi-slow-card").className = "kpi-card";
      renderTelemetryStrip(null);
      $("sql-banner").className = "sql-banner neutral";
      $("sql-banner").textContent = "Run any endpoint to capture JDBC queries, bound parameters, execution timing, origin stack traces, duplicates, and N+1 detection.";
      $("sql-waterfall").innerHTML = "";
      return;
    }

    const dupCount = Number(trace.duplicateQueryCount || 0);
    const slowCount = Number(trace.slowQueryCount || 0);
    const osivCount = Number(trace.osivQueryCount || 0);
    const findings = Array.isArray(trace.nPlusOneFindings) ? trace.nPlusOneFindings : [];
    const dupFindings = Array.isArray(trace.duplicateFindings) ? trace.duplicateFindings : [];
    const hasFail = Boolean(trace.failed);

    sqlChip.hidden = false;
    sqlChip.textContent = `${trace.sqlCount} SQL`;
    sqlChip.className = "tab-chip " + ((trace.nPlusOneDetected || hasFail) ? "err" : ((slowCount > 0 || dupCount > 0 || osivCount > 0) ? "warn" : "ok"));

    if (trace.nPlusOneDetected) {
      sqlPill.className = "sql-summary-pill n1";
      sqlPill.textContent = `⚠ ${trace.sqlCount} SQL · N+1 DETECTED`;
    } else if (hasFail) {
      sqlPill.className = "sql-summary-pill n1";
      sqlPill.textContent = `✗ ${trace.sqlCount} SQL · SQL FAILED`;
    } else if (dupCount > 0) {
      sqlPill.className = "sql-summary-pill warn";
      sqlPill.textContent = `⚠ ${trace.sqlCount} SQL · ${dupCount} DUP`;
    } else if (slowCount > 0) {
      sqlPill.className = "sql-summary-pill warn";
      sqlPill.textContent = `⚠ ${trace.sqlCount} SQL · SLOW (${fmtMs(trace.totalSqlMs, 1)} ms)`;
    } else if (trace.sqlCount > 0) {
      sqlPill.className = "sql-summary-pill ok";
      sqlPill.textContent = `✓ ${trace.sqlCount} SQL · ${fmtMs(trace.totalSqlMs, 2)} ms`;
    } else {
      sqlPill.className = "sql-summary-pill ok";
      sqlPill.textContent = `✓ 0 SQL`;
    }

    $("kpi-sql-count").textContent = trace.sqlTruncated
      ? `${trace.sqlCount}/${trace.totalExecutedSqlCount}`
      : String(trace.sqlCount);
    $("kpi-sql-time").textContent = `${fmtMs(trace.totalSqlMs, 2)} ms`;
    $("kpi-n1-count").textContent = String(findings.length);
    $("kpi-dup-count").textContent = String(dupCount);
    $("kpi-slow-count").textContent = String(slowCount);

    $("kpi-n1-card").className = "kpi-card" + (trace.nPlusOneDetected ? " alert" : (findings.length > 0 ? " warn" : " ok"));
    $("kpi-dup-card").className = "kpi-card" + (dupCount > 0 ? " warn" : "");
    $("kpi-slow-card").className = "kpi-card" + (slowCount > 0 ? " warn" : "");

    renderTelemetryStrip(trace);

    const banner = $("sql-banner");
    const sections = [];
    if (findings.length > 0) {
      const items = findings.map((f) => {
        const cat = f.category || "N_PLUS_ONE";
        const catLabel = cat === "UNBATCHED_DML" ? "UNBATCHED DML" : (cat === "OSIV_LAZY_LOAD" ? "OSIV" : "N+1");
        const originTag = f.origin ? ` <span class="origin-pill">${escHtml(f.origin)}</span>` : "";
        return `<div class="finding-line">
          <span class="flag-badge ${cat === "N_PLUS_ONE" ? "flag-n1" : "flag-slow"}">${escHtml(catLabel)}</span>
          <strong>${escHtml(f.executionCount)}×</strong> on <code>${escHtml(f.tableName)}</code>
          (${escHtml(fmtMs(f.totalDurationMs, 2))} ms)${originTag} — ${escHtml(f.suggestion)}
        </div>`;
      }).join("");
      sections.push(`<div class="sql-banner-title">⚠ ${trace.nPlusOneDetected ? "N+1 / Query Findings Detected" : "Performance Findings Detected"}</div>${items}`);
    }
    if (dupFindings.length > 0) {
      const items = dupFindings.map((d) => {
        const originTag = d.origin ? ` <span class="origin-pill">${escHtml(d.origin)}</span>` : "";
        return `<div class="finding-line">
          <span class="flag-badge flag-dup">DUP</span>
          <strong>${escHtml(d.executionCount)}×</strong> identical SELECT on <code>${escHtml(d.tableName)}</code>
          (${escHtml(fmtMs(d.totalDurationMs, 2))} ms)${originTag} — ${escHtml(d.suggestion)}
        </div>`;
      }).join("");
      sections.push(`<div class="sql-banner-title${findings.length > 0 ? " sub" : ""}">⚠ Duplicate Exact Queries (${escHtml(dupCount)} redundant)</div>${items}`);
    }
    if (sections.length > 0) {
      banner.className = "sql-banner n1";
      banner.innerHTML = sections.join("");
    } else if (hasFail) {
      banner.className = "sql-banner n1";
      banner.innerHTML = `<div class="sql-banner-title">✗ SQL Execution Error</div>One or more statements failed. Filter by <strong>Failed</strong> or expand a row to inspect the error message.`;
    } else if (slowCount > 0) {
      banner.className = "sql-banner warn";
      banner.innerHTML = `<div class="sql-banner-title">⚠ Slow SQL Query Detected</div>${escHtml(slowCount)} query(ies) exceeded the ${escHtml(CFG.slowQueryMs)} ms threshold. Click a row below to inspect bound parameters and origin.`;
    } else if (trace.sqlCount > 0) {
      banner.className = "sql-banner ok";
      banner.innerHTML = `<div class="sql-banner-title">✓ Optimal Query Profile</div>Zero N+1, duplicate, or slow queries across ${escHtml(trace.sqlCount)} SQL statement(s) in ${escHtml(fmtMs(trace.totalSqlMs, 2))} ms. Click any row to inspect SQL, parameters, and origin.`;
    } else {
      banner.className = "sql-banner neutral";
      banner.textContent = "No JDBC SQL queries executed for this request.";
    }

    const queries = (trace.sqlQueries || []).filter((q) => {
      if (state.sqlFilter === "SELECT") return q.operation === "SELECT";
      if (state.sqlFilter === "WRITE") return ["INSERT", "UPDATE", "DELETE"].includes(q.operation);
      if (state.sqlFilter === "N1") return Boolean(q.nPlusOneSuspect);
      if (state.sqlFilter === "DUP") return Boolean(q.duplicateExact);
      if (state.sqlFilter === "SLOW") return Boolean(q.slow);
      if (state.sqlFilter === "OSIV") return Boolean(q.osivTriggered);
      if (state.sqlFilter === "FAILED") return Boolean(q.failed);
      return true;
    });

    if (queries.length === 0) {
      $("sql-waterfall").innerHTML = `<div class="empty-muted">No SQL queries match filter <strong>${escHtml(state.sqlFilter)}</strong>.</div>`;
      return;
    }

    const maxMs = Math.max(...(trace.sqlQueries || []).map((q) => Number(q.durationMs || 0)), 0.1);
    $("sql-waterfall").innerHTML = queries.map((q) => {
      const pct = Math.max(8, Math.round((Number(q.durationMs || 0) / maxMs) * 100));
      const shownSql = (state.inlineParams && q.renderedSql) ? q.renderedSql : q.sql;
      const flags = [];
      if (q.failed) flags.push(`<span class="flag-badge flag-n1">FAILED</span>`);
      if (q.nPlusOneSuspect) flags.push(`<span class="flag-badge flag-n1">N+1</span>`);
      if (q.duplicateExact) flags.push(`<span class="flag-badge flag-dup">DUP</span>`);
      if (q.slow) flags.push(`<span class="flag-badge flag-slow">SLOW</span>`);
      if (q.osivTriggered) flags.push(`<span class="flag-badge flag-osiv">OSIV</span>`);
      if (q.batchSize > 0) flags.push(`<span class="flag-badge flag-batch">BATCH ${escHtml(q.batchSize)}</span>`);

      const rowCount = Number(q.rowCount);
      if (Number.isFinite(rowCount) && rowCount >= 0) {
        const isLarge = rowCount >= CFG.largeResultThreshold;
        const rLabel = q.operation === "SELECT" ? `rows: ${rowCount}` : `affected: ${rowCount}`;
        flags.push(`<span class="meta-pill${isLarge ? " warn" : ""}">${escHtml(rLabel)}</span>`);
      }
      if (q.origin) {
        flags.push(`<span class="origin-pill" title="${escHtml(q.origin)}">${escHtml(q.origin)}</span>`);
      }

      const expanded = state.expandedSqlIdx === q.index;
      const paramCount = (q.parameters || []).length;
      const detailHtml = expanded ? buildSqlDrawerHtml(trace, q) : "";
      const wrapCls = (q.nPlusOneSuspect || q.failed) ? " suspect" : (q.duplicateExact ? " dup" : "");
      const fillCls = (q.nPlusOneSuspect || q.failed) ? " suspect" : (q.slow ? " slow" : (q.duplicateExact ? " dup" : ""));
      return `
        <div class="sql-item-wrap${wrapCls}" data-sql-wrap="${escHtml(q.index)}">
          <button class="sql-row" type="button" data-sql-toggle="${escHtml(q.index)}" aria-expanded="${expanded ? "true" : "false"}">
            <span class="sql-idx">#${escHtml(q.index)}</span>
            <span class="op-pill op-${escHtml(q.operation)}">${escHtml(q.operation)}</span>
            <span class="sql-text-col">
              <span class="sql-code">${highlightSql(shownSql)}</span>
              <span class="sql-meta-line">
                <span class="sql-meta-table">table: <strong>${escHtml(q.tableName)}</strong></span>
                ${paramCount > 0 ? `<span>· ${paramCount} param(s)</span>` : ""}
                <span class="sql-flags-wrap">${flags.join("")}</span>
                <span class="sql-expand-hint">${expanded ? "▾ hide" : "▸ inspect"}</span>
              </span>
            </span>
            <span class="bar-track" aria-hidden="true"><span class="bar-fill${fillCls}" style="width:${pct}%"></span></span>
            <span class="sql-ms">${escHtml(fmtMs(q.durationMs, 2))} ms</span>
          </button>
          ${detailHtml}
        </div>`;
    }).join("");
  }

  function toggleSqlRowInPlace(idx) {
    const trace = state.currentTrace;
    if (!trace) return;
    const prevIdx = state.expandedSqlIdx;
    const nextIdx = prevIdx === idx ? null : idx;
    state.expandedSqlIdx = nextIdx;

    if (prevIdx !== null) {
      const prevWrap = $("sql-waterfall").querySelector(`[data-sql-wrap="${prevIdx}"]`);
      if (prevWrap) {
        const btn = prevWrap.querySelector(".sql-row");
        if (btn) btn.setAttribute("aria-expanded", "false");
        const hint = prevWrap.querySelector(".sql-expand-hint");
        if (hint) hint.textContent = "▸ inspect";
        const drawer = prevWrap.querySelector(".sql-detail-drawer");
        if (drawer) drawer.remove();
      }
    }
    if (nextIdx !== null) {
      const wrap = $("sql-waterfall").querySelector(`[data-sql-wrap="${nextIdx}"]`);
      const q = (trace.sqlQueries || []).find((x) => x.index === nextIdx);
      if (wrap && q) {
        const btn = wrap.querySelector(".sql-row");
        if (btn) btn.setAttribute("aria-expanded", "true");
        const hint = wrap.querySelector(".sql-expand-hint");
        if (hint) hint.textContent = "▾ hide";
        wrap.insertAdjacentHTML("beforeend", buildSqlDrawerHtml(trace, q));
      }
    }
  }

  async function runExplainQuery(qIndex) {
    const trace = state.currentTrace;
    if (!trace || !CFG.explainEnabled) return;
    const cacheKey = `${trace.traceId}:${qIndex}`;
    state.explainLoading[cacheKey] = true;
    refreshExplainSectionInPlace(trace, qIndex);
    try {
      const res = await fetch(`${CFG.basePath}/internal/traces/${encodeURIComponent(trace.traceId)}/queries/${qIndex}/explain`, {
        method: "POST"
      });
      const text = await res.text();
      let payload = null;
      try { payload = text ? JSON.parse(text) : null; } catch (_) {}
      if (!res.ok) {
        state.explainResults[cacheKey] = { error: (payload && payload.error) || `EXPLAIN failed (${res.status})` };
      } else {
        state.explainResults[cacheKey] = payload;
      }
    } catch (err) {
      state.explainResults[cacheKey] = { error: `EXPLAIN request failed: ${err.message}` };
    } finally {
      delete state.explainLoading[cacheKey];
      refreshExplainSectionInPlace(trace, qIndex);
    }
  }

  function refreshExplainSectionInPlace(trace, qIndex) {
    const wrap = $("sql-waterfall").querySelector(`[data-sql-wrap="${qIndex}"]`);
    if (!wrap) return;
    const drawer = wrap.querySelector(".sql-detail-drawer");
    const q = (trace.sqlQueries || []).find((x) => x.index === qIndex);
    if (!drawer || !q) return;
    const existing = drawer.querySelector(".explain-section");
    const html = buildExplainHtml(trace.traceId, q);
    if (existing) existing.outerHTML = html;
    else drawer.insertAdjacentHTML("beforeend", html);
  }

  async function refreshTraces() {
    try {
      const res = await fetch(`${CFG.basePath}/internal/traces?limit=40`);
      if (!res.ok) return;
      const list = await res.json();
      state.recentTraces = list;
      $("tab-traces-chip").textContent = String(list.length);
      populateCompareSelectors(list);

      const tbody = $("traces-tbody");
      if (list.length === 0) {
        tbody.innerHTML = `<tr><td colspan="7" class="empty-cell">No traces captured yet.</td></tr>`;
        return;
      }
      tbody.innerHTML = list.map((t) => {
        const sCls = statusBadgeClass(t.status);
        const badges = [];
        if (t.failed) badges.push(`<span class="flag-badge flag-n1">FAIL</span>`);
        if (t.nPlusOneDetected) {
          const counts = (t.nPlusOneFindings || []).filter((f) => (f.category || "N_PLUS_ONE") === "N_PLUS_ONE").map((f) => `${f.executionCount}×`).join(",");
          badges.push(`<span class="flag-badge flag-n1">N+1${counts ? " (" + escHtml(counts) + ")" : ""}</span>`);
        }
        if (Number(t.duplicateQueryCount || 0) > 0) {
          badges.push(`<span class="flag-badge flag-dup">DUP (${escHtml(t.duplicateQueryCount)})</span>`);
        }
        if (Number(t.osivQueryCount || 0) > 0) {
          badges.push(`<span class="flag-badge flag-osiv">OSIV (${escHtml(t.osivQueryCount)})</span>`);
        }
        if (Number(t.slowQueryCount || 0) > 0) {
          badges.push(`<span class="flag-badge flag-slow">SLOW (${escHtml(t.slowQueryCount)})</span>`);
        }
        const health = badges.length > 0
          ? `<span class="health-badges">${badges.join(" ")}</span>`
          : `<span class="http-badge s2xx" style="padding:1px 6px;font-size:10px">OK</span>`;
        return `
          <tr>
            <td><span class="method-badge m-${escHtml(t.method)}">${escHtml(t.method)}</span></td>
            <td class="mono-cell">${escHtml(t.path)}${t.queryString ? "?" + escHtml(t.queryString) : ""}</td>
            <td><span class="http-badge ${sCls}" style="padding:1px 6px;font-size:10.5px">${escHtml(t.status)}</span></td>
            <td class="mono-cell">${escHtml(fmtMs(t.durationMs, 1))} ms</td>
            <td class="mono-cell">${escHtml(t.sqlCount)} (${escHtml(fmtMs(t.totalSqlMs, 2))} ms)</td>
            <td>${health}</td>
            <td class="inline-btns">
              <button class="tiny-btn" type="button" data-inspect-trace="${escHtml(t.traceId)}">SQL</button>
              <button class="tiny-btn" type="button" data-base-trace="${escHtml(t.traceId)}">Base</button>
              <button class="tiny-btn" type="button" data-cand-trace="${escHtml(t.traceId)}">Vs</button>
            </td>
          </tr>`;
      }).join("");
    } catch (_) {}
  }

  function populateCompareSelectors(list) {
    const baseSel = $("compare-baseline");
    const candSel = $("compare-candidate");
    if (!Array.isArray(list) || list.length === 0) {
      baseSel.innerHTML = `<option value="">(no traces)</option>`;
      candSel.innerHTML = `<option value="">(no traces)</option>`;
      state.compareBaselineId = null;
      state.compareCandidateId = null;
      return;
    }

    const ids = new Set(list.map((t) => t.traceId));
    if (!state.compareBaselineId || !ids.has(state.compareBaselineId)) {
      const n1 = list.find((t) => t.nPlusOneDetected);
      state.compareBaselineId = n1 ? n1.traceId : (list.length >= 2 ? list[1].traceId : list[0].traceId);
    }
    if (!state.compareCandidateId || !ids.has(state.compareCandidateId) || (list.length >= 2 && state.compareCandidateId === state.compareBaselineId)) {
      const opt = list.find((t) => !t.nPlusOneDetected && Number(t.sqlCount || 0) > 0 && t.traceId !== state.compareBaselineId)
        || list.find((t) => t.traceId !== state.compareBaselineId);
      state.compareCandidateId = opt ? opt.traceId : list[0].traceId;
    }

    const opts = list.map((t) =>
      `<option value="${escHtml(t.traceId)}">${escHtml(t.method)} ${escHtml(t.path)} — ${escHtml(t.sqlCount)} SQL${t.nPlusOneDetected ? " (N+1)" : ""} · ${escHtml(fmtMs(t.totalSqlMs, 2))}ms</option>`
    ).join("");
    baseSel.innerHTML = opts;
    candSel.innerHTML = opts;
    baseSel.value = state.compareBaselineId;
    candSel.value = state.compareCandidateId;
  }

  async function runCompare() {
    const b = $("compare-baseline").value;
    const c = $("compare-candidate").value;
    if (!b || !c) return;
    state.compareBaselineId = b;
    state.compareCandidateId = c;
    try {
      const res = await fetch(`${CFG.basePath}/internal/traces/compare?baseline=${encodeURIComponent(b)}&candidate=${encodeURIComponent(c)}`);
      if (res.status === 404) {
        showToast("Selected trace was evicted — refreshing trace list.", "warn");
        $("compare-result").innerHTML = `<div class="empty-muted">One or both traces are no longer in memory. Select fresh traces above and click Compare.</div>`;
        state.compareBaselineId = null;
        state.compareCandidateId = null;
        await refreshTraces();
        return;
      }
      if (!res.ok) return;
      const d = await res.json();
      const sameTrace = d.baseline && d.candidate && d.baseline.traceId === d.candidate.traceId;
      const improved = !sameTrace && d.sqlCountDelta <= 0 && !d.nPlusOneRegressed;
      const worse = !sameTrace && (d.sqlCountDelta > 0 || d.nPlusOneRegressed);
      const pctLabel = sameTrace
        ? "Same trace selected"
        : (d.sqlCountReductionPct > 0
          ? `-${fmtMs(d.sqlCountReductionPct, 1)}% SQL queries`
          : `${d.sqlCountDelta > 0 ? "+" : ""}${d.sqlCountDelta} SQL queries`);

      const chip = $("tab-compare-chip");
      chip.hidden = false;
      chip.textContent = sameTrace ? "0" : (d.sqlCountReductionPct > 0 ? `-${Math.round(d.sqlCountReductionPct)}%` : `${d.sqlCountDelta > 0 ? "+" : ""}${d.sqlCountDelta}`);
      chip.className = "tab-chip " + (sameTrace ? "" : (improved ? "ok" : "err"));

      const heroCls = sameTrace ? " neutral" : (worse ? " worse" : "");
      $("compare-result").innerHTML = `
        <div class="compare-hero${heroCls}">
          <div>
            <div class="kpi-label">Benchmark Delta</div>
            <div class="compare-big">${escHtml(pctLabel)} (${escHtml(d.baseline.sqlCount)} → ${escHtml(d.candidate.sqlCount)})</div>
          </div>
          <div class="inline-btns wrap-btns">
            ${d.nPlusOneResolved ? `<span class="assert-pill pass">✓ N+1 RESOLVED</span>` : ""}
            ${d.nPlusOneRegressed ? `<span class="assert-pill fail">⚠ N+1 REGRESSED</span>` : ""}
            <span class="http-badge ${d.sqlTimeDeltaMs <= 0 ? "s2xx" : "s4xx"}">SQL Time: ${d.sqlTimeDeltaMs > 0 ? "+" : ""}${escHtml(fmtMs(d.sqlTimeDeltaMs, 2))} ms</span>
            <span class="http-badge ${d.durationDeltaMs <= 0 ? "s2xx" : "s4xx"}">HTTP: ${d.durationDeltaMs > 0 ? "+" : ""}${escHtml(fmtMs(d.durationDeltaMs, 1))} ms</span>
          </div>
        </div>
        <div class="compare-cols">
          ${renderCompareCard("Baseline (Before)", d.baseline)}
          ${renderCompareCard("Candidate (After)", d.candidate)}
        </div>`;
    } catch (_) {}
  }

  function renderCompareCard(title, t) {
    const cls = t.nPlusOneDetected ? "n1" : "ok";
    return `
      <div class="compare-col-card ${cls}">
        <div class="box-head">
          <span>${escHtml(title)}</span>
          <span class="method-badge m-${escHtml(t.method)}">${escHtml(t.method)}</span>
        </div>
        <div class="ep-path" style="font-weight:700">${escHtml(t.path)}</div>
        <div class="compare-stat-row"><span>HTTP Status</span><strong>${escHtml(t.status)}</strong></div>
        <div class="compare-stat-row"><span>SQL Queries</span><strong>${escHtml(t.sqlCount)}</strong></div>
        <div class="compare-stat-row"><span>Duplicate SQL</span><strong>${escHtml(t.duplicateQueryCount || 0)}</strong></div>
        <div class="compare-stat-row"><span>Total SQL Time</span><strong>${escHtml(fmtMs(t.totalSqlMs, 2))} ms</strong></div>
        <div class="compare-stat-row"><span>HTTP Latency</span><strong>${escHtml(fmtMs(t.durationMs, 1))} ms</strong></div>
        <div class="compare-stat-row"><span>N+1 Detected</span><strong>${t.nPlusOneDetected ? "⚠ YES" : "✓ NO"}</strong></div>
      </div>`;
  }

  function shellQuote(value) {
    return "'" + String(value ?? "").replace(/'/g, "'\\''") + "'";
  }

  function renderSnippetsIfActive() {
    if (state.activeInspectorTab === "snippets") renderSnippets();
  }

  function renderSnippets() {
    const method = $("req-method").value;
    const effectivePath = buildEffectivePath();
    const url = /^https?:\/\//i.test(effectivePath)
      ? effectivePath
      : window.location.origin + effectivePath;
    const hasBody = ["POST", "PUT", "PATCH", "DELETE"].includes(method);
    const body = hasBody ? applyVars($("req-body").value.trim()) : "";
    const sendBody = Boolean(hasBody && body);
    const cliTraceId = `studio-cli-${Math.random().toString(36).slice(2, 8)}`;
    const headers = buildRequestHeaders(cliTraceId, sendBody);
    if (sendBody && !Object.keys(headers).some((k) => k.toLowerCase() === "content-type")) {
      headers["Content-Type"] = "application/json";
    }

    let code = "";
    if (state.snippetLang === "curl") {
      const lines = [`curl -i -X ${method} ${shellQuote(url)}`];
      for (const [k, v] of Object.entries(headers)) {
        lines.push(`  -H ${shellQuote(`${k}: ${v}`)}`);
      }
      if (sendBody) {
        lines.push(`  -d ${shellQuote(body)}`);
      }
      code = lines.join(" \\\n");
    } else if (state.snippetLang === "httpie") {
      const lines = [`http ${method} ${shellQuote(url)}`];
      for (const [k, v] of Object.entries(headers)) {
        lines.push(`  ${shellQuote(`${k}:${v}`)}`);
      }
      code = sendBody
        ? `printf '%s' ${shellQuote(body)} | ` + lines.join(" \\\n")
        : lines.join(" \\\n");
    } else if (state.snippetLang === "fetch") {
      const hdrJson = JSON.stringify(headers, null, 2).replace(/\n/g, "\n  ");
      const optionLines = [
        `  method: ${JSON.stringify(method)},`,
        `  headers: ${hdrJson}`
      ];
      if (sendBody) {
        try {
          const parsed = JSON.parse(body);
          const pretty = JSON.stringify(parsed, null, 2).replace(/\n/g, "\n  ");
          optionLines[optionLines.length - 1] += ",";
          optionLines.push(`  body: JSON.stringify(${pretty})`);
        } catch (_) {
          optionLines[optionLines.length - 1] += ",";
          optionLines.push(`  body: ${JSON.stringify(body)}`);
        }
      }
      code = `const response = await fetch(${JSON.stringify(url)}, {\n${optionLines.join("\n")}\n});\nconst data = response.status === 204 ? null : await response.json();\nconsole.log("SQL:", response.headers.get("X-Api-Studio-Sql-Count"), data);`;
    } else {
      const cfg = { method: method.toLowerCase(), url, headers };
      if (sendBody) {
        try { cfg.data = JSON.parse(body); } catch (_) { cfg.data = body; }
      }
      code = `import axios from "axios";\n\nconst { data, headers } = await axios(${JSON.stringify(cfg, null, 2)});\nconsole.log("SQL:", headers["x-api-studio-sql-count"], data);`;
    }
    $("snippet-code").textContent = code;
  }

  function switchSidebarTab(name) {
    document.querySelectorAll(".stab").forEach((b) => {
      const active = b.dataset.stab === name;
      b.classList.toggle("active", active);
      b.setAttribute("aria-selected", String(active));
    });
    $("stab-routes").hidden = name !== "routes";
    $("stab-labs").hidden = name !== "labs";
    $("stab-history").hidden = name !== "history";
  }

  function switchComposerTab(name) {
    document.querySelectorAll(".subtab").forEach((b) => {
      const active = b.dataset.ctab === name;
      b.classList.toggle("active", active);
      b.setAttribute("aria-selected", String(active));
    });
    $("ctab-body").hidden = name !== "body";
    $("ctab-params").hidden = name !== "params";
    $("ctab-headers").hidden = name !== "headers";
    $("ctab-vars").hidden = name !== "vars";
  }

  function switchInspectorTab(name) {
    state.activeInspectorTab = name;
    document.querySelectorAll(".itab").forEach((b) => {
      const active = b.dataset.itab === name;
      b.classList.toggle("active", active);
      b.setAttribute("aria-selected", String(active));
    });
    $("itab-response").hidden = name !== "response";
    $("itab-sql").hidden = name !== "sql";
    $("itab-jwt").hidden = name !== "jwt";
    $("itab-compare").hidden = name !== "compare";
    $("itab-snippets").hidden = name !== "snippets";
    $("itab-traces").hidden = name !== "traces";
    if (name === "traces") refreshTraces();
    if (name === "compare") {
      populateCompareSelectors(state.recentTraces);
      if (state.compareBaselineId && state.compareCandidateId) runCompare();
    }
    if (name === "snippets") renderSnippets();
  }

  function openCmdPalette() {
    state.cmdReturnFocus = document.activeElement;
    $("cmd-backdrop").hidden = false;
    $("cmd-input").value = "";
    state.cmdIndex = 0;
    renderCmdList();
    $("cmd-input").focus();
  }

  function closeCmdPalette() {
    if ($("cmd-backdrop").hidden) return;
    $("cmd-backdrop").hidden = true;
    const target = state.cmdReturnFocus;
    state.cmdReturnFocus = null;
    if (target && typeof target.focus === "function" && document.contains(target)) {
      target.focus();
    }
  }

  function openHelpModal() {
    if (!$("cmd-backdrop").hidden) closeCmdPalette();
    state.helpReturnFocus = document.activeElement;
    $("help-backdrop").hidden = false;
    $("btn-close-help").focus();
  }

  function closeHelpModal() {
    if ($("help-backdrop").hidden) return;
    $("help-backdrop").hidden = true;
    const target = state.helpReturnFocus;
    state.helpReturnFocus = null;
    if (target && typeof target.focus === "function" && document.contains(target)) {
      target.focus();
    }
  }

  function renderCmdList() {
    const q = ($("cmd-input").value || "").trim().toLowerCase();
    const actions = [
      { kind: "action", label: "Quick Guide & Keyboard Shortcuts", sub: "Help (?)", run: () => openHelpModal() },
      { kind: "action", label: "Open Guided Practice Labs", sub: "Sidebar", run: () => switchSidebarTab("labs") },
      { kind: "action", label: "Open SQL & N+1 Profiler", sub: "Inspector", run: () => switchInspectorTab("sql") },
      { kind: "action", label: "Compare Traces (Before vs After)", sub: "Inspector", run: () => switchInspectorTab("compare") },
      { kind: "action", label: "Open JWT Inspector", sub: "Inspector", run: () => switchInspectorTab("jwt") },
      { kind: "action", label: "Toggle Dark / Light Theme", sub: "View", run: () => toggleTheme() },
      { kind: "action", label: "Clear Active JWT Token", sub: "Auth", run: () => { clearActiveSession("—"); showToast("Active session cleared"); } }
    ];
    const eps = state.endpoints.map((ep) => ({
      kind: "ep", method: ep.method, label: ep.path, sub: ep.tag, run: () => selectEndpoint(ep)
    }));
    const labs = state.scenarios.map((sc) => ({
      kind: "action", label: `Lab: ${sc.title}`, sub: sc.difficulty, run: () => switchSidebarTab("labs")
    }));

    state.cmdItems = [...eps, ...labs, ...actions].filter((it) =>
      !q || `${it.method || ""} ${it.label} ${it.sub}`.toLowerCase().includes(q)
    );
    if (state.cmdIndex >= state.cmdItems.length) state.cmdIndex = 0;

    $("cmd-list").innerHTML = state.cmdItems.map((it, i) => {
      const badge = it.kind === "ep"
        ? `<span class="method-badge m-${escHtml(it.method)}">${escHtml(it.method)}</span>`
        : `<span class="method-badge" style="color:var(--violet);background:var(--violet-bg)">CMD</span>`;
      const isActive = i === state.cmdIndex;
      return `<button class="cmd-item${isActive ? " active" : ""}" type="button" role="option" aria-selected="${isActive}" data-cmd-i="${i}">${badge}<span class="ep-path">${escHtml(it.label)}</span><span class="cmd-item-sub">${escHtml(it.sub)}</span></button>`;
    }).join("") || `<div class="empty-muted">No commands found.</div>`;
  }

  function updateCmdActiveInPlace(nextIdx) {
    if (state.cmdItems.length === 0) return;
    const clamped = Math.max(0, Math.min(nextIdx, state.cmdItems.length - 1));
    state.cmdIndex = clamped;
    const list = $("cmd-list");
    list.querySelectorAll(".cmd-item").forEach((btn, i) => {
      const active = i === clamped;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-selected", String(active));
      if (active) btn.scrollIntoView({ block: "nearest" });
    });
  }

  function bindSplitHandle() {
    const handle = $("split-handle");
    const mainPane = $("main-pane");
    if (!handle || !mainPane) return;

    const clampHeight = (px, maxAvailable) => {
      const minH = 150;
      const maxH = Math.max(minH + 40, maxAvailable - 180);
      return Math.round(Math.max(minH, Math.min(px, maxH)));
    };

    const applyHeight = (px, persist = false) => {
      mainPane.style.setProperty("--composer-height", `${px}px`);
      if (persist) {
        try { localStorage.setItem(STORAGE_SPLIT_H, String(px)); } catch (_) {}
      }
    };

    try {
      const saved = parseInt(localStorage.getItem(STORAGE_SPLIT_H) || "", 10);
      if (Number.isFinite(saved) && saved >= 150) applyHeight(saved, false);
    } catch (_) {}

    let dragging = false;
    let dragTop = 0;
    let dragMaxAvail = 0;
    let pendingH = null;
    let rafId = null;

    const flush = () => {
      rafId = null;
      if (pendingH !== null) applyHeight(pendingH, false);
    };

    handle.addEventListener("pointerdown", (e) => {
      dragging = true;
      const rect = mainPane.getBoundingClientRect();
      dragTop = rect.top;
      dragMaxAvail = mainPane.clientHeight;
      pendingH = null;
      handle.setPointerCapture(e.pointerId);
      handle.classList.add("dragging");
      e.preventDefault();
    });
    handle.addEventListener("pointermove", (e) => {
      if (!dragging) return;
      pendingH = clampHeight(e.clientY - dragTop, dragMaxAvail);
      if (rafId === null) rafId = requestAnimationFrame(flush);
    });
    const endDrag = () => {
      if (!dragging) return;
      dragging = false;
      if (rafId !== null) { cancelAnimationFrame(rafId); rafId = null; }
      if (pendingH !== null) applyHeight(pendingH, true);
      pendingH = null;
      handle.classList.remove("dragging");
    };
    handle.addEventListener("pointerup", endDrag);
    handle.addEventListener("pointercancel", endDrag);
    handle.addEventListener("dblclick", () => {
      applyHeight(clampHeight(DEFAULT_SPLIT_H, mainPane.clientHeight), true);
      showToast("Split height reset");
    });
    handle.addEventListener("keydown", (e) => {
      const cur = parseInt(getComputedStyle(mainPane).getPropertyValue("--composer-height"), 10) || DEFAULT_SPLIT_H;
      if (e.key === "ArrowDown") { e.preventDefault(); applyHeight(clampHeight(cur + 24, mainPane.clientHeight), true); }
      else if (e.key === "ArrowUp") { e.preventDefault(); applyHeight(clampHeight(cur - 24, mainPane.clientHeight), true); }
    });
  }

  async function copyText(text, label) {
    try {
      await navigator.clipboard.writeText(text);
      showToast(`Copied ${label}`);
    } catch (_) {
      showToast(`Unable to copy ${label}`, "warn");
    }
  }

  function bindEvents() {
    $("btn-theme-toggle").addEventListener("click", toggleTheme);
    $("btn-help-guide").addEventListener("click", openHelpModal);
    $("btn-close-help").addEventListener("click", closeHelpModal);
    $("help-backdrop").addEventListener("click", (e) => {
      if (e.target === $("help-backdrop")) closeHelpModal();
    });
    $("help-backdrop").addEventListener("keydown", (e) => {
      if (e.key === "Escape") { e.preventDefault(); closeHelpModal(); }
      else if (e.key === "Tab") {
        e.preventDefault();
        $("btn-close-help").focus();
      }
    });
    $("btn-sql-pill").addEventListener("click", () => switchInspectorTab("sql"));
    $("btn-cmd-palette").addEventListener("click", openCmdPalette);
    $("btn-reload-endpoints").addEventListener("click", () => { loadEndpoints(true); loadScenarios(); });
    $("endpoint-filter").addEventListener("input", filterEndpointTreeInPlace);
    $("btn-clear-filter").addEventListener("click", () => {
      $("endpoint-filter").value = "";
      filterEndpointTreeInPlace();
      $("endpoint-filter").focus();
    });
    $("res-body").addEventListener("click", (e) => {
      const card = e.target.closest("[data-qs-action]");
      if (!card) return;
      const action = card.getAttribute("data-qs-action");
      if (action === "send") sendRequest();
      else if (action === "labs") switchSidebarTab("labs");
      else if (action === "jwt") switchInspectorTab("jwt");
      else if (action === "compare") switchInspectorTab("compare");
    });

    // Delegated sidebar events
    $("endpoint-tree").addEventListener("click", (e) => {
      const btn = e.target.closest(".ep-item");
      if (!btn) return;
      const ep = state.endpoints.find((item) => item.id === btn.getAttribute("data-ep-id"));
      if (ep) selectEndpoint(ep);
    });

    $("labs-list").addEventListener("click", async (e) => {
      const runAllBtn = e.target.closest("[data-sc-run-all]");
      if (runAllBtn) {
        await runLabScenario(runAllBtn.getAttribute("data-sc-run-all"));
        return;
      }
      const btn = e.target.closest("[data-sc-id]");
      if (!btn) return;
      const scId = btn.getAttribute("data-sc-id");
      const idx = Number(btn.getAttribute("data-sc-idx"));
      const runNow = btn.getAttribute("data-sc-run") === "1";
      const sc = state.scenarios.find((x) => x.id === scId);
      if (!sc || !sc.steps || !sc.steps[idx]) return;
      const step = sc.steps[idx];
      loadStepIntoComposer(step, scId, idx);
      if (runNow) {
        await sendRequest({ labStep: step, labKey: `${scId}:${idx}` });
      } else {
        showToast(`Loaded: ${step.label}`);
      }
    });

    $("history-list").addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-hist-i]");
      if (!btn) return;
      const h = state.history[Number(btn.dataset.histI)];
      if (!h) return;
      state.selectedId = null;
      state.activeLabStep = null;
      state.paramValues = {};
      state.paramDescriptors = { pathParams: [], queryParams: [] };
      renderParamsEditor(state.paramDescriptors);
      syncSelectedEndpointClass();
      $("req-method").value = h.method;
      $("req-path").value = h.path;
      $("req-body").value = h.body || "";
      updateBodyBadge();
      $("toggle-auth").checked = !!h.useAuth;
      $("composer-summary").textContent = `History replay · ${h.method} ${h.path}`;
      $("composer-tag").textContent = "History";
      $("composer-tag").hidden = false;
      renderSnippetsIfActive();
    });

    // Multi-role auth popover
    $("btn-jwt-pill").addEventListener("click", (e) => {
      e.stopPropagation();
      if (Object.keys(state.sessions).length === 0) {
        switchInspectorTab("jwt");
        return;
      }
      setAuthPopoverOpen($("auth-popover").hidden);
    });
    $("auth-session-list").addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-sess-key]");
      if (!btn) return;
      const s = state.sessions[btn.getAttribute("data-sess-key")];
      if (s) {
        setJwtToken(s.token, `Switched (${s.role})`, s.refreshToken || "", true);
        $("toggle-auth").checked = true;
        showToast(`Switched auth to ${s.key} [${s.role}]`);
      }
      setAuthPopoverOpen(false);
    });
    $("jwt-sessions-bar").addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-sess-chip]");
      if (!btn) return;
      const s = state.sessions[btn.getAttribute("data-sess-chip")];
      if (s) setJwtToken(s.token, `Switched (${s.role})`, s.refreshToken || "", true);
    });
    $("btn-pop-inspect").addEventListener("click", () => {
      setAuthPopoverOpen(false);
      switchInspectorTab("jwt");
    });
    $("btn-pop-clear").addEventListener("click", () => {
      setAuthPopoverOpen(false);
      clearActiveSession("—");
      showToast("Active session cleared");
    });
    document.addEventListener("click", (e) => {
      if (!e.target.closest(".auth-switcher-wrap")) setAuthPopoverOpen(false);
    });

    // Composer inputs & delegated KV editors
    $("btn-send").addEventListener("click", () => sendRequest());
    $("req-method").addEventListener("change", renderSnippetsIfActive);
    $("req-path").addEventListener("input", renderSnippetsIfActive);
    const debouncedBodyCheck = debounce(updateBodyBadge, 80);
    $("req-body").addEventListener("input", () => {
      debouncedBodyCheck();
      renderSnippetsIfActive();
    });
    $("toggle-auth").addEventListener("change", renderSnippetsIfActive);

    $("params-editor").addEventListener("input", (e) => {
      const inp = e.target.closest("input[data-param-key]");
      if (!inp) return;
      state.paramValues[inp.getAttribute("data-param-key")] = inp.value;
      renderSnippetsIfActive();
    });
    $("headers-editor").addEventListener("input", (e) => {
      const inp = e.target.closest("input[data-h-idx]");
      if (!inp) return;
      state.customHeaders[Number(inp.dataset.hIdx)][inp.dataset.hField] = inp.value;
      renderSnippetsIfActive();
    });
    $("headers-editor").addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-h-del]");
      if (!btn) return;
      state.customHeaders.splice(Number(btn.dataset.hDel), 1);
      renderHeadersEditor();
      renderSnippetsIfActive();
    });
    $("vars-editor").addEventListener("input", (e) => {
      const inp = e.target.closest("input[data-v-idx]");
      if (!inp) return;
      state.variables[Number(inp.dataset.vIdx)][inp.dataset.vField] = inp.value;
      persistVars();
      renderSnippetsIfActive();
    });
    $("vars-editor").addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-v-del]");
      if (!btn) return;
      state.variables.splice(Number(btn.dataset.vDel), 1);
      persistVars();
      renderVarsEditor();
      renderSnippetsIfActive();
    });

    $("btn-format-body").addEventListener("click", () => {
      try {
        $("req-body").value = JSON.stringify(JSON.parse($("req-body").value), null, 2);
        updateBodyBadge();
        renderSnippetsIfActive();
      } catch (_) { showToast("Invalid JSON body", "warn"); }
    });
    $("btn-reset-body").addEventListener("click", () => {
      const ep = state.endpoints.find((e) => e.id === state.selectedId);
      const fallbackBody = state.activeLabStep && state.activeLabStep.step ? (state.activeLabStep.step.body || "") : "";
      $("req-body").value = (ep && ep.sampleRequestBody) || fallbackBody;
      updateBodyBadge();
      renderSnippetsIfActive();
    });
    $("btn-add-header").addEventListener("click", () => {
      state.customHeaders.push({ key: "", value: "" });
      renderHeadersEditor();
    });
    $("btn-add-var").addEventListener("click", () => {
      state.variables.push({ key: "", value: "" });
      persistVars();
      renderVarsEditor();
    });

    // Tabs
    document.querySelectorAll(".stab").forEach((b) =>
      b.addEventListener("click", () => switchSidebarTab(b.dataset.stab))
    );
    document.querySelectorAll(".subtab").forEach((b) =>
      b.addEventListener("click", () => switchComposerTab(b.dataset.ctab))
    );
    document.querySelectorAll(".itab").forEach((b) =>
      b.addEventListener("click", () => switchInspectorTab(b.dataset.itab))
    );
    document.querySelectorAll(".lang-btn").forEach((b) =>
      b.addEventListener("click", () => {
        state.snippetLang = b.dataset.lang;
        document.querySelectorAll(".lang-btn").forEach((x) => x.classList.toggle("active", x === b));
        renderSnippets();
      })
    );
    document.querySelectorAll(".fchip").forEach((b) =>
      b.addEventListener("click", () => {
        state.sqlFilter = b.dataset.sqlFilter;
        document.querySelectorAll(".fchip").forEach((x) => x.classList.toggle("active", x === b));
        renderSqlProfiler(state.currentTrace);
      })
    );

    // Delegated SQL waterfall actions
    $("sql-waterfall").addEventListener("click", async (e) => {
      const explainBtn = e.target.closest("button[data-explain-idx]");
      if (explainBtn) {
        e.stopPropagation();
        await runExplainQuery(Number(explainBtn.dataset.explainIdx));
        return;
      }
      const copyBtn = e.target.closest("button[data-copy-sql]");
      if (copyBtn) {
        e.stopPropagation();
        const trace = state.currentTrace;
        const q = trace && (trace.sqlQueries || []).find((x) => x.index === Number(copyBtn.dataset.copySql));
        if (q) copyText((state.inlineParams && q.renderedSql) ? q.renderedSql : q.sql, "SQL query");
        return;
      }
      const toggleBtn = e.target.closest("button[data-sql-toggle]");
      if (toggleBtn) {
        toggleSqlRowInPlace(Number(toggleBtn.dataset.sqlToggle));
      }
    });

    // Delegated Live Traces table actions
    $("traces-tbody").addEventListener("click", async (e) => {
      const inspectBtn = e.target.closest("button[data-inspect-trace]");
      if (inspectBtn) {
        await loadTraceDetail(inspectBtn.dataset.inspectTrace);
        switchInspectorTab("sql");
        return;
      }
      const baseBtn = e.target.closest("button[data-base-trace]");
      if (baseBtn) {
        state.compareBaselineId = baseBtn.dataset.baseTrace;
        populateCompareSelectors(state.recentTraces);
        showToast("Baseline trace set");
        return;
      }
      const candBtn = e.target.closest("button[data-cand-trace]");
      if (candBtn) {
        state.compareCandidateId = candBtn.dataset.candTrace;
        switchInspectorTab("compare");
      }
    });

    $("toggle-inline-params").addEventListener("change", (e) => {
      state.inlineParams = e.target.checked;
      renderSqlProfiler(state.currentTrace);
    });
    $("btn-mark-baseline").addEventListener("click", () => {
      if (!state.currentTrace) return;
      state.compareBaselineId = state.currentTrace.traceId;
      populateCompareSelectors(state.recentTraces);
      showToast(`Baseline set: ${state.currentTrace.path} (${state.currentTrace.sqlCount} SQL)`);
    });
    $("btn-mark-candidate").addEventListener("click", () => {
      if (!state.currentTrace) return;
      if (state.compareBaselineId && state.compareBaselineId !== state.currentTrace.traceId) {
        state.compareCandidateId = state.currentTrace.traceId;
      }
      switchInspectorTab("compare");
    });
    $("btn-run-compare").addEventListener("click", runCompare);
    $("compare-baseline").addEventListener("change", runCompare);
    $("compare-candidate").addEventListener("change", runCompare);
    $("btn-copy-trace-json").addEventListener("click", () => {
      if (state.currentTrace) copyText(JSON.stringify(state.currentTrace, null, 2), "Trace JSON");
    });

    $("btn-copy-response").addEventListener("click", () => copyText(state.lastResponseText, "response JSON"));
    $("btn-copy-snippet").addEventListener("click", () => copyText($("snippet-code").textContent, "snippet"));
    $("btn-copy-jwt").addEventListener("click", () => copyText(state.jwtToken, "JWT token"));
    $("btn-copy-refresh").addEventListener("click", () => copyText(state.refreshToken, "refresh token"));
    $("btn-clear-jwt").addEventListener("click", () => {
      state.sessions = {};
      clearActiveSession("—");
      showToast("All JWT sessions cleared");
    });
    const debouncedJwtInput = debounce((val) => setJwtToken(val, "Manual", null, true), 120);
    $("jwt-raw-input").addEventListener("input", (e) => debouncedJwtInput(e.target.value));
    $("jwt-raw-input").addEventListener("paste", () => {
      requestAnimationFrame(() => setJwtToken($("jwt-raw-input").value, "Manual", null, true));
    });

    $("btn-clear-history").addEventListener("click", () => {
      state.history = [];
      try { localStorage.removeItem(STORAGE_HISTORY); } catch (_) {}
      renderHistory();
      showToast("History cleared");
    });
    $("btn-refresh-traces").addEventListener("click", refreshTraces);
    $("btn-clear-traces").addEventListener("click", async () => {
      await fetch(`${CFG.basePath}/internal/traces`, { method: "DELETE" });
      state.currentTrace = null;
      state.lastTraceByEndpoint = {};
      state.explainResults = {};
      state.compareBaselineId = null;
      state.compareCandidateId = null;
      renderEndpointTree();
      renderSqlProfiler(null);
      await refreshTraces();
      showToast("Traces cleared");
    });

    // Command palette & focus trap
    $("cmd-backdrop").addEventListener("click", (e) => {
      if (e.target === $("cmd-backdrop")) closeCmdPalette();
    });
    $("cmd-list").addEventListener("click", (e) => {
      const btn = e.target.closest(".cmd-item");
      if (!btn) return;
      const item = state.cmdItems[Number(btn.dataset.cmdI)];
      closeCmdPalette();
      if (item) item.run();
    });
    const debouncedCmdRender = debounce(() => {
      state.cmdIndex = 0;
      renderCmdList();
    }, 60);
    $("cmd-input").addEventListener("input", debouncedCmdRender);
    $("cmd-backdrop").addEventListener("keydown", (e) => {
      if (e.key === "Escape") {
        e.preventDefault();
        closeCmdPalette();
        return;
      }
      if (e.key === "Tab") {
        const focusables = $("cmd-backdrop").querySelectorAll('input, button:not([disabled])');
        if (focusables.length === 0) return;
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    });
    $("cmd-input").addEventListener("keydown", (e) => {
      if (e.key === "ArrowDown") {
        e.preventDefault();
        updateCmdActiveInPlace(state.cmdIndex + 1);
      } else if (e.key === "ArrowUp") {
        e.preventDefault();
        updateCmdActiveInPlace(state.cmdIndex - 1);
      } else if (e.key === "Enter") {
        e.preventDefault();
        const it = state.cmdItems[state.cmdIndex];
        closeCmdPalette();
        if (it) it.run();
      }
    });

    const inspectorTabs = ["response", "sql", "jwt", "compare", "snippets", "traces"];
    document.querySelectorAll('[role="tablist"]').forEach((list) => {
      list.addEventListener("keydown", (e) => {
        if (e.key !== "ArrowLeft" && e.key !== "ArrowRight") return;
        const tabs = Array.from(list.querySelectorAll('[role="tab"]'));
        const idx = tabs.indexOf(document.activeElement);
        if (idx < 0 || tabs.length === 0) return;
        e.preventDefault();
        const next = tabs[(idx + (e.key === "ArrowRight" ? 1 : -1) + tabs.length) % tabs.length];
        next.click();
        next.focus();
      });
    });

    document.addEventListener("keydown", (e) => {
      const tag = (e.target && e.target.tagName) ? e.target.tagName.toLowerCase() : "";
      const typing = tag === "input" || tag === "textarea" || tag === "select" || (e.target && e.target.isContentEditable);

      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        if ($("cmd-backdrop").hidden) openCmdPalette();
        else closeCmdPalette();
      } else if ((e.metaKey || e.ctrlKey) && e.key === "Enter") {
        e.preventDefault();
        sendRequest();
      } else if (e.altKey && !e.ctrlKey && !e.metaKey && e.key >= "1" && e.key <= "6") {
        e.preventDefault();
        switchInspectorTab(inspectorTabs[Number(e.key) - 1]);
      } else if (!typing && !e.ctrlKey && !e.metaKey && !e.altKey && e.key === "/") {
        e.preventDefault();
        switchSidebarTab("routes");
        $("endpoint-filter").focus();
      } else if (!typing && !e.ctrlKey && !e.metaKey && !e.altKey && e.key === "?") {
        e.preventDefault();
        if ($("help-backdrop").hidden) openHelpModal();
        else closeHelpModal();
      } else if (e.key === "Escape") {
        if (!$("help-backdrop").hidden) closeHelpModal();
        else if (!$("cmd-backdrop").hidden) closeCmdPalette();
        else if (!$("auth-popover").hidden) setAuthPopoverOpen(false);
        else if (state.inFlight && state.activeAbortController) state.activeAbortController.abort();
      }
    });

    document.addEventListener("visibilitychange", syncJwtTimer);
    bindSplitHandle();
  }

  function restoreState() {
    try {
      const savedSess = JSON.parse(sessionStorage.getItem(STORAGE_SESSIONS) || "{}");
      if (savedSess && typeof savedSess === "object") state.sessions = savedSess;
      const activeKey = sessionStorage.getItem(STORAGE_ACTIVE_SESSION);
      if (activeKey && state.sessions[activeKey]) {
        const s = state.sessions[activeKey];
        setJwtToken(s.token, "Restored", s.refreshToken || "", true);
      }
      const savedHist = JSON.parse(localStorage.getItem(STORAGE_HISTORY) || "[]");
      if (Array.isArray(savedHist)) state.history = savedHist;
      const savedVars = JSON.parse(localStorage.getItem(STORAGE_VARS) || "null");
      if (Array.isArray(savedVars)) state.variables = savedVars;
    } catch (_) {}
  }

  initPlatformHints();
  initTheme();
  bindEvents();
  restoreState();
  syncJwtTimer();
  updateBodyBadge();
  renderHeadersEditor();
  renderVarsEditor();
  renderHistory();
  loadBootstrap();
})();
