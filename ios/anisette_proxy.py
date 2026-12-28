#!/usr/bin/env python3
"""Local pass-through to an anisette server that fixes one value in /v3/client_info.

Apple rejects the sign-in (-29004) when the OS is spelled "macOS;" there (xtool issue 538).
Only anisette (device identity) requests pass through here, never the Apple ID or password.
"""
import asyncio
import json
import sys
import urllib.request

UPSTREAM = "mac-ani.jkcoxson.com"


def client_info():
    # The server's front end refuses urllib's default agent.
    request = urllib.request.Request(f"https://{UPSTREAM}/v3/client_info", headers={"User-Agent": "xtool"})
    with urllib.request.urlopen(request, timeout=20) as reply:
        data = json.load(reply)
    data["client_info"] = data["client_info"].replace("<macOS;", "<Mac OS X;")
    return json.dumps(data).encode()


async def pipe(reader, writer):
    try:
        while chunk := await reader.read(65536):
            writer.write(chunk)
            await writer.drain()
    except ConnectionError:
        pass
    finally:
        writer.close()


async def handle(reader, writer):
    try:
        head = (await reader.readuntil(b"\r\n\r\n")).decode("latin-1").split("\r\n")
        path = head[0].split(" ")[1]
        if path.split("?")[0].endswith("/v3/client_info"):
            body = await asyncio.to_thread(client_info)
            writer.write(b"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n"
                         b"Content-Length: %d\r\n\r\n" % len(body) + body)
            await writer.drain()
            writer.close()
            return
        upgrade = any(line.lower().startswith("upgrade:") for line in head)
        lines = [head[0], f"Host: {UPSTREAM}"]
        lines += [l for l in head[1:] if l and not l.lower().startswith(("host:",) if upgrade else ("host:", "connection:"))]
        if not upgrade:
            lines.append("Connection: close")
        up_reader, up_writer = await asyncio.open_connection(UPSTREAM, 443, ssl=True)
        up_writer.write(("\r\n".join(lines) + "\r\n\r\n").encode("latin-1"))
        await asyncio.gather(pipe(reader, up_writer), pipe(up_reader, writer))
    except (asyncio.IncompleteReadError, OSError) as error:
        print(f"anisette proxy: {error}", file=sys.stderr)
        writer.close()


async def main():
    server = await asyncio.start_server(handle, "127.0.0.1", 6969)
    async with server:
        await server.serve_forever()


asyncio.run(main())
