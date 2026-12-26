#!/usr/bin/env python3
"""A pretend live channel for PlaybackTest: /long/live.m3u8 keeps 5 minutes back, /short/live.m3u8 24 seconds.
/radio is a radio station that tells the name of the song, /broken one that does not answer.

Needs ffmpeg. Segments that left the window answer 404, as on real channels.
Usage: test_stream.py FOLDER PORT, then run the tests with BAMBI_TEST_STREAM=http://127.0.0.1:PORT/long/live.m3u8
"""
import http.server
import os
import subprocess
import sys
import time

SEG, COUNT = 4, 150
KEEP = {"long": 75, "short": 6}
folder, port = sys.argv[1], int(sys.argv[2])
os.makedirs(folder, exist_ok=True)
if not os.path.exists(f"{folder}/{COUNT - 1}.ts"):
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", "testsrc=size=320x180:rate=10", "-f", "lavfi", "-i", "sine=440",
                    "-t", str(SEG * COUNT), "-c:v", "libx264", "-preset", "ultrafast", "-g", str(SEG * 10), "-pix_fmt", "yuv420p", "-c:a", "aac",
                    "-f", "segment", "-segment_time", str(SEG), f"{folder}/%d.ts"], check=True)
if not os.path.exists(f"{folder}/radio.mp3"):
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", "sine=440", "-t", "30", "-b:a", "128k", f"{folder}/radio.mp3"], check=True)
began = time.time()


class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/radio":
            return self.radio()
        parts = self.path.strip("/").split("/")
        keep = KEEP.get(parts[0])
        last = 80 + int((time.time() - began) / SEG)  # newest segment
        body = None
        if keep and parts[1] == "live.m3u8":
            first = last - keep + 1
            body = (f"#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:{SEG}\n#EXT-X-MEDIA-SEQUENCE:{first}\n"
                    + "".join(f"#EXTINF:{SEG}.0,\n{n}.ts\n" for n in range(first, last + 1))).encode()
        elif keep and parts[1].endswith(".ts") and last - keep <= int(parts[1][:-3]) <= min(last, COUNT - 1):
            body = open(f"{folder}/{parts[1]}", "rb").read()
        self.send_response(200 if body else 404)
        self.send_header("Content-Length", str(len(body or b"")))
        self.end_headers()
        self.wfile.write(body or b"")

    def radio(self):
        every, text = 8000, "StreamTitle='Naomi Shemer - Jerusalem of Gold';".encode()
        text += b"\0" * (-len(text) % 16)
        sound = open(f"{folder}/radio.mp3", "rb").read()
        self.send_response(200)
        self.send_header("Content-Type", "audio/mpeg")
        named = self.headers.get("Icy-MetaData") == "1"
        if named:
            self.send_header("icy-metaint", str(every))
        self.end_headers()
        try:
            at = 0
            while True:
                self.wfile.write((sound + sound)[at:at + every] + (bytes([len(text) // 16]) + text if named else b""))
                at = (at + every) % len(sound)
                time.sleep(0.1)
        except OSError:
            pass

    def log_message(self, *a):
        pass


http.server.ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
