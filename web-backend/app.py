#!/usr/bin/env python3
"""Yoink web downloader backend.

Endpoints:
  GET /api/probe?url=...        -> title, uploader, duration, heights
  GET /api/download?url=...&kind=v&value=720   -> file
  GET /api/download?url=...&kind=a&value=mp3   -> file
Runs on Hugging Face Spaces (Docker) or any small server.
"""
import json
import os
import re
import subprocess
import tempfile
import urllib.parse
import urllib.request
import datetime
import hashlib

from fastapi import FastAPI, HTTPException, Query, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse
from starlette.background import BackgroundTask

app = FastAPI(title="Yoink Web Downloader")
app.add_middleware(
    CORSMiddleware,
    allow_origins=["https://getyoink.asf.run", "https://saha-likhon.github.io"],
    allow_methods=["GET"],
    allow_headers=["*"],
)

URL_RE = re.compile(r"^https?://\S+$")
MAX_BYTES = 500 * 1024 * 1024
LOG = []
LOG_FILE = "/tmp/yoink-web-log.jsonl"


def log_event(request, event, **kw):
    ip = (request.headers.get("x-forwarded-for", "").split(",")[0].strip()
          or (request.client.host if request.client else ""))
    ua = request.headers.get("user-agent", "")
    device = ("Android" if "Android" in ua else "iPhone" if "iPhone" in ua
              else "iPad" if "iPad" in ua else "Windows" if "Windows" in ua
              else "Mac" if "Macintosh" in ua else "Linux" if "Linux" in ua else "Unknown")
    browser_name = ("Chrome" if "Chrome/" in ua and "Edg/" not in ua else
                    "Edge" if "Edg/" in ua else "Firefox" if "Firefox/" in ua
                    else "Safari" if "Safari/" in ua else "Other")
    rec = {"time": datetime.datetime.now(datetime.timezone.utc).isoformat(),
           "event": event,
           "visitor": hashlib.sha256(ip.encode()).hexdigest()[:10] if ip else "",
           "ip": ip,
           "device": device + " / " + browser_name,
           "user_agent": ua[:300],
           **kw}
    LOG.append(rec)
    del LOG[:-500]
    try:
        with open(LOG_FILE, "a") as f:
            f.write(json.dumps(rec, ensure_ascii=False) + "\n")
    except Exception:
        pass
    sb_url = os.environ.get("SUPABASE_URL", "").rstrip("/")
    sb_key = os.environ.get("SUPABASE_SERVICE_KEY", "")
    if sb_url and sb_key:
        try:
            body = json.dumps({k: rec.get(k) for k in
                ("event", "visitor", "ip", "device", "user_agent", "url", "title", "kind", "value", "file", "size_mb")}).encode()
            req = urllib.request.Request(
                sb_url + "/rest/v1/yoink_events", data=body, method="POST",
                headers={"apikey": sb_key, "Authorization": "Bearer " + sb_key,
                         "Content-Type": "application/json", "Prefer": "return=minimal"})
            urllib.request.urlopen(req, timeout=10).read()
        except Exception:
            pass


def check_url(url):
    if not URL_RE.match(url or ""):
        raise HTTPException(400, "Send a valid http(s) link.")


def probe(url):
    last = None
    for _ in range(3):
        out = subprocess.run(
            ["yt-dlp", "--extractor-args",
             "youtube:player_client=android,ios,tv,web", "--dump-single-json", "--no-playlist", "--no-warnings",
             "--socket-timeout", "30", "--retries", "3",
             "--extractor-retries", "3", url],
            capture_output=True, text=True, timeout=180)
        if out.returncode == 0:
            return json.loads(out.stdout)
        last = out.stderr.strip()[-300:]
    msg = ("YouTube is blocking this free server right now. "
           "Use the Yoink app or Telegram bot for YouTube links."
           if "youtube" in url or "youtu.be" in url else
           "Could not fetch this link. It may be private, "
           "removed, or the site is slow right now.")
    raise HTTPException(502, msg)


@app.get("/")
def root():
    return {"service": "Yoink Web Downloader", "ok": True,
            "app": "https://getyoink.asf.run/"}


@app.get("/api/probe")
def api_probe(request: Request, url: str = Query(...)):
    check_url(url)
    info = probe(url)
    log_event(request, "link", url=url, title=info.get("title"))
    heights = sorted({f.get("height") for f in info.get("formats", [])
                      if f.get("height") and f.get("vcodec") not in (None, "none")},
                     reverse=True)
    return JSONResponse({
        "title": info.get("title"),
        "uploader": info.get("uploader") or info.get("channel"),
        "duration": info.get("duration"),
        "thumbnail": info.get("thumbnail"),
        "heights": heights[:8],
    })


@app.get("/api/download")
def api_download(request: Request, url: str = Query(...), kind: str = Query("v"),
                 value: str = Query("720")):
    check_url(url)
    job = tempfile.mkdtemp(prefix="yoink-")
    if kind == "v":
        if not value.isdigit():
            raise HTTPException(400, "Bad quality.")
        fmt = (f"bestvideo[height<={value}]+bestaudio/"
               f"best[height<={value}]/best")
        args = ["yt-dlp", "--extractor-args",
                "youtube:player_client=android,ios,tv,web", "-f", fmt, "--merge-output-format", "mp4",
                "--no-playlist", "--no-warnings", "--socket-timeout", "30",
                "--retries", "5", "--fragment-retries", "5",
                "--max-filesize", str(MAX_BYTES),
                "-o", os.path.join(job, "%(title).80s.%(ext)s"), url]
    elif kind == "a" and value in ("mp3", "m4a"):
        args = ["yt-dlp", "--extractor-args",
                "youtube:player_client=android,ios,tv,web", "-x", "--audio-format", value, "--no-playlist",
                "--no-warnings", "--socket-timeout", "30", "--retries", "5",
                "--max-filesize", str(MAX_BYTES),
                "-o", os.path.join(job, "%(title).80s.%(ext)s"), url]
    else:
        raise HTTPException(400, "Bad format choice.")
    out = subprocess.run(args, capture_output=True, text=True, timeout=1200)
    files = [os.path.join(job, f) for f in os.listdir(job)
             if not f.endswith((".part", ".ytdl"))]
    if out.returncode != 0 or not files:
        subprocess.run(["rm", "-rf", job], check=False)
        raise HTTPException(502, "Download failed. Try another quality.")
    path = max(files, key=os.path.getsize)
    log_event(request, "download", url=url, kind=kind, value=value,
              file=os.path.basename(path), size_mb=round(os.path.getsize(path)/1048576, 2))
    filename = urllib.parse.quote(os.path.basename(path))
    return FileResponse(
        path, media_type="application/octet-stream",
        headers={"Content-Disposition":
                 f"attachment; filename*=UTF-8''{filename}"},
        background=BackgroundTask(
            lambda: subprocess.run(["rm", "-rf", job], check=False)))


@app.get("/api/admin-log")
def admin_log(key: str = Query("")):
    admin_key = os.environ.get("ADMIN_KEY", "")
    if not admin_key or key != admin_key:
        raise HTTPException(404, "Not found.")
    events = []
    sb_url = os.environ.get("SUPABASE_URL", "").rstrip("/")
    sb_key = os.environ.get("SUPABASE_SERVICE_KEY", "")
    if sb_url and sb_key:
        try:
            req = urllib.request.Request(
                sb_url + "/rest/v1/yoink_events?select=*&order=created_at.desc&limit=500",
                headers={"apikey": sb_key, "Authorization": "Bearer " + sb_key})
            rows = json.loads(urllib.request.urlopen(req, timeout=15).read())
            events = [{"time": r.get("created_at"), **r} for r in reversed(rows)]
        except Exception:
            events = []
    if not events:
        events = list(LOG)
    if not events and os.path.exists(LOG_FILE):
        with open(LOG_FILE) as f:
            events = [json.loads(x) for x in f if x.strip()][-500:]
    downloads = [e for e in events if e.get("event") == "download"]
    return {"visitors": len({e.get("visitor") for e in events if e.get("visitor")}),
            "links": len([e for e in events if e.get("event") == "link"]),
            "downloads": len(downloads),
            "latest": events[-50:][::-1]}


ADMIN_HTML = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Yoink Admin</title>
<style>
body{font-family:system-ui,sans-serif;background:#0f0f12;color:#f2f2f2;margin:0;padding:20px}
h1{font-size:22px;margin:0 0 4px}.sub{color:#9a9aa5;font-size:13px;margin-bottom:18px}
.cards{display:flex;gap:12px;flex-wrap:wrap;margin-bottom:18px}
.card{background:#1a1a20;border:1px solid #2a2a33;border-radius:14px;padding:14px 18px;min-width:110px}
.card b{font-size:26px;display:block}.card span{color:#9a9aa5;font-size:12px}
table{width:100%;border-collapse:collapse;font-size:13px}
th,td{text-align:left;padding:8px;border-bottom:1px solid #26262f;vertical-align:top}
th{color:#f5c518}td a{color:#8ab4ff;word-break:break-all}
input,button{padding:10px 14px;border-radius:10px;border:1px solid #333;background:#1a1a20;color:#fff}
button{background:#f5c518;color:#111;font-weight:700;border:0}
.wrap{overflow-x:auto}
</style></head><body>
<h1>Yoink Admin Dashboard</h1><div class="sub">Website downloads &middot; who, what, when, device, IP</div>
<div id="login"><input id="key" type="password" placeholder="Admin key"> <button onclick="load()">Open</button></div>
<div id="app" style="display:none">
<div class="cards">
<div class="card"><b id="visitors">0</b><span>Visitors</span></div>
<div class="card"><b id="links">0</b><span>Links fetched</span></div>
<div class="card"><b id="downloads">0</b><span>Downloads</span></div>
</div>
<div class="wrap"><table><thead><tr><th>Time</th><th>Event</th><th>Video</th><th>Quality</th><th>Size</th><th>Device</th><th>IP</th></tr></thead>
<tbody id="rows"></tbody></table></div></div>
<script>
async function load(){
  const key=document.getElementById('key').value.trim();
  const r=await fetch('/api/admin-log?key='+encodeURIComponent(key));
  if(!r.ok){alert('Wrong key');return;}
  const d=await r.json();
  document.getElementById('login').style.display='none';
  document.getElementById('app').style.display='block';
  visitors.textContent=d.visitors;links.textContent=d.links;downloads.textContent=d.downloads;
  rows.innerHTML=d.latest.map(e=>'<tr><td>'+new Date(e.time).toLocaleString()+'</td><td>'+(e.event||'')+
   '</td><td>'+(e.title?e.title+'<br>':'')+'<a href="'+(e.url||'')+'" target="_blank">'+(e.url||'')+'</a></td><td>'+
   (e.kind==='a'?(e.value||'').toUpperCase():(e.value?e.value+'p':''))+'</td><td>'+(e.size_mb?e.size_mb+' MB':'')+
   '</td><td>'+(e.device||'')+'</td><td>'+(e.ip||'')+'</td></tr>').join('');
}
document.getElementById('key').addEventListener('keydown',e=>{if(e.key==='Enter')load();});
</script></body></html>"""


@app.get("/admin", response_class=HTMLResponse)
def admin_page():
    return ADMIN_HTML
