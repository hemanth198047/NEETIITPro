#!/usr/bin/env node
/**
 * NEETIITPro launcher. One command builds everything that is needed and starts the application.
 *   node scripts/run.mjs start    check tools -> database -> compile backend -> install + build web -> start -> wait until ready -> open the browser
 *   node scripts/run.mjs stop     stop the application
 *   node scripts/run.mjs status   is it running, and is it healthy
 *   node scripts/run.mjs build    compile backend and web only
 * Options: --no-browser (or NO_BROWSER=1), --skip-web (reuse the last web build). Works the same on Windows, macOS and Linux.
 * Settings come from the environment, then a .env file, then defaults (see .env.example).
 */
import { spawn, spawnSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import readline from "node:readline";
import { fileURLToPath } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const IS_WIN = process.platform === "win32";
const RUN_DIR = path.join(ROOT, ".run");
const PID_FILE = path.join(RUN_DIR, "backend.pid");
const LOG_FILE = path.join(RUN_DIR, "backend.log");
fs.mkdirSync(RUN_DIR, { recursive: true }); // always exists, including on a fresh checkout
const args = process.argv.slice(2);
const command = args.find((a) => !a.startsWith("--")) ?? "start";
const flag = (n) => args.includes(`--${n}`);

// ------------------------------------------------------------------ settings
function readDotEnv() {
  const file = path.join(ROOT, ".env"); const out = {};
  if (!fs.existsSync(file)) return out;
  for (const line of fs.readFileSync(file, "utf8").split(/\r?\n/)) {
    const m = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*?)\s*$/); if (!m) continue;
    out[m[1]] = m[2].replace(/\s+#.*$/, "").replace(/^["']|["']$/g, "");
  }
  return out;
}
const DEFAULTS = { APP_ENV: "dev", PORT: "8080", DB_URL: "jdbc:postgresql://localhost:5432/neetiitpro", DB_USER: "neetiitpro", DB_PASSWORD: "neetiitpro_dev_only" };
const ENV = { ...DEFAULTS, ...readDotEnv(), ...process.env };
// A .env (or environment) left over from the previous project name would point at a database that no longer exists. Ignore those values.
const OLD_NAME = new RegExp(["aro", "han"].join(""), "i");
const STALE_KEYS = ["DB_URL", "DB_USER", "DB_PASSWORD"].filter((k) => OLD_NAME.test(String(ENV[k] ?? "")));
if (STALE_KEYS.length) { for (const k of ["DB_URL", "DB_USER", "DB_PASSWORD"]) ENV[k] = DEFAULTS[k]; }
ENV.SEED_DIR = ENV.SEED_DIR || path.join(ROOT, "content", "seed");
ENV.WEB_DIST = ENV.WEB_DIST || path.join(ROOT, "frontend", "web", "dist");
const PORT = Number(ENV.PORT);
const BASE = `http://localhost:${PORT}`;

// ------------------------------------------------------------------ small helpers
let step = 0; const TOTAL = 6;
const say = (m) => console.log(m);
const head = (m) => console.log(`\n[${++step}/${TOTAL}] ${m}`);
function fail(msg, hint) { console.error(`\nERROR: ${msg}`); if (hint) console.error(hint); process.exit(1); }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function run(cmd, a, opts = {}) { // npm needs a shell on Windows because it is a .cmd file
  const r = spawnSync(cmd, a, { cwd: ROOT, stdio: "inherit", shell: IS_WIN && opts.shell !== false && cmd === "npm", env: ENV, ...opts });
  return r.status ?? 1;
}
function capture(cmd, a) { const r = spawnSync(cmd, a, { cwd: ROOT, encoding: "utf8", env: ENV, shell: false }); return { code: r.status, out: (r.stdout ?? "") + (r.stderr ?? ""), missing: r.error?.code === "ENOENT" }; }

/** Reads a line. With hidden=true each typed character shows as "*", Backspace works, and Ctrl+C quits. Needs a real terminal. */
function ask(question, hidden = false) {
  return new Promise((resolve) => {
    const stdin = process.stdin; process.stdout.write(question);
    if (!hidden || !stdin.isTTY) {
      const rl = readline.createInterface({ input: stdin, output: process.stdout }); rl.question("", (a) => { rl.close(); resolve(a); }); return;
    }
    let buf = ""; stdin.setRawMode(true); stdin.resume(); stdin.setEncoding("utf8");
    const onData = (chunk) => {
      for (const c of chunk) {
        if (c === "\r" || c === "\n") { stdin.setRawMode(false); stdin.pause(); stdin.removeListener("data", onData); process.stdout.write("\n"); return resolve(buf); }
        if (c === "\u0003") { process.stdout.write("\n"); process.exit(130); }
        if (c === "\u007f" || c === "\b") { if (buf.length) { buf = buf.slice(0, -1); process.stdout.write("\b \b"); } continue; }
        if (c >= " ") { buf += c; process.stdout.write("*"); }
      }
    };
    stdin.on("data", onData);
  });
}

function httpGet(url, timeout = 1500) {
  return new Promise((resolve) => {
    const req = http.get(url, { timeout }, (res) => { let b = ""; res.on("data", (d) => (b += d)); res.on("end", () => resolve({ status: res.statusCode, body: b })); });
    req.on("error", () => resolve(null)); req.on("timeout", () => { req.destroy(); resolve(null); });
  });
}

function pidAlive(pid) { try { process.kill(pid, 0); return true; } catch { return false; } }
function readPid() { try { const p = Number(fs.readFileSync(PID_FILE, "utf8").trim()); return Number.isInteger(p) && p > 0 ? p : null; } catch { return null; } }
function killTree(pid) {
  if (IS_WIN) spawnSync("taskkill", ["/PID", String(pid), "/T", "/F"], { stdio: "ignore" });
  else { try { process.kill(pid, "SIGTERM"); } catch { /* already gone */ } }
}

async function stopRunning(quiet = false) {
  const pid = readPid();
  if (!pid || !pidAlive(pid)) { fs.rmSync(PID_FILE, { force: true }); if (!quiet) say("NEETIITPro is not running."); return false; }
  killTree(pid);
  for (let i = 0; i < 40 && pidAlive(pid); i++) await sleep(250);
  if (pidAlive(pid)) { try { process.kill(pid, "SIGKILL"); } catch { /* ignore */ } }
  fs.rmSync(PID_FILE, { force: true });
  if (!quiet) say("Stopped.");
  return true;
}

// ------------------------------------------------------------------ 1. tools
function checkTools() {
  head("Checking tools");
  const node = Number(process.versions.node.split(".")[0]);
  if (node < 20) fail(`Node.js ${process.versions.node} is too old.`, "Install Node.js 20 or newer (LTS) from https://nodejs.org and run this again.");
  say(`  Node.js ${process.versions.node}: ok`);
  const j = capture("java", ["-version"]);
  if (j.missing) fail("Java was not found.", "Install a JDK 21 (for example Eclipse Temurin 21 from https://adoptium.net), make sure `java` is on your PATH, then run this again.");
  const major = Number((j.out.match(/version "(\d+)/) ?? [])[1]);
  if (!major || major < 21) fail(`Java ${major || "?"} found; version 21 or newer is required.`, "Install JDK 21 (https://adoptium.net) and make it the java on your PATH.");
  if (capture("javac", ["-version"]).missing) fail("Found a Java runtime but no compiler (javac).", "Install the full JDK 21, not only the JRE.");
  say(`  Java ${major} (JDK): ok`);
}

// ------------------------------------------------------------------ 2. database
const pgJar = () => { const f = fs.readdirSync(path.join(ROOT, "backend", "libs")).find((n) => /^postgresql.*\.jar$/.test(n)); if (!f) fail("The PostgreSQL driver jar is missing from backend/libs."); return path.join("backend", "libs", f); };
function dbTool(mode, extraEnv = {}) {
  const r = spawnSync("java", ["-Duser.timezone=UTC", "-cp", pgJar(), path.join("scripts", "DbSetup.java"), mode, ENV.DB_URL], { cwd: ROOT, encoding: "utf8", env: { ...ENV, SETUP_APP_USER: ENV.DB_USER, SETUP_APP_PASSWORD: ENV.DB_PASSWORD, ...extraEnv } });
  return { code: r.status, out: ((r.stdout ?? "") + (r.stderr ?? "")).trim() };
}

const target = () => `database "${ENV.DB_URL.split("/").pop()}" on ${ENV.DB_URL.replace(/^jdbc:postgresql:\/\//, "").split("/")[0]} as user "${ENV.DB_USER}"`;
const notUp = (r) => r.code === 2 || (r.code === 5 && /starting up|shutting down|reset/i.test(r.out));
function dockerOwnsDatabase() { const r = capture("docker", ["ps", "--filter", "name=neetiitpro-db", "--format", "{{.Names}}"]); return !r.missing && r.out.includes("neetiitpro-db"); }

async function ensureDatabase() {
  head("Preparing the database");
  if (STALE_KEYS.length) say(`  Note: your .env (or environment) still used the previous project name for ${STALE_KEYS.join(", ")}. Ignoring it and using the NEETIITPro defaults. You can delete the old .env file.`);
  say(`  Using ${target()}`);
  let r = dbTool("check");
  if (notUp(r)) {
    const docker = capture("docker", ["--version"]);
    if (!docker.missing && fs.existsSync(path.join(ROOT, "infra", "docker-compose.yml"))) {
      say("  PostgreSQL is not running; starting it with Docker (infra/docker-compose.yml). The first time this downloads PostgreSQL, so please wait...");
      if (run("docker", ["compose", "-f", path.join("infra", "docker-compose.yml"), "up", "-d"], { shell: false }) !== 0) say("  Docker could not start PostgreSQL (is Docker Desktop running?).");
    }
    for (let i = 0; i < 45 && notUp((r = dbTool("check"))); i++) { if (i === 0) say("  Waiting for PostgreSQL to accept connections..."); await sleep(2000); }
    if (notUp(r)) fail("PostgreSQL is not running or not reachable at " + ENV.DB_URL.replace(/\/[^/]*$/, "") + ".",
      "Easiest: install Docker Desktop and run this again; it starts PostgreSQL for you and no password is needed.\nOr install PostgreSQL 16 (https://www.postgresql.org/download/), start its service, then run this again.");
  }
  if (r.code === 3) {
    say(`  The role "${ENV.DB_USER}" or the database does not exist yet; creating it now.`);
    // 1) credentials we may already know (no typing needed): explicit settings, the app role itself, or the Docker container's own superuser
    const known = [];
    if (ENV.PG_ADMIN_PASSWORD) known.push([ENV.PG_ADMIN_USER || "postgres", ENV.PG_ADMIN_PASSWORD]);
    if (dockerOwnsDatabase() || !known.length) known.push([DEFAULTS.DB_USER, DEFAULTS.DB_PASSWORD]);
    known.push([ENV.DB_USER, ENV.DB_PASSWORD]);
    for (const [u, pw] of known) { r = dbTool("provision", { SETUP_ADMIN_USER: u, SETUP_ADMIN_PASSWORD: pw }); if (r.code === 0) { say("  " + r.out.split("\n").join("\n  ")); break; } if (r.code !== 6) break; }
    // 2) otherwise ask for the password of a PostgreSQL administrator account
    if (r.code !== 0 && r.code === 6) {
      if (!process.stdin.isTTY) fail("A PostgreSQL administrator login is needed to create the database.", "Set PG_ADMIN_USER and PG_ADMIN_PASSWORD, or use Docker Desktop (no password needed), then run this again.");
      say("\n  I could not log in automatically. If you installed PostgreSQL yourself, enter the password you chose for its \"postgres\" user.");
      say("  If you did NOT install PostgreSQL yourself, press Ctrl+C, install Docker Desktop and run this again: then no password is needed.");
      for (let attempt = 0; attempt < 3; attempt++) {
        const adminUser = ENV.PG_ADMIN_USER || "postgres";
        let pw = ""; while (!pw) { pw = await ask(`  Password for PostgreSQL user "${adminUser}": `, true); if (!pw) say("  The password cannot be empty."); }
        r = dbTool("provision", { SETUP_ADMIN_USER: adminUser, SETUP_ADMIN_PASSWORD: pw });
        if (r.code === 0) { say("  " + r.out.split("\n").join("\n  ")); break; }
        if (r.code !== 6) fail("Could not create the database.\n" + r.out);
        say("  That password was not accepted.");
      }
    }
    if (r.code !== 0) fail("Could not create the database.\n" + r.out, "See START_HERE.md, section 2, to create it by hand.");
    r = dbTool("check");
  }
  if (r.code !== 0) fail("Cannot connect to the database.\n" + r.out, "Check DB_URL, DB_USER and DB_PASSWORD in your .env file (or delete the .env file to use the defaults).");
  say(`  ${r.out}`);
}

// ------------------------------------------------------------------ 3. backend
function buildBackend() {
  head("Compiling the backend");
  if (run("java", [path.join("backend", "Build.java")], { shell: false }) !== 0) fail("The backend did not compile (see the messages above).");
  const main = path.join(ROOT, "backend", "build", "classes", "app", "neetiitpro", "App.class");
  if (!fs.existsSync(main)) fail("The build finished but app/neetiitpro/App.class is missing.", "Delete the backend/build folder and run this again.");
  say("  Backend compiled.");
}

// ------------------------------------------------------------------ 4. web
function buildWeb() {
  head("Installing and building the web app");
  const dir = path.join(ROOT, "frontend", "web");
  if (flag("skip-web") && fs.existsSync(path.join(ENV.WEB_DIST, "index.html"))) { say("  Reusing the previous web build (--skip-web)."); return; }
  const lock = crypto.createHash("sha256").update(fs.readFileSync(path.join(dir, "package-lock.json"))).digest("hex");
  const stamp = path.join(RUN_DIR, "web-lock.sha");
  const have = fs.existsSync(path.join(dir, "node_modules")) && fs.existsSync(stamp) && fs.readFileSync(stamp, "utf8") === lock;
  if (!have) {
    say("  Installing web dependencies (first run takes a minute)...");
    if (run("npm", ["ci", "--no-audit", "--no-fund"], { cwd: dir }) !== 0) fail("npm could not install the web dependencies.", "Check your internet connection, then run this again.");
    fs.writeFileSync(stamp, lock);
  } else say("  Web dependencies are up to date.");
  say("  Building the web app...");
  if (run("npm", ["run", "build"], { cwd: dir }) !== 0) fail("The web app did not build (see the messages above).");
  if (!fs.existsSync(path.join(ENV.WEB_DIST, "index.html"))) fail("The web build finished but produced no index.html.");
  say("  Web app built.");
}

// ------------------------------------------------------------------ 5. start
async function startBackend() {
  head("Starting NEETIITPro");
  fs.mkdirSync(RUN_DIR, { recursive: true });
  await stopRunning(true); // a fresh start always replaces a running copy, so the new build is what runs
  const other = await httpGet(`${BASE}/api/v1/health`);
  if (other) fail(`Port ${PORT} is already used by another program.`, `Close it, or set PORT=<another number> in a file named .env in ${ROOT}, then run this again.`);
  // run from a private copy so rebuilding never touches the files of a running server (Windows locks them)
  const rt = path.join(RUN_DIR, "runtime"); fs.rmSync(rt, { recursive: true, force: true });
  fs.cpSync(path.join(ROOT, "backend", "build", "classes"), path.join(rt, "classes"), { recursive: true });
  fs.cpSync(path.join(ROOT, "backend", "build", "lib"), path.join(rt, "lib"), { recursive: true });
  const cp = [path.join(rt, "classes"), path.join(rt, "lib", "*")].join(path.delimiter);
  const log = fs.openSync(LOG_FILE, "a");
  let exited = false;
  const child = spawn("java", ["-Duser.timezone=UTC", "-cp", cp, "app.neetiitpro.App"], { cwd: ROOT, env: ENV, detached: true, stdio: ["ignore", log, log], windowsHide: true });
  child.on("exit", () => { exited = true; });
  child.unref(); fs.writeFileSync(PID_FILE, String(child.pid));
  say("  Starting the server and applying database migrations...");
  for (let i = 0; i < 180; i++) {
    if (exited) break;
    const r = await httpGet(`${BASE}/api/v1/ready`);
    if (r?.status === 200) { say("  Server is ready."); return; }
    await sleep(500);
  }
  const tail = fs.readFileSync(LOG_FILE, "utf8").trim().split(/\r?\n/).slice(-25).join("\n");
  await stopRunning(true);
  fail("The server did not become ready.", `Last lines of ${LOG_FILE}:\n${tail}`);
}

function openBrowser(url) {
  if (flag("no-browser") || ENV.NO_BROWSER === "1") return;
  try {
    if (IS_WIN) spawn("cmd", ["/c", "start", "", url], { detached: true, stdio: "ignore", windowsHide: true }).unref();
    else spawn(process.platform === "darwin" ? "open" : "xdg-open", [url], { detached: true, stdio: "ignore" }).on("error", () => undefined).unref();
  } catch { /* the address is printed anyway */ }
}

// ------------------------------------------------------------------ commands
async function main() {
  if (command === "stop") { await stopRunning(); return; }
  if (command === "status" || command === "health") {
    const pid = readPid(); const h = await httpGet(`${BASE}/api/v1/health`); const r = await httpGet(`${BASE}/api/v1/ready`);
    say(h ? `health: ${h.body}` : "health: unreachable"); say(r ? `ready:  ${r.body}` : "ready:  unreachable");
    say(pid && pidAlive(pid) ? `process: running (pid ${pid})` : "process: not running (as far as this launcher knows)");
    process.exit(h && r?.status === 200 ? 0 : 1);
  }
  if (command !== "start" && command !== "build" && command !== "restart") fail(`Unknown command "${command}".`, "Use: start, stop, status or build.");
  say(`NEETIITPro ${command === "build" ? "build" : "launcher"}  (folder: ${ROOT})`);
  checkTools();
  if (command !== "build") await ensureDatabase(); else head("Preparing the database (skipped for build only)");
  buildBackend();
  buildWeb();
  if (command === "build") { say("\nBuild finished. Start with: node scripts/run.mjs start"); return; }
  await startBackend();
  head("Opening the application");
  say(`\n  NEETIITPro is running at ${BASE}`);
  say("  Sign in with a development account (password NEETIITPro#Dev2026):");
  say("    student@demo.neetiitpro.local   parent@demo.neetiitpro.local   teacher@demo.neetiitpro.local   admin@demo.neetiitpro.local");
  say("    author@neetiitpro.local   reviewer@neetiitpro.local   approver@neetiitpro.local");
  say(`  Log file: ${LOG_FILE}`);
  say(`  Stop it with: ${IS_WIN ? "STOP.cmd" : "./scripts/stop.sh"}`);
  openBrowser(BASE);
}
main().catch((e) => fail(String(e?.stack ?? e)));
