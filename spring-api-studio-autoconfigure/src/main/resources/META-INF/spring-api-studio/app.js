(() => {
  "use strict";

  const CFG = window.__SPRING_API_STUDIO_CONFIG__ || {
    title: "Spring API Studio",
    basePath: "/api-studio",
    openApiPath: "/v3/api-docs",
    sqlProfilerEnabled: false,
    nPlusOneThreshold: 3,
    slowQueryMs: 100
  };

  const STORAGE_THEME = "spring_api_studio_theme";
  const STORAGE_JWT = "spring_api_studio_jwt";
  const STORAGE_REFRESH = "spring_api_studio_refresh";

  const state = {
    info: null,
    endpoints: [],
    selectedId: null,
    lastTraceByEndpoint: {},
    currentTrace: null,
    lastResponseText: "",
    lastResponseJson: null,
    lastHeaders: [],
    jwtToken: "",
    jwtSource: "Manual",
    jwtPayload: null,
    refreshToken: "",
    snippetLang: "curl",
    customHeaders: [
      { key: "Content-Type", value: "application/json" },
      { key: "Accept", value: "application/json" }
    ],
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
    try {
      saved = localStorage.getItem(STORAGE_THEME) || "dark";
    } catch (_) {}
    applyTheme(saved === "light" ? "light" : "dark");
  }

  function applyTheme(theme) {
    document.documentElement.setAttribute("data-theme", theme);
    const isLight = theme === "light";
    $("theme-icon-sun").hidden = isLight;
    $("theme-icon-moon").hidden = !isLight;
    try {
      localStorage.setItem(STORAGE_THEME, theme);
    } catch (_) {}
  }

  function toggleTheme() {
    const cur = document.documentElement.getAttribute("data-theme") || "dark";
    applyTheme(cur === "dark" ? "light" : "dark");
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
      const header = JSON.parse(decodeBase64Url(parts[0]));
      const payload = JSON.parse(decodeBase64Url(parts[1]));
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
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit"
      });
    } catch (_) {
      return String(epochSec);
    }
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
    const keywords = /\b(SELECT|DISTINCT|FROM|WHERE|LEFT|RIGHT|INNER|OUTER|JOIN|FETCH|ON|AND|OR|ORDER|BY|GROUP|HAVING|LIMIT|OFFSET|INSERT|INTO|VALUES|UPDATE|SET|DELETE|CREATE|ALTER|DROP|AS|IN|IS|NOT|NULL|ASC|DESC)\b/gi;
    return escHtml(sql).replace(keywords, (m) => `<span class="tok-kw">${m}</span>`);
  }

  function setJwtToken(rawToken, sourceLabel = "Manual", silent = false) {
    const clean = (rawToken || "").trim().replace(/^Bearer\s+/i, "");
    state.jwtToken = clean;
    state.jwtSource = sourceLabel;
    $("jwt-raw-input").value = clean;
    try {
      if (clean) localStorage.setItem(STORAGE_JWT, clean);
      else localStorage.removeItem(STORAGE_JWT);
    } catch (_) {}

    const parsed = parseJwt(clean);
    state.jwtPayload = parsed ? parsed.payload : null;

    if (!clean) {
      $("jwt-header-json").innerHTML = `<span class="tok-comment">// Waiting for JWT token...</span>`;
      $("jwt-payload-json").innerHTML = `<span class="tok-comment">// Call POST /api/auth/login to auto-capture a real JWT.</span>`;
      $("jwt-alg").textContent = "—";
      $("jwt-sub").textContent = "—";
      $("jwt-roles").textContent = "—";
      $("jwt-iat").textContent = "—";
      $("jwt-exp-countdown").textContent = "—";
      $("jwt-source-tag").textContent = "Manual";
      $("tab-jwt-chip").hidden = true;
      updateJwtPill();
      renderSnippets();
      return;
    }

    $("jwt-source-tag").textContent = sourceLabel;
    $("tab-jwt-chip").hidden = false;
    $("tab-jwt-chip").textContent = parsed ? "Active" : "Raw";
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
      $("jwt-header-json").innerHTML = `<span class="tok-comment">// Token is not a standard 3-part JWT.</span>`;
      $("jwt-payload-json").innerHTML = `<span class="tok-comment">// Attached verbatim as Bearer token.</span>`;
      $("jwt-alg").textContent = "OPAQUE";
      $("jwt-sub").textContent = "Opaque token";
      $("jwt-roles").textContent = "—";
      $("jwt-iat").textContent = "—";
    }

    updateJwtPill();
    renderSnippets();
    if (!silent && parsed) {
      showToast(`JWT auto-captured (${sourceLabel})`);
    }
  }

  function setRefreshToken(token) {
    state.refreshToken = (token || "").trim();
    $("refresh-token-input").value = state.refreshToken;
    try {
      if (state.refreshToken) localStorage.setItem(STORAGE_REFRESH, state.refreshToken);
      else localStorage.removeItem(STORAGE_REFRESH);
    } catch (_) {}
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
    const subject = payload.sub || payload.email || "JWT Active";
    if (payload.exp) {
      const remaining = payload.exp - Math.floor(Date.now() / 1000);
      $("jwt-exp-countdown").textContent = formatDuration(remaining);
      if (remaining <= 0) {
        pill.className = "jwt-pill expired";
        label.textContent = `${subject} · Expired`;
      } else {
        pill.className = "jwt-pill active";
        label.textContent = `${subject} · ${formatDuration(remaining)}`;
      }
    } else {
      $("jwt-exp-countdown").textContent = "No exp";
      pill.className = "jwt-pill active";
      label.textContent = subject;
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
        if (!access && typeof node[k] === "string" && node[k].split(".").length === 3) {
          access = node[k];
        }
      }
      for (const k of refreshCandidates) {
        if (!refresh && typeof node[k] === "string" && node[k].length >= 8) {
          refresh = node[k];
        }
      }
      if (node.data && typeof node.data === "object") {
        scan(node.data, depth + 1);
      }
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

    await loadEndpoints();
    await refreshTraces();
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
    } else if (state.selectedId) {
      const existing = enriched.find((e) => e.id === state.selectedId);
      if (existing) selectEndpoint(existing);
    }
  }

  function mergeOpenApi(mvcEndpoints, spec) {
    const map = new Map();
    for (const ep of mvcEndpoints) {
      map.set(ep.id, { ...ep });
    }
    const schemas = (spec.components && spec.components.schemas) || {};

    function resolveExample(schema, depth = 0) {
      if (!schema || depth > 3) return null;
      if (schema.example !== undefined) return schema.example;
      if (schema.$ref) {
        const name = schema.$ref.split("/").pop();
        return resolveExample(schemas[name], depth + 1);
      }
      if (schema.type === "array" && schema.items) {
        return [resolveExample(schema.items, depth + 1)];
      }
      if (schema.type === "object" || schema.properties) {
        const obj = {};
        for (const [k, prop] of Object.entries(schema.properties || {})) {
          obj[k] = resolveExample(prop, depth + 1);
        }
        return obj;
      }
      if (schema.default !== undefined) return schema.default;
      if (schema.type === "integer" || schema.type === "number") return 1;
      if (schema.type === "boolean") return true;
      return "string";
    }

    for (const [path, pathItem] of Object.entries(spec.paths || {})) {
      if (path === CFG.basePath || path.startsWith(CFG.basePath + "/")) {
        continue;
      }
      for (const method of ["get", "post", "put", "patch", "delete"]) {
        const op = pathItem[method];
        if (!op) continue;
        const mUpper = method.toUpperCase();
        const id = `${mUpper} ${path}`;
        const existing = map.get(id);
        const tag = (op.tags && op.tags[0]) || (existing ? existing.tag : "API");
        const summary = op.summary || op.description || (existing ? existing.summary : `${mUpper} ${path}`);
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

        const merged = {
          id,
          tag,
          method: mUpper,
          path,
          summary,
          handlerClass: existing ? existing.handlerClass : "",
          handlerMethod: existing ? existing.handlerMethod : (op.operationId || ""),
          requiresAuth,
          pathParams: existing ? existing.pathParams : [],
          queryParams: existing ? existing.queryParams : [],
          sampleRequestBody: sampleBody
        };
        map.set(id, merged);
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
        const id = btn.getAttribute("data-ep-id");
        const ep = state.endpoints.find((item) => item.id === id);
        if (ep) selectEndpoint(ep);
      });
    });
  }

  function selectEndpoint(ep) {
    state.selectedId = ep.id;
    $("req-method").value = ep.method;
    $("req-path").value = ep.path;
    $("composer-summary").textContent = ep.summary || `${ep.method} ${ep.path}`;
    $("composer-tag").textContent = ep.tag;
    $("composer-tag").hidden = false;
    $("toggle-auth").checked = !!ep.requiresAuth || !!state.jwtToken;

    const bodyText = ep.sampleRequestBody || "";
    $("req-body").value = bodyText;
    $("body-badge").textContent = bodyText ? "JSON" : "EMPTY";

    state.paramValues = {};
    for (const p of ep.pathParams || []) {
      state.paramValues[`path:${p.name}`] = p.sampleValue || "1";
    }
    for (const p of ep.queryParams || []) {
      state.paramValues[`query:${p.name}`] = p.defaultValue || "";
    }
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
      html += `
        <div class="kv-row">
          <input type="text" value="${escHtml(p.name)}" readonly />
          <input type="text" data-param-key="${escHtml(k)}" value="${escHtml(state.paramValues[k] || "")}" placeholder="${escHtml(p.type)}" />
          <span class="kv-tag">PATH</span>
        </div>`;
    }
    for (const p of queryParams) {
      const k = `query:${p.name}`;
      html += `
        <div class="kv-row">
          <input type="text" value="${escHtml(p.name)}" readonly />
          <input type="text" data-param-key="${escHtml(k)}" value="${escHtml(state.paramValues[k] || "")}" placeholder="${escHtml(p.sampleValue || p.type)}" />
          <span class="kv-tag">QUERY</span>
        </div>`;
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
    const html = state.customHeaders.map((h, idx) => `
      <div class="kv-row">
        <input type="text" data-h-idx="${idx}" data-h-field="key" value="${escHtml(h.key)}" placeholder="Header name" />
        <input type="text" data-h-idx="${idx}" data-h-field="value" value="${escHtml(h.value)}" placeholder="Header value" />
        <button class="tiny-btn danger" type="button" data-h-del="${idx}">×</button>
      </div>
    `).join("");
    $("headers-editor").innerHTML = html;

    $("headers-editor").querySelectorAll("input[data-h-idx]").forEach((inp) => {
      inp.addEventListener("input", () => {
        const i = Number(inp.getAttribute("data-h-idx"));
        const f = inp.getAttribute("data-h-field");
        state.customHeaders[i][f] = inp.value;
        renderSnippets();
      });
    });
    $("headers-editor").querySelectorAll("button[data-h-del]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.customHeaders.splice(Number(btn.getAttribute("data-h-del")), 1);
        renderHeadersEditor();
        renderSnippets();
      });
    });
  }

  function buildEffectivePath() {
    let path = ($("req-path").value || "/").trim();
    if (!path.startsWith("/")) path = "/" + path;

    for (const [k, v] of Object.entries(state.paramValues)) {
      if (k.startsWith("path:")) {
        const name = k.slice(5);
        path = path.replace(`{${name}}`, encodeURIComponent(v || "1"));
      }
    }

    const q = new URLSearchParams();
    for (const [k, v] of Object.entries(state.paramValues)) {
      if (k.startsWith("query:") && v !== "") {
        q.set(k.slice(6), v);
      }
    }
    const qs = q.toString();
    if (qs) {
      path += (path.includes("?") ? "&" : "?") + qs;
    }
    return path;
  }

  function buildRequestHeaders(traceId) {
    const headers = {};
    for (const h of state.customHeaders) {
      if (h.key && h.key.trim()) {
        headers[h.key.trim()] = h.value;
      }
    }
    if ($("toggle-auth").checked && state.jwtToken) {
      headers["Authorization"] = `Bearer ${state.jwtToken}`;
    }
    if (traceId) {
      headers["X-Api-Studio-Trace"] = traceId;
    }
    return headers;
  }

  async function sendRequest() {
    const method = $("req-method").value;
    const path = buildEffectivePath();
    const traceId = `st-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`;
    const headers = buildRequestHeaders(traceId);
    const hasBody = ["POST", "PUT", "PATCH", "DELETE"].includes(method);
    const rawBody = $("req-body").value.trim();

    const fetchOpts = { method, headers };
    if (hasBody && rawBody) {
      fetchOpts.body = rawBody;
      if (!Object.keys(headers).some((k) => k.toLowerCase() === "content-type")) {
        fetchOpts.headers["Content-Type"] = "application/json";
      }
    } else {
      for (const k of Object.keys(headers)) {
        if (k.toLowerCase() === "content-type" && !hasBody) {
          delete headers[k];
        }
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
      state.lastHeaders = Array.from(res.headers.entries());

      renderResponse(res.status, res.statusText, elapsed, text, state.lastHeaders);

      let parsedJson = null;
      try {
        parsedJson = text ? JSON.parse(text) : null;
      } catch (_) {}
      state.lastResponseJson = parsedJson;

      if (res.ok && parsedJson) {
        const found = findJwtInObject(parsedJson);
        if (found.access) {
          setJwtToken(found.access, `${method} ${path}`);
        }
        if (found.refresh) {
          setRefreshToken(found.refresh);
        }
      }

      const headerTraceId = res.headers.get("X-Api-Studio-Trace-Id") || traceId;
      await loadTraceDetail(headerTraceId, method, path);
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
      $("res-body").innerHTML = `<span class="tok-comment">// (Empty response body)</span>`;
    } else {
      try {
        const parsed = JSON.parse(bodyText);
        $("res-body").innerHTML = highlightJson(parsed);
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
      if (!res.ok) return;
      const trace = await res.json();
      state.currentTrace = trace;
      if (state.selectedId) {
        state.lastTraceByEndpoint[state.selectedId] = trace;
        renderEndpointTree();
      }
      renderSqlProfiler(trace);
    } catch (_) {}
  }

  function renderSqlProfiler(trace) {
    const sqlPill = $("btn-sql-pill");
    const sqlChip = $("tab-sql-chip");

    if (!trace) {
      sqlPill.className = "sql-summary-pill idle";
      sqlPill.textContent = "No SQL trace yet";
      sqlChip.hidden = true;
      return;
    }

    sqlChip.hidden = false;
    sqlChip.textContent = `${trace.sqlCount} SQL`;
    sqlChip.className = "tab-chip " + (trace.nPlusOneDetected ? "err" : "ok");

    if (trace.nPlusOneDetected) {
      sqlPill.className = "sql-summary-pill n1";
      sqlPill.textContent = `⚠ ${trace.sqlCount} SQL · N+1 DETECTED`;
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

    const n1Card = $("kpi-n1-card");
    n1Card.className = "kpi-card" + (trace.nPlusOneDetected ? " alert" : " ok");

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
    } else if (trace.sqlCount > 0) {
      banner.className = "sql-banner ok";
      banner.innerHTML = `<div class="sql-banner-title">✓ Optimal Query Profile</div>Zero N+1 patterns detected across ${escHtml(trace.sqlCount)} SQL statement(s) in ${escHtml(trace.totalSqlMs.toFixed(2))} ms.`;
    } else {
      banner.className = "sql-banner neutral";
      banner.textContent = "No JDBC SQL queries executed for this request.";
    }

    const queries = trace.sqlQueries || [];
    if (queries.length === 0) {
      $("sql-waterfall").innerHTML = "";
      return;
    }

    const maxMs = Math.max(...queries.map((q) => q.durationMs), 0.1);
    $("sql-waterfall").innerHTML = queries.map((q) => {
      const pct = Math.max(8, Math.round((q.durationMs / maxMs) * 100));
      const flags = [];
      if (q.nPlusOneSuspect) flags.push(`<span class="flag-badge flag-n1">N+1</span>`);
      if (q.slow) flags.push(`<span class="flag-badge flag-slow">SLOW</span>`);
      const rowCls = q.nPlusOneSuspect ? " suspect" : "";
      const fillCls = q.nPlusOneSuspect ? " suspect" : (q.slow ? " slow" : "");
      return `
        <div class="sql-row${rowCls}">
          <span class="sql-idx">#${escHtml(q.index)}</span>
          <span class="op-pill op-${escHtml(q.operation)}">${escHtml(q.operation)}</span>
          <div class="sql-text-col">
            <div class="sql-code" title="${escHtml(q.sql)}">${highlightSql(q.sql)}</div>
            <div class="sql-meta-line">
              <span>table: <strong>${escHtml(q.tableName)}</strong></span>
              ${flags.join(" ")}
            </div>
          </div>
          <div class="bar-track"><div class="bar-fill${fillCls}" style="width:${pct}%"></div></div>
          <span class="sql-ms">${escHtml(q.durationMs.toFixed(2))} ms</span>
        </div>`;
    }).join("");
  }

  async function refreshTraces() {
    try {
      const res = await fetch(`${CFG.basePath}/internal/traces?limit=40`);
      if (!res.ok) return;
      const list = await res.json();
      $("tab-traces-chip").textContent = String(list.length);
      const tbody = $("traces-tbody");
      if (list.length === 0) {
        tbody.innerHTML = `<tr><td colspan="7" class="empty-cell">No traces captured yet.</td></tr>`;
        return;
      }
      tbody.innerHTML = list.map((t) => {
        const sCls = t.status >= 400 ? "s4xx" : "s2xx";
        const n1Badge = t.nPlusOneDetected
          ? `<span class="flag-badge flag-n1">N+1 (${t.nPlusOneFindings.map((f) => f.executionCount + "×").join(",")})</span>`
          : `<span class="http-badge s2xx" style="padding:1px 6px;font-size:10px">OK</span>`;
        return `
          <tr>
            <td><span class="method-badge m-${escHtml(t.method)}">${escHtml(t.method)}</span></td>
            <td style="font-family:ui-monospace,monospace;font-size:11.5px">${escHtml(t.path)}${t.queryString ? "?" + escHtml(t.queryString) : ""}</td>
            <td><span class="http-badge ${sCls}" style="padding:1px 6px;font-size:10.5px">${escHtml(t.status)}</span></td>
            <td style="font-family:ui-monospace,monospace">${escHtml(t.durationMs.toFixed(1))} ms</td>
            <td style="font-family:ui-monospace,monospace">${escHtml(t.sqlCount)} (${escHtml(t.totalSqlMs.toFixed(2))} ms)</td>
            <td>${n1Badge}</td>
            <td><button class="tiny-btn" type="button" data-inspect-trace="${escHtml(t.traceId)}">Inspect SQL</button></td>
          </tr>`;
      }).join("");

      tbody.querySelectorAll("button[data-inspect-trace]").forEach((btn) => {
        btn.addEventListener("click", async () => {
          await loadTraceDetail(btn.getAttribute("data-inspect-trace"));
          switchInspectorTab("sql");
        });
      });
    } catch (_) {}
  }

  function renderSnippets() {
    const method = $("req-method").value;
    const url = window.location.origin + buildEffectivePath();
    const hasBody = ["POST", "PUT", "PATCH", "DELETE"].includes(method);
    const body = $("req-body").value.trim();
    const headers = buildRequestHeaders("studio-cli");
    if (!hasBody) {
      for (const k of Object.keys(headers)) {
        if (k.toLowerCase() === "content-type") delete headers[k];
      }
    }

    let code = "";
    if (state.snippetLang === "curl") {
      const lines = [`curl -i -X ${method} "${url}"`];
      for (const [k, v] of Object.entries(headers)) {
        lines.push(`  -H "${k}: ${v}"`);
      }
      if (hasBody && body) {
        lines.push(`  -d '${body.replace(/\n\s*/g, " ").replace(/'/g, "'\\''")}'`);
      }
      code = lines.join(" \\\n");
    } else if (state.snippetLang === "httpie") {
      const lines = [`http ${method} "${url}"`];
      for (const [k, v] of Object.entries(headers)) {
        lines.push(`  "${k}:${v}"`);
      }
      if (hasBody && body) {
        code = `echo '${body.replace(/'/g, "'\\''")}' | ` + lines.join(" \\\n");
      } else {
        code = lines.join(" \\\n");
      }
    } else if (state.snippetLang === "fetch") {
      const opts = { method, headers };
      if (hasBody && body) opts.body = "JSON.stringify(" + body + ")";
      let serialized = JSON.stringify(opts, null, 2);
      if (hasBody && body) {
        serialized = serialized.replace(/"JSON\.stringify\(([\s\S]*?)\)"/, (_, inner) =>
          `JSON.stringify(${inner.replace(/\\n/g, "\n").replace(/\\"/g, '"')})`
        );
      }
      code = `const response = await fetch("${url}", ${serialized});\nconst data = await response.json();\nconsole.log(response.headers.get("X-Api-Studio-Sql-Count"), data);`;
    } else if (state.snippetLang === "axios") {
      const cfg = { method: method.toLowerCase(), url, headers };
      if (hasBody && body) {
        try {
          cfg.data = JSON.parse(body);
        } catch (_) {
          cfg.data = body;
        }
      }
      code = `import axios from "axios";\n\nconst { data, headers } = await axios(${JSON.stringify(cfg, null, 2)});\nconsole.log("SQL queries:", headers["x-api-studio-sql-count"], data);`;
    }
    $("snippet-code").textContent = code;
  }

  function switchComposerTab(name) {
    document.querySelectorAll(".subtab").forEach((b) => b.classList.toggle("active", b.dataset.ctab === name));
    $("ctab-body").hidden = name !== "body";
    $("ctab-params").hidden = name !== "params";
    $("ctab-headers").hidden = name !== "headers";
  }

  function switchInspectorTab(name) {
    document.querySelectorAll(".itab").forEach((b) => b.classList.toggle("active", b.dataset.itab === name));
    $("itab-response").hidden = name !== "response";
    $("itab-sql").hidden = name !== "sql";
    $("itab-jwt").hidden = name !== "jwt";
    $("itab-snippets").hidden = name !== "snippets";
    $("itab-traces").hidden = name !== "traces";
    if (name === "traces") refreshTraces();
    if (name === "snippets") renderSnippets();
  }

  function openCmdPalette() {
    $("cmd-backdrop").hidden = false;
    $("cmd-input").value = "";
    state.cmdIndex = 0;
    renderCmdList();
    $("cmd-input").focus();
  }

  function closeCmdPalette() {
    $("cmd-backdrop").hidden = true;
  }

  function renderCmdList() {
    const q = ($("cmd-input").value || "").trim().toLowerCase();
    const actions = [
      { kind: "action", label: "Open SQL & N+1 Profiler", sub: "Inspector", run: () => switchInspectorTab("sql") },
      { kind: "action", label: "Open JWT Inspector", sub: "Inspector", run: () => switchInspectorTab("jwt") },
      { kind: "action", label: "Toggle Dark / Light Theme", sub: "View", run: () => toggleTheme() },
      { kind: "action", label: "Clear Captured JWT Token", sub: "Auth", run: () => setJwtToken("", "Cleared", true) }
    ];
    const eps = state.endpoints.map((ep) => ({
      kind: "ep",
      method: ep.method,
      label: ep.path,
      sub: ep.tag,
      run: () => selectEndpoint(ep)
    }));

    state.cmdItems = [...eps, ...actions].filter((it) =>
      !q || `${it.method || ""} ${it.label} ${it.sub}`.toLowerCase().includes(q)
    );
    if (state.cmdIndex >= state.cmdItems.length) state.cmdIndex = 0;

    $("cmd-list").innerHTML = state.cmdItems.map((it, i) => {
      const badge = it.kind === "ep"
        ? `<span class="method-badge m-${escHtml(it.method)}">${escHtml(it.method)}</span>`
        : `<span class="method-badge" style="color:var(--violet);background:var(--violet-bg)">CMD</span>`;
      return `
        <button class="cmd-item${i === state.cmdIndex ? " active" : ""}" type="button" data-cmd-i="${i}">
          ${badge}
          <span class="ep-path">${escHtml(it.label)}</span>
          <span class="cmd-item-sub">${escHtml(it.sub)}</span>
        </button>`;
    }).join("") || `<div class="empty-muted">No commands found.</div>`;

    $("cmd-list").querySelectorAll(".cmd-item").forEach((btn) => {
      btn.addEventListener("click", () => {
        const idx = Number(btn.getAttribute("data-cmd-i"));
        const item = state.cmdItems[idx];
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
    $("btn-jwt-pill").addEventListener("click", () => switchInspectorTab("jwt"));
    $("btn-sql-pill").addEventListener("click", () => switchInspectorTab("sql"));
    $("btn-cmd-palette").addEventListener("click", openCmdPalette);
    $("btn-reload-endpoints").addEventListener("click", loadEndpoints);
    $("endpoint-filter").addEventListener("input", renderEndpointTree);

    $("btn-send").addEventListener("click", sendRequest);
    $("req-method").addEventListener("change", renderSnippets);
    $("req-path").addEventListener("input", renderSnippets);
    $("req-body").addEventListener("input", renderSnippets);
    $("toggle-auth").addEventListener("change", renderSnippets);

    $("btn-format-body").addEventListener("click", () => {
      try {
        const parsed = JSON.parse($("req-body").value);
        $("req-body").value = JSON.stringify(parsed, null, 2);
        renderSnippets();
      } catch (_) {
        showToast("Invalid JSON body", "warn");
      }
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

    $("btn-copy-response").addEventListener("click", () => copyText(state.lastResponseText, "response JSON"));
    $("btn-copy-snippet").addEventListener("click", () => copyText($("snippet-code").textContent, "snippet"));
    $("btn-copy-jwt").addEventListener("click", () => copyText(state.jwtToken, "JWT token"));
    $("btn-copy-refresh").addEventListener("click", () => copyText(state.refreshToken, "refresh token"));
    $("btn-clear-jwt").addEventListener("click", () => {
      setJwtToken("", "Cleared", true);
      setRefreshToken("");
      showToast("JWT token cleared");
    });
    $("jwt-raw-input").addEventListener("input", (e) => setJwtToken(e.target.value, "Manual", true));

    $("btn-refresh-traces").addEventListener("click", refreshTraces);
    $("btn-clear-traces").addEventListener("click", async () => {
      await fetch(`${CFG.basePath}/internal/traces`, { method: "DELETE" });
      state.currentTrace = null;
      state.lastTraceByEndpoint = {};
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
      if (e.key === "ArrowDown") {
        e.preventDefault();
        state.cmdIndex = Math.min(state.cmdIndex + 1, Math.max(0, state.cmdItems.length - 1));
        renderCmdList();
      } else if (e.key === "ArrowUp") {
        e.preventDefault();
        state.cmdIndex = Math.max(0, state.cmdIndex - 1);
        renderCmdList();
      } else if (e.key === "Enter") {
        e.preventDefault();
        const item = state.cmdItems[state.cmdIndex];
        closeCmdPalette();
        if (item) item.run();
      } else if (e.key === "Escape") {
        closeCmdPalette();
      }
    });

    document.addEventListener("keydown", (e) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        if ($("cmd-backdrop").hidden) openCmdPalette();
        else closeCmdPalette();
      } else if ((e.metaKey || e.ctrlKey) && e.key === "Enter") {
        e.preventDefault();
        sendRequest();
      } else if (e.key === "Escape" && !$("cmd-backdrop").hidden) {
        closeCmdPalette();
      }
    });
  }

  function restoreTokens() {
    try {
      const savedJwt = localStorage.getItem(STORAGE_JWT);
      const savedRefresh = localStorage.getItem(STORAGE_REFRESH);
      if (savedJwt) setJwtToken(savedJwt, "Restored", true);
      if (savedRefresh) setRefreshToken(savedRefresh);
    } catch (_) {}
  }

  initTheme();
  bindEvents();
  restoreTokens();
  startJwtTimer();
  renderHeadersEditor();
  renderSnippets();
  loadBootstrap();
})();
