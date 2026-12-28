(() => {
  "use strict";

  const CFG = window.__SPRING_API_STUDIO_CONFIG__ || {
    title: "Spring API Studio",
    basePath: "/api-studio",
    openApiPath: "/v3/api-docs",
    sqlProfilerEnabled: false,
    captureParameters: true,
    nPlusOneThreshold: 3,
    slowQueryMs: 100,
    productionProfileWarning: false
  };

  const STORAGE_THEME = "spring_api_studio_theme";
  const STORAGE_SESSIONS = "spring_api_studio_sessions_v2";
  const STORAGE_ACTIVE_SESSION = "spring_api_studio_active_session_v2";
  const STORAGE_HISTORY = "spring_api_studio_history_v2";
  const STORAGE_VARS = "spring_api_studio_vars_v2";
  const MAX_HISTORY = 40;

  const state = {
    info: null,
    endpoints: [],
    scenarios: [],
    completedLabSteps: {},
    selectedId: null,
    lastTraceByEndpoint: {},
    currentTrace: null,
    recentTraces: [],
    expandedSqlIdx: null,
    sqlFilter: "ALL",
    inlineParams: true,
    compareBaselineId: null,
    compareCandidateId: null,
    lastResponseText: "",
    lastResponseStatus: null,
    lastResponseLatency: null,
    lastHeaders: [],
    // Multi-role JWT sessions keyed by subject (email)
    sessions: {},
    activeSessionKey: null,
    jwtToken: "",
    jwtSource: "Manual",
    jwtPayload: null,
    refreshToken: "",
    snippetLang: "curl",
    customHeaders: [
      { key: "Content-Type", value: "application/json" },
      { key: "Accept", value: "application/json" }
    ],
    variables: [{ key: "baseUrl", value: window.location.origin }],
    history: [],
    paramValues: {},
    cmdItems: [],
    cmdIndex: 0,
    expTimer: null
  };

  const $ = (id) => document.getElementById(id);

  function escHtml(value) {
    return String(value ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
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
    if (parts.length !== 3) return null;
    try {
      return {
        header: JSON.parse(decodeBase64Url(parts[0])),
        payload: JSON.parse(decodeBase64Url(parts[1]))
      };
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

  function highlightSql(sql) {
    const keywords = /\b(SELECT|DISTINCT|FROM|WHERE|LEFT|RIGHT|INNER|OUTER|JOIN|FETCH|ON|AND|OR|ORDER|BY|GROUP|HAVING|LIMIT|OFFSET|INSERT|INTO|VALUES|UPDATE|SET|DELETE|CREATE|ALTER|DROP|AS|IN|IS|NOT|NULL|ASC|DESC|COALESCE|COUNT|SUM)\b/gi;
    return escHtml(sql).replace(keywords, (m) => `<span class="tok-kw">${m}</span>`);
  }

  function saveSessions() {
    try {
      localStorage.setItem(STORAGE_SESSIONS, JSON.stringify(state.sessions));
      if (state.activeSessionKey) localStorage.setItem(STORAGE_ACTIVE_SESSION, state.activeSessionKey);
      else localStorage.removeItem(STORAGE_ACTIVE_SESSION);
    } catch (_) {}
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
      $("jwt-header-json").innerHTML = `<span class="tok-comment">// Waiting for JWT token...</span>`;
      $("jwt-payload-json").innerHTML = `<span class="tok-comment">// Call POST /api/auth/login or pick a Lab step.</span>`;
      $("jwt-alg").textContent = "—";
      $("jwt-sub").textContent = "—";
      $("jwt-roles").textContent = "—";
      $("jwt-iat").textContent = "—";
      $("jwt-exp-countdown").textContent = "—";
      $("jwt-source-tag").textContent = "Manual";
      $("tab-jwt-chip").hidden = true;
      updateJwtPill();
      renderSessionSwitchers();
      saveSessions();
      renderSnippets();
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
        refreshToken: refreshTok || (state.sessions[sub] ? state.sessions[sub].refreshToken : ""),
        source: sourceLabel
      };
      if (refreshTok) setRefreshToken(refreshTok);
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
    renderSessionSwitchers();
    renderSnippets();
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
    // Topbar popover list
    const popList = $("auth-session-list");
    if (list.length === 0) {
      popList.innerHTML = `<div class="empty-muted" style="padding:10px">No saved tokens yet. Call <code>POST /api/auth/login</code>.</div>`;
    } else {
      popList.innerHTML = list.map((s) => `
        <button class="pop-session-item${s.key === state.activeSessionKey ? " active" : ""}" type="button" data-sess-key="${escHtml(s.key)}">
          <span class="pop-session-info">
            <span class="pop-session-email">${escHtml(s.key)}</span>
            <span class="pop-session-roles">Role: ${escHtml(s.role)}</span>
          </span>
          <span class="tab-chip ${s.role === "ADMIN" ? "warn" : "ok"}">${escHtml(s.role)}</span>
        </button>
      `).join("");
      popList.querySelectorAll("button[data-sess-key]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const s = state.sessions[btn.getAttribute("data-sess-key")];
          if (s) {
            setJwtToken(s.token, `Switched (${s.role})`, s.refreshToken, true);
            $("toggle-auth").checked = true;
            showToast(`Switched auth to ${s.key} [${s.role}]`);
          }
          $("auth-popover").hidden = true;
        });
      });
    }

    // JWT Inspector session chips
    const bar = $("jwt-sessions-bar");
    if (list.length <= 1) {
      bar.hidden = true;
      return;
    }
    bar.hidden = false;
    bar.innerHTML = `<span class="tiny-muted" style="margin-right:4px">Switch session:</span>` + list.map((s) =>
      `<button class="session-chip${s.key === state.activeSessionKey ? " active" : ""}" type="button" data-sess-chip="${escHtml(s.key)}">${escHtml(s.key.split("@")[0])} · ${escHtml(s.role)}</button>`
    ).join("");
    bar.querySelectorAll("button[data-sess-chip]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const s = state.sessions[btn.getAttribute("data-sess-chip")];
        if (s) setJwtToken(s.token, `Switched (${s.role})`, s.refreshToken, true);
      });
    });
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

  function startJwtTimer() {
    if (state.expTimer) clearInterval(state.expTimer);
    state.expTimer = setInterval(updateJwtPill, 1000);
  }

  function findJwtInObject(obj) {
    if (!obj || typeof obj !== "object") return { access: null, refresh: null };
    const candidates = ["accessToken", "access_token", "jwt", "token", "idToken"];
    const refreshCandidates = ["refreshToken", "refresh_token"];
    let access = null;
    let refresh = null;
    const scan = (node, depth) => {
      if (!node || typeof node !== "object" || depth > 2) return;
      for (const k of candidates) {
        if (!access && typeof node[k] === "string" && node[k].split(".").length === 3) access = node[k];
      }
      for (const k of refreshCandidates) {
        if (!refresh && typeof node[k] === "string" && node[k].length >= 8) refresh = node[k];
      }
      if (node.data && typeof node.data === "object") scan(node.data, depth + 1);
    };
    scan(obj, 0);
    return { access, refresh };
  }

  async function loadBootstrap() {
    try {
      const infoRes = await fetch(`${CFG.basePath}/internal/info`);
      if (infoRes.ok) {
        state.info = await infoRes.json();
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

    await Promise.all([loadEndpoints(), loadScenarios(), refreshTraces()]);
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
      const stepsHtml = (sc.steps || []).map((st, idx) => {
        const key = `${sc.id}:${idx}`;
        const doneCls = state.completedLabSteps[key] ? " done" : "";
        return `
          <div class="lab-step-row${doneCls}">
            <button class="lab-step-load" type="button" data-sc-id="${escHtml(sc.id)}" data-sc-idx="${idx}" data-sc-run="0">
              <span class="lab-step-label">${state.completedLabSteps[key] ? "✓ " : ""}${escHtml(st.label)}</span>
              <span class="lab-step-expect">${escHtml(st.method)} ${escHtml(st.path)} · ${escHtml(st.expected || "")}</span>
            </button>
            <button class="lab-run-btn" type="button" data-sc-id="${escHtml(sc.id)}" data-sc-idx="${idx}" data-sc-run="1">Run</button>
          </div>`;
      }).join("");
      return `
        <div class="lab-card">
          <div class="lab-card-head">
            <span class="lab-title">${escHtml(sc.title)}</span>
            <span class="lab-diff ${diffCls}">${escHtml(sc.difficulty || sc.category)}</span>
          </div>
          <div class="lab-desc">${escHtml(sc.description || "")}</div>
          <div class="lab-steps">${stepsHtml}</div>
        </div>`;
    }).join("");

    container.querySelectorAll("[data-sc-id]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const scId = btn.getAttribute("data-sc-id");
        const idx = Number(btn.getAttribute("data-sc-idx"));
        const runNow = btn.getAttribute("data-sc-run") === "1";
        const sc = state.scenarios.find((x) => x.id === scId);
        if (!sc || !sc.steps[idx]) return;
        const step = sc.steps[idx];
        loadStepIntoComposer(step);
        if (runNow) {
          await sendRequest();
          state.completedLabSteps[`${scId}:${idx}`] = true;
          renderLabs();
        } else {
          showToast(`Loaded: ${step.label}`);
        }
      });
    });
  }

  function loadStepIntoComposer(step) {
    state.selectedId = null;
    $("req-method").value = step.method || "GET";
    $("req-path").value = step.path || "/";
    $("composer-summary").textContent = step.label || `${step.method} ${step.path}`;
    $("composer-tag").textContent = "Lab Step";
    $("composer-tag").hidden = false;
    $("toggle-auth").checked = step.useAuth !== false;
    $("req-body").value = step.body ? formatJsonSafe(step.body) : "";
    $("body-badge").textContent = step.body ? "JSON" : "EMPTY";
    state.paramValues = {};
    renderParamsEditor(null);
    switchComposerTab(step.body ? "body" : "params");
    renderSnippets();
  }

  function formatJsonSafe(raw) {
    try { return JSON.stringify(JSON.parse(raw), null, 2); } catch (_) { return raw; }
  }

  async function loadEndpoints() {
    let mvcEndpoints = [];
    try {
      const res = await fetch(`${CFG.basePath}/internal/endpoints`);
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

    if (!state.selectedId && enriched.length > 0) {
      const preferred = enriched.find((e) => e.path.includes("/auth/login")) || enriched[0];
      selectEndpoint(preferred);
    }
  }

  function mergeOpenApi(mvcEndpoints, spec) {
    const map = new Map();
    for (const ep of mvcEndpoints) map.set(ep.id, { ...ep });
    const schemas = (spec.components && spec.components.schemas) || {};

    function resolveExample(schema, depth = 0) {
      if (!schema || depth > 3) return null;
      if (schema.example !== undefined) return schema.example;
      if (schema.$ref) return resolveExample(schemas[schema.$ref.split("/").pop()], depth + 1);
      if (schema.type === "array" && schema.items) return [resolveExample(schema.items, depth + 1)];
      if (schema.type === "object" || schema.properties) {
        const obj = {};
        for (const [k, prop] of Object.entries(schema.properties || {})) obj[k] = resolveExample(prop, depth + 1);
        return obj;
      }
      if (schema.default !== undefined) return schema.default;
      if (schema.type === "integer" || schema.type === "number") return 1;
      if (schema.type === "boolean") return true;
      return "string";
    }

    for (const [path, pathItem] of Object.entries(spec.paths || {})) {
      if (path === CFG.basePath || path.startsWith(CFG.basePath + "/")) continue;
      for (const method of ["get", "post", "put", "patch", "delete"]) {
        const op = pathItem[method];
        if (!op) continue;
        const mUpper = method.toUpperCase();
        const id = `${mUpper} ${path}`;
        const existing = map.get(id);
        const tag = (op.tags && op.tags[0]) || (existing ? existing.tag : "API");
        const summary = op.summary || op.description || (existing ? existing.summary : id);
        const requiresAuth = (Array.isArray(op.security) && op.security.length > 0)
          || (Array.isArray(spec.security) && spec.security.length > 0 && op.security === undefined)
          || (existing ? existing.requiresAuth : false);

        let sampleBody = existing ? existing.sampleRequestBody : null;
        const jsonSchema = op.requestBody?.content?.["application/json"]?.schema;
        const jsonExample = op.requestBody?.content?.["application/json"]?.example;
        if (jsonExample !== undefined) {
          sampleBody = JSON.stringify(jsonExample, null, 2);
        } else if (jsonSchema) {
          const ex = resolveExample(jsonSchema);
          if (ex !== null && typeof ex === "object" && Object.keys(ex).length > 0) {
            sampleBody = JSON.stringify(ex, null, 2);
          }
        }

        map.set(id, {
          id, tag, method: mUpper, path, summary,
          handlerClass: existing ? existing.handlerClass : "",
          handlerMethod: existing ? existing.handlerMethod : (op.operationId || ""),
          requiresAuth,
          pathParams: existing ? existing.pathParams : [],
          queryParams: existing ? existing.queryParams : [],
          sampleRequestBody: sampleBody
        });
      }
    }
    return Array.from(map.values()).sort((a, b) =>
      a.tag.localeCompare(b.tag) || a.path.localeCompare(b.path) || a.method.localeCompare(b.method)
    );
  }

  function renderEndpointTree() {
    const query = ($("endpoint-filter").value || "").trim().toLowerCase();
    const container = $("endpoint-tree");
    const groups = new Map();

    for (const ep of state.endpoints) {
      const hay = `${ep.method} ${ep.path} ${ep.tag} ${ep.summary}`.toLowerCase();
      if (query && !hay.includes(query)) continue;
      if (!groups.has(ep.tag)) groups.set(ep.tag, []);
      groups.get(ep.tag).push(ep);
    }

    if (groups.size === 0) {
      container.innerHTML = `<div class="empty-muted">No matching routes.</div>`;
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
          ? `<span class="lock-ico" title="Bearer JWT required"><svg viewBox="0 0 16 16" width="11" height="11" fill="currentColor"><path d="M5 7V5a3 3 0 1 1 6 0v2h1a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1h1Zm1.5 0h3V5a1.5 1.5 0 0 0-3 0v2Z"/></svg></span>`
          : "";
        const n1Dot = hasN1 ? `<span class="n1-dot" title="N+1 detected on last run"></span>` : "";
        html += `
          <button class="ep-item${selected}" type="button" data-ep-id="${escHtml(ep.id)}">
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
    container.innerHTML = html;

    container.querySelectorAll(".ep-item").forEach((btn) => {
      btn.addEventListener("click", () => {
        const ep = state.endpoints.find((item) => item.id === btn.getAttribute("data-ep-id"));
        if (ep) selectEndpoint(ep);
      });
    });
  }

  function selectEndpoint(ep) {
    state.selectedId = ep.id;
    $("req-method").value = ep.method;
    $("req-path").value = ep.path;
    $("composer-summary").textContent = ep.summary || ep.id;
    $("composer-tag").textContent = ep.tag;
    $("composer-tag").hidden = false;
    $("toggle-auth").checked = !!ep.requiresAuth || !!state.jwtToken;

    const bodyText = ep.sampleRequestBody || "";
    $("req-body").value = bodyText;
    $("body-badge").textContent = bodyText ? "JSON" : "EMPTY";

    state.paramValues = {};
    for (const p of ep.pathParams || []) state.paramValues[`path:${p.name}`] = p.sampleValue || "1";
    for (const p of ep.queryParams || []) state.paramValues[`query:${p.name}`] = p.defaultValue || "";
    renderParamsEditor(ep);
    renderHeadersEditor();
    renderEndpointTree();

    const shouldShowParams = !bodyText && ((ep.pathParams && ep.pathParams.length) || (ep.queryParams && ep.queryParams.length));
    switchComposerTab(shouldShowParams ? "params" : "body");
    renderSnippets();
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
      html += `<div class="kv-row"><input type="text" value="${escHtml(p.name)}" readonly /><input type="text" data-param-key="${escHtml(k)}" value="${escHtml(state.paramValues[k] || "")}" placeholder="${escHtml(p.type)}" /><span class="kv-tag">PATH</span></div>`;
    }
    for (const p of queryParams) {
      const k = `query:${p.name}`;
      html += `<div class="kv-row"><input type="text" value="${escHtml(p.name)}" readonly /><input type="text" data-param-key="${escHtml(k)}" value="${escHtml(state.paramValues[k] || "")}" placeholder="${escHtml(p.sampleValue || p.type)}" /><span class="kv-tag">QUERY</span></div>`;
    }
    $("params-editor").innerHTML = html;
    $("params-editor").querySelectorAll("input[data-param-key]").forEach((inp) => {
      inp.addEventListener("input", () => {
        state.paramValues[inp.getAttribute("data-param-key")] = inp.value;
        renderSnippets();
      });
    });
  }

  function renderHeadersEditor() {
    $("headers-count").textContent = String(state.customHeaders.length);
    $("headers-editor").innerHTML = state.customHeaders.map((h, idx) => `
      <div class="kv-row">
        <input type="text" data-h-idx="${idx}" data-h-field="key" value="${escHtml(h.key)}" placeholder="Header name" />
        <input type="text" data-h-idx="${idx}" data-h-field="value" value="${escHtml(h.value)}" placeholder="Header value" />
        <button class="tiny-btn danger" type="button" data-h-del="${idx}">×</button>
      </div>`).join("");
    $("headers-editor").querySelectorAll("input[data-h-idx]").forEach((inp) => {
      inp.addEventListener("input", () => {
        state.customHeaders[Number(inp.dataset.hIdx)][inp.dataset.hField] = inp.value;
        renderSnippets();
      });
    });
    $("headers-editor").querySelectorAll("button[data-h-del]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.customHeaders.splice(Number(btn.dataset.hDel), 1);
        renderHeadersEditor();
        renderSnippets();
      });
    });
  }

  function renderVarsEditor() {
    $("vars-count").textContent = String(state.variables.length);
    $("vars-editor").innerHTML = state.variables.map((v, idx) => `
      <div class="kv-row">
        <input type="text" data-v-idx="${idx}" data-v-field="key" value="${escHtml(v.key)}" placeholder="varName" />
        <input type="text" data-v-idx="${idx}" data-v-field="value" value="${escHtml(v.value)}" placeholder="value" />
        <button class="tiny-btn danger" type="button" data-v-del="${idx}">×</button>
      </div>`).join("");
    $("vars-editor").querySelectorAll("input[data-v-idx]").forEach((inp) => {
      inp.addEventListener("input", () => {
        state.variables[Number(inp.dataset.vIdx)][inp.dataset.vField] = inp.value;
        try { localStorage.setItem(STORAGE_VARS, JSON.stringify(state.variables)); } catch (_) {}
        renderSnippets();
      });
    });
    $("vars-editor").querySelectorAll("button[data-v-del]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.variables.splice(Number(btn.dataset.vDel), 1);
        try { localStorage.setItem(STORAGE_VARS, JSON.stringify(state.variables)); } catch (_) {}
        renderVarsEditor();
        renderSnippets();
      });
    });
  }

  function buildEffectivePath() {
    let path = applyVars(($("req-path").value || "/").trim());
    if (!path.startsWith("/")) path = "/" + path;
    for (const [k, v] of Object.entries(state.paramValues)) {
      if (k.startsWith("path:")) {
        path = path.replace(`{${k.slice(5)}}`, encodeURIComponent(applyVars(v) || "1"));
      }
    }
    const q = new URLSearchParams();
    for (const [k, v] of Object.entries(state.paramValues)) {
      if (k.startsWith("query:") && v !== "") q.set(k.slice(6), applyVars(v));
    }
    const qs = q.toString();
    if (qs) path += (path.includes("?") ? "&" : "?") + qs;
    return path;
  }

  function buildRequestHeaders(traceId) {
    const headers = {};
    for (const h of state.customHeaders) {
      if (h.key && h.key.trim()) headers[h.key.trim()] = applyVars(h.value);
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
      const sCls = h.status >= 400 ? "s4xx" : "s2xx";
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
    el.querySelectorAll("button[data-hist-i]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const h = state.history[Number(btn.dataset.histI)];
        if (!h) return;
        $("req-method").value = h.method;
        $("req-path").value = h.path;
        $("req-body").value = h.body || "";
        $("toggle-auth").checked = !!h.useAuth;
        $("composer-summary").textContent = `History replay · ${h.method} ${h.path}`;
        $("composer-tag").textContent = "History";
        $("composer-tag").hidden = false;
        renderSnippets();
      });
    });
  }

  async function sendRequest() {
    const method = $("req-method").value;
    const path = buildEffectivePath();
    const traceId = `st-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`;
    const headers = buildRequestHeaders(traceId);
    const hasBody = ["POST", "PUT", "PATCH", "DELETE"].includes(method);
    const rawBody = applyVars($("req-body").value.trim());

    const fetchOpts = { method, headers };
    if (hasBody && rawBody) {
      fetchOpts.body = rawBody;
      if (!Object.keys(headers).some((k) => k.toLowerCase() === "content-type")) {
        fetchOpts.headers["Content-Type"] = "application/json";
      }
    } else if (!hasBody) {
      for (const k of Object.keys(headers)) {
        if (k.toLowerCase() === "content-type") delete headers[k];
      }
    }

    const btn = $("btn-send");
    btn.disabled = true;
    const started = performance.now();

    try {
      const res = await fetch(path, fetchOpts);
      const elapsed = (performance.now() - started).toFixed(1);
      const text = await res.text();
      state.lastResponseText = text;
      state.lastResponseStatus = res.status;
      state.lastResponseLatency = Number(elapsed);
      state.lastHeaders = Array.from(res.headers.entries());

      renderResponse(res.status, res.statusText, elapsed, text, state.lastHeaders);

      let parsedJson = null;
      try { parsedJson = text ? JSON.parse(text) : null; } catch (_) {}

      if (res.ok && parsedJson) {
        const found = findJwtInObject(parsedJson);
        if (found.access) {
          setJwtToken(found.access, `${method} ${path}`, found.refresh);
        } else if (found.refresh) {
          setRefreshToken(found.refresh);
        }
      }

      const headerTraceId = res.headers.get("X-Api-Studio-Trace-Id") || traceId;
      const trace = await loadTraceDetail(headerTraceId);
      renderAssertions(res.status, Number(elapsed), trace);

      recordHistory({
        method,
        path,
        body: hasBody ? rawBody : "",
        useAuth: $("toggle-auth").checked,
        status: res.status,
        latencyMs: elapsed,
        sqlCount: trace ? trace.sqlCount : 0,
        time: new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" })
      });

      await refreshTraces();
    } catch (err) {
      const elapsed = (performance.now() - started).toFixed(1);
      $("res-status-badge").textContent = "ERROR";
      $("res-status-badge").className = "http-badge s5xx";
      $("res-latency").textContent = elapsed;
      $("res-size").textContent = "0 B";
      $("res-body").innerHTML = `<span class="tok-comment">// Network error: ${escHtml(err.message)}</span>`;
      showToast(`Request failed: ${err.message}`, "warn");
    } finally {
      btn.disabled = false;
      renderSnippets();
    }
  }

  function renderAssertions(status, latencyMs, trace) {
    const checks = [
      { label: "2xx OK", pass: status >= 200 && status < 300 },
      { label: "< 200ms", pass: latencyMs < 200 }
    ];
    if (trace) {
      checks.push({ label: "No N+1", pass: !trace.nPlusOneDetected });
      checks.push({ label: "SQL ≤ 3", pass: trace.sqlCount <= 3 });
    }
    $("assert-strip").innerHTML = checks.map((c) =>
      `<span class="assert-pill ${c.pass ? "pass" : "fail"}">${c.pass ? "✓" : "✗"} ${escHtml(c.label)}</span>`
    ).join("");
  }

  function renderResponse(status, statusText, elapsedMs, bodyText, headers) {
    const cls = status >= 500 ? "s5xx" : status >= 400 ? "s4xx" : status >= 300 ? "s3xx" : "s2xx";
    $("res-status-badge").textContent = `${status} ${statusText || ""}`.trim();
    $("res-status-badge").className = `http-badge ${cls}`;
    $("res-latency").textContent = elapsedMs;
    const bytes = new Blob([bodyText]).size;
    $("res-size").textContent = bytes >= 1024 ? `${(bytes / 1024).toFixed(1)} KB` : `${bytes} B`;

    const chip = $("tab-res-status");
    chip.hidden = false;
    chip.textContent = String(status);
    chip.className = "tab-chip " + (status < 300 ? "ok" : status < 400 ? "" : status < 500 ? "warn" : "err");

    if (!bodyText) {
      $("res-body").innerHTML = `<span class="tok-comment">// (Empty response body — ${status})</span>`;
    } else {
      try {
        $("res-body").innerHTML = highlightJson(JSON.parse(bodyText));
      } catch (_) {
        $("res-body").textContent = bodyText;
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
        renderEndpointTree();
      }
      renderSqlProfiler(trace);
      return trace;
    } catch (_) {
      return null;
    }
  }

  function renderSqlProfiler(trace) {
    const sqlPill = $("btn-sql-pill");
    const sqlChip = $("tab-sql-chip");

    if (!trace) {
      sqlPill.className = "sql-summary-pill idle";
      sqlPill.textContent = "No SQL trace yet";
      sqlChip.hidden = true;
      $("sql-waterfall").innerHTML = "";
      return;
    }

    sqlChip.hidden = false;
    sqlChip.textContent = `${trace.sqlCount} SQL`;
    sqlChip.className = "tab-chip " + (trace.nPlusOneDetected ? "err" : (trace.slowQueryCount > 0 ? "warn" : "ok"));

    if (trace.nPlusOneDetected) {
      sqlPill.className = "sql-summary-pill n1";
      sqlPill.textContent = `⚠ ${trace.sqlCount} SQL · N+1 DETECTED`;
    } else if (trace.slowQueryCount > 0) {
      sqlPill.className = "sql-summary-pill n1";
      sqlPill.textContent = `⚠ ${trace.sqlCount} SQL · SLOW (${trace.totalSqlMs.toFixed(1)} ms)`;
    } else if (trace.sqlCount > 0) {
      sqlPill.className = "sql-summary-pill ok";
      sqlPill.textContent = `✓ ${trace.sqlCount} SQL · ${trace.totalSqlMs.toFixed(2)} ms`;
    } else {
      sqlPill.className = "sql-summary-pill ok";
      sqlPill.textContent = `✓ 0 SQL`;
    }

    $("kpi-sql-count").textContent = String(trace.sqlCount);
    $("kpi-sql-time").textContent = `${trace.totalSqlMs.toFixed(2)} ms`;
    $("kpi-n1-count").textContent = String((trace.nPlusOneFindings || []).length);
    $("kpi-slow-count").textContent = String(trace.slowQueryCount || 0);
    $("kpi-n1-card").className = "kpi-card" + (trace.nPlusOneDetected ? " alert" : " ok");

    const banner = $("sql-banner");
    if (trace.nPlusOneDetected && trace.nPlusOneFindings.length > 0) {
      const items = trace.nPlusOneFindings.map((f) =>
        `<div style="margin-top:4px">
           <strong>${escHtml(f.executionCount)}×</strong> repeated query on <code>${escHtml(f.tableName)}</code>
           (${escHtml(f.totalDurationMs.toFixed(2))} ms) — ${escHtml(f.suggestion)}
         </div>`
      ).join("");
      banner.className = "sql-banner n1";
      banner.innerHTML = `<div class="sql-banner-title">⚠ N+1 Query Pattern Detected</div>${items}`;
    } else if (trace.slowQueryCount > 0) {
      banner.className = "sql-banner n1";
      banner.innerHTML = `<div class="sql-banner-title">⚠ Slow SQL Query Detected</div>${escHtml(trace.slowQueryCount)} query(ies) exceeded the ${escHtml(CFG.slowQueryMs)} ms threshold. Click a row below to inspect bound parameters.`;
    } else if (trace.sqlCount > 0) {
      banner.className = "sql-banner ok";
      banner.innerHTML = `<div class="sql-banner-title">✓ Optimal Query Profile</div>Zero N+1 or slow queries across ${escHtml(trace.sqlCount)} SQL statement(s) in ${escHtml(trace.totalSqlMs.toFixed(2))} ms. Click any row to expand full SQL &amp; bound parameters.`;
    } else {
      banner.className = "sql-banner neutral";
      banner.textContent = "No JDBC SQL queries executed for this request.";
    }

    const queries = (trace.sqlQueries || []).filter((q) => {
      if (state.sqlFilter === "SELECT") return q.operation === "SELECT";
      if (state.sqlFilter === "WRITE") return ["INSERT", "UPDATE", "DELETE"].includes(q.operation);
      if (state.sqlFilter === "N1") return q.nPlusOneSuspect;
      if (state.sqlFilter === "SLOW") return q.slow;
      return true;
    });

    if (queries.length === 0) {
      $("sql-waterfall").innerHTML = `<div class="empty-muted">No SQL queries match filter <strong>${escHtml(state.sqlFilter)}</strong>.</div>`;
      return;
    }

    const maxMs = Math.max(...(trace.sqlQueries || []).map((q) => q.durationMs), 0.1);
    $("sql-waterfall").innerHTML = queries.map((q) => {
      const pct = Math.max(8, Math.round((q.durationMs / maxMs) * 100));
      const shownSql = (state.inlineParams && q.renderedSql) ? q.renderedSql : q.sql;
      const flags = [];
      if (q.nPlusOneSuspect) flags.push(`<span class="flag-badge flag-n1">N+1</span>`);
      if (q.slow) flags.push(`<span class="flag-badge flag-slow">SLOW</span>`);
      if (q.batchSize > 0) flags.push(`<span class="flag-badge flag-batch">BATCH ${escHtml(q.batchSize)}</span>`);
      const expanded = state.expandedSqlIdx === q.index;
      const paramCount = (q.parameters || []).length;
      const paramsHtml = paramCount > 0
        ? `<div class="param-pills">${q.parameters.map((p, i) => `<span class="param-pill"><strong>$${i + 1}</strong>=${escHtml(p)}</span>`).join("")}</div>`
        : `<span class="tiny-muted">No bound parameters.</span>`;
      const detailHtml = expanded ? `
        <div class="sql-detail-drawer">
          <div class="sql-detail-head">
            <span>Full SQL (${state.inlineParams ? "Inlined Params" : "Parameterized"})</span>
            <button class="tiny-btn" type="button" data-copy-sql="${escHtml(q.index)}">Copy SQL</button>
          </div>
          <pre class="sql-full-code">${highlightSql(shownSql)}</pre>
          <div class="sql-detail-head"><span>Bound Parameters (${paramCount})</span></div>
          ${paramsHtml}
          <div class="sql-detail-head"><span>Normalized Pattern</span></div>
          <pre class="sql-full-code" style="color:var(--ink-soft)">${escHtml(q.normalizedSql)}</pre>
        </div>` : "";
      const wrapCls = q.nPlusOneSuspect ? " suspect" : "";
      const fillCls = q.nPlusOneSuspect ? " suspect" : (q.slow ? " slow" : "");
      return `
        <div class="sql-item-wrap${wrapCls}">
          <button class="sql-row" type="button" data-sql-toggle="${escHtml(q.index)}">
            <span class="sql-idx">#${escHtml(q.index)}</span>
            <span class="op-pill op-${escHtml(q.operation)}">${escHtml(q.operation)}</span>
            <div class="sql-text-col">
              <div class="sql-code">${highlightSql(shownSql)}</div>
              <div class="sql-meta-line">
                <span>table: <strong>${escHtml(q.tableName)}</strong></span>
                ${paramCount > 0 ? `<span>· ${paramCount} param(s)</span>` : ""}
                ${flags.join(" ")}
                <span style="margin-left:auto">${expanded ? "▾ hide" : "▸ inspect"}</span>
              </div>
            </div>
            <div class="bar-track"><div class="bar-fill${fillCls}" style="width:${pct}%"></div></div>
            <span class="sql-ms">${escHtml(q.durationMs.toFixed(2))} ms</span>
          </button>
          ${detailHtml}
        </div>`;
    }).join("");

    $("sql-waterfall").querySelectorAll("button[data-sql-toggle]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const idx = Number(btn.dataset.sqlToggle);
        state.expandedSqlIdx = state.expandedSqlIdx === idx ? null : idx;
        renderSqlProfiler(trace);
      });
    });
    $("sql-waterfall").querySelectorAll("button[data-copy-sql]").forEach((btn) => {
      btn.addEventListener("click", (e) => {
        e.stopPropagation();
        const q = (trace.sqlQueries || []).find((x) => x.index === Number(btn.dataset.copySql));
        if (q) copyText((state.inlineParams && q.renderedSql) ? q.renderedSql : q.sql, "SQL query");
      });
    });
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
        const sCls = t.status >= 400 ? "s4xx" : "s2xx";
        const health = t.nPlusOneDetected
          ? `<span class="flag-badge flag-n1">N+1 (${t.nPlusOneFindings.map((f) => f.executionCount + "×").join(",")})</span>`
          : (t.slowQueryCount > 0
            ? `<span class="flag-badge flag-slow">SLOW (${t.slowQueryCount})</span>`
            : `<span class="http-badge s2xx" style="padding:1px 6px;font-size:10px">OK</span>`);
        return `
          <tr>
            <td><span class="method-badge m-${escHtml(t.method)}">${escHtml(t.method)}</span></td>
            <td style="font-family:ui-monospace,monospace;font-size:11.5px">${escHtml(t.path)}${t.queryString ? "?" + escHtml(t.queryString) : ""}</td>
            <td><span class="http-badge ${sCls}" style="padding:1px 6px;font-size:10.5px">${escHtml(t.status)}</span></td>
            <td style="font-family:ui-monospace,monospace">${escHtml(t.durationMs.toFixed(1))} ms</td>
            <td style="font-family:ui-monospace,monospace">${escHtml(t.sqlCount)} (${escHtml(t.totalSqlMs.toFixed(2))} ms)</td>
            <td>${health}</td>
            <td class="inline-btns">
              <button class="tiny-btn" type="button" data-inspect-trace="${escHtml(t.traceId)}">SQL</button>
              <button class="tiny-btn" type="button" data-base-trace="${escHtml(t.traceId)}">Base</button>
              <button class="tiny-btn" type="button" data-cand-trace="${escHtml(t.traceId)}">Vs</button>
            </td>
          </tr>`;
      }).join("");

      tbody.querySelectorAll("button[data-inspect-trace]").forEach((btn) => {
        btn.addEventListener("click", async () => {
          await loadTraceDetail(btn.dataset.inspectTrace);
          switchInspectorTab("sql");
        });
      });
      tbody.querySelectorAll("button[data-base-trace]").forEach((btn) => {
        btn.addEventListener("click", () => {
          state.compareBaselineId = btn.dataset.baseTrace;
          populateCompareSelectors(state.recentTraces);
          showToast("Baseline trace set");
        });
      });
      tbody.querySelectorAll("button[data-cand-trace]").forEach((btn) => {
        btn.addEventListener("click", async () => {
          state.compareCandidateId = btn.dataset.candTrace;
          populateCompareSelectors(state.recentTraces);
          switchInspectorTab("compare");
          await runCompare();
        });
      });
    } catch (_) {}
  }

  function populateCompareSelectors(list) {
    const baseSel = $("compare-baseline");
    const candSel = $("compare-candidate");
    if (list.length === 0) {
      baseSel.innerHTML = `<option value="">(no traces)</option>`;
      candSel.innerHTML = `<option value="">(no traces)</option>`;
      return;
    }
    const opts = list.map((t) =>
      `<option value="${escHtml(t.traceId)}">${escHtml(t.method)} ${escHtml(t.path)} — ${t.sqlCount} SQL${t.nPlusOneDetected ? " (N+1)" : ""} · ${t.totalSqlMs.toFixed(2)}ms</option>`
    ).join("");
    baseSel.innerHTML = opts;
    candSel.innerHTML = opts;

    if (!state.compareBaselineId) {
      const n1 = list.find((t) => t.nPlusOneDetected);
      state.compareBaselineId = n1 ? n1.traceId : list[list.length - 1].traceId;
    }
    if (!state.compareCandidateId) {
      const opt = list.find((t) => !t.nPlusOneDetected && t.sqlCount > 0 && t.traceId !== state.compareBaselineId);
      state.compareCandidateId = opt ? opt.traceId : list[0].traceId;
    }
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
      if (!res.ok) return;
      const d = await res.json();
      const improved = d.sqlCountDelta <= 0;
      const pctLabel = d.sqlCountReductionPct > 0
        ? `-${d.sqlCountReductionPct.toFixed(1)}% SQL queries`
        : `${d.sqlCountDelta > 0 ? "+" : ""}${d.sqlCountDelta} SQL queries`;
      $("tab-compare-chip").hidden = false;
      $("tab-compare-chip").textContent = d.sqlCountReductionPct > 0 ? `-${Math.round(d.sqlCountReductionPct)}%` : `${d.sqlCountDelta}`;
      $("tab-compare-chip").className = "tab-chip " + (improved ? "ok" : "err");

      $("compare-result").innerHTML = `
        <div class="compare-hero${improved ? "" : " worse"}">
          <div>
            <div class="kpi-label">Benchmark Delta</div>
            <div class="compare-big">${escHtml(pctLabel)} (${escHtml(d.baseline.sqlCount)} → ${escHtml(d.candidate.sqlCount)})</div>
          </div>
          <div class="inline-btns">
            ${d.nPlusOneResolved ? `<span class="assert-pill pass">✓ N+1 RESOLVED</span>` : ""}
            <span class="http-badge ${d.sqlTimeDeltaMs <= 0 ? "s2xx" : "s4xx"}">SQL Time: ${d.sqlTimeDeltaMs > 0 ? "+" : ""}${escHtml(d.sqlTimeDeltaMs.toFixed(2))} ms</span>
            <span class="http-badge ${d.durationDeltaMs <= 0 ? "s2xx" : "s4xx"}">HTTP: ${d.durationDeltaMs > 0 ? "+" : ""}${escHtml(d.durationDeltaMs.toFixed(1))} ms</span>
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
        <div class="compare-stat-row"><span>Total SQL Time</span><strong>${escHtml(t.totalSqlMs.toFixed(2))} ms</strong></div>
        <div class="compare-stat-row"><span>HTTP Latency</span><strong>${escHtml(t.durationMs.toFixed(1))} ms</strong></div>
        <div class="compare-stat-row"><span>N+1 Detected</span><strong>${t.nPlusOneDetected ? "⚠ YES" : "✓ NO"}</strong></div>
      </div>`;
  }

  function renderSnippets() {
    const method = $("req-method").value;
    const url = window.location.origin + buildEffectivePath();
    const hasBody = ["POST", "PUT", "PATCH", "DELETE"].includes(method);
    const body = applyVars($("req-body").value.trim());
    const headers = buildRequestHeaders("studio-cli");
    if (!hasBody) {
      for (const k of Object.keys(headers)) {
        if (k.toLowerCase() === "content-type") delete headers[k];
      }
    }

    let code = "";
    if (state.snippetLang === "curl") {
      const lines = [`curl -i -X ${method} "${url}"`];
      for (const [k, v] of Object.entries(headers)) lines.push(`  -H "${k}: ${v}"`);
      if (hasBody && body) lines.push(`  -d '${body.replace(/\n\s*/g, " ").replace(/'/g, "'\\''")}'`);
      code = lines.join(" \\\n");
    } else if (state.snippetLang === "httpie") {
      const lines = [`http ${method} "${url}"`];
      for (const [k, v] of Object.entries(headers)) lines.push(`  "${k}:${v}"`);
      code = (hasBody && body)
        ? `echo '${body.replace(/'/g, "'\\''")}' | ` + lines.join(" \\\n")
        : lines.join(" \\\n");
    } else if (state.snippetLang === "fetch") {
      const opts = { method, headers };
      if (hasBody && body) opts.body = "JSON.stringify(" + body + ")";
      let serialized = JSON.stringify(opts, null, 2);
      if (hasBody && body) {
        serialized = serialized.replace(/"JSON\.stringify\(([\s\S]*?)\)"/, (_, inner) =>
          `JSON.stringify(${inner.replace(/\\n/g, "\n").replace(/\\"/g, '"')})`
        );
      }
      code = `const response = await fetch("${url}", ${serialized});\nconst data = await response.json();\nconsole.log("SQL:", response.headers.get("X-Api-Studio-Sql-Count"), data);`;
    } else {
      const cfg = { method: method.toLowerCase(), url, headers };
      if (hasBody && body) {
        try { cfg.data = JSON.parse(body); } catch (_) { cfg.data = body; }
      }
      code = `import axios from "axios";\n\nconst { data, headers } = await axios(${JSON.stringify(cfg, null, 2)});\nconsole.log("SQL:", headers["x-api-studio-sql-count"], data);`;
    }
    $("snippet-code").textContent = code;
  }

  function switchSidebarTab(name) {
    document.querySelectorAll(".stab").forEach((b) => b.classList.toggle("active", b.dataset.stab === name));
    $("stab-routes").hidden = name !== "routes";
    $("stab-labs").hidden = name !== "labs";
    $("stab-history").hidden = name !== "history";
  }

  function switchComposerTab(name) {
    document.querySelectorAll(".subtab").forEach((b) => b.classList.toggle("active", b.dataset.ctab === name));
    $("ctab-body").hidden = name !== "body";
    $("ctab-params").hidden = name !== "params";
    $("ctab-headers").hidden = name !== "headers";
    $("ctab-vars").hidden = name !== "vars";
  }

  function switchInspectorTab(name) {
    document.querySelectorAll(".itab").forEach((b) => b.classList.toggle("active", b.dataset.itab === name));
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
    $("cmd-backdrop").hidden = false;
    $("cmd-input").value = "";
    state.cmdIndex = 0;
    renderCmdList();
    $("cmd-input").focus();
  }

  function closeCmdPalette() { $("cmd-backdrop").hidden = true; }

  function renderCmdList() {
    const q = ($("cmd-input").value || "").trim().toLowerCase();
    const actions = [
      { kind: "action", label: "Open Guided Practice Labs", sub: "Sidebar", run: () => switchSidebarTab("labs") },
      { kind: "action", label: "Open SQL & N+1 Profiler", sub: "Inspector", run: () => switchInspectorTab("sql") },
      { kind: "action", label: "Compare Traces (Before vs After)", sub: "Inspector", run: () => switchInspectorTab("compare") },
      { kind: "action", label: "Open JWT Inspector", sub: "Inspector", run: () => switchInspectorTab("jwt") },
      { kind: "action", label: "Toggle Dark / Light Theme", sub: "View", run: () => toggleTheme() },
      { kind: "action", label: "Clear Active JWT Token", sub: "Auth", run: () => setJwtToken("", "Cleared", null, true) }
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
      return `<button class="cmd-item${i === state.cmdIndex ? " active" : ""}" type="button" data-cmd-i="${i}">${badge}<span class="ep-path">${escHtml(it.label)}</span><span class="cmd-item-sub">${escHtml(it.sub)}</span></button>`;
    }).join("") || `<div class="empty-muted">No commands found.</div>`;

    $("cmd-list").querySelectorAll(".cmd-item").forEach((btn) => {
      btn.addEventListener("click", () => {
        const item = state.cmdItems[Number(btn.dataset.cmdI)];
        closeCmdPalette();
        if (item) item.run();
      });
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
    $("btn-sql-pill").addEventListener("click", () => switchInspectorTab("sql"));
    $("btn-cmd-palette").addEventListener("click", openCmdPalette);
    $("btn-reload-endpoints").addEventListener("click", () => { loadEndpoints(); loadScenarios(); });
    $("endpoint-filter").addEventListener("input", renderEndpointTree);

    // Multi-role auth popover
    $("btn-jwt-pill").addEventListener("click", (e) => {
      e.stopPropagation();
      if (Object.keys(state.sessions).length === 0) {
        switchInspectorTab("jwt");
        return;
      }
      $("auth-popover").hidden = !$("auth-popover").hidden;
    });
    $("btn-pop-inspect").addEventListener("click", () => {
      $("auth-popover").hidden = true;
      switchInspectorTab("jwt");
    });
    $("btn-pop-clear").addEventListener("click", () => {
      $("auth-popover").hidden = true;
      setJwtToken("", "Cleared", null, true);
      showToast("Active session cleared");
    });
    document.addEventListener("click", (e) => {
      if (!e.target.closest(".auth-switcher-wrap")) $("auth-popover").hidden = true;
    });

    $("btn-send").addEventListener("click", sendRequest);
    $("req-method").addEventListener("change", renderSnippets);
    $("req-path").addEventListener("input", renderSnippets);
    $("req-body").addEventListener("input", renderSnippets);
    $("toggle-auth").addEventListener("change", renderSnippets);

    $("btn-format-body").addEventListener("click", () => {
      try {
        $("req-body").value = JSON.stringify(JSON.parse($("req-body").value), null, 2);
        renderSnippets();
      } catch (_) { showToast("Invalid JSON body", "warn"); }
    });
    $("btn-reset-body").addEventListener("click", () => {
      const ep = state.endpoints.find((e) => e.id === state.selectedId);
      $("req-body").value = (ep && ep.sampleRequestBody) || "";
      renderSnippets();
    });
    $("btn-add-header").addEventListener("click", () => {
      state.customHeaders.push({ key: "", value: "" });
      renderHeadersEditor();
    });
    $("btn-add-var").addEventListener("click", () => {
      state.variables.push({ key: "", value: "" });
      renderVarsEditor();
    });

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
    $("btn-mark-candidate").addEventListener("click", async () => {
      if (!state.currentTrace) return;
      if (state.compareBaselineId && state.compareBaselineId !== state.currentTrace.traceId) {
        state.compareCandidateId = state.currentTrace.traceId;
      }
      switchInspectorTab("compare");
      populateCompareSelectors(state.recentTraces);
      await runCompare();
    });
    $("btn-run-compare").addEventListener("click", runCompare);
    $("btn-copy-trace-json").addEventListener("click", () => {
      if (state.currentTrace) copyText(JSON.stringify(state.currentTrace, null, 2), "Trace JSON");
    });

    $("btn-copy-response").addEventListener("click", () => copyText(state.lastResponseText, "response JSON"));
    $("btn-copy-snippet").addEventListener("click", () => copyText($("snippet-code").textContent, "snippet"));
    $("btn-copy-jwt").addEventListener("click", () => copyText(state.jwtToken, "JWT token"));
    $("btn-copy-refresh").addEventListener("click", () => copyText(state.refreshToken, "refresh token"));
    $("btn-clear-jwt").addEventListener("click", () => {
      state.sessions = {};
      setJwtToken("", "Cleared", null, true);
      setRefreshToken("");
      showToast("All JWT sessions cleared");
    });
    $("jwt-raw-input").addEventListener("input", (e) => setJwtToken(e.target.value, "Manual", null, true));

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
      state.compareBaselineId = null;
      state.compareCandidateId = null;
      renderEndpointTree();
      renderSqlProfiler(null);
      await refreshTraces();
      showToast("Traces cleared");
    });

    $("cmd-backdrop").addEventListener("click", (e) => {
      if (e.target === $("cmd-backdrop")) closeCmdPalette();
    });
    $("cmd-input").addEventListener("input", () => {
      state.cmdIndex = 0;
      renderCmdList();
    });
    $("cmd-input").addEventListener("keydown", (e) => {
      if (e.key === "ArrowDown") { e.preventDefault(); state.cmdIndex = Math.min(state.cmdIndex + 1, Math.max(0, state.cmdItems.length - 1)); renderCmdList(); }
      else if (e.key === "ArrowUp") { e.preventDefault(); state.cmdIndex = Math.max(0, state.cmdIndex - 1); renderCmdList(); }
      else if (e.key === "Enter") { e.preventDefault(); const it = state.cmdItems[state.cmdIndex]; closeCmdPalette(); if (it) it.run(); }
      else if (e.key === "Escape") closeCmdPalette();
    });

    document.addEventListener("keydown", (e) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        if ($("cmd-backdrop").hidden) openCmdPalette();
        else closeCmdPalette();
      } else if ((e.metaKey || e.ctrlKey) && e.key === "Enter") {
        e.preventDefault();
        sendRequest();
      } else if (e.key === "Escape") {
        if (!$("cmd-backdrop").hidden) closeCmdPalette();
        $("auth-popover").hidden = true;
      }
    });
  }

  function restoreState() {
    try {
      const savedSess = JSON.parse(localStorage.getItem(STORAGE_SESSIONS) || "{}");
      if (savedSess && typeof savedSess === "object") state.sessions = savedSess;
      const activeKey = localStorage.getItem(STORAGE_ACTIVE_SESSION);
      if (activeKey && state.sessions[activeKey]) {
        const s = state.sessions[activeKey];
        setJwtToken(s.token, "Restored", s.refreshToken, true);
      }
      const savedHist = JSON.parse(localStorage.getItem(STORAGE_HISTORY) || "[]");
      if (Array.isArray(savedHist)) state.history = savedHist;
      const savedVars = JSON.parse(localStorage.getItem(STORAGE_VARS) || "null");
      if (Array.isArray(savedVars) && savedVars.length > 0) state.variables = savedVars;
    } catch (_) {}
  }

  initTheme();
  bindEvents();
  restoreState();
  startJwtTimer();
  renderHeadersEditor();
  renderVarsEditor();
  renderHistory();
  renderSnippets();
  loadBootstrap();
})();
