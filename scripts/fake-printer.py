#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
# SPDX-License-Identifier: Apache-2.0
"""Impresora de red falsa (TCP 9100) para pruebas.

Acepta conexiones, vuelca lo recibido a un fichero y resume los comandos
ESC/POS que reconoce (init, alineación, imagen raster, corte, pulso de cajón).

Uso:
    python scripts/fake-printer.py [--port 9100] [--out /tmp/printer.bin]

Desde el emulador Android, la app llega al PC con la IP 10.0.2.2.
"""
import argparse
import socket
import sys
import time


def describe(data: bytes) -> list[str]:
    out = []
    i = 0
    n = len(data)
    while i < n:
        b = data[i]
        if b == 0x1B and i + 1 < n:
            c = data[i + 1]
            if c == 0x40:
                out.append("ESC @ (init)")
                i += 2
                continue
            if c == 0x61 and i + 2 < n:
                out.append(f"ESC a {data[i+2]} (align)")
                i += 3
                continue
            if c == 0x70 and i + 4 < n:
                out.append(f"ESC p {data[i+2]} (cajón pin {2 if data[i+2]==0 else 5})")
                i += 5
                continue
            if c == 0x3D and i + 2 < n:
                i += 3
                continue
            if c in (0x45, 0x2D, 0x4D) and i + 2 < n:
                out.append({0x45: "ESC E", 0x2D: "ESC -", 0x4D: "ESC M"}[c] + f" {data[i+2]}")
                i += 3
                continue
        if b == 0x1D and i + 1 < n:
            c = data[i + 1]
            if c == 0x76 and i + 7 < n and data[i + 2] == 0x30:
                xl, xh, yl, yh = data[i + 4], data[i + 5], data[i + 6], data[i + 7]
                w = (xl | (xh << 8)) * 8
                h = yl | (yh << 8)
                size = (xl | (xh << 8)) * h
                out.append(f"GS v 0 imagen {w}x{h} px ({size} bytes)")
                i += 8 + size
                continue
            if c == 0x56 and i + 2 < n:
                out.append("GS V (corte)")
                # Las funciones B (65 y 66) llevan un byte más: el avance.
                i += 4 if data[i + 2] in (65, 66) else 3
                continue
            if c == 0x21 and i + 2 < n:
                out.append(f"GS ! {data[i+2]:#04x} (tamaño)")
                i += 3
                continue
        if b == 0x0A:
            out.append("LF")
            i += 1
            continue
        # texto
        j = i
        while j < n and data[j] not in (0x1B, 0x1D, 0x0A):
            j += 1
        text = data[i:j].decode("utf-8", "replace")
        if text.strip():
            out.append(f"texto {text!r}")
        i = j
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=9100)
    ap.add_argument("--host", default="0.0.0.0")
    ap.add_argument("--out", default="fake-printer.bin")
    ap.add_argument("--once", action="store_true", help="salir tras la primera conexión")
    args = ap.parse_args()

    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind((args.host, args.port))
    srv.listen(5)
    print(f"[fake-printer] escuchando en {args.host}:{args.port}, volcado en {args.out}", flush=True)
    while True:
        conn, addr = srv.accept()
        conn.settimeout(3.0)
        print(f"[fake-printer] conexión de {addr[0]}:{addr[1]}", flush=True)
        buf = bytearray()
        start = time.time()
        try:
            while True:
                chunk = conn.recv(65536)
                if not chunk:
                    break
                buf += chunk
        except socket.timeout:
            pass
        finally:
            conn.close()
        with open(args.out, "ab") as f:
            f.write(buf)
        print(f"[fake-printer] {len(buf)} bytes en {time.time()-start:.1f}s:", flush=True)
        for line in describe(bytes(buf)):
            print("   ", line, flush=True)
        if args.once:
            return 0


if __name__ == "__main__":
    sys.exit(main())
