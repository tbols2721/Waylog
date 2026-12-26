"""Serve the bundled viewer only on this computer. Files and tokens stay in the browser."""
import sys
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).parent
FILES = {"/": "Waylog.html", "/files.js": "files.js", "/review.js": "review.js", "/atlas.js": "atlas.js"}


class Viewer(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.headers.get("Host") != f"127.0.0.1:{self.server.server_port}":
            self.send_error(403)
            return
        if self.path not in FILES:
            self.send_response(404)
            self.end_headers()
            return
        page = (ROOT / FILES[self.path]).read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", ("text/html" if self.path == "/" else "text/javascript") + "; charset=utf-8")
        self.send_header("Content-Length", str(len(page)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("Content-Security-Policy", "frame-ancestors 'none'")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        self.wfile.write(page)

    def log_message(self, *_):
        pass


if __name__ == "__main__":
    with ThreadingHTTPServer(("127.0.0.1", 0), Viewer) as server:
        url = f"http://127.0.0.1:{server.server_port}/"
        print(f"Open {url} to view your files. Press Ctrl+C to stop.", flush=True)
        if "--no-browser" not in sys.argv:
            webbrowser.open(url)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
