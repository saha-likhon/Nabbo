#!/usr/bin/env python3
"""Nabbo web downloader backend.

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
import hmac
import time

from fastapi import FastAPI, HTTPException, Query, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse
from starlette.background import BackgroundTask

app = FastAPI(title="Nabbo Web Downloader")
app.add_middleware(
    CORSMiddleware,
    allow_origins=["https://getnabbo.asf.run", "https://saha-likhon.github.io"],
    allow_methods=["GET", "POST"],
    allow_headers=["*"],
)

URL_RE = re.compile(r"^https?://\S+$")
MAX_BYTES = 500 * 1024 * 1024
LOG = []
LOG_FILE = "/tmp/nabbo-web-log.jsonl"


def client_ip(request):
    # Railway's edge proxy appends the real client IP as the LAST
    # x-forwarded-for entry; earlier entries are client-supplied and
    # spoofable, so never trust the first one.
    parts = [p.strip() for p in
             request.headers.get("x-forwarded-for", "").split(",") if p.strip()]
    if parts:
        return parts[-1]
    return request.client.host if request.client else ""


def log_event(request, event, **kw):
    ip = client_ip(request)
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
           "device": kw.pop("device_override", "") or (device + " / " + browser_name),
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
           "Use the Nabbo app or Telegram bot for YouTube links."
           if "youtube" in url or "youtu.be" in url else
           "Could not fetch this link. It may be private, "
           "removed, or the site is slow right now.")
    raise HTTPException(502, msg)


@app.get("/")
def root():
    return {"service": "Nabbo Web Downloader", "ok": True,
            "app": "https://getnabbo.asf.run/"}


STANDARD_LABELS = [2160, 1440, 1080, 720, 480, 360, 240, 144]


def _label_for(short_side):
    """Map a raw size (e.g. 2042) to the nearest familiar label (2160p)."""
    return min(STANDARD_LABELS, key=lambda s: abs(s - short_side))


def _format_size(fmt, duration):
    size = fmt.get("filesize") or fmt.get("filesize_approx")
    if size:
        return size
    # tbr is total bitrate; some extractors only fill vbr/abr.
    tbr = fmt.get("tbr") or ((fmt.get("vbr") or 0) + (fmt.get("abr") or 0)) or None
    if tbr and duration:
        return tbr * 1000 / 8 * duration
    return None


def _is_h264(fmt):
    return str(fmt.get("vcodec") or "").lower().startswith(("avc1", "avc", "h264"))


def _is_aac(fmt):
    return str(fmt.get("acodec") or "").lower().startswith(("mp4a", "aac"))


def qualities(info):
    """Familiar quality labels with approximate merged file sizes.

    The size must match what the download actually fetches, so per
    label we rank formats the way the download selector does:
    original-language audio first (language_preference: original 10,
    default 5, dubs -1), H.264 video and AAC audio first for
    phone-playable MP4, then tallest/highest bitrate, watermarked
    variants last. The label comes from the short side, so a vertical
    720x1280 video reads 720p; `height` stays the real height the
    download uses. Sizes are approximate; the frontend already
    prefixes them with "~".
    """
    duration = info.get("duration")
    formats = [f for f in info.get("formats", [])
               if f.get("protocol") != "mhtml" and f.get("ext") != "mhtml"]
    audio = [f for f in formats
             if f.get("acodec") not in (None, "none")
             and f.get("vcodec") in (None, "none")]
    best_audio_fmt = max(
        audio,
        key=lambda f: (f.get("language_preference") or -1, _is_aac(f),
                       f.get("abr") or f.get("tbr") or 0),
        default=None)
    best_audio = _format_size(best_audio_fmt, duration) if best_audio_fmt else None

    def rank(f):
        note = (f.get("format_note") or "").lower()
        return (_is_h264(f),
                _is_aac(f) or f.get("acodec") in (None, "none"),
                f.get("height") or 0,
                f.get("fps") or 0,
                f.get("tbr") or f.get("vbr") or 0,
                "watermark" not in note)

    by_label = {}
    for f in formats:
        height = f.get("height")
        if not height or f.get("vcodec") in (None, "none"):
            continue
        label = _label_for(min(height, f.get("width") or height))
        current = by_label.get(label)
        if current is None or rank(f) > rank(current):
            by_label[label] = f
    out = []
    for label in sorted(by_label, reverse=True)[:8]:
        f = by_label[label]
        size = _format_size(f, duration)
        if size and f.get("acodec") in (None, "none") and best_audio:
            size += best_audio
        out.append({
            "height": f["height"],
            "label": f"{label}p",
            "size_mb": round(size / 1048576, 1) if size else None,
        })
    return out


@app.get("/api/probe")
def api_probe(request: Request, url: str = Query(...)):
    check_url(url)
    info = probe(url)
    log_event(request, "link", url=url, title=info.get("title"))
    qs = qualities(info)
    return JSONResponse({
        "title": info.get("title"),
        "uploader": info.get("uploader") or info.get("channel"),
        "duration": info.get("duration"),
        "thumbnail": info.get("thumbnail"),
        "qualities": qs,
        "heights": [q["height"] for q in qs],
    })


@app.get("/api/download")
def api_download(request: Request, url: str = Query(...), kind: str = Query("v"),
                 value: str = Query("720")):
    check_url(url)
    job = tempfile.mkdtemp(prefix="nabbo-")
    if kind == "v":
        if not value.isdigit():
            raise HTTPException(400, "Bad quality.")
        # Same preference as the app/bot: -S lang makes the
        # original-language audio win over dubbed/translated tracks,
        # and H.264 (avc1) + AAC (mp4a) first so the merged MP4 plays
        # on phones, with step-by-step fallbacks.
        fmt = (f"bestvideo[height<={value}][vcodec^=avc1]+bestaudio[acodec^=mp4a]/"
               f"bestvideo[height<={value}][vcodec^=avc1]+bestaudio/"
               f"bestvideo[height<={value}]+bestaudio[acodec^=mp4a]/"
               f"best[height<={value}][vcodec^=avc1][acodec^=mp4a]/"
               f"bestvideo[height<={value}]+bestaudio/"
               f"best[height<={value}]/best")
        args = ["yt-dlp", "--extractor-args",
                "youtube:player_client=android,ios,tv,web", "-S", "lang",
                "-f", fmt, "--merge-output-format", "mp4",
                "--no-playlist", "--no-warnings", "--socket-timeout", "30",
                "--retries", "5", "--fragment-retries", "5",
                "--max-filesize", str(MAX_BYTES),
                "-o", os.path.join(job, "%(title).80s.%(ext)s"), url]
    elif kind == "a" and value in ("mp3", "m4a"):
        # -S lang: original-language audio, not a dub. M4A prefers an
        # AAC source so it needs no re-encode.
        audio_fmt = ("bestaudio[acodec^=mp4a]/bestaudio"
                     if value == "m4a" else "bestaudio/best")
        args = ["yt-dlp", "--extractor-args",
                "youtube:player_client=android,ios,tv,web", "-S", "lang",
                "-f", audio_fmt, "-x", "--audio-format", value, "--no-playlist",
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



IP_CACHE = {}

def ip_location(ip):
    if not ip:
        return ""
    if ip in IP_CACHE:
        return IP_CACHE[ip]
    loc = ""
    try:
        req = urllib.request.Request("https://ipwho.is/" + ip,
                                     headers={"User-Agent": "NabboAdmin/1.0"})
        d = json.loads(urllib.request.urlopen(req, timeout=8).read())
        if d.get("success"):
            parts = [d.get("city"), d.get("country")]
            loc = ", ".join([x for x in parts if x])
            isp = (d.get("connection") or {}).get("isp") or ""
            if isp:
                loc = (loc + " \u00b7 " + isp) if loc else isp
    except Exception:
        loc = ""
    IP_CACHE[ip] = loc
    return loc


@app.post("/api/bot-event")
async def bot_event(request: Request):
    admin_key = os.environ.get("ADMIN_KEY", "")
    key = request.headers.get("x-admin-key", "")
    if not admin_key or not hmac.compare_digest(key, admin_key):
        raise HTTPException(404, "Not found.")
    try:
        body = await request.json()
    except Exception:
        raise HTTPException(400, "Bad JSON.")
    event = str(body.get("event") or "")
    if not event.startswith("bot_"):
        event = "bot_" + (event or "event")
    rec = {"time": datetime.datetime.now(datetime.timezone.utc).isoformat(),
           "event": event,
           "visitor": str(body.get("visitor") or "")[:64],
           "ip": "",
           "device": str(body.get("device") or "Telegram")[:120],
           "user_agent": "telegram-bot",
           "url": str(body.get("url") or "")[:500],
           "title": str(body.get("title") or "")[:300],
           "kind": str(body.get("kind") or "")[:20],
           "value": str(body.get("value") or "")[:20],
           "file": "",
           "size_mb": body.get("size_mb")}
    LOG.append(rec)
    del LOG[:-500]
    sb_url = os.environ.get("SUPABASE_URL", "").rstrip("/")
    sb_key = os.environ.get("SUPABASE_SERVICE_KEY", "")
    if sb_url and sb_key:
        try:
            payload = json.dumps({k: rec.get(k) for k in
                ("event", "visitor", "ip", "device", "user_agent", "url",
                 "title", "kind", "value", "file", "size_mb")}).encode()
            req = urllib.request.Request(
                sb_url + "/rest/v1/yoink_events", data=payload, method="POST",
                headers={"apikey": sb_key, "Authorization": "Bearer " + sb_key,
                         "Content-Type": "application/json",
                         "Prefer": "return=minimal"})
            urllib.request.urlopen(req, timeout=10).read()
        except Exception:
            pass
    return {"ok": True}


APP_EVENT_HITS = {}
APP_EVENT_GLOBAL = []  # timestamps, for the global hourly + daily caps

def _clean_text(v, limit):
    return re.sub(r"[\x00-\x1f\x7f]", " ", str(v or ""))[:limit].strip()

def _clean_url(url):
    """Keep scheme/host/path plus the public `v` video-id parameter only;
    drop every other query parameter and the fragment (tokens/tracking)."""
    try:
        p = urllib.parse.urlparse(url)
    except Exception:
        return ""
    if p.scheme not in ("http", "https") or not p.netloc:
        return ""
    qs = urllib.parse.parse_qs(p.query)
    keep = urllib.parse.urlencode({"v": qs["v"][0]}) if qs.get("v") else ""
    return urllib.parse.urlunparse(
        (p.scheme, p.netloc, p.path, "", keep, ""))[:500]

@app.post("/api/app-event")
async def app_event(request: Request):
    """Anonymous download statistics from the Nabbo app (opt-out switch in
    Network settings, default on). No account/key in the app, so this is
    public: strict field limits + per-IP/global rate limits keep it honest."""
    ip = client_ip(request) or "unknown"
    now = time.time()
    # Global caps first: a botnet rotating IPs still cannot flood the log.
    APP_EVENT_GLOBAL[:] = [x for x in APP_EVENT_GLOBAL if now - x < 86400]
    if len(APP_EVENT_GLOBAL) >= 10000:
        raise HTTPException(429, "Too many events.")
    if len([x for x in APP_EVENT_GLOBAL if now - x < 3600]) >= 600:
        raise HTTPException(429, "Too many events.")
    hits = [x for x in APP_EVENT_HITS.get(ip, []) if now - x < 3600]
    if len(hits) >= 60:
        raise HTTPException(429, "Too many events.")
    hits.append(now)
    APP_EVENT_HITS[ip] = hits
    APP_EVENT_GLOBAL.append(now)
    if len(APP_EVENT_HITS) > 5000:  # bound memory under IP-rotation spam
        for stale in [k for k, v in APP_EVENT_HITS.items()
                      if not v or now - v[-1] >= 3600]:
            APP_EVENT_HITS.pop(stale, None)
    try:
        body = await request.json()
    except Exception:
        raise HTTPException(400, "Bad JSON.")
    if not isinstance(body, dict):
        raise HTTPException(400, "Bad JSON.")
    url = _clean_url(str(body.get("url") or "")[:500])
    kind = str(body.get("kind") or "v")[:1]
    if kind not in ("v", "a", "c"):
        kind = "v"
    try:
        size_mb = round(float(body.get("size_mb") or 0), 2)
    except Exception:
        size_mb = 0
    if size_mb < 0 or size_mb > 100000:
        size_mb = 0
    value = str(body.get("value") or "")[:20]
    if not re.fullmatch(r"[A-Za-z0-9._-]*", value):
        value = ""
    log_event(request, "app_download", url=url,
              title=_clean_text(body.get("title"), 300), kind=kind,
              value=value, file="",
              size_mb=size_mb,
              device_override=_clean_text(body.get("device"), 120))
    return {"ok": True}

ADMIN_FAILS = {}

@app.get("/api/admin-log")
def admin_log(request: Request):
    admin_key = os.environ.get("ADMIN_KEY", "")
    key = request.headers.get("x-admin-key", "")
    ip = client_ip(request) or "unknown"
    now = time.time()
    fails = [t for t in ADMIN_FAILS.get(ip, []) if now - t < 900]
    ADMIN_FAILS[ip] = fails
    if len(fails) >= 5:
        raise HTTPException(429, "Too many wrong attempts. Try again in 15 minutes.")
    if not admin_key or not hmac.compare_digest(key, admin_key):
        fails.append(now)
        ADMIN_FAILS[ip] = fails
        raise HTTPException(404, "Not found.")
    ADMIN_FAILS.pop(ip, None)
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
    # The owner's own phone (Redmi 10C, model 220333QAG) never shows in the
    # panel — app, website and bot tabs alike. Filtering here (not at
    # insert) also hides entries recorded before this rule existed. The
    # model appears in the app device string and in website user-agents.
    events = [e for e in events
              if "220333QAG" not in str(e.get("device") or "")
              and "220333QAG" not in str(e.get("user_agent") or "")]
    latest = events[-200:][::-1]
    for e in latest:
        if e.get("ip") and not e.get("location"):
            e["location"] = ip_location(e["ip"])

    def stats(evs, link_ev, dl_ev):
        return {"visitors": len({e.get("visitor") for e in evs if e.get("visitor")}),
                "links": len([e for e in evs if e.get("event") == link_ev]),
                "downloads": len([e for e in evs if e.get("event") == dl_ev])}

    web = [e for e in events if not str(e.get("event") or "").startswith(("bot_", "app_"))]
    bot = [e for e in events if str(e.get("event") or "").startswith("bot_")]
    app_evs = [e for e in events if str(e.get("event") or "").startswith("app_")]
    return {"visitors": len({e.get("visitor") for e in events if e.get("visitor")}),
            "links": len([e for e in events if e.get("event") in ("link", "bot_link")]),
            "downloads": len([e for e in events if e.get("event") in ("download", "bot_download", "app_download")]),
            "tabs": {"website": stats(web, "link", "download"),
                     "bot": stats(bot, "bot_link", "bot_download"),
                     "app": stats(app_evs, "app_link", "app_download")},
            "latest": latest}


_UMAMI_TOKEN = {"value": "", "at": 0}


def _umami_headers(base):
    key = os.environ.get("UMAMI_API_KEY", "")
    if key:
        return {"Authorization": "Bearer " + key}
    now = time.time()
    if _UMAMI_TOKEN["value"] and now - _UMAMI_TOKEN["at"] < 3600:
        return {"Authorization": "Bearer " + _UMAMI_TOKEN["value"]}
    body = json.dumps({
        "username": os.environ.get("UMAMI_USERNAME", ""),
        "password": os.environ.get("UMAMI_PASSWORD", ""),
    }).encode()
    req = urllib.request.Request(
        base + "/api/auth/login", data=body, method="POST",
        headers={"Content-Type": "application/json"})
    data = json.loads(urllib.request.urlopen(req, timeout=15).read())
    _UMAMI_TOKEN["value"] = data.get("token", "")
    _UMAMI_TOKEN["at"] = now
    return {"Authorization": "Bearer " + _UMAMI_TOKEN["value"]}


def _umami_get(base, path, headers):
    req = urllib.request.Request(base + path, headers=headers)
    return json.loads(urllib.request.urlopen(req, timeout=20).read())


def fetch_visitor_stats(days=30):
    """Umami থেকে visitor হিসাব এনে panel-এর মতো করে সাজিয়ে দেয়।"""
    base = os.environ.get("UMAMI_URL", "").rstrip("/")
    site = os.environ.get("UMAMI_WEBSITE_ID", "")
    if not base or not site:
        return {"configured": False}
    headers = _umami_headers(base)
    end = int(time.time() * 1000)
    start = end - days * 24 * 3600 * 1000
    q = urllib.parse.urlencode({"startAt": start, "endAt": end})
    stats = _umami_get(base, f"/api/websites/{site}/stats?{q}", headers)
    active = _umami_get(base, f"/api/websites/{site}/active", headers)
    out = {"configured": True, "days": days,
           "active_now": active.get("visitors", 0) if isinstance(active, dict) else 0,
           "stats": stats, "metrics": {}}
    for kind in ("path", "referrer", "country", "device", "browser"):
        mq = urllib.parse.urlencode(
            {"startAt": start, "endAt": end, "type": kind, "limit": 10})
        try:
            out["metrics"][kind] = _umami_get(
                base, f"/api/websites/{site}/metrics?{mq}", headers)
        except Exception:
            out["metrics"][kind] = []
    return out


@app.get("/api/admin-visitors")
def admin_visitors(request: Request, days: int = Query(30)):
    admin_key = os.environ.get("ADMIN_KEY", "")
    key = request.headers.get("x-admin-key", "")
    if not admin_key or not hmac.compare_digest(key, admin_key):
        raise HTTPException(404, "Not found.")
    days = max(1, min(days, 365))
    try:
        return fetch_visitor_stats(days)
    except Exception:
        return {"configured": True, "error": "umami unreachable"}

ADMIN_HTML = open(os.path.join(os.path.dirname(__file__), "admin.html"), encoding="utf-8").read()


@app.get("/admin", response_class=HTMLResponse)
def admin_page():
    return ADMIN_HTML


@app.get("/admin-manifest.json")
def admin_manifest():
    return JSONResponse({
        "name": "Nabbo Admin",
        "short_name": "Nabbo Admin",
        "start_url": "/admin",
        "scope": "/",
        "display": "standalone",
        "background_color": "#ffffff",
        "theme_color": "#F2B134",
        "icons": [
            {"src": "https://getnabbo.asf.run/favicon.png", "sizes": "512x512", "type": "image/png", "purpose": "any"},
            {"src": "https://getnabbo.asf.run/favicon.png", "sizes": "192x192", "type": "image/png", "purpose": "any"},
        ],
    })


@app.get("/admin-sw.js")
def admin_sw():
    from fastapi.responses import PlainTextResponse
    js = ("const C='nabbo-admin-v1';"
          "self.addEventListener('install',e=>{e.waitUntil(caches.open(C).then(c=>c.add('/admin')));self.skipWaiting();});"
          "self.addEventListener('activate',e=>{e.waitUntil(clients.claim());});"
          "self.addEventListener('fetch',e=>{const u=new URL(e.request.url);"
          "if(u.pathname.startsWith('/api/'))return;"
          "e.respondWith(fetch(e.request).then(r=>{const cp=r.clone();caches.open(C).then(c=>c.put(e.request,cp));return r;})"
          ".catch(()=>caches.match(e.request)));});")
    return PlainTextResponse(js, media_type="application/javascript")
