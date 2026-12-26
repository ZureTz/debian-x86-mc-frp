#!/usr/bin/env python3
"""End-to-end Minecraft Java Edition Server List Ping (SLP) TCP probe."""
import json
import socket
import struct
import sys
import time


def pack_varint(v):
    out = bytearray()
    while True:
        b = v & 0x7F
        v >>= 7
        out.append(b | 0x80 if v else b)
        if not v:
            return bytes(out)


def read_varint(sock):
    num = 0
    for i in range(5):
        raw = sock.recv(1)
        if not raw:
            raise EOFError("EOF reading varint")
        b = raw[0]
        num |= (b & 0x7F) << (7 * i)
        if not (b & 0x80):
            return num
    raise ValueError("VarInt too big")


def recv_exact(sock, n):
    buf = bytearray()
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise EOFError("EOF reading packet payload")
        buf.extend(chunk)
    return bytes(buf)


def send_pkt(sock, pid, data=b""):
    body = pack_varint(pid) + data
    sock.sendall(pack_varint(len(body)) + body)


def main():
    if len(sys.argv) < 2:
        print(f"Usage: {sys.argv[0]} <host> [port]", file=sys.stderr)
        sys.exit(1)

    host = sys.argv[1]
    port = int(sys.argv[2]) if len(sys.argv) > 2 else 25565

    t0 = time.monotonic()
    with socket.create_connection((host, port), timeout=10) as s:
        t_conn = (time.monotonic() - t0) * 1000
        host_b = host.encode("utf-8")
        handshake = (
            pack_varint(779)
            + pack_varint(len(host_b))
            + host_b
            + struct.pack(">H", port)
            + pack_varint(1)
        )
        send_pkt(s, 0x00, handshake)
        send_pkt(s, 0x00)
        _ = read_varint(s)
        _ = read_varint(s)
        payload = recv_exact(s, read_varint(s)).decode("utf-8")

        t1 = time.monotonic()
        send_pkt(s, 0x01, struct.pack(">q", int(time.time() * 1000)))
        _ = read_varint(s)
        _ = read_varint(s)
        _ = recv_exact(s, 8)
        t_ping = (time.monotonic() - t1) * 1000

    info = json.loads(payload)
    print(f"SLP OK host={host}:{port} tcp_connect={t_conn:.1f}ms mc_ping_rtt={t_ping:.1f}ms")
    print(json.dumps(info, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
