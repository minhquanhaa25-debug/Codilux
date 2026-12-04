#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Máy chủ chia sẻ sách đơn giản cho iPhone (a-Shell / iSH / Pythonista).

Cách dùng trên iPhone:
    python3 iphone_book_server.py            # chia sẻ thư mục hiện tại, cổng 8080
    python3 iphone_book_server.py --dir Books --port 8080

Sau khi chạy, màn hình sẽ in ra địa chỉ dạng:
    http://192.168.1.23:8080

Nhập địa chỉ đó vào BookReader (Android) -> biểu tượng Đồng bộ (⟳) -> Đồng bộ.

Giao thức:
    GET /list          -> JSON mảng tên file EPUB/PDF
    GET /files/<name>  -> nội dung file
    GET /              -> trang HTML liệt kê file (BookReader cũng đọc được)
"""

import argparse
import json
import os
import socket
import sys
import urllib.parse
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

# Console Windows mặc định không phải UTF-8; iPhone/iSH thì có.
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

BOOK_EXTENSIONS = (".epub", ".pdf")


def lan_ip() -> str:
    """Lấy IP LAN của iPhone (không thực sự gửi dữ liệu ra ngoài)."""
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"


def book_files(root: str):
    try:
        names = os.listdir(root)
    except OSError:
        return []
    return sorted(
        n for n in names
        if n.lower().endswith(BOOK_EXTENSIONS) and os.path.isfile(os.path.join(root, n))
    )


class BookHandler(SimpleHTTPRequestHandler):
    root = "."

    def translate_path(self, path):
        # Cho phép phục vụ file có dấu tiếng Việt và khoảng trắng.
        path = urllib.parse.urlparse(path).path
        path = urllib.parse.unquote(path)
        path = path.split("?", 1)[0].split("#", 1)[0]
        parts = [p for p in path.split("/") if p not in ("", ".", "..")]
        return os.path.join(self.root, *parts)

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        route = urllib.parse.unquote(parsed.path)

        if route == "/list":
            body = json.dumps(book_files(self.root), ensure_ascii=False).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return

        if route == "/" or route == "":
            rows = []
            for name in book_files(self.root):
                href = "/files/" + urllib.parse.quote(name)
                rows.append(f'<li><a href="{href}">{name}</a></li>')
            html = (
                "<!doctype html><meta charset='utf-8'>"
                "<h3>BookReader - Sách trên iPhone</h3>"
                f"<ul>{''.join(rows)}</ul>"
                "<p>Nhập địa chỉ này vào BookReader rồi bấm Đồng bộ.</p>"
            ).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(html)))
            self.end_headers()
            self.wfile.write(html)
            return

        if route.startswith("/files/"):
            # Bỏ tiền tố /files/ để translate_path tìm đúng file trong thư mục sách.
            self.path = "/" + route[len("/files/"):]
            return super().do_GET()

        self.send_error(404, "Not found")

    def log_message(self, fmt, *args):
        print("[server]", fmt % args)


def main():
    parser = argparse.ArgumentParser(description="Chia sẻ sách EPUB/PDF qua Wi-Fi")
    parser.add_argument("--dir", default=".", help="thư mục chứa sách (mặc định: hiện tại)")
    parser.add_argument("--port", type=int, default=8080, help="cổng (mặc định 8080)")
    args = parser.parse_args()

    root = os.path.abspath(os.path.expanduser(args.dir))
    BookHandler.root = root

    ip = lan_ip()
    print("=" * 48)
    print(" BookReader - máy chủ sách trên iPhone")
    print("=" * 48)
    print(f" Thư mục : {root}")
    print(f" Số sách : {len(book_files(root))}")
    print(f" Địa chỉ : http://{ip}:{args.port}")
    print(" Nhập địa chỉ trên vào app BookReader -> Đồng bộ")
    print(" Giữ app này mở trong lúc đồng bộ (iOS sẽ tạm dừng app ở nền).")
    print("=" * 48)

    server = ThreadingHTTPServer(("0.0.0.0", args.port), BookHandler)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nĐã dừng máy chủ.")


if __name__ == "__main__":
    main()
