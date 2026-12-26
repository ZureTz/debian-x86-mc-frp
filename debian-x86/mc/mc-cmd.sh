#!/usr/bin/env python3
import socket
import struct
import sys

ENV_FILE = "/home/mc/server/.rcon_env"
cfg = {}
with open(ENV_FILE, "r", encoding="utf-8") as f:
    for line in f:
        line = line.strip()
        if line and "=" in line and not line.startswith("#"):
            k, v = line.split("=", 1)
            cfg[k.strip()] = v.strip()

if len(sys.argv) < 2:
    print("Usage: mc-cmd.sh <command>", file=sys.stderr)
    sys.exit(1)

cmd = " ".join(sys.argv[1:])
host = cfg.get("RCON_HOST", "127.0.0.1")
port = int(cfg.get("RCON_PORT", "25575"))
password = cfg["RCON_PASSWORD"]


def send_pkt(sock, req_id, ptype, payload):
    data = struct.pack("<ii", req_id, ptype) + payload.encode("utf-8") + b"\x00\x00"
    sock.sendall(struct.pack("<i", len(data)) + data)


def recv_pkt(sock):
    raw_len = b""
    while len(raw_len) < 4:
        chunk = sock.recv(4 - len(raw_len))
        if not chunk:
            raise EOFError("RCON connection closed")
        raw_len += chunk
    length = struct.unpack("<i", raw_len)[0]
    buf = b""
    while len(buf) < length:
        chunk = sock.recv(length - len(buf))
        if not chunk:
            raise EOFError("RCON truncated packet")
        buf += chunk
    req_id, ptype = struct.unpack("<ii", buf[:8])
    body = buf[8:-2].decode("utf-8", errors="replace")
    return req_id, ptype, body


with socket.create_connection((host, port), timeout=10) as s:
    send_pkt(s, 1, 3, password)
    rid, _, _ = recv_pkt(s)
    if rid == -1:
        print("RCON authentication failed", file=sys.stderr)
        sys.exit(2)
    send_pkt(s, 2, 2, cmd)
    _, _, out = recv_pkt(s)
    if out:
        print(out)
