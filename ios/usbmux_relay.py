#!/usr/bin/env python3
"""Gives WSL the Windows usbmux service (Apple Devices, 127.0.0.1:27015) on the same local port.

Each connection is carried over the stdin/stdout of a Windows node.exe, so nothing listens on
the network and no firewall rule is needed. USB passthrough (usbipd) stalls app installs.
"""
import asyncio

NODE = "/mnt/c/Program Files/nodejs/node.exe"
BRIDGE = ("const s=require('net').connect(27015,'127.0.0.1');process.stdin.pipe(s);s.pipe(process.stdout);"
          "s.on('close',()=>process.stdin.destroy());s.on('error',()=>process.exit(1))")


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
    child = await asyncio.create_subprocess_exec(
        NODE, "-e", BRIDGE, stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, cwd="/mnt/c")
    await asyncio.gather(pipe(reader, child.stdin), pipe(child.stdout, writer))
    await child.wait()


async def main():
    server = await asyncio.start_server(handle, "127.0.0.1", 27015)
    async with server:
        await server.serve_forever()


asyncio.run(main())
