"""Serve the bundled viewer only on this computer. Files and tokens stay in the browser."""
import argparse
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).parent
FILES = {"/": "Waylog.html", "/whats-new.html": "whats-new.html", "/files.js": "files.js", "/review.js": "review.js", "/atlas.js": "atlas.js"}
for script in ["explore.js", "poster.js", "data/historyEvents.js", *[f"data/world{year}.js"
               for year in (1800, 1900, 1914, 1945, 1960, 2000)]]:
    FILES["/" + script] = script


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
        self.send_header("Content-Type", ("text/html" if self.path in {"/", "/whats-new.html"} else "text/javascript") + "; charset=utf-8")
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
    parser = argparse.ArgumentParser(description="Run the Waylog viewer on this computer.")
    parser.add_argument("--port", type=int, default=0, help="Use a specific local port")
    parser.add_argument("--no-browser", action="store_true")
    args = parser.parse_args()
    with ThreadingHTTPServer(("127.0.0.1", args.port), Viewer) as server:
        url = f"http://127.0.0.1:{server.server_port}/"
        print(f"Open {url} to view your files. Press Ctrl+C to stop.", flush=True)
        if not args.no_browser:
            webbrowser.open(url)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
