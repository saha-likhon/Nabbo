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

from fastapi import FastAPI, HTTPException, Query
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse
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
def api_probe(url: str = Query(...)):
    check_url(url)
    info = probe(url)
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
def api_download(url: str = Query(...), kind: str = Query("v"),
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
    filename = urllib.parse.quote(os.path.basename(path))
    return FileResponse(
        path, media_type="application/octet-stream",
        headers={"Content-Disposition":
                 f"attachment; filename*=UTF-8''{filename}"},
        background=BackgroundTask(
            lambda: subprocess.run(["rm", "-rf", job], check=False)))
