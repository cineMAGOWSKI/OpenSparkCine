// Kopiuje używane moduły OpenCine (Apache-2.0) do projektu i generuje klasę R dla zasobów monitor-ui.
// Użycie: node tools/sync-opencine.mjs <ścieżka-do-checkoutu-OpenCine>
import fs from "node:fs";
import path from "node:path";

const source = process.argv[2];
if (!source) throw new Error("usage: node tools/sync-opencine.mjs <OpenCine checkout>");
const root = path.resolve(import.meta.dirname, "..");
const android = path.join(source, "Android");

function copy(from, to) {
  fs.rmSync(to, { recursive: true, force: true });
  fs.cpSync(from, to, { recursive: true });
}

for (const [module, target] of [["core", "opencine-core"], ["media", "opencine-media"]]) {
  copy(path.join(android, module, "src/main"), path.join(root, target, "src/main"));
  for (const file of ["LICENSE", "NOTICE"]) fs.copyFileSync(path.join(source, file), path.join(root, target, file));
}

const ui = path.join(android, "monitor-ui/src/main");
const target = path.join(root, "opencine-monitor-ui");
copy(path.join(ui, "kotlin"), path.join(target, "src/upstream/kotlin"));
const resources = path.join(target, "src/upstream/resources/monitor-ui");
for (const dir of ["drawable", "font", "values"]) copy(path.join(ui, "res", dir), path.join(resources, dir));
for (const file of ["LICENSE", "NOTICE", "THIRD-PARTY-NOTICES.md"]) fs.copyFileSync(path.join(source, file), path.join(target, file));

// Android: the module as it is, resources and assets included.
copy(ui, path.join(root, "opencine-monitor-ui-android/src/main"));

// ---- dostosowanie do desktopu: tylko to, czego nie da się załatwić shimem ----
const code = path.join(target, "src/upstream/kotlin/com/opencapture/monitorui");
// Zastąpione w src/shim (Backdrop, RecordLamp) albo dotyczące sprzętu telefonu/zegarka.
for (const file of ["MonitorBackdrop.kt", "MonitorRecordLamp.kt", "MonitorPhotoBackdrop.kt", "MonitorZoomRuler.kt",
  "wrist/MonitorWristScreen.kt", "livestream/LiveStreamViews.kt"]) {
  fs.rmSync(path.join(code, file));
}
function patch(file, edit) {
  const full = path.join(code, file);
  const before = fs.readFileSync(full, "utf8").replace(/\r\n/g, "\n");
  const after = edit(before);
  if (after === before) throw new Error(`patch nie pasuje: ${file}`);
  fs.writeFileSync(full, after);
}
// Komputer nie ma czujnika grawitacji.
patch("MonitorDeviceTilt.kt", (text) => text.slice(0, text.lastIndexOf("@Composable", text.indexOf("fun rememberMonitorDeviceTilt"))) +
  "@Composable\nfun rememberMonitorDeviceTilt(enabled: Boolean, portrait: Boolean): MonitorDeviceTilt? = null\n");
patch("MonitorDeviceTilt.kt", (text) => text.replace(/^import (android\.|androidx\.compose\.ui\.platform\.LocalContext).*\n/gm, ""));
patch("MonitorTheme.kt", (text) => text.replace("import android.graphics.Paint\n", ""));
// motionEvent to na Androidzie składowa PointerEvent; tu jest rozszerzeniem z shimu.
patch("MonitorAssistPalette.kt", (text) => text.replace("\nimport ", "\nimport androidx.compose.ui.input.pointer.motionEvent\nimport "));
// Komputer nie ma wcięcia w ekranie.
patch("MonitorCompactTelemetryRow.kt", (text) => text.replace(/fun rememberMonitorTopCutout\(\): MonitorRect\? \{[\s\S]*?\n\}\n/,
  "fun rememberMonitorTopCutout(): MonitorRect? = null\n"));
// Ścieżka cienia dla Androida < 31.
patch("MonitorTheme.kt", (text) => text.replace(/\n        \} else \{\n            val shadow = Paint\([\s\S]*?\n            \}\n        \}\n    \}\n    \.padding/,
  "\n        } else {\n            onDrawWithContent { drawContent() }\n        }\n    }\n    .padding"));
for (const file of ["MonitorBatteryOutline.kt", "MonitorCommandDashboard.kt"]) {
  patch(file, (text) => text.replace(/\s*platformStyle = PlatformTextStyle\(includeFontPadding = false\),/g, ""));
}

const names = (dir) => fs.readdirSync(path.join(resources, dir)).map((f) => f.replace(/\.[^.]+$/, "")).sort();
const strings = [...fs.readFileSync(path.join(resources, "values/strings.xml"), "utf8").matchAll(/<string name="([^"]+)"/g)].map((m) => m[1]);
const table = (kind, list, base) =>
  `    public object ${kind} {\n${list.map((n, i) => `        public const val ${n}: Int = ${base + i}`).join("\n")}\n` +
  `        internal val names: List<String> = listOf(${list.map((n) => `"${n}"`).join(", ")})\n    }\n`;
const r = `// Wygenerowane przez tools/sync-opencine.mjs — nie edytować.\npackage com.opencapture.monitorui\n\npublic object R {\n` +
  table("drawable", names("drawable"), 0x10000) + table("font", names("font"), 0x20000) + table("string", strings, 0x30000) + `}\n`;
fs.mkdirSync(path.join(target, "src/generated/kotlin"), { recursive: true });
fs.writeFileSync(path.join(target, "src/generated/kotlin/R.kt"), r);
console.log(`drawables ${names("drawable").length}, fonts ${names("font").length}, strings ${strings.length}`);
