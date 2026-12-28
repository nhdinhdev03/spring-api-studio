#!/usr/bin/env python3
"""
Records real demo screenshots, animated demo.gif, and social-preview.png
directly from the running Spring API Studio demo application using Playwright + Pillow.
"""
import base64
import os
import subprocess
import sys
import time
import urllib.request
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent.parent
ASSETS_DIR = ROOT / "docs" / "assets"
ASSETS_DIR.mkdir(parents=True, exist_ok=True)
JAR_PATH = ROOT / "spring-api-studio-demo" / "target" / "spring-api-studio-demo-0.1.0.jar"
BASE_URL = "http://127.0.0.1:8080"


def wait_for_server(timeout_s=60):
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        try:
            with urllib.request.urlopen(f"{BASE_URL}/api-studio/internal/info", timeout=2) as resp:
                if resp.status == 200:
                    return True
        except Exception:
            time.sleep(0.4)
    return False


def get_font(size=18, bold=False):
    candidates = [
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
    ]
    for path in candidates:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def stamp_caption(png_bytes, step_num, total_steps, label):
    """Adds a crisp subtle floating caption bar at bottom-left for GIF storytelling."""
    import io
    img = Image.open(io.BytesIO(png_bytes)).convert("RGBA")
    overlay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(overlay)
    font_b = get_font(15, bold=True)
    font_r = get_font(14, bold=False)

    step_txt = f"{step_num}/{total_steps}"
    s_bbox = draw.textbbox((0, 0), step_txt, font=font_b)
    l_bbox = draw.textbbox((0, 0), label, font=font_r)
    sw = s_bbox[2] - s_bbox[0]
    lw = l_bbox[2] - l_bbox[0]

    pad_x, pad_y = 14, 9
    pill_w = sw + lw + 36 + pad_x
    pill_h = 34
    x0 = 20
    y0 = img.height - pill_h - 14

    draw.rounded_rectangle(
        [x0, y0, x0 + pill_w, y0 + pill_h],
        radius=17,
        fill=(10, 14, 23, 232),
        outline=(16, 185, 129, 200),
        width=2,
    )
    draw.rounded_rectangle(
        [x0 + 8, y0 + 6, x0 + 8 + sw + 14, y0 + pill_h - 6],
        radius=11,
        fill=(16, 185, 129, 235),
    )
    draw.text((x0 + 15, y0 + 7), step_txt, font=font_b, fill=(4, 19, 13, 255))
    draw.text((x0 + sw + 30, y0 + 8), label, font=font_r, fill=(229, 236, 246, 255))

    composed = Image.alpha_composite(img, overlay).convert("RGB")
    return composed


def capture_frame(page, frames, durations, step_num, total_steps, label, duration_ms):
    png = page.screenshot(type="png")
    img = stamp_caption(png, step_num, total_steps, label)
    # Resize smoothly to 1120x665 for crispness and small GIF footprint
    img = img.resize((1120, 665), Image.Resampling.LANCZOS)
    frames.append(img)
    durations.append(duration_ms)


def generate_social_preview(browser, n1_png_path):
    n1_b64 = base64.b64encode(n1_png_path.read_bytes()).decode("ascii")
    html = f"""<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8" />
<style>
  * {{ box-sizing: border-box; margin: 0; padding: 0; }}
  body {{
    width: 1280px;
    height: 640px;
    background:
      radial-gradient(circle at 12% 18%, rgba(16,185,129,0.22), transparent 42%),
      radial-gradient(circle at 88% 82%, rgba(56,189,248,0.18), transparent 44%),
      radial-gradient(circle at 75% 15%, rgba(244,63,94,0.16), transparent 36%),
      #070B12;
    font-family: Inter, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    color: #F1F5F9;
    display: flex;
    align-items: center;
    padding: 52px 58px;
    gap: 44px;
    overflow: hidden;
  }}
  .left {{
    flex: 0 0 520px;
    display: flex;
    flex-direction: column;
    gap: 20px;
  }}
  .brand-row {{
    display: flex;
    align-items: center;
    gap: 12px;
  }}
  .logo {{
    width: 44px;
    height: 44px;
    border-radius: 12px;
    background: linear-gradient(135deg, rgba(16,185,129,0.3), rgba(56,189,248,0.2));
    border: 1.5px solid rgba(16,185,129,0.65);
    display: flex;
    align-items: center;
    justify-content: center;
  }}
  .repo-tag {{
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    font-size: 16px;
    font-weight: 700;
    color: #34D399;
    background: rgba(16,185,129,0.12);
    border: 1px solid rgba(16,185,129,0.35);
    padding: 5px 12px;
    border-radius: 999px;
  }}
  h1 {{
    font-size: 56px;
    font-weight: 800;
    line-height: 1.06;
    letter-spacing: -0.03em;
    color: #FFFFFF;
  }}
  h1 span {{
    background: linear-gradient(90deg, #34D399, #38BDF8);
    -webkit-background-clip: text;
    -webkit-text-fill-color: transparent;
  }}
  .subtitle {{
    font-size: 20px;
    line-height: 1.45;
    color: #A6B4C8;
    font-weight: 500;
  }}
  .pills {{
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
    margin-top: 4px;
  }}
  .pill {{
    font-size: 14px;
    font-weight: 700;
    padding: 8px 14px;
    border-radius: 999px;
    border: 1px solid rgba(148,163,184,0.28);
    background: rgba(15,22,35,0.85);
    color: #E2E8F0;
  }}
  .pill.green {{ border-color: rgba(16,185,129,0.45); color: #6EE7B7; background: rgba(16,185,129,0.12); }}
  .pill.rose {{ border-color: rgba(244,63,94,0.48); color: #FDA4AF; background: rgba(244,63,94,0.12); }}
  .pill.sky {{ border-color: rgba(56,189,248,0.45); color: #7DD3FC; background: rgba(56,189,248,0.12); }}
  .right {{
    flex: 1;
    display: flex;
    align-items: center;
    justify-content: center;
    position: relative;
  }}
  .window {{
    width: 636px;
    border-radius: 14px;
    overflow: hidden;
    border: 1.5px solid rgba(51,65,85,0.9);
    background: #0F1623;
    box-shadow: 0 30px 80px rgba(0,0,0,0.75), 0 0 0 1px rgba(16,185,129,0.15);
    transform: perspective(1200px) rotateY(-6deg) rotateX(2deg);
  }}
  .win-bar {{
    height: 30px;
    background: #141D2E;
    border-bottom: 1px solid #1E293B;
    display: flex;
    align-items: center;
    padding: 0 12px;
    gap: 7px;
  }}
  .dot {{ width: 10px; height: 10px; border-radius: 50%; }}
  .dot.r {{ background: #F43F5E; }}
  .dot.y {{ background: #F59E0B; }}
  .dot.g {{ background: #10B981; }}
  .win-url {{
    margin-left: 10px;
    font-family: ui-monospace, monospace;
    font-size: 11px;
    color: #94A3B8;
  }}
  .window img {{
    display: block;
    width: 100%;
    height: auto;
  }}
  .callout {{
    position: absolute;
    bottom: -14px;
    right: -6px;
    background: #1F0E16;
    border: 1.5px solid #F43F5E;
    color: #FECDD3;
    padding: 9px 15px;
    border-radius: 10px;
    font-family: ui-monospace, monospace;
    font-size: 13px;
    font-weight: 800;
    box-shadow: 0 14px 30px rgba(244,63,94,0.3);
  }}
</style>
</head>
<body>
  <div class="left">
    <div class="brand-row">
      <div class="logo">
        <svg viewBox="0 0 24 24" width="24" height="24" fill="none">
          <path d="M13.8 3L5.6 13.4H11.4L10.2 21L18.4 10.6H12.6L13.8 3Z" fill="#10B981"/>
        </svg>
      </div>
      <span class="repo-tag">nhdinhdev03/spring-api-studio</span>
    </div>
    <h1>Spring <span>API Studio</span></h1>
    <p class="subtitle">Drop-in Spring Boot 3 Starter that replaces dull Swagger UI with live JWT capture &amp; real-time SQL / N+1 profiling.</p>
    <div class="pills">
      <span class="pill green">1 Dependency · Zero Config</span>
      <span class="pill sky">Auto-JWT Inspector</span>
      <span class="pill rose">N+1 SQL Waterfall</span>
    </div>
  </div>
  <div class="right">
    <div class="window">
      <div class="win-bar">
        <span class="dot r"></span><span class="dot y"></span><span class="dot g"></span>
        <span class="win-url">localhost:8080/api-studio</span>
      </div>
      <img src="data:image/png;base64,{n1_b64}" alt="Spring API Studio SQL N+1 Profiler" />
    </div>
    <div class="callout">⚠ 7 SQL · N+1 → ✓ 1 SQL JOIN FETCH</div>
  </div>
</body>
</html>"""
    page = browser.new_page(viewport={"width": 1280, "height": 640})
    page.set_content(html, wait_until="load")
    page.wait_for_timeout(300)
    page.screenshot(path=str(ASSETS_DIR / "social-preview.png"), type="png")
    page.close()


def main():
    if not JAR_PATH.exists():
        print(f"ERROR: Demo jar not found at {JAR_PATH}", file=sys.stderr)
        sys.exit(1)

    print("Starting spring-api-studio-demo on port 8080...")
    proc = subprocess.Popen(
        ["java", "-jar", str(JAR_PATH), "--server.port=8080"],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    try:
        if not wait_for_server(60):
            out = proc.stdout.read() if proc.stdout else ""
            print("ERROR: Demo server failed to start:\n", out, file=sys.stderr)
            sys.exit(1)
        print("Server is live! Recording screenshots & GIF...")

        frames = []
        durations = []
        total = 6

        with sync_playwright() as p:
            browser = p.chromium.launch(
                executable_path="/usr/bin/google-chrome",
                headless=True,
                args=["--no-sandbox", "--disable-dev-shm-usage"],
            )
            page = browser.new_page(viewport={"width": 1280, "height": 760})
            page.goto(f"{BASE_URL}/api-studio", wait_until="networkidle")
            page.wait_for_selector(".ep-item", timeout=10000)
            page.wait_for_timeout(600)

            # Step 1: Initial console view & login endpoint
            login_btn = page.locator('.ep-item[data-ep-id="POST /api/auth/login"]')
            login_btn.click()
            page.wait_for_timeout(350)
            capture_frame(page, frames, durations, 1, total, "Drop-in /api-studio UI — ready with OpenAPI 3 + MVC", 1500)

            # Click Send on login -> auto-capture JWT
            page.click("#btn-send")
            page.wait_for_selector("#jwt-pill-text:not(:text('No Token'))", timeout=10000)
            page.wait_for_timeout(500)
            page.screenshot(path=str(ASSETS_DIR / "screenshot-console.png"), type="png")
            capture_frame(page, frames, durations, 2, total, "POST /api/auth/login -> JWT auto-captured & attached", 2000)

            # Step 3: JWT Inspector tab
            page.click('.itab[data-itab="jwt"]')
            page.wait_for_timeout(450)
            page.screenshot(path=str(ASSETS_DIR / "screenshot-jwt.png"), type="png")
            capture_frame(page, frames, durations, 3, total, "JWT Inspector — live decoded claims & expiry countdown", 2000)

            # Step 4: N+1 endpoint -> Response then SQL Profiler
            page.click('.ep-item[data-ep-id="GET /api/orders/n-plus-one"]')
            page.wait_for_timeout(300)
            page.click('.itab[data-itab="response"]')
            page.click("#btn-send")
            page.wait_for_selector("#btn-sql-pill.n1", timeout=10000)
            page.wait_for_timeout(450)
            capture_frame(page, frames, durations, 4, total, "GET /api/orders/n-plus-one -> N+1 warning badge lights up", 1700)

            # Open SQL Profiler tab showing 7 queries + red N+1 alert
            page.click("#btn-sql-pill")
            page.wait_for_timeout(500)
            n1_path = ASSETS_DIR / "screenshot-nplusone.png"
            page.screenshot(path=str(n1_path), type="png")
            capture_frame(page, frames, durations, 4, total, "SQL Profiler catches 6x repeated SELECT on order_items", 2600)

            # Step 5: Optimized JOIN FETCH -> 1 SQL query
            page.click('.ep-item[data-ep-id="GET /api/orders/optimized"]')
            page.wait_for_timeout(300)
            page.click("#btn-send")
            page.wait_for_selector("#btn-sql-pill.ok", state="attached", timeout=10000)
            page.wait_for_function("() => document.getElementById('kpi-sql-count')?.textContent?.trim() === '1'", timeout=10000)
            page.wait_for_timeout(500)
            page.screenshot(path=str(ASSETS_DIR / "screenshot-optimized.png"), type="png")
            capture_frame(page, frames, durations, 5, total, "GET /api/orders/optimized -> 1 SQL query (JOIN FETCH)", 2500)

            # Step 6: Code Snippets + Command Palette
            page.click('.itab[data-itab="snippets"]')
            page.wait_for_timeout(450)
            capture_frame(page, frames, durations, 6, total, "Live cURL / HTTPie / Fetch / Axios snippets with Bearer JWT", 1900)

            page.click("#btn-cmd-palette")
            page.wait_for_timeout(400)
            capture_frame(page, frames, durations, 6, total, "Cmd/Ctrl+K Command Palette — instant route jumping", 1700)

            page.close()

            # Build animated GIF with shared adaptive palette for clean gradients & small file size
            print("Encoding docs/assets/demo.gif ...")
            paletted = [f.quantize(colors=128, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE) for f in frames]
            gif_path = ASSETS_DIR / "demo.gif"
            paletted[0].save(
                gif_path,
                save_all=True,
                append_images=paletted[1:],
                duration=durations,
                loop=0,
                optimize=True,
            )

            print("Generating docs/assets/social-preview.png ...")
            generate_social_preview(browser, n1_path)
            browser.close()

        print(f"Done! demo.gif size: {gif_path.stat().st_size / 1024:.1f} KB, frames: {len(frames)}")
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=10)
        except subprocess.TimeoutExpired:
            proc.kill()
        print("Demo server stopped cleanly.")


if __name__ == "__main__":
    main()
