import { spawn } from "node:child_process";

import { join } from "node:path";
import { setTimeout as delay } from "node:timers/promises";
import { compare } from "./compare.mjs";

const app = "space.nuvio.webos";
const keys = [
  "trackPreferences",
  "streamBadgeSettings",
  "homeCatalogPrefs",
  "continueWatchingPreferences",
  "playerSettings",
  "installedAddonDisplayNames",
  "layoutPreferences",
  "debridSettings",
  "installedAddonUrls",
  "tmdbSettings",
  "rememberLastProfile",
  "animeSkipSettings",
  "ambientModeSettings",
  "streamPreferences",
  "installedAddonEnabledStates",
  "mdbListSettings",
  "themeSettings",
  "torrentSettings",
  "traktSettings",
  "experienceMode",
  "mediaServerConnections",
  "trailerSettings",
  "pluginSettings",
  "subtitleSettings",
  "calendarPreferences",
];
if (!["capture", "compare"].includes(process.argv[4]) || process.stdout.isTTY)
  throw Error("Run Update-Nuvio.ps1 instead");
const inspector = spawn(
  process.execPath,
  [
    join(process.argv[2], "@webos-tools/cli/bin/ares-inspect.js"),
    "-d",
    process.argv[3],
    app,
  ],
  { windowsHide: true, stdio: ["ignore", "pipe", "ignore"] },
);
let socket;
async function connect() {
  let output = "";
  for await (const chunk of inspector.stdout) {
    output += chunk;
    const port = output.match(/http:\/\/localhost:(\d+)\//)?.[1];
    if (!port) continue;
    const base = "127.0.0.1:" + port;
    const pages = await (await fetch("http://" + base + "/json")).json();
    const page = pages.find((p) =>
      p.url?.startsWith(
        "file:///media/developer/apps/usr/palm/applications/" + app + "/",
      ),
    );
    if (!page) throw Error("No matching player target");
    const path = new URL(page.webSocketDebuggerUrl).pathname;
    socket = new WebSocket("ws://" + base + path);
    await new Promise((ok, fail) => {
      socket.onopen = ok;
      socket.onerror = () => fail(Error("Inspector connection failed"));
    });
    return;
  }
  throw Error("Inspector stopped");
}
let seq = 0;
function evaluate(expression) {
  return new Promise((resolve, reject) => {
    const id = ++seq;
    socket.onmessage = ({ data }) => {
      const msg = JSON.parse(data);
      if (msg.id !== id) return;
      if (msg.result?.exceptionDetails || !msg.result?.result)
        return reject(Error("TV settings access failed"));
      resolve(msg.result.result.value);
    };
    socket.send(
      JSON.stringify({
        id,
        method: "Runtime.evaluate",
        params: { expression, returnByValue: true },
      }),
    );
  });
}
async function capture() {
  return await evaluate(`(()=>{
    const s=localStorage;
    const values=Object.fromEntries(${JSON.stringify(keys)}.filter(k=>s.getItem(k)!==null).map(k=>[k,s.getItem(k)]));
    return {app:${JSON.stringify(app)},profile:s.getItem("activeProfileId"),signedIn:!!s.getItem("access_token")&&s.getItem("is_anonymous_session")!=="1",values};
  })()`);
}
async function main() {
  await connect();
  const current = await capture();
  if (process.argv[4] === "compare") {
    let data = "";
    process.stdin.setEncoding("utf8");
    for await (const part of process.stdin) data += part;
    const before = JSON.parse(data);
    if (before.app !== app) throw Error("Wrong backup");
    return compare(before, current, keys);
  }
  if (!current.values.playerSettings || !current.profile)
    throw Error("Player settings or profile missing");
  return current;
}
try {
  const result = await Promise.race([
    main(),
    delay(20000).then(() => {
      throw Error("timeout");
    }),
  ]);
  await new Promise((resolve) =>
    process.stdout.write(JSON.stringify(result), resolve),
  );
} catch {
  console.error(
    "Could not verify Nuvio preferences. Check the TV connection and active profile.",
  );
  process.exitCode = 1;
} finally {
  socket?.close();
  inspector.kill();
  process.exit(process.exitCode ?? 0);
}
