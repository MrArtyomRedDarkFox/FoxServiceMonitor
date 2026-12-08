"""Local-only demo target. Do not expose the mode switch to the internet."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import time

mode = 'up'
MODES = {'up', 'down', 'error', 'invalid', 'slow'}

class Handler(BaseHTTPRequestHandler):
    def reply(self, code, data):
        body = data if isinstance(data, bytes) else json.dumps(data).encode()
        self.send_response(code)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        try:
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def do_GET(self):
        if self.path != '/actuator/health':
            return self.reply(404, {'error': 'not found'})
        current = mode
        if current == 'slow':
            time.sleep(8)
        if current == 'down':
            return self.reply(503, {'status': 'DOWN'})
        if current == 'error':
            return self.reply(500, {'error': 'internal error'})
        if current == 'invalid':
            return self.reply(200, b'not json')
        return self.reply(200, {'status': 'UP'})

    def do_POST(self):
        global mode
        new = self.path.removeprefix('/mode/')
        if not self.path.startswith('/mode/') or new not in MODES:
            return self.reply(400, {'error': 'unknown mode'})
        mode = new
        return self.reply(200, {'mode': mode})

if __name__ == '__main__':
    ThreadingHTTPServer(('0.0.0.0', 8081), Handler).serve_forever()
