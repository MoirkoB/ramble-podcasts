#!/usr/bin/env python3
"""Public-format synthetic feed for Android emulator tests; contains no real subscriptions."""
import datetime
import email.utils
import http.server
import io
import re
import struct
import threading
import wave
import zlib
from urllib.parse import urlsplit

PORT = 19879
SECRET = "fixture-secret-only"

def png(red, green, blue):
    def pack(tag, data):
        return struct.pack("!I", len(data)) + tag + data + struct.pack("!I", zlib.crc32(tag + data))
    return (b"\x89PNG\r\n\x1a\n" + pack(b"IHDR", struct.pack("!IIBBBBB", 24, 24, 8, 2, 0, 0, 0))
            + pack(b"IDAT", zlib.compress((b"\0" + bytes((red, green, blue)) * 24) * 24))
            + pack(b"IEND", b""))

buffer = io.BytesIO()
with wave.open(buffer, "wb") as file:
    file.setnchannels(1)
    file.setsampwidth(2)
    file.setframerate(16000)
    file.writeframes(b"\0\0" * (16000 * 24))
AUDIO = buffer.getvalue()

def feed(host, published, title="Fixture show"):
    items = []
    order = ([48] if published else []) + list(range(1, 48)) + ([49] if published else [])
    for idx in order:
        key = str(idx)
        art = "red" if idx % 2 else "blue"
        age = -1 if idx == 48 else idx - 1
        date = datetime.datetime(2026, 12, 17, tzinfo=datetime.timezone.utc) - datetime.timedelta(days=age)
        pub_date = email.utils.format_datetime(date)
        items.append(f"""
         <item><title>Fixture episode {key}</title><guid>http://{host}/episode/{key}?token={SECRET}</guid>
         <description><![CDATA[<p>Notes for fixture episode {key}.</p>]]></description><pubDate>{pub_date}</pubDate>
         <enclosure url="http://{host}/audio/{key}.wav?token={SECRET}" length="{len(AUDIO)}" type="audio/wav"/>
         <itunes:duration>00:00:24</itunes:duration>
         <itunes:image href="http://{host}/art/{art}.png?token={SECRET}"/>
         <podcast:chapters url="http://{host}/chapters.json?token={SECRET}" type="application/json+chapters"/>
         </item>""")
    return ("""<?xml version="1.0" encoding="UTF-8"?>
     <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:podcast="https://podcastindex.org/namespace/1.0">
     <channel><title>""" + title + "</title>" + f'<itunes:image href="http://{host}/art/red.png?token={SECRET}"/>' + ''.join(items) + "</channel></rss>").encode()

class Fixture(http.server.BaseHTTPRequestHandler):
    audio_disabled = False
    published = False
    audio_ready = threading.Event()
    audio_ready.set()

    def do_GET(self):
        self.respond(False)

    def do_HEAD(self):
        self.respond(True)

    def respond(self, head_only):
        path = urlsplit(self.path).path
        if path in ("/feed.xml", "/feed-alt.xml"):
            body, content_type = feed(self.headers.get("Host", f"10.0.2.2:{PORT}"), self.published,
                "Second fixture show" if path == "/feed-alt.xml" else "Fixture show"), "application/rss+xml"
        elif path == "/reset":
            type(self).audio_disabled = False
            type(self).published = False
            type(self).audio_ready.set()
            body, content_type = b"ready", "text/plain"
        elif path == "/publish":
            type(self).published = True
            body, content_type = b"published", "text/plain"
        elif path == "/offline":
            type(self).audio_disabled = True
            body, content_type = b"offline", "text/plain"
        elif path == "/hold-audio":
            type(self).audio_ready.clear()
            body, content_type = b"held", "text/plain"
        elif path == "/release-audio":
            type(self).audio_ready.set()
            body, content_type = b"released", "text/plain"
        elif path.startswith("/audio/") and not type(self).audio_disabled:
            body, content_type = AUDIO, "audio/wav"
        elif path == "/art/red.png":
            body, content_type = png(250, 12, 12), "image/png"
        elif path == "/art/blue.png":
            body, content_type = png(12, 12, 250), "image/png"
        elif path == "/chapters.json":
            body, content_type = b'{"version":"1.2.0","chapters":[{"startTime":0,"title":"Intro"},{"startTime":8,"title":"Second segment"}]}', "application/json+chapters"
        else:
            self.send_error(404)
            return
        total = len(body)
        status = 200
        span = None
        match = re.fullmatch(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        if match:
            start = int(match.group(1))
            end = min(total - 1, int(match.group(2))) if match.group(2) else total - 1
            if end < start:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{total}")
                self.end_headers()
                return
            status, span, body = 206, f"bytes {start}-{end}/{total}", body[start:end + 1]
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Accept-Ranges", "bytes")
        if span:
            self.send_header("Content-Range", span)
        self.end_headers()
        if not head_only:
            if path.startswith("/audio/"):
                type(self).audio_ready.wait(15)
            try:
                self.wfile.write(body)
            except (BrokenPipeError, ConnectionResetError):
                pass

if __name__ == "__main__":
    http.server.ThreadingHTTPServer(("127.0.0.1", PORT), Fixture).serve_forever()
