// A stand-in camera on this computer, for screenshots without hardware.
// node tools/demo-camera.mjs <folder with live.jpg and clip1.jpg, clip2.jpg…>
import { createServer } from "node:http";
import { createHash } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";

const folder = process.argv[2];
const address = "127.0.0.5";
// A loaded clip shows its own picture, if the folder has one.
const live = () => {
  try {
    if (mode === "playback" && selected >= 0) return readFileSync(join(folder, `clip${selected + 1}.jpg`));
  } catch {}
  return readFileSync(join(folder, "live.jpg"));
};

const group = (labels, current) => ({
  currentIndex: current,
  enabled: true,
  value: labels[current],
  items: labels.map((label, index) => ({ index, label })),
});

// One clip for every clipN.jpg in the folder, three at least, newest first.
let count = 3;
while (existsSync(join(folder, `clip${count + 1}.jpg`))) count++;
const clips = Array.from({ length: count }, (_, index) => {
  const fps = ["60", "120", "240", "24"][index % 4];
  const seconds = [41.2, 20.0, 8.4, 63.5, 12.8, 33.1][index % 6];
  const name = `A0001C${String(count + 9 - index).padStart(3, "0")}`;
  return {
    index, name, fps, durationSeconds: seconds, resolution: "4.6K 16:9 (4608x2592)",
    recordTime: `20261228 1${5 - Math.floor(index / 6)}:${String(50 - (index % 6) * 7).padStart(2, "0")}:00`,
    iso: "800", shutter: "180.0°", whiteBalance: "5600K+00.0CC",
    fileSize: `${(seconds * 0.9).toFixed(2)}GB`, totalFrames: Math.round(seconds * Number(fps)),
  };
});
let mode = "live";
let selected = -1;
let playing = false;
let quietUntil = 0;
const sockets = new Set();

const state = () => ({
  activeMode: mode, canAdjustParams: true, voltage: 15.7, reel: "A0001 C013", cameraSn: "DEMO",
  storage: { freeGb: 661, totalGb: 1000 }, thermal: { sensor: 41, soc: 52 },
  recording: { isRecording: false, phase: "standby", profile: "no-pre" },
  webVideoWidth: 1280, webVideoHeight: 720, webVideoFps: 24,
  quickParams: {
    resolution: group(["4.6K 3:2 Open Gate (4608x3072)", "4.6K 16:9 (4608x2592)", "4K 16:9 (4096x2304)", "4K 2:1 (4096x2048)", "3.8K 16:9 (3840x2160)", "3.3K 6:5 (3328x2790)", "3K 1:1 (3072x3072)", "2.7K 8:9 (2743x3086)", "2K 16:9 S16 (2048x1152)"], 1),
    fps: group(["23.976", "24", "25", "29.97", "30", "50", "59.94", "60", "100", "120", "200", "240"], 2),
    shutter: group(["45.0°", "90.0°", "144.0°", "172.8°", "180.0°", "270.0°", "360.0°"], 4),
    iris: group(["1.8", "2.0", "2.8", "4.0", "5.6", "8", "11", "16"], 2),
    iso: group(["400", "640", "800", "1250", "1600"], 2),
    whiteBalance: group(["3200K+00.0CC", "4300K+00.0CC", "5600K+00.0CC", "6500K+00.0CC"], 2),
  },
  playback: {
    files: clips, selectedFile: clips[selected]?.name ?? "", state: playing ? "playing" : "paused",
    currentFrames: 0, totalFrames: clips[selected]?.totalFrames ?? 0, speed: 1,
  },
});

function frame(text) {
  const data = Buffer.from(text);
  const head = data.length < 126 ? Buffer.from([0x81, data.length])
    : data.length < 65536 ? Buffer.from([0x81, 126, data.length >> 8, data.length & 255])
    : Buffer.concat([Buffer.from([0x81, 127, 0, 0, 0, 0]), Buffer.from(Uint32Array.of(data.length).buffer).reverse()]);
  return Buffer.concat([head, data]);
}
const send = (socket, message) => socket.write(frame(JSON.stringify(message)));

const control = createServer((request, response) => {
  let body = "";
  request.on("data", (part) => (body += part));
  request.on("end", () => {
    let answer = { ok: true };
    if (request.url.startsWith("/api/v1/health")) answer = { ok: true, firmwareVersion: "1.3.9", buildDate: "demo" };
    if (request.url.startsWith("/api/v1/settings/output-format") && request.method === "GET") answer = { data: { groups: [] } };
    if (request.url === "/api/v1/mode") {
      mode = JSON.parse(body).mode;
      sockets.forEach((socket) => send(socket, { type: "state.snapshot", data: state() }));
    }
    if (request.url === "/api/v1/playback/commands") {
      const { command, index } = JSON.parse(body);
      if (command === "load_clip") [selected, quietUntil] = [index, Date.now() + 600];
      if (command === "play") playing = true;
      if (command === "pause") playing = false;
      console.log(`playback ${command} ${index ?? ""}`);
      sockets.forEach((socket) => send(socket, { type: "state.snapshot", data: state() }));
    }
    response.writeHead(200, { "Content-Type": "application/json" }).end(JSON.stringify(answer));
  });
});

control.on("upgrade", (request, socket) => {
  const accept = createHash("sha1").update(request.headers["sec-websocket-key"] + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").digest("base64");
  socket.write(`HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ${accept}\r\n\r\n`);
  sockets.add(socket);
  send(socket, { type: "control.granted" });
  send(socket, { type: "state.snapshot", data: state() });
  // Whatever the app says (hello, ping), answer so it knows the link is alive.
  socket.on("data", () => send(socket, { type: "pong" }));
  socket.on("error", () => {});
  socket.on("close", () => sockets.delete(socket));
});

const video = createServer((request, response) => {
  if (!request.url.includes("live.mjpeg")) return response.writeHead(200, { "Content-Type": "image/jpeg" }).end(live());
  response.writeHead(200, { "Content-Type": "multipart/x-mixed-replace; boundary=frame" });
  const timer = setInterval(() => {
    if (Date.now() < quietUntil) return;
    const jpeg = live();
    response.write(`--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpeg.length}\r\n\r\n`);
    response.write(jpeg);
    response.write("\r\n");
  }, 100);
  response.on("close", () => clearInterval(timer));
});

control.listen(80, address, () => video.listen(18081, address, () => console.log(`demo camera on ${address}`)));
