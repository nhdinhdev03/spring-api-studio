#!/usr/bin/env python3
"""
End-to-end Playwright verification suite for both:
  1. Real Spring Boot demo app (--mode spring-boot)
  2. Static GitHub Pages Interactive Playground (--mode playground --site-dir _site | --url https://...)

Verifies:
  - Zero console errors, zero page errors, zero unexpected HTTP 4xx/5xx during boot
  - 17 routes, 7 guided labs, OpenAPI 3 + MVC badge, active SQL Profiler pill
  - All 7 guided labs via Run All -> 100% pass (25/25 steps)
  - Deep profiler checks: N+1 (7 SQL + OrderController.java: origin), Batched (2 SQL),
    JOIN FETCH (1 SQL), Compare (-85.7% SQL queries, 7 -> 1, N+1 RESOLVED),
    Slow SQL (~135ms, SLOW badge), CRUD BATCH 2, Duplicate DUP + Run EXPLAIN
  - JWT switcher (USER <-> ADMIN), ticking exp countdown, sessionStorage persistence across F5, Sign out
  - Extra route checks: GET/POST products (200/404/403/201/409), literal '%' search, GET /api/orders/1,
    Command Palette (Ctrl+K / Esc), Dark/Light theme toggle
  - Playground-only checks: Interactive Sandbox badge, Run Spring Boot link, responsive 4 viewports
"""
import argparse
import functools
import http.server
import json
import os
import re
import shutil
import socket
import socketserver
import subprocess
import sys
import tempfile
import threading
import time
import urllib.request
from pathlib import Path

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent.parent
DEMO_TARGET_DIR = ROOT / "spring-api-studio-demo" / "target"
JAR_PATTERN = re.compile(r"^spring-api-studio-demo-(.+)\.jar$")
SKIP_SUFFIXES = (".jar.original", "-sources.jar", "-javadoc.jar", "-tests.jar")

EXPECTED_LABS = [
    ("n-plus-one-lab", 4),
    ("rbac-jwt-lab", 7),
    ("slow-sql-lab", 2),
    ("validation-errors-lab", 3),
    ("pagination-filter-lab", 2),
    ("crud-lifecycle-lab", 5),
    ("duplicate-explain-lab", 2),
]

EXPECTED_QUICKSTART_URL = "https://github.com/nhdinhdev03/spring-api-studio#60-second-quick-start"


def resolve_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def resolve_chrome():
    for candidate in (
        os.environ.get("CHROME_PATH"),
        shutil.which("google-chrome"),
        shutil.which("chromium"),
        shutil.which("chromium-browser"),
        "/usr/bin/google-chrome",
    ):
        if candidate and os.path.exists(candidate):
            return candidate
    return None


def discover_demo_jar() -> Path:
    if not DEMO_TARGET_DIR.is_dir():
        raise RuntimeError(f"Demo target directory missing: {DEMO_TARGET_DIR}. Run 'mvn -B clean verify' first.")
    jars = [
        p for p in DEMO_TARGET_DIR.iterdir()
        if p.is_file() and JAR_PATTERN.match(p.name) and not any(p.name.endswith(s) for s in SKIP_SUFFIXES)
    ]
    if not jars:
        raise RuntimeError(f"No demo JAR found in {DEMO_TARGET_DIR}.")
    jars.sort(key=lambda p: p.stat().st_mtime, reverse=True)
    return jars[0]


def wait_for_http(url: str, proc=None, timeout_s: int = 60):
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        if proc is not None and proc.poll() is not None:
            raise RuntimeError(f"Server exited prematurely with code {proc.returncode}")
        try:
            with urllib.request.urlopen(url, timeout=2) as resp:
                if resp.status == 200:
                    return
        except Exception:
            time.sleep(0.3)
    raise RuntimeError(f"Timed out waiting for {url}")


class SubpathStaticHandler(http.server.SimpleHTTPRequestHandler):
    subpath_prefix = "/spring-api-studio"

    def translate_path(self, path):
        clean_path = path.split("?", 1)[0].split("#", 1)[0]
        if clean_path == self.subpath_prefix:
            clean_path = "/"
        elif clean_path.startswith(self.subpath_prefix + "/"):
            clean_path = clean_path[len(self.subpath_prefix):]
        else:
            # Force 404 outside mounted subpath to simulate GitHub Pages strictly
            return os.path.join(self.directory, "__nonexistent_outside_subpath__")
        return super().translate_path(clean_path)

    def do_GET(self):
        clean = self.path.split("?", 1)[0]
        if clean == self.subpath_prefix:
            self.send_response(301)
            self.send_header("Location", self.subpath_prefix + "/")
            self.end_headers()
            return
        super().do_GET()

    def log_message(self, format, *args):
        pass


def start_static_server(site_dir: Path):
    port = resolve_port()
    handler = functools.partial(SubpathStaticHandler, directory=str(site_dir.resolve()))
    httpd = socketserver.TCPServer(("127.0.0.1", port), handler)
    thread = threading.Thread(target=httpd.serve_forever, daemon=True)
    thread.start()
    return httpd, f"http://127.0.0.1:{port}/spring-api-studio/"


def start_spring_boot_server():
    jar = discover_demo_jar()
    port = resolve_port()
    log_f = tempfile.NamedTemporaryFile(mode="w+", prefix="studio-e2e-", suffix=".log", delete=False)
    proc = subprocess.Popen(
        ["java", "-jar", str(jar), f"--server.port={port}"],
        stdout=log_f,
        stderr=subprocess.STDOUT,
        text=True,
    )
    url = f"http://127.0.0.1:{port}"
    try:
        wait_for_http(f"{url}/api-studio/internal/info", proc=proc, timeout_s=60)
    except Exception:
        log_f.flush()
        out = Path(log_f.name).read_text(encoding="utf-8", errors="replace")[-6000:]
        proc.terminate()
        log_f.close()
        Path(log_f.name).unlink(missing_ok=True)
        raise RuntimeError(f"Spring Boot failed to start:\n{out}")
    return proc, log_f, f"{url}/api-studio"


def send_composer_request(page, method: str, path: str, body: str = "", use_auth: bool = False):
    page.select_option("#req-method", method)
    page.fill("#req-path", path)
    # Clear any leftover param editor inputs by focusing custom history-independent flow:
    page.evaluate("""({ body, useAuth }) => {
        document.getElementById('req-body').value = body || '';
        document.getElementById('req-body').dispatchEvent(new Event('input', { bubbles: true }));
        document.getElementById('toggle-auth').checked = Boolean(useAuth);
        document.getElementById('toggle-auth').dispatchEvent(new Event('change', { bubbles: true }));
    }""", {"body": body, "useAuth": use_auth})
    # Reset query/path parameter inputs to empty by clicking an endpoint with zero params?
    # Simpler: directly clear data-param-key inputs in DOM and fire input event.
    page.evaluate("""() => {
        document.querySelectorAll('#params-editor input[data-param-key]').forEach((inp) => {
            inp.value = '';
            inp.dispatchEvent(new Event('input', { bubbles: true }));
        });
    }""")
    page.click("#btn-send")
    page.wait_for_function("() => !document.getElementById('btn-send').disabled", timeout=15000)
    status_text = page.locator("#res-status-badge").text_content().strip()
    body_text = page.locator("#res-body").text_content() or ""
    latency_text = page.locator("#res-latency").text_content().strip()
    status_code = int(status_text.split()[0])
    return status_code, status_text, latency_text, body_text


def assert_true(cond, msg):
    if not cond:
        raise AssertionError(msg)


def run_suite(mode: str, target_url: str, screenshots_dir: Path = None):
    chrome = resolve_chrome()
    console_errors = []
    page_errors = []
    unexpected_http_errors = []
    boot_phase = [True]

    with sync_playwright() as p:
        launch_kwargs = {
            "headless": True,
            "args": ["--no-sandbox", "--disable-dev-shm-usage"],
        }
        if chrome:
            launch_kwargs["executable_path"] = chrome
        browser = p.chromium.launch(**launch_kwargs)
        context = browser.new_context(viewport={"width": 1440, "height": 900})
        page = context.new_page()

        def on_console(msg):
            if msg.type == "error":
                txt = msg.text
                # Expected 401/403/400/404/409 network logs generated intentionally by Labs are fine
                if boot_phase[0] or not re.search(r"Failed to load resource: the server responded with a status of (400|401|403|404|409)", txt):
                    console_errors.append(txt)

        def on_pageerror(err):
            page_errors.append(str(err))

        def on_response(resp):
            if boot_phase[0] and resp.status >= 400:
                unexpected_http_errors.append(f"{resp.status} {resp.url}")

        page.on("console", on_console)
        page.on("pageerror", on_pageerror)
        page.on("response", on_response)

        print(f"[{mode}] Opening {target_url} ...")
        page.goto(target_url, wait_until="networkidle", timeout=30000)
        page.wait_for_selector(".ep-item", timeout=15000)
        page.wait_for_function("() => document.getElementById('endpoint-count')?.textContent?.trim() === '17'", timeout=15000)
        page.wait_for_function("() => document.getElementById('labs-count')?.textContent?.trim() === '7'", timeout=15000)
        boot_phase[0] = False

        # 1. Boot & discovery checks
        spec_source = page.locator("#spec-source-badge").text_content().strip()
        assert_true(spec_source == "OpenAPI 3 + MVC", f"Expected 'OpenAPI 3 + MVC', got '{spec_source}'")
        profiler_text = page.locator("#profiler-pill-text").text_content().strip()
        assert_true("N+1 ≥ 3" in profiler_text, f"Unexpected profiler pill: '{profiler_text}'")
        assert_true(not unexpected_http_errors, f"Unexpected HTTP errors on boot: {unexpected_http_errors}")

        if mode == "playground":
            sandbox_pill = page.locator("#sandbox-pill")
            assert_true(sandbox_pill.is_visible(), "Playground sandbox badge not visible")
            sandbox_text = sandbox_pill.text_content().strip()
            assert_true("Interactive Sandbox" in sandbox_text and "GitHub Pages" in sandbox_text,
                        f"Unexpected sandbox badge text: '{sandbox_text}'")
            gh_link = page.locator("#btn-run-spring-boot")
            assert_true(gh_link.is_visible(), "Run Spring Boot link not visible")
            assert_true(gh_link.get_attribute("href") == EXPECTED_QUICKSTART_URL,
                        f"Unexpected quickstart href: {gh_link.get_attribute('href')}")
            print(f"[{mode}] Sandbox badge & Spring Boot quickstart link verified.")

        # 2. Switch to Labs and run ALL 7 Guided Labs sequentially via Run All
        page.click('.stab[data-stab="labs"]')
        page.wait_for_selector("[data-sc-run-all]", timeout=10000)

        for sc_id, expected_steps in EXPECTED_LABS:
            btn = page.locator(f'button[data-sc-run-all="{sc_id}"]')
            btn.scroll_into_view_if_needed()
            btn.click()
            # Wait for completion badge pass (N/N) and zero failed rows
            page.wait_for_function(
                """({ scId, total }) => {
                    const runBtn = document.querySelector(`button[data-sc-run-all="${scId}"]`);
                    if (!runBtn || runBtn.textContent.trim() === 'Stop') return false;
                    const card = runBtn.closest('.lab-card');
                    const prog = card?.querySelector('.lab-progress');
                    return prog && prog.textContent.trim() === `${total}/${total}` && prog.classList.contains('pass');
                }""",
                arg={"scId": sc_id, "total": expected_steps},
                timeout=30000,
            )
            failed_rows = page.locator(f'[data-sc-id="{sc_id}"]').locator("xpath=ancestor::div[contains(@class,'lab-step-row') and contains(@class,'failed')]").count()
            assert_true(failed_rows == 0, f"Lab {sc_id} had {failed_rows} failed step rows")
            print(f"[{mode}]   ✓ Lab '{sc_id}': {expected_steps}/{expected_steps} PASS")

            # Spot-check deep lab artifacts right after each key lab runs
            if sc_id == "n-plus-one-lab":
                # Verify optimized step ended on 1 SQL
                page.click('.itab[data-itab="sql"]')
                kpi_sql = page.locator("#kpi-sql-count").text_content().strip()
                assert_true(kpi_sql == "1", f"Expected JOIN FETCH 1 SQL, got {kpi_sql}")

                # Check N+1 trace in Live Traces -> SQL -> Origin + Set Baseline -> Compare with 1 SQL
                page.click('.itab[data-itab="traces"]')
                page.wait_for_selector("#traces-tbody tr", timeout=10000)
                n1_row = page.locator("#traces-tbody tr", has_text="/api/orders/n-plus-one").first
                opt_row = page.locator("#traces-tbody tr", has_text="/api/orders/optimized").first
                n1_row.locator("button[data-inspect-trace]").click()
                page.wait_for_function("() => document.getElementById('kpi-sql-count')?.textContent?.trim() === '7'", timeout=10000)
                sql_text = page.locator("#itab-sql").text_content()
                assert_true("OrderController.java:" in sql_text, "Missing OrderController.java: origin on N+1 trace")
                assert_true("N+1" in sql_text, "Missing N+1 alert on N+1 trace")
                if screenshots_dir and mode == "playground":
                    page.locator(".sql-row").nth(1).click()
                    page.wait_for_timeout(200)
                    page.screenshot(path=str(screenshots_dir / "playground-nplusone.png"), type="png")
                    print(f"[{mode}]   Saved screenshot: playground-nplusone.png")

                # Compare N+1 vs Optimized
                page.click("#btn-mark-baseline")
                page.click('.itab[data-itab="traces"]')
                opt_row.locator("button[data-cand-trace]").click()
                page.wait_for_selector(".compare-hero", timeout=10000)
                cmp_text = page.locator("#compare-result").text_content()
                assert_true("-85.7%" in cmp_text and "7 → 1" in cmp_text, f"Compare mismatch: {cmp_text}")
                assert_true("N+1 RESOLVED" in cmp_text, "Missing N+1 RESOLVED badge in Compare")
                print(f"[{mode}]   ✓ Compare verified: -85.7% (7 → 1), N+1 RESOLVED, origin OrderController.java:*")

            elif sc_id == "slow-sql-lab":
                page.click('.itab[data-itab="sql"]')
                slow_kpi = page.locator("#kpi-slow-count").text_content().strip()
                lat = float(page.locator("#res-latency").text_content().strip())
                assert_true(slow_kpi == "1", f"Expected slow KPI = 1, got {slow_kpi}")
                assert_true(lat >= 100.0 and lat <= 600.0, f"Unexpected Slow SQL latency: {lat} ms")
                assert_true("SLOW" in page.locator("#itab-sql").text_content(), "Missing SLOW badge")
                print(f"[{mode}]   ✓ Slow SQL verified: {lat:.1f} ms, SLOW badge")

            elif sc_id == "duplicate-explain-lab":
                page.click('.itab[data-itab="sql"]')
                dup_kpi = int(page.locator("#kpi-dup-count").text_content().strip())
                assert_true(dup_kpi >= 1, f"Expected dup KPI >= 1, got {dup_kpi}")
                page.locator(".sql-row").first.click()
                page.wait_for_selector("button[data-explain-idx]", timeout=10000)
                page.locator("button[data-explain-idx]").first.click()
                page.wait_for_selector(".explain-plan", timeout=10000)
                plan_text = page.locator(".explain-plan").text_content().strip()
                assert_true(len(plan_text) > 20, f"EXPLAIN plan unexpectedly short: {plan_text}")
                assert_true("IDX_PRODUCTS_CATEGORY" in plan_text.upper() or "PRODUCTS" in plan_text.upper(),
                            f"EXPLAIN plan missing expected table/index: {plan_text}")
                print(f"[{mode}]   ✓ Duplicate query (DUP={dup_kpi}) & EXPLAIN verified")

        if screenshots_dir and mode == "playground":
            page.click('.itab[data-itab="compare"]')
            page.evaluate("() => { const s = document.getElementById('toast-stack'); if (s) s.innerHTML = ''; }")
            page.wait_for_timeout(200)
            page.screenshot(path=str(screenshots_dir / "playground-labs-pass.png"), type="png")
            print(f"[{mode}]   Saved screenshot: playground-labs-pass.png")

        # 3. Verify BATCH 2 badge specifically on CRUD step 2
        page.click('button[data-sc-id="crud-lifecycle-lab"][data-sc-idx="1"][data-sc-run="1"]')
        page.wait_for_function("() => !document.getElementById('btn-send').disabled && document.getElementById('res-status-badge')?.textContent?.trim()?.startsWith('201')", timeout=10000)
        page.click('.itab[data-itab="sql"]')
        assert_true("BATCH 2" in page.locator("#itab-sql").text_content(), "Missing BATCH 2 badge on POST /api/orders")
        # Clean up created order using step 5
        page.click('button[data-sc-id="crud-lifecycle-lab"][data-sc-idx="4"][data-sc-run="1"]')
        page.wait_for_function("() => !document.getElementById('btn-send').disabled && document.getElementById('res-status-badge')?.textContent?.trim()?.startsWith('204')", timeout=10000)
        print(f"[{mode}]   ✓ CRUD BATCH 2 verified and cleaned up (204)")

        # 4. JWT Switcher (USER <-> ADMIN), ticking exp countdown, sessionStorage reload, Sign out
        page.click('button[data-sc-id="rbac-jwt-lab"][data-sc-idx="0"][data-sc-run="1"]')
        page.wait_for_function("() => !document.getElementById('btn-send').disabled && document.getElementById('jwt-pill-text')?.textContent?.includes('USER')", timeout=10000)
        page.click('button[data-sc-id="rbac-jwt-lab"][data-sc-idx="2"][data-sc-run="1"]')
        page.wait_for_function("() => !document.getElementById('btn-send').disabled && document.getElementById('jwt-pill-text')?.textContent?.includes('ADMIN')", timeout=10000)

        t1 = page.locator("#jwt-pill-text").text_content().strip()
        page.wait_for_function(
            "(prev) => document.getElementById('jwt-pill-text')?.textContent?.trim() !== prev",
            arg=t1,
            timeout=4000,
        )
        t2 = page.locator("#jwt-pill-text").text_content().strip()
        assert_true(t1 != t2, f"JWT exp countdown did not tick: '{t1}' == '{t2}'")

        # Check sessionStorage has both sessions
        stored_count = page.evaluate("() => Object.keys(JSON.parse(sessionStorage.getItem('spring_api_studio_sessions_v3') || '{}')).length")
        assert_true(stored_count >= 2, f"Expected >= 2 sessions in sessionStorage, got {stored_count}")

        # Reload page (F5) and confirm restored ADMIN session still authenticates /api/users/me
        page.reload(wait_until="networkidle")
        page.wait_for_function("() => document.getElementById('endpoint-count')?.textContent?.trim() === '17'", timeout=15000)
        page.wait_for_function("() => document.getElementById('jwt-pill-text')?.textContent?.includes('ADMIN')", timeout=10000)
        st, _, _, body = send_composer_request(page, "GET", "/api/users/me", "", use_auth=True)
        assert_true(st == 200 and "admin@springstudio.dev" in body, f"Reloaded JWT failed /api/users/me: {st} {body}")

        # Switch to USER via topbar popover
        page.click("#btn-jwt-pill")
        page.wait_for_selector("#auth-popover:not([hidden])", timeout=5000)
        page.locator('#auth-session-list button[data-sess-key="alex@springstudio.dev"]').click()
        page.wait_for_function("() => document.getElementById('jwt-pill-text')?.textContent?.includes('USER')", timeout=5000)

        # Extra route checks: products get/404/wildcard, orders/1, POST products 403/201/409
        st, _, _, b = send_composer_request(page, "GET", "/api/products/1")
        assert_true(st == 200 and "KEY-MECH-75" in b, f"GET /api/products/1 failed: {st}")
        st, _, _, _ = send_composer_request(page, "GET", "/api/products/99999")
        assert_true(st == 404, f"GET /api/products/99999 expected 404, got {st}")
        st, _, _, b = send_composer_request(page, "GET", "/api/products?q=%25")
        assert_true(st == 200 and '"totalElements": 0' in b, f"Literal '%' wildcard check failed: {st} {b}")
        st, _, _, b = send_composer_request(page, "GET", "/api/orders/1", use_auth=True)
        assert_true(st == 200 and "ORD-2026-1001" in b, f"GET /api/orders/1 failed: {st}")

        # POST /api/products as USER -> 403
        unique_sku = f"SKU-E2E-{int(time.time() * 1000) % 1000000}"
        prod_payload = json.dumps({"sku": unique_sku, "name": "E2E Tactile Board", "category": "Keyboards", "price": 199.0, "stock": 10})
        st, _, _, _ = send_composer_request(page, "POST", "/api/products", prod_payload, use_auth=True)
        assert_true(st == 403, f"POST /api/products as USER expected 403, got {st}")

        # Switch to ADMIN via popover -> POST 201 -> replay 409
        page.click("#btn-jwt-pill")
        page.locator('#auth-session-list button[data-sess-key="admin@springstudio.dev"]').click()
        page.wait_for_function("() => document.getElementById('jwt-pill-text')?.textContent?.includes('ADMIN')", timeout=5000)
        st, _, _, _ = send_composer_request(page, "POST", "/api/products", prod_payload, use_auth=True)
        assert_true(st == 201, f"POST /api/products as ADMIN expected 201, got {st}")
        st, _, _, _ = send_composer_request(page, "POST", "/api/products", prod_payload, use_auth=True)
        assert_true(st == 409, f"Duplicate POST /api/products expected 409, got {st}")

        # Sign out
        page.click("#btn-jwt-pill")
        page.click("#btn-pop-clear")
        page.wait_for_function("() => document.getElementById('jwt-pill-text')?.textContent?.trim() === 'No Token'", timeout=5000)
        print(f"[{mode}]   ✓ JWT Switcher, ticking exp, F5 sessionStorage restore, Sign out & extra routes verified")

        # 5. Command Palette + Theme Toggle
        page.click("#btn-cmd-palette")
        page.wait_for_selector("#cmd-backdrop:not([hidden])", timeout=5000)
        page.keyboard.press("Escape")
        page.wait_for_selector("#cmd-backdrop[hidden]", state="attached", timeout=5000)
        page.click("#btn-theme-toggle")
        assert_true(page.evaluate("() => document.documentElement.getAttribute('data-theme')") == "light", "Light theme toggle failed")
        page.click("#btn-theme-toggle")
        assert_true(page.evaluate("() => document.documentElement.getAttribute('data-theme')") == "dark", "Dark theme toggle failed")
        print(f"[{mode}]   ✓ Command Palette & Dark/Light theme verified")

        # 6. Responsive viewports check (zero horizontal overflow & clean topbar)
        if mode == "playground":
            for w, h in [(1440, 900), (1024, 768), (768, 1024), (390, 844)]:
                page.set_viewport_size({"width": w, "height": h})
                page.wait_for_timeout(150)
                metrics = page.evaluate("""() => {
                    const topbar = document.querySelector('.topbar').getBoundingClientRect();
                    const overflow = document.documentElement.scrollWidth > window.innerWidth + 1;
                    const clips = [];
                    document.querySelectorAll('.topbar a, .topbar button, .topbar .status-pill').forEach((el) => {
                        const cs = getComputedStyle(el);
                        if (cs.display === 'none' || cs.visibility === 'hidden') return;
                        const r = el.getBoundingClientRect();
                        if (r.width === 0 || r.height === 0) return;
                        if (r.right > topbar.right + 2 || r.bottom > topbar.bottom + 2) {
                            clips.push({ id: el.id || el.className, right: r.right, topbarRight: topbar.right });
                        }
                    });
                    return { overflow, scrollW: document.documentElement.scrollWidth, innerW: window.innerWidth, topbarH: topbar.height, clips };
                }""")
                assert_true(not metrics["overflow"], f"Horizontal overflow at {w}x{h}: {metrics}")
                assert_true(metrics["topbarH"] <= 50, f"Topbar wrapped at {w}x{h}: height={metrics['topbarH']}")
                assert_true(not metrics["clips"], f"Topbar elements clipped at {w}x{h}: {metrics['clips']}")
            print(f"[{mode}]   ✓ Responsive check passed at 1440x900, 1024x768, 768x1024, 390x844")

        browser.close()

    assert_true(not console_errors, f"[{mode}] Console errors detected: {console_errors}")
    assert_true(not page_errors, f"[{mode}] Uncaught page errors detected: {page_errors}")
    print(f"[{mode}] PASS 100% — 17 routes, 7/7 labs (25/25 steps), 0 console/page errors!")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--mode", choices=["spring-boot", "playground"], required=True)
    parser.add_argument("--site-dir", type=Path, default=ROOT / "_site")
    parser.add_argument("--url", type=str, default=None)
    parser.add_argument("--screenshots-dir", type=Path, default=None)
    args = parser.parse_args()

    proc = None
    log_f = None
    httpd = None
    try:
        if args.url:
            target = args.url
        elif args.mode == "spring-boot":
            proc, log_f, target = start_spring_boot_server()
        else:
            httpd, target = start_static_server(args.site_dir)

        if args.screenshots_dir:
            args.screenshots_dir.mkdir(parents=True, exist_ok=True)
        run_suite(args.mode, target, args.screenshots_dir)
    finally:
        if proc is not None:
            proc.terminate()
            try:
                proc.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proc.kill()
        if log_f is not None:
            log_f.close()
            Path(log_f.name).unlink(missing_ok=True)
        if httpd is not None:
            httpd.shutdown()
            httpd.server_close()


if __name__ == "__main__":
    main()
