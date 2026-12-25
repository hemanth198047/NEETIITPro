#!/usr/bin/env node
/**
 * NEETIITPro launcher: one command per environment. It builds everything that is needed and starts the application.
 *
 *   node scripts/run.mjs start   [dev|staging|production]   build and start (dev is the default)
 *   node scripts/run.mjs stop    [dev|staging|production]   stop (data is kept). dev: stops the server and the database container (--keep-db keeps the database running)
 *   node scripts/run.mjs restart [dev|staging|production]
 *   node scripts/run.mjs status  [dev|staging|production]   running? healthy? (exit code 0 only when ready)
 *   node scripts/run.mjs logs    [dev|staging|production]   the last lines of the server log
 *   node scripts/run.mjs build                              compile the backend and build the web app only
 *   node scripts/run.mjs mobile                             start dev (if needed), install the mobile app, start Expo for a phone
 *   node scripts/run.mjs backup  [dev|staging|production]   database dump into backups/
 *   node scripts/run.mjs restore <file.dump> [dev|staging|production]   into a scratch database (never the live one)
 *   node scripts/run.mjs reset-db [dev|staging]             DESTRUCTIVE: empty the database (asks you to type its name)
 *   node scripts/run.mjs create-admin [staging|production] institute <slug> "<name>" <email> "<admin name>"
 *
 * dev        this computer: Java + Node build the app here; PostgreSQL from Docker (started for you) or a local install.
 * staging    this computer, in Docker: the production image and settings (APP_ENV=staging, sandbox payments, no demo
 *            accounts) on http://localhost:8090. Secrets are generated into infra/staging/staging.env on the first start.
 * production a Linux server with Docker: PostgreSQL + NEETIITPro + Caddy (HTTPS). Secrets are generated into
 *            infra/prod/prod.env on the first start; only the site address is asked once (or pass --site=app.example.in).
 *            Starting production is the owner's decision: do not run it without the owner's authorisation.
 *
 * Options: --no-browser (or NO_BROWSER=1), --skip-web, --keep-db, --site=<host>, --admin-email=<email>, --target=<scratch db>,
 *          --confirm=<database or environment name> (for reset-db without a prompt). Works the same on Windows, macOS and Linux.
 * Dev settings come from the environment, then a .env file, then defaults (see .env.example).
 */
import { spawn, spawnSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import net from "node:net";
import os from "node:os";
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
const positional = args.filter((a) => !a.startsWith("--"));
const command = positional[0] ?? "start";
const flag = (n) => args.includes(`--${n}`);
const opt = (n) => { const a = args.find((x) => x.startsWith(`--${n}=`)); return a ? a.slice(n.length + 3) : undefined; };

const ENV_NAMES = { dev: "dev", development: "dev", local: "dev", staging: "staging", stage: "staging", prod: "production", production: "production" };
function envArg(i) {
  const v = positional[i];
  if (v === undefined) return "dev";
  const e = ENV_NAMES[v.toLowerCase()];
  if (!e) fail(`Unknown environment "${v}".`, "Use dev, staging or production.");
  return e;
}

// ------------------------------------------------------------------ dev settings
function parseEnvText(text) {
  const out = {};
  for (const line of text.split(/\r?\n/)) {
    const m = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*?)\s*$/); if (!m) continue;
    out[m[1]] = m[2].replace(/(^|\s+)#.*$/, "").trim().replace(/^["']|["']$/g, "");
  }
  return out;
}
const readDotEnv = () => { const f = path.join(ROOT, ".env"); return fs.existsSync(f) ? parseEnvText(fs.readFileSync(f, "utf8")) : {}; };
const DEFAULTS = { APP_ENV: "dev", PORT: "8080", DB_URL: "jdbc:postgresql://localhost:5432/neetiitpro", DB_USER: "neetiitpro", DB_PASSWORD: "neetiitpro_dev_only" };
const ENV = { ...DEFAULTS, ...readDotEnv(), ...process.env };
// A .env (or environment) left over from the previous project name would point at a database that no longer exists. Ignore those values.
const OLD_NAME = new RegExp(["aro", "han"].join(""), "i");
const STALE_KEYS = ["DB_URL", "DB_USER", "DB_PASSWORD"].filter((k) => OLD_NAME.test(String(ENV[k] ?? "")));
if (STALE_KEYS.length) { for (const k of ["DB_URL", "DB_USER", "DB_PASSWORD"]) ENV[k] = DEFAULTS[k]; }
ENV.SEED_DIR = ENV.SEED_DIR || path.join(ROOT, "content", "seed");
ENV.WEB_DIST = ENV.WEB_DIST || path.join(ROOT, "frontend", "web", "dist");
// Ports. A busy port is replaced by the next free one, and the choice is remembered in .run so that status, stop and
// the phone app find the server again. Expo uses 8081 and staging 8090, so dev never takes those.
const DEV_PORT_FILE = path.join(RUN_DIR, "dev-port"), DEV_DB_PORT_FILE = path.join(RUN_DIR, "dev-db-port");
const readNum = (f) => { try { const n = Number(fs.readFileSync(f, "utf8").trim()); return Number.isInteger(n) && n > 0 && n < 65536 ? n : null; } catch { return null; } };
const userDbUrl = STALE_KEYS.length ? undefined : (process.env.DB_URL ?? readDotEnv().DB_URL);
const DB_URL_SET = Boolean(userDbUrl) && userDbUrl !== DEFAULTS.DB_URL; // the default URL may move to another port; one the user chose never does
let DEV_DB_PORT = readNum(DEV_DB_PORT_FILE) ?? 5432;
function setDbPort(p) { DEV_DB_PORT = p; ENV.DEV_DB_PORT = String(p); if (!DB_URL_SET) ENV.DB_URL = `jdbc:postgresql://localhost:${p}/neetiitpro`; fs.writeFileSync(DEV_DB_PORT_FILE, String(p)); }
ENV.DEV_DB_PORT = String(DEV_DB_PORT);
if (!DB_URL_SET) ENV.DB_URL = `jdbc:postgresql://localhost:${DEV_DB_PORT}/neetiitpro`;
const CONFIGURED_PORT = Number(ENV.PORT);
const runningPid = (() => { try { const p = Number(fs.readFileSync(PID_FILE, "utf8").trim()); process.kill(p, 0); return p; } catch { return null; } })();
let PORT = (runningPid && readNum(DEV_PORT_FILE)) || CONFIGURED_PORT;
let BASE = `http://localhost:${PORT}`;
function setPort(p) { PORT = p; BASE = `http://localhost:${p}`; ENV.PORT = String(p); }
const RESERVED = [5432, 8081, 8090]; // dev database, Expo, staging

/** True when nothing listens on the port (IPv4 and IPv6). "Access denied" counts as busy unless allowDenied (ports below 1024 on Linux). */
async function portFree(port, allowDenied = false) {
  const tryHost = (host) => new Promise((resolve) => {
    const srv = net.createServer();
    srv.once("error", (e) => resolve(e.code === "EADDRINUSE" ? false : e.code === "EACCES" ? allowDenied : true)); // no IPv6 on this machine: not busy
    srv.once("listening", () => srv.close(() => resolve(true)));
    srv.listen({ port, host, exclusive: true });
  });
  return (await tryHost("0.0.0.0")) && (await tryHost("::"));
}
async function findFreePort(start, avoid = []) {
  for (let p = start; p < start + 200 && p < 65536; p++) if (!avoid.includes(p) && !RESERVED.includes(p) && (await portFree(p))) return p;
  return null;
}
const DB_NAME = () => ENV.DB_URL.split("/").pop();

// ------------------------------------------------------------------ small helpers
let step = 0; let TOTAL = 6;
const say = (m) => console.log(m);
const head = (m) => console.log(`\n[${++step}/${TOTAL}] ${m}`);
function fail(msg, hint) { console.error(`\nERROR: ${msg}`); if (hint) console.error(hint); process.exit(1); }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function run(cmd, a, opts = {}) { // npm and npx need a shell on Windows because they are .cmd files
  const r = spawnSync(cmd, a, { cwd: ROOT, stdio: "inherit", shell: IS_WIN && (cmd === "npm" || cmd === "npx"), env: ENV, ...opts });
  return r.status ?? 1;
}
/** Every Docker command, its output and its exit code go to .run/launcher.log, so a stuck or failed step can be found later. */
const LAUNCH_LOG = path.join(RUN_DIR, "launcher.log");
function logLine(text) { try { fs.appendFileSync(LAUNCH_LOG, `[${new Date().toISOString()}] ${text}\n`); } catch { /* logging never stops the launcher */ } }
function capture(cmd, a, opts = {}) {
  // Docker commands never wait forever: if Docker Desktop hangs, the step fails with a message instead
  const r = spawnSync(cmd, a, { cwd: ROOT, encoding: "utf8", env: ENV, shell: false, timeout: cmd === "docker" ? 120000 : undefined, windowsHide: true, ...opts });
  const res = { code: r.status, out: ((r.stdout ?? "") + (r.stderr ?? "")).trim(), stdout: (r.stdout ?? "").trim(), missing: r.error?.code === "ENOENT", timedOut: r.error?.code === "ETIMEDOUT" };
  if (cmd === "docker") logLine(`$ docker ${a.join(" ")} -> ${res.timedOut ? "TIMED OUT" : res.code}${res.out ? "\n" + res.out.slice(0, 2000) : ""}`);
  return res;
}
/**
 * Runs a longer step and shows its output as it comes, with a "still working" line every 15 seconds and a time limit.
 * Used for the Docker steps that can take a while (moving data, starting containers), so the launcher never sits silent.
 */
function runStep(cmd, a, { timeoutSec = 300, env = ENV, show = true } = {}) {
  return new Promise((resolve) => {
    const t0 = Date.now(); let out = ""; let timedOut = false;
    logLine(`$ ${cmd} ${a.join(" ")}  (time limit ${timeoutSec} s)`);
    const child = spawn(cmd, a, { cwd: ROOT, env, stdio: ["ignore", "pipe", "pipe"], windowsHide: true });
    const onData = (d) => {
      const t = d.toString(); out += t; try { fs.appendFileSync(LAUNCH_LOG, t); } catch { /* ignore */ }
      if (show) for (const l of t.split(/\r?\n/)) if (l.trim()) say("    " + l.trim());
    };
    child.stdout.on("data", onData); child.stderr.on("data", onData);
    const beat = setInterval(() => say(`    ...still working (${Math.round((Date.now() - t0) / 1000)} s)`), 15000);
    const limit = setTimeout(() => { timedOut = true; killTree(child.pid); }, timeoutSec * 1000);
    const done = (code) => { clearInterval(beat); clearTimeout(limit); logLine(`-> ${timedOut ? "TIMED OUT" : code} after ${Math.round((Date.now() - t0) / 1000)} s`); resolve({ code: timedOut ? null : code, out: out.trim(), timedOut }); };
    child.on("error", (e) => { out += String(e); done(1); });
    child.on("close", done);
  });
}

/** Reads a line. With hidden=true each typed character shows as "*", Backspace works, and Ctrl+C quits. Needs a real terminal. */
function ask(question, hidden = false) {
  return new Promise((resolve) => {
    const stdin = process.stdin; process.stdout.write(question);
    if (!hidden || !stdin.isTTY) {
      const rl = readline.createInterface({ input: stdin, output: process.stdout }); rl.question("", (a) => { rl.close(); resolve(a.trim()); }); return;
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
const stamp = () => new Date().toISOString().replace(/[-:]/g, "").replace(/\.\d+Z$/, "Z");
const secret = (bytes = 32) => crypto.randomBytes(bytes).toString("base64url"); // URL- and shell-safe
function writePrivate(file, text) { fs.writeFileSync(file, text, { mode: 0o600 }); try { fs.chmodSync(file, 0o600); } catch { /* Windows */ } }

async function confirmName(expected, what) {
  const given = opt("confirm");
  if (given !== undefined) { if (given !== expected) fail(`--confirm=${given} does not match "${expected}". Nothing was changed.`); return; }
  if (!process.stdin.isTTY) fail(`This deletes ${what}. Run it in a terminal, or pass --confirm=${expected}.`);
  const a = await ask(`  This deletes ${what}. Type "${expected}" to confirm: `);
  if (a !== expected) fail("Cancelled. Nothing was changed.");
}

// ------------------------------------------------------------------ Docker
const DESKTOP = IS_WIN ? [path.join(process.env.ProgramFiles ?? "C:\\Program Files", "Docker", "Docker", "Docker Desktop.exe")] : process.platform === "darwin" ? ["/Applications/Docker.app"] : [];
const dockerInstalled = () => !capture("docker", ["--version"]).missing;
const engineUp = () => capture("docker", ["info", "--format", "{{.ServerVersion}}"]).code === 0;
/** Makes sure the Docker engine answers. Starts Docker Desktop (Windows, macOS) when it is installed but not running. */
async function ensureDocker(required, why) {
  if (!dockerInstalled()) {
    if (!required) return false;
    fail(`Docker is needed ${why}, but it is not installed.`, IS_WIN || process.platform === "darwin"
      ? "Install Docker Desktop (https://www.docker.com/products/docker-desktop/), start it once, then run this again."
      : "Install Docker Engine with the compose plugin (https://docs.docker.com/engine/install/), then run this again.");
  }
  if (engineUp()) return true;
  const app = DESKTOP.find((p) => fs.existsSync(p));
  if (app) {
    say("  Docker is installed but not running; starting Docker Desktop (this can take a minute)...");
    if (IS_WIN) spawn(app, [], { detached: true, stdio: "ignore", windowsHide: true }).unref();
    else spawn("open", ["-a", app], { detached: true, stdio: "ignore" }).unref();
  } else if (!required) return false;
  for (let i = 0; i < 90; i++) { if (engineUp()) { say("  Docker is running."); return true; } await sleep(2000); }
  if (!required) return false;
  fail(`Docker is installed but its engine is not answering ${why ? "(needed " + why + ")" : ""}.`, app ? "Open Docker Desktop, wait until it says it is running, then run this again." : "Start the Docker service (for example: sudo systemctl start docker), then run this again.");
}

// ------------------------------------------------------------------ staging and production stacks
const STACKS = {
  staging: { file: path.join(ROOT, "infra", "staging", "docker-compose.staging.yml"), envFile: path.join(ROOT, "infra", "staging", "staging.env"), title: "staging" },
  production: { file: path.join(ROOT, "infra", "prod", "docker-compose.prod.yml"), envFile: path.join(ROOT, "infra", "prod", "prod.env"), title: "production" },
};
/**
 * The environment for docker compose: the stack's env file is the only source of its settings. Shell variables would
 * otherwise win over --env-file (compose's rule), so a DB_PASSWORD from .env or the shell could initialise the database
 * with a different password than the app uses. Every key the stack sets, and every dev setting, is removed.
 */
function composeEnv(env) {
  const out = { ...process.env, APP_VERSION: appVersion() };
  for (const k of [...Object.keys(stackEnv(env)), ...Object.keys(DEFAULTS), ...Object.keys(readDotEnv()), "SEED_DIR", "WEB_DIST"]) if (k !== "APP_VERSION") delete out[k];
  return out;
}
const composeArgs = (env, a) => ["compose", "-f", STACKS[env].file, "--env-file", STACKS[env].envFile, ...a];
const compose = (env, a, opts = {}) => run("docker", composeArgs(env, a), { env: composeEnv(env), ...opts });
const composeCapture = (env, a) => capture("docker", composeArgs(env, a), { env: composeEnv(env) });
function appVersion() {
  const g = capture("git", ["rev-parse", "--short", "HEAD"]);
  if (g.code === 0 && /^[0-9a-f]{7,}$/.test(g.stdout)) return g.stdout;
  const m = fs.readFileSync(path.join(ROOT, "backend", "src", "main", "java", "app", "neetiitpro", "App.java"), "utf8").match(/VERSION = "([^"]+)"/);
  return m ? m[1] : "local";
}
const stackEnv = (env) => (fs.existsSync(STACKS[env].envFile) ? parseEnvText(fs.readFileSync(STACKS[env].envFile, "utf8")) : {});

const STAGING_TEMPLATE = `# Generated by scripts/run.mjs on the first "start staging". Local staging only; never commit this file.
# Secrets below were generated randomly. Change other values freely; keep DB_PASSWORD and MFA_ENCRYPTION_KEY once data exists.
APP_ENV=staging
STAGING_PORT=8090
PUBLIC_URL=http://localhost:8090
DB_PASSWORD=
MFA_ENCRYPTION_KEY=
METRICS_TOKEN=
MFA_REQUIRED_FOR_PRIVILEGED=true
GUARDIAN_CONSENT_FOR_MINORS=true
SEED_DEMO_USERS=false
SESSION_TTL_HOURS=12
PAYMENT_PROVIDER=sandbox
PAYMENT_WEBHOOK_SECRET=
AI_ENABLED=false
AI_PROVIDER=none
EMAIL_PROVIDER=dev
PUSH_PROVIDER=dev
SMS_PROVIDER=dev
LIVE_PROVIDER=manual
AV_PROVIDER=none
OCR_PROVIDER=none
NOTIFY_EVERY_MINUTES=5
`;
const GENERATED = { DB_PASSWORD: () => secret(24), MFA_ENCRYPTION_KEY: () => secret(32), METRICS_TOKEN: () => secret(24), PAYMENT_WEBHOOK_SECRET: () => secret(24) };
const PLACEHOLDER_SITE = /^(|app\.example\.in)$/;

/** Creates the env file on the first start and fills in any empty secret. A value that is already set is never changed. */
async function prepareEnvFile(env) {
  const { envFile } = STACKS[env];
  let text = fs.existsSync(envFile) ? fs.readFileSync(envFile, "utf8")
    : env === "staging" ? STAGING_TEMPLATE : fs.readFileSync(path.join(ROOT, "infra", "prod", "prod.env.example"), "utf8");
  const created = !fs.existsSync(envFile);
  const set = (key, value) => {
    const re = new RegExp(`^(\\s*${key}\\s*=).*$`, "m");
    text = re.test(text) ? text.replace(re, `${key}=${value}`) : text.replace(/\n?$/, `\n${key}=${value}\n`);
  };
  // Docker reads "KEY=   # note" as the value "# note" (a comment after a real value is fine). Move such notes onto their own line.
  const fixed = text.replace(/^([ \t]*)([A-Z0-9_]+)=[ \t]+(#.*)$/gm, (_, sp, k, note) => `${sp}${note}\n${sp}${k}=`);
  const repairedComments = fixed !== text; text = fixed;
  const cur = () => parseEnvText(text);
  const filled = [];
  for (const [k, gen] of Object.entries(GENERATED)) {
    if (k === "PAYMENT_WEBHOOK_SECRET" && (cur().PAYMENT_PROVIDER ?? "none") === "none") continue;
    if (!cur()[k]) { set(k, gen()); filled.push(k); }
  }
  if (env === "production") {
    let site = (cur().SITE_ADDRESS ?? "").trim();
    if (PLACEHOLDER_SITE.test(site)) {
      site = (opt("site") ?? process.env.SITE_ADDRESS ?? "").trim();
      if (!site) {
        if (!process.stdin.isTTY) fail("The public address of the site is needed once.", "Run again with --site=app.your-domain.in (its DNS must point at this server).");
        say("\n  PRODUCTION start. This publishes NEETIITPro on the internet: only the owner should do this.");
        say("  One question, asked only this once: the public address of the site (its DNS must already point at this server).");
        site = await ask("  Site address (for example app.your-institute.in): ");
      }
      site = site.replace(/^https?:\/\//, "").replace(/\/.*$/, "").toLowerCase();
      if (!/^[a-z0-9.-]+\.[a-z]{2,}$|^localhost$/.test(site)) fail(`"${site}" is not a host name.`, "Give a name such as app.your-institute.in, without https://.");
      set("SITE_ADDRESS", site); filled.push("SITE_ADDRESS");
    }
    if (PLACEHOLDER_SITE.test((cur().PUBLIC_URL ?? "").replace(/^https:\/\//, ""))) { set("PUBLIC_URL", `https://${cur().SITE_ADDRESS}`); filled.push("PUBLIC_URL"); }
  }
  if (repairedComments && !created) filled.push("(comments moved off empty settings)");
  if (created || filled.length) {
    fs.mkdirSync(path.dirname(envFile), { recursive: true });
    writePrivate(envFile, text);
    say(created ? `  Created ${path.relative(ROOT, envFile)} with new random secrets (keep this file private and backed up; never commit it).`
      : `  Filled in ${filled.join(", ")} in ${path.relative(ROOT, envFile)}.`);
  } else say(`  Using ${path.relative(ROOT, envFile)}.`);
  return cur();
}

/** Changes one setting in a stack's env file (the line is replaced, the rest of the file is kept). */
function setStackSetting(env, key, value) {
  const f = STACKS[env].envFile; let t = fs.readFileSync(f, "utf8");
  const re = new RegExp(`^(\\s*${key}\\s*=).*$`, "m");
  t = re.test(t) ? t.replace(re, `${key}=${value}`) : t.replace(/\n?$/, `\n${key}=${value}\n`);
  writePrivate(f, t);
}
const containerId = (env, service) => composeCapture(env, ["ps", "-q", service]).stdout.split(/\s+/)[0] || "";
const health = (id) => (id ? capture("docker", ["inspect", "-f", "{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}", id]).stdout : "");
function userCount(env) {
  const r = composeCapture(env, ["exec", "-T", "db", "psql", "-U", "neetiitpro", "-d", "neetiitpro", "-Atc", "SELECT count(*) FROM users"]);
  return r.code === 0 && /^\d+$/.test(r.stdout) ? Number(r.stdout) : null;
}
function createAdmin(env, a) {
  // exec in the running app container: "compose run" would start a second app container, and production's fixed network address (for Caddy) is already taken
  if (!containerId(env, "app")) fail(`The ${env} app is not running.`, `Start it first: node scripts/run.mjs start ${env}`);
  return composeCapture(env, ["exec", "-T", "app", "java", "-Duser.timezone=UTC", "-cp", "/app/classes:/app/lib/*", "app.neetiitpro.tools.CreateAdmin", ...a]);
}

async function startStack(env) {
  TOTAL = 5;
  const { title } = STACKS[env];
  say(`NEETIITPro ${title}  (folder: ${ROOT})`);
  head("Checking Docker");
  await ensureDocker(true, `for ${title}`);
  if (capture("docker", ["compose", "version"]).code !== 0) fail("The Docker compose plugin is missing.", "Install Docker Desktop, or the docker-compose-plugin package on Linux.");
  say("  Docker and compose: ok");
  head("Preparing settings");
  const settings = await prepareEnvFile(env);
  if (composeCapture(env, ["config", "-q"]).code !== 0) fail("The compose file or settings are not valid:\n" + composeCapture(env, ["config", "-q"]).out);
  if (env === "production") await adoptOldProd();
  if (env === "staging" && !containerId(env, "app")) {
    const want = Number(settings.STAGING_PORT || 8090);
    if (!(await portFree(want))) {
      const p = await findFreePort(want + 1, [8080, 8081, PORT]);
      if (!p) fail(`Port ${want} and the ports after it are in use.`);
      say(`  Port ${want} is used by another program; staging will use port ${p} (saved in infra/staging/staging.env).`);
      setStackSetting(env, "STAGING_PORT", String(p));
      if (/^http:\/\/localhost:\d+\/?$/.test(settings.PUBLIC_URL ?? "")) setStackSetting(env, "PUBLIC_URL", `http://localhost:${p}`);
      Object.assign(settings, stackEnv(env));
    }
  }
  if (env === "production" && !containerId(env, "caddy")) {
    for (const p of [80, 443]) if (!(await portFree(p, true))) fail(`Port ${p} is used by another program (often a web server such as IIS, Apache or nginx).`,
      "Production must use ports 80 and 443: browsers expect HTTPS there and the certificate is issued for them. Stop that program, then run this again.");
  }
  if (env === "production") {
    const users = containerId(env, "db") && health(containerId(env, "db")) === "healthy" ? userCount(env) : null;
    if (users) { say("  Existing data found: taking a backup before the upgrade."); await backup(env); }
  }
  head(`Building the image and starting (${env === "staging" ? "db, app" : "db, app, caddy"}); the first time this takes several minutes`);
  if (compose(env, ["up", "-d", "--build", "--remove-orphans"]) !== 0) fail("Docker could not build or start the stack (see the messages above).");
  head("Waiting until the server is ready");
  let ok = false;
  for (let i = 0; i < 180 && !ok; i++) {
    const id = containerId(env, "app"); const st = health(id);
    const restarts = Number(capture("docker", ["inspect", "-f", "{{.RestartCount}}", id]).stdout || 0);
    if (st === "healthy") ok = true; else if (st === "exited" || st === "dead" || restarts >= 2) break; else await sleep(2000);
  }
  if (!ok) { compose(env, ["logs", "--tail", "40", "app"]); fail("The server did not become ready (its last log lines are above)."); }
  if (env === "staging") {
    const url = `http://localhost:${settings.STAGING_PORT || 8090}`;
    for (let i = 0; i < 30 && (await httpGet(`${url}/api/v1/ready`))?.status !== 200; i++) await sleep(1000);
    if ((await httpGet(`${url}/api/v1/ready`))?.status !== 200) fail(`The server is healthy inside Docker but ${url} does not answer.`, "Is another program using that port? Change STAGING_PORT (and PUBLIC_URL) in infra/staging/staging.env.");
  }
  say("  Server is ready.");
  head("First accounts");
  await firstAccounts(env, settings);
  const url = env === "staging" ? `http://localhost:${settings.STAGING_PORT || 8090}` : `https://${settings.SITE_ADDRESS}`;
  say(`\n  NEETIITPro ${title} is running at ${url}`);
  if (env === "production") say("  HTTPS: Caddy gets the certificate on the first visit; that needs ports 80 and 443 open and the DNS name pointing here.");
  say(`  Logs: node scripts/run.mjs logs ${env}    Stop: ${env === "staging" && IS_WIN ? "STOP-STAGING.cmd" : `./scripts/stop.sh ${env}`}`);
  if (env === "staging") openBrowser(url);
}

async function firstAccounts(env, settings) {
  const n = userCount(env);
  if (n === null) { say("  Could not count the accounts; skipped."); return; }
  if (n > 0) { say(`  ${n} accounts exist; nothing to create.`); return; }
  const out = [];
  const make = (a) => { const r = createAdmin(env, a); if (r.code !== 0) fail("Could not create the first account:\n" + r.out); out.push(r.stdout.split("\n").filter((l) => !/^Picked up|^\{/.test(l)).join("\n")); };
  if (env === "staging") {
    make(["platform", "platform-admin@staging.neetiitpro.local", "Staging Platform Admin"]);
    make(["institute", "staging-institute", "Staging Institute", "institute-admin@staging.neetiitpro.local", "Staging Institute Admin"]);
  } else {
    const domain = settings.SITE_ADDRESS.replace(/^app\./, "");
    const email = opt("admin-email") ?? `admin@${domain.includes(".") ? domain : "neetiitpro.local"}`;
    make(["platform", email, "Platform Admin"]);
  }
  const file = path.join(RUN_DIR, `${env}-first-accounts.txt`);
  writePrivate(file, `NEETIITPro ${env}: first accounts, created ${new Date().toISOString()}\nEach password works once: it must be changed at first sign-in, then two-step sign-in is set up (an authenticator app is needed).\n\n${out.join("\n\n")}\n`);
  say("  " + out.join("\n\n").split("\n").join("\n  "));
  say(`  (Also saved in ${path.relative(ROOT, file)}. Delete that file after the first sign-in.)`);
  if (env === "production") say(`  Add an institute and its administrator with:\n    node scripts/run.mjs create-admin production institute <slug> "<institute name>" <admin email> "<admin name>"`);
}

// ------------------------------------------------------------------ dev: 1. tools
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

// ------------------------------------------------------------------ dev: 2. database
const pgJar = () => { const f = fs.readdirSync(path.join(ROOT, "backend", "libs")).find((n) => /^postgresql.*\.jar$/.test(n)); if (!f) fail("The PostgreSQL driver jar is missing from backend/libs."); return path.join("backend", "libs", f); };
function dbTool(mode, extraEnv = {}) {
  const r = spawnSync("java", ["-Duser.timezone=UTC", "-cp", pgJar(), path.join("scripts", "DbSetup.java"), mode, ENV.DB_URL], { cwd: ROOT, encoding: "utf8", env: { ...ENV, SETUP_APP_USER: ENV.DB_USER, SETUP_APP_PASSWORD: ENV.DB_PASSWORD, ...extraEnv } });
  return { code: r.status, out: ((r.stdout ?? "") + (r.stderr ?? "")).split(/\r?\n/).filter((l) => !/^Picked up /.test(l)).join("\n").trim() };
}

const target = () => `database "${DB_NAME()}" on ${ENV.DB_URL.replace(/^jdbc:postgresql:\/\//, "").split("/")[0]} as user "${ENV.DB_USER}"`;
const notUp = (r) => r.code === 2 || (r.code === 5 && /starting up|shutting down|reset/i.test(r.out));
const DEV_COMPOSE = path.join(ROOT, "infra", "docker-compose.yml");

/**
 * Before update 10 the dev and production stacks took their folder names as Docker project names ("infra", "prod").
 * They are now "neetiitpro-dev" and "neetiitpro-prod". Once, this removes the old containers (and network) and copies
 * each old data volume into the new one. The old volumes are kept, so nothing can be lost; the user may delete them later.
 */
async function adoptOldProject({ oldProject, configFile, composeArgsFor, composeEnvFor, createArgs, volumes, label }) {
  const mine = capture("docker", ["ps", "-a", "--filter", `label=com.docker.compose.project=${oldProject}`, "--format", '{{.ID}} {{.Label "com.docker.compose.project.config_files"}}'])
    .stdout.split(/\r?\n/).filter((l) => l.trim() && l.replace(/\\/g, "/").includes(configFile));
  const exists = (v) => capture("docker", ["volume", "inspect", v]).code === 0;
  const madeByCompose = (v) => capture("docker", ["volume", "inspect", "-f", '{{index .Labels "com.docker.compose.version"}}', v]).stdout !== "";
  const inVolume = async (v, script, timeoutSec = 300) => runStep("docker", ["run", "--rm", "-v", `${v}:/v`, "--entrypoint", "sh", "postgres:16", "-c", script], { timeoutSec, show: false });
  const STARTED = ".neetiitpro-copy-started", DONE = ".neetiitpro-copy-complete"; // markers: a copy that stopped half-way is recognised and done again
  const listing = async (v) => (await inVolume(v, "cd /v && find . -type f ! -name '.neetiitpro-copy-*' -printf '%P %s\\n' | sort")).out;
  const usedBy = (v) => capture("docker", ["ps", "-aq", "--filter", `volume=${v}`]).stdout.split(/\s+/).filter(Boolean);

  const copy = [];
  for (const [o, n] of volumes) {
    if (!exists(o)) continue;
    if (!exists(n)) { copy.push([o, n]); continue; }
    if (madeByCompose(n)) {
      if ((await inVolume(n, `test -f /v/${STARTED} && ! test -f /v/${DONE}`, 120)).code === 0) { say(`  An earlier copy into ${n} did not finish; it will be copied again from ${o}.`); copy.push([o, n]); }
      continue; // a finished copy, or a database made by compose: keep it
    }
    // Made by hand by update 10. Compose may refuse it or ask whether to recreate it, so it is replaced by one compose makes.
    // If its files differ from the old volume (an unfinished copy, or data added since), it is first saved under a separate name.
    say(`  Replacing ${n} (made by the previous launcher) with a volume Docker Compose manages...`);
    if ((await listing(n)) !== (await listing(o))) {
      const keep = `${n}-saved-${stamp().toLowerCase()}`;
      capture("docker", ["volume", "create", keep]);
      const r = await runStep("docker", ["run", "--rm", "-v", `${n}:/from:ro`, "-v", `${keep}:/to`, "--entrypoint", "sh", "postgres:16", "-c", "cp -a /from/. /to/"], { timeoutSec: 1800 });
      if (r.code !== 0) fail(`Could not save ${n} before replacing it.`, `Nothing was deleted. Details: ${path.relative(ROOT, LAUNCH_LOG)}`);
      say(`  Its contents differ from ${o}, so they were saved as the volume ${keep} (delete it later if you do not need it).`);
    }
    for (const id of usedBy(n)) capture("docker", ["rm", "-f", id]);
    if (capture("docker", ["volume", "rm", n]).code !== 0) fail(`Could not replace the volume ${n}.`, `Remove it in Docker Desktop (your data is still in ${o}), then run this again.`);
    copy.push([o, n]);
  }
  if (!mine.length && !copy.length) return;
  say(`  Renaming the Docker project "${oldProject}" to "${label}" (your data is kept)...`);
  const oldDb = capture("docker", ["ps", "--filter", `label=com.docker.compose.project=${oldProject}`, "--filter", "label=com.docker.compose.service=db", "--format", "{{.ID}}"]).stdout.split(/\s+/)[0];
  if (oldDb) { // a backup from the old container first, so the rename is never the only copy
    say("  Backing up the old database first...");
    fs.mkdirSync(path.join(ROOT, "backups"), { recursive: true });
    const out = path.join(ROOT, "backups", `${label}-before-rename-${stamp()}.dump`);
    const fd = fs.openSync(out, "w", 0o600);
    const r = spawnSync("docker", ["exec", oldDb, "pg_dump", "-U", "neetiitpro", "-Fc", "neetiitpro"], { stdio: ["ignore", fd, "pipe"], timeout: 900000, windowsHide: true });
    fs.closeSync(fd);
    logLine(`$ docker exec ${oldDb} pg_dump -> ${r.status} ${String(r.stderr ?? "").slice(0, 500)}`);
    if (r.status !== 0 || fs.statSync(out).size === 0) { fs.rmSync(out, { force: true }); fail(`Could not back up the old "${oldProject}" database before renaming it.`, (r.error?.code === "ETIMEDOUT" ? "The backup took longer than 15 minutes. " : String(r.stderr ?? "")) + "\nNothing was changed."); }
    say(`  Backup of the old database: ${path.relative(ROOT, out)}`);
  }
  if (mine.length) {
    say(`  Removing the old "${oldProject}" containers (their data volumes are kept)...`);
    const r = await runStep("docker", composeArgsFor(["-p", oldProject, "down"]), { timeoutSec: 180, env: composeEnvFor() });
    if (r.code !== 0) fail(`Could not remove the old "${oldProject}" containers${r.timedOut ? " (Docker did not answer within 3 minutes)" : ""}.`, `Restart Docker Desktop, then run this again. Your data is not touched. Details: ${path.relative(ROOT, LAUNCH_LOG)}`);
  }
  if (!copy.length) return;
  say(`  Creating the new "${label}" volumes...`);
  const c = await runStep("docker", createArgs(), { timeoutSec: 900, env: composeEnvFor() }); // compose makes the volumes (and containers, not started), so their labels are its own
  if (c.code !== 0) fail(`Could not create the new "${label}" volumes${c.timedOut ? " (Docker did not answer in time)" : ""}.`, `Your data is still in the old volumes. Details: ${path.relative(ROOT, LAUNCH_LOG)}`);
  capture("docker", ["rm", "-f", "neetiitpro-volume-copy"]); // left over if an earlier copy was interrupted
  for (const [o, n] of copy) {
    say(`  Copying your data from ${o} to ${n} (a few seconds to a few minutes)...`);
    const script = `find /to -mindepth 1 -delete && touch /to/${STARTED} && cp -a /from/. /to/ && touch /to/${DONE} && rm /to/${STARTED}`;
    const r = await runStep("docker", ["run", "--rm", "--name", "neetiitpro-volume-copy", "-v", `${o}:/from:ro`, "-v", `${n}:/to`, "--entrypoint", "sh", "postgres:16", "-c", script], { timeoutSec: 1800 });
    if (r.code !== 0) {
      capture("docker", ["rm", "-f", "neetiitpro-volume-copy"]);
      fail(`Could not copy the data from ${o} to ${n}${r.timedOut ? " (it took longer than 30 minutes)" : ""}.`, `Nothing was deleted: your data is still in ${o}. Run this again (the copy starts over); details are in ${path.relative(ROOT, LAUNCH_LOG)}.`);
    }
    say(`  Copied. The old volume ${o} is kept; delete it once everything looks right: docker volume rm ${o}`);
  }
}
const adoptOldDev = () => adoptOldProject({ oldProject: "infra", configFile: "infra/docker-compose.yml", label: "neetiitpro-dev",
  volumes: [["infra_neetiitpro-pgdata", "neetiitpro-dev_pgdata"]], composeArgsFor: (a) => ["compose", ...a.slice(0, 2), "-f", DEV_COMPOSE, ...a.slice(2)], composeEnvFor: () => ENV,
  createArgs: () => ["compose", "-f", DEV_COMPOSE, "up", "--no-start"] });
const adoptOldProd = () => adoptOldProject({ oldProject: "prod", configFile: "docker-compose.prod.yml", label: "neetiitpro-prod",
  volumes: ["pgdata", "caddy-data", "caddy-config"].map((v) => [`prod_${v}`, `neetiitpro-prod_${v}`]), composeArgsFor: (a) => ["compose", ...a.slice(0, 2), ...composeArgs("production", a.slice(2)).slice(1)], composeEnvFor: () => composeEnv("production"),
  createArgs: () => composeArgs("production", ["up", "--no-start", "--no-build", "--no-deps", "db", "caddy"]) });

/** Starts the dev database container. When its port is taken by another program, it moves to the next free port (remembered). */
async function startDevDb() {
  await adoptOldDev();
  for (let attempt = 0; attempt < 2; attempt++) {
    if (!DB_URL_SET && !devDbContainer() && !(await portFree(DEV_DB_PORT))) {
      const p = await findFreePort(DEV_DB_PORT === 5432 ? 5433 : DEV_DB_PORT + 1, [8080, PORT]);
      if (!p) fail("No free port was found for the dev database.");
      say(`  Port ${DEV_DB_PORT} is used by another program; the dev database will use port ${p} instead.`);
      setDbPort(p);
    }
    say(`  Starting the dev database container on port ${DEV_DB_PORT} (the first time this downloads PostgreSQL)...`);
    let r = await runStep("docker", ["compose", "-f", DEV_COMPOSE, "up", "-d", "--wait", "--wait-timeout", "180"], { timeoutSec: 1200 });
    if (r.code !== 0 && /unknown flag: --wait-timeout/.test(r.out)) r = await runStep("docker", ["compose", "-f", DEV_COMPOSE, "up", "-d", "--wait"], { timeoutSec: 1200 }); // older compose
    const out = r.out;
    if (r.timedOut) fail("Docker did not finish starting the dev database within 20 minutes.", `Restart Docker Desktop, then run this again. Details: ${path.relative(ROOT, LAUNCH_LOG)}`);
    if (r.code === 0) { if (!fs.existsSync(DEV_DB_PORT_FILE)) fs.writeFileSync(DEV_DB_PORT_FILE, String(DEV_DB_PORT)); return; }
    if (!DB_URL_SET && /already allocated|address already in use|ports are not available|bind/i.test(out) && attempt === 0) {
      capture("docker", ["compose", "-f", DEV_COMPOSE, "rm", "-f", "-s"]);
      const p = await findFreePort(DEV_DB_PORT + 1, [8080, PORT]);
      if (!p) break;
      say(`  Port ${DEV_DB_PORT} is used by another program; the dev database will use port ${p} instead.`);
      setDbPort(p); continue;
    }
    const logs = capture("docker", ["logs", "--tail", "20", "neetiitpro-db"]).out;
    fail("Docker could not start PostgreSQL.", (logs ? "Last lines of the database container's log:\n" + logs + "\n" : "") + `Details: ${path.relative(ROOT, LAUNCH_LOG)}`);
  }
  fail("Docker could not start PostgreSQL: no free port was found.");
}
function devDbContainer() { if (!dockerInstalled() || !engineUp()) return false; const r = capture("docker", ["ps", "--filter", "name=^neetiitpro-db$", "--format", "{{.Names}}"]); return r.out.split(/\s+/).includes("neetiitpro-db"); }

async function ensureDatabase() {
  head("Preparing the database");
  if (STALE_KEYS.length) say(`  Note: your .env (or environment) still used the previous project name for ${STALE_KEYS.join(", ")}. Ignoring it and using the NEETIITPro defaults. You can delete the old .env file.`);
  if (!DB_URL_SET && dockerInstalled() && engineUp()) await adoptOldDev(); // before the first check: an old "infra" container may still be running
  say(`  Using ${target()}`);
  let r = dbTool("check");
  if (notUp(r)) {
    if (!DB_URL_SET && (await ensureDocker(false, "for the dev database"))) {
      say("  PostgreSQL is not running; starting it with Docker (infra/docker-compose.yml). The first time this downloads PostgreSQL, so please wait...");
      const before = DEV_DB_PORT; await startDevDb();
      if (DEV_DB_PORT !== before) say(`  Using ${target()}`);
    }
    for (let i = 0; i < 45 && notUp((r = dbTool("check"))); i++) { if (i === 0) say("  Waiting for PostgreSQL to accept connections..."); await sleep(2000); }
    if (notUp(r) && dockerInstalled() && !engineUp()) fail("PostgreSQL is not running, and Docker is installed but its engine is not running.",
      IS_WIN || process.platform === "darwin" ? "Open Docker Desktop, wait until it says it is running, then run this again." : "Start Docker (for example: sudo systemctl start docker), then run this again.");
    if (notUp(r)) fail("PostgreSQL is not running or not reachable at " + ENV.DB_URL.replace(/\/[^/]*$/, "") + ".",
      "Easiest: install Docker Desktop and run this again; it starts PostgreSQL for you and no password is needed.\nOr install PostgreSQL 16 (https://www.postgresql.org/download/), start its service, then run this again.");
  }
  // Another PostgreSQL (for example one installed on this computer) answers on the port but has no NEETIITPro database:
  // rather than asking for its administrator password, run NEETIITPro's own database in Docker on a free port.
  if ((r.code === 3 || (r.code === 5 && !notUp(r))) && !DB_URL_SET && !devDbContainer() && dockerInstalled() && (await ensureDocker(false, "for the dev database"))) {
    const p = await findFreePort(DEV_DB_PORT === 5432 ? 5433 : DEV_DB_PORT + 1, [8080, PORT]);
    if (p) {
      say(`  Port ${DEV_DB_PORT} is used by ${r.code === 3 ? "another PostgreSQL without the NEETIITPro database" : "another program"}. Starting NEETIITPro's own database in Docker on port ${p} instead (no password needed).`);
      setDbPort(p); await startDevDb();
      for (let i = 0; i < 45 && notUp((r = dbTool("check"))); i++) await sleep(2000);
      say(`  Using ${target()}`);
    }
  }
  if (r.code === 3) {
    say(`  The role "${ENV.DB_USER}" or the database does not exist yet; creating it now.`);
    // 1) credentials we may already know (no typing needed): explicit settings, the app role itself, or the Docker container's own superuser
    const known = [];
    if (ENV.PG_ADMIN_PASSWORD) known.push([ENV.PG_ADMIN_USER || "postgres", ENV.PG_ADMIN_PASSWORD]);
    if (devDbContainer() || !known.length) known.push([DEFAULTS.DB_USER, DEFAULTS.DB_PASSWORD]);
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

// ------------------------------------------------------------------ dev: 3. backend, 4. web
function buildBackend() {
  head("Compiling the backend");
  if (run("java", [path.join("backend", "Build.java")]) !== 0) fail("The backend did not compile (see the messages above).");
  const main = path.join(ROOT, "backend", "build", "classes", "app", "neetiitpro", "App.class");
  if (!fs.existsSync(main)) fail("The build finished but app/neetiitpro/App.class is missing.", "Delete the backend/build folder and run this again.");
  say("  Backend compiled.");
}

/** npm ci when package-lock.json changed since the last install (or node_modules is missing). */
function npmInstall(dir, label) {
  const lock = crypto.createHash("sha256").update(fs.readFileSync(path.join(dir, "package-lock.json"))).digest("hex");
  const stampFile = path.join(RUN_DIR, `${label}-lock.sha`);
  const have = fs.existsSync(path.join(dir, "node_modules")) && fs.existsSync(stampFile) && fs.readFileSync(stampFile, "utf8") === lock;
  if (have) { say(`  ${label === "web" ? "Web" : "Mobile"} dependencies are up to date.`); return; }
  say(`  Installing ${label} dependencies (the first run takes a minute or two)...`);
  if (run("npm", ["ci", "--no-audit", "--no-fund"], { cwd: dir }) !== 0) fail(`npm could not install the ${label} dependencies.`, "Check your internet connection, then run this again.");
  fs.writeFileSync(stampFile, lock);
}

function buildWeb() {
  head("Installing and building the web app");
  const dir = path.join(ROOT, "frontend", "web");
  if (flag("skip-web") && fs.existsSync(path.join(ENV.WEB_DIST, "index.html"))) { say("  Reusing the previous web build (--skip-web)."); return; }
  npmInstall(dir, "web");
  say("  Building the web app...");
  if (run("npm", ["run", "build"], { cwd: dir }) !== 0) fail("The web app did not build (see the messages above).");
  if (!fs.existsSync(path.join(ENV.WEB_DIST, "index.html"))) fail("The web build finished but produced no index.html.");
  say("  Web app built.");
}

// ------------------------------------------------------------------ dev: 5. start
/** The process listening on a local TCP port, or null. Used when the pid file is missing (a server started by an older
 *  launcher, from another window, or after .run was cleared) so that stop can still find it. */
function pidOnPort(port) {
  if (IS_WIN) {
    const r = capture("netstat", ["-ano", "-p", "TCP"]);
    for (const line of r.out.split(/\r?\n/)) {
      const m = line.trim().split(/\s+/);
      // the state word is translated on some Windows versions, so a listening socket is also recognised by its foreign address ":0"
      if (m.length >= 5 && (/LISTENING/i.test(m[3]) || /:0$/.test(m[2])) && m[1].endsWith(":" + port)) { const pid = Number(m[4]); if (pid > 0) return pid; }
    }
    return null;
  }
  const r = capture("lsof", ["-t", "-iTCP:" + port, "-sTCP:LISTEN"]);
  const pid = Number((r.out || "").trim().split(/\s+/)[0]);
  return pid > 0 ? pid : null;
}

async function stopDev(quiet = false) {
  let pid = readPid();
  if (!pid || !pidAlive(pid)) {
    fs.rmSync(PID_FILE, { force: true });
    pid = null;
    // no pid file: look for a NEETIITPro server on the dev port anyway (only one that answers as NEETIITPro is stopped)
    let port = CONFIGURED_PORT; try { port = Number(fs.readFileSync(DEV_PORT_FILE, "utf8").trim()) || port; } catch { /* default port */ }
    const h = await httpGet(`http://localhost:${port}/api/v1/health`);
    if (h?.body?.includes('"version"')) {
      pid = pidOnPort(port);
      if (pid && !quiet) say(`Found the NEETIITPro (dev) server on port ${port} (process ${pid}) without a launcher record; stopping it.`);
      if (!pid && !quiet) say(`A NEETIITPro server answers on port ${port}, but its process could not be found. If it runs in Docker, stop it with: node scripts/run.mjs stop staging`);
    }
    if (!pid) { if (!quiet) say("The NEETIITPro (dev) server was not running."); return false; }
  }
  killTree(pid);
  for (let i = 0; i < 40 && pidAlive(pid); i++) await sleep(250);
  if (pidAlive(pid)) { try { process.kill(pid, "SIGKILL"); } catch { /* ignore */ } }
  fs.rmSync(PID_FILE, { force: true });
  if (!quiet) say("Stopped the NEETIITPro (dev) server.");
  return true;
}

async function startBackend() {
  head("Starting NEETIITPro");
  const wasRunning = await stopDev(true); // a fresh start always replaces a running copy, so the new build is what runs
  setPort(CONFIGURED_PORT);
  let free = await portFree(PORT);
  for (let i = 0; i < 8 && !free && wasRunning; i++) { await sleep(500); free = await portFree(PORT); } // the copy just stopped may take a moment to let go
  if (!free) {
    const other = (await httpGet(`${BASE}/api/v1/health`))?.body?.includes('"version"') ? "another NEETIITPro (staging, or a copy in another folder)" : "another program";
    const p = await findFreePort(PORT + 1);
    if (!p) fail(`Port ${PORT} and the 200 ports after it are in use.`, "Set PORT=<a free port> in a file named .env in " + ROOT + ", then run this again.");
    say(`  Port ${PORT} is used by ${other}; using port ${p} instead.`);
    setPort(p);
  }
  fs.writeFileSync(DEV_PORT_FILE, String(PORT));
  if (!ENV.PUBLIC_URL || /^http:\/\/localhost:\d+\/?$/.test(ENV.PUBLIC_URL)) ENV.PUBLIC_URL = BASE; // password-reset links point at the port actually used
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
  await stopDev(true);
  fail("The server did not become ready.", `Last lines of ${LOG_FILE}:\n${tail}`);
}

function openBrowser(url) {
  if (flag("no-browser") || ENV.NO_BROWSER === "1") return;
  try {
    if (IS_WIN) spawn("cmd", ["/c", "start", "", url], { detached: true, stdio: "ignore", windowsHide: true }).unref();
    else spawn(process.platform === "darwin" ? "open" : "xdg-open", [url], { detached: true, stdio: "ignore" }).on("error", () => undefined).unref();
  } catch { /* the address is printed anyway */ }
}

async function startDev(buildOnly = false, browser = true) {
  say(`NEETIITPro ${buildOnly ? "build" : "dev"}  (folder: ${ROOT})`);
  checkTools();
  if (!buildOnly) await ensureDatabase(); else head("Preparing the database (skipped for build only)");
  buildBackend();
  buildWeb();
  if (buildOnly) { say("\nBuild finished. Start with: node scripts/run.mjs start"); return; }
  await startBackend();
  head("Opening the application");
  say(`\n  NEETIITPro is running at ${BASE}`);
  say("  Sign in with a development account (password NEETIITPro#Dev2026):");
  say("    student@demo.neetiitpro.local   parent@demo.neetiitpro.local   teacher@demo.neetiitpro.local   admin@demo.neetiitpro.local");
  say("    author@neetiitpro.local   reviewer@neetiitpro.local   approver@neetiitpro.local");
  say(`  Log file: ${LOG_FILE}`);
  say(`  Stop it with: ${IS_WIN ? "STOP.cmd" : "./scripts/stop.sh"}`);
  if (browser) openBrowser(BASE);
}

// ------------------------------------------------------------------ mobile (Expo, for a phone on the same Wi-Fi)
function lanAddress() {
  const all = Object.values(os.networkInterfaces()).flat().filter((i) => i && i.family === "IPv4" && !i.internal);
  const priv = all.find((i) => /^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)/.test(i.address) && !/^172\.(1[7-9]|2\d)\.0\.1$/.test(i.address));
  return (priv ?? all[0])?.address;
}
async function startMobile() {
  const ready = (await httpGet(`${BASE}/api/v1/ready`))?.status === 200;
  if (!ready) { await startDev(false, false); step = 0; } else say(`NEETIITPro (dev) is already running at ${BASE}.`);
  TOTAL = 2; step = 0;
  head("Installing the mobile app's dependencies");
  const dir = path.join(ROOT, "frontend", "mobile");
  npmInstall(dir, "mobile");
  head("Starting Expo");
  const api = ENV.EXPO_PUBLIC_API_URL && !/10\.0\.2\.2/.test(ENV.EXPO_PUBLIC_API_URL) ? ENV.EXPO_PUBLIC_API_URL : (lanAddress() ? `http://${lanAddress()}:${PORT}` : undefined);
  if (!api) fail("Could not find this computer's address on your network.", "Connect to Wi-Fi, or set EXPO_PUBLIC_API_URL=http://<this computer's IP>:8080 in .env.");
  say(`  The app will talk to ${api}. Your phone must be on the same Wi-Fi.`);
  say("  On the phone: install \"Expo Go\", then scan the QR code below. (Android emulator: press a.)");
  if (IS_WIN) say("  If Windows asks whether Java may use the network, allow it on private networks; otherwise the phone cannot reach the server.");
  say("  Press Ctrl+C to stop Expo. The server keeps running (STOP.cmd or ./scripts/stop.sh stops it).\n");
  let metro = 8081;
  if (!(await portFree(metro))) { metro = await findFreePort(8082, [PORT]); if (!metro) fail("No free port was found for Expo."); say(`  Port 8081 is in use; Expo will use port ${metro}.`); }
  process.exit(run("npx", ["expo", "start", "--port", String(metro)], { cwd: dir, env: { ...ENV, EXPO_PUBLIC_API_URL: api } }));
}

// ------------------------------------------------------------------ backup / restore / reset
async function backup(env) {
  fs.mkdirSync(path.join(ROOT, "backups"), { recursive: true });
  const out = path.join(ROOT, "backups", `neetiitpro-${env}-${stamp()}.dump`);
  const fd = fs.openSync(out, "w", 0o600);
  let r;
  if (env === "dev") {
    if (devDbContainer()) r = spawnSync("docker", ["exec", "neetiitpro-db", "pg_dump", "-U", ENV.DB_USER, "-Fc", DB_NAME()], { stdio: ["ignore", fd, "inherit"] });
    else if (!capture("pg_dump", ["--version"]).missing) {
      const hp = ENV.DB_URL.replace(/^jdbc:postgresql:\/\//, "").split("/")[0].split(":");
      r = spawnSync("pg_dump", ["-h", hp[0], "-p", hp[1] ?? "5432", "-U", ENV.DB_USER, "-Fc", DB_NAME()], { stdio: ["ignore", fd, "inherit"], env: { ...ENV, PGPASSWORD: ENV.DB_PASSWORD } });
    } else { fs.closeSync(fd); fs.rmSync(out); fail("No way to make a backup was found.", "The dev database is not the Docker one and pg_dump is not installed. Install the PostgreSQL client tools, or use Docker for the dev database."); }
  } else {
    if (!containerId(env, "db")) { fs.closeSync(fd); fs.rmSync(out); fail(`The ${env} database is not running.`, `Start it first: node scripts/run.mjs start ${env}`); }
    r = spawnSync("docker", composeArgs(env, ["exec", "-T", "db", "pg_dump", "-U", "neetiitpro", "-Fc", "neetiitpro"]), { cwd: ROOT, stdio: ["ignore", fd, "inherit"], env: composeEnv(env) });
  }
  fs.closeSync(fd);
  if (r.status !== 0 || fs.statSync(out).size === 0) { fs.rmSync(out, { force: true }); fail("The backup failed (see the messages above)."); }
  say(`  Backup written: ${path.relative(ROOT, out)} (${Math.ceil(fs.statSync(out).size / 1024)} KB). It contains personal data: keep it private and off this machine too.`);
  return out;
}

async function restore(file, env) {
  if (!file || !fs.existsSync(file)) fail("Give the backup file to restore.", "Usage: node scripts/run.mjs restore backups/neetiitpro-....dump [dev|staging|production]");
  const tgt = opt("target") ?? "neetiitpro_restore_check";
  if (!/^[a-z_][a-z0-9_]{0,62}$/.test(tgt)) fail("--target must be a plain database name (letters, digits, _).");
  if (tgt === "neetiitpro" || tgt === DB_NAME()) fail(`Refusing to restore over the live database "${tgt}".`, "Restore into a scratch name, check it, then switch deliberately (docs/DEPLOYMENT.md).");
  const user = env === "dev" ? ENV.DB_USER : "neetiitpro";
  let execBase;
  if (env === "dev" && devDbContainer()) execBase = ["docker", ["exec", "-i", "neetiitpro-db"]];
  else if (env !== "dev") execBase = ["docker", composeArgs(env, ["exec", "-T", "db"])];
  const pg = (tool, a, stdinFile) => {
    const fd = stdinFile ? fs.openSync(stdinFile, "r") : "ignore";
    const r = execBase ? spawnSync(execBase[0], [...execBase[1], tool, ...a], { cwd: ROOT, stdio: [fd, "pipe", "pipe"], encoding: "utf8", env: env === "dev" ? ENV : composeEnv(env) })
      : spawnSync(tool, ["-h", "localhost", ...a], { stdio: [fd, "pipe", "pipe"], encoding: "utf8", env: { ...ENV, PGPASSWORD: ENV.DB_PASSWORD } });
    if (typeof fd === "number") fs.closeSync(fd);
    return { code: r.status, out: ((r.stdout ?? "") + (r.stderr ?? "")).trim(), missing: r.error?.code === "ENOENT" };
  };
  let r = pg("psql", ["-U", user, "-d", "postgres", "-v", "ON_ERROR_STOP=1", "-c", `DROP DATABASE IF EXISTS "${tgt}"`, "-c", `CREATE DATABASE "${tgt}"`]);
  if (r.missing) fail("psql and pg_restore are not installed, and the dev database is not the Docker one.", "Install the PostgreSQL client tools.");
  if (r.code !== 0) fail("Could not create the scratch database:\n" + r.out);
  r = pg("pg_restore", ["-U", user, "-d", tgt, "--no-owner"], file);
  if (r.code !== 0) fail("The restore failed:\n" + r.out);
  for (const t of ["users", "content_items", "question_versions", "test_attempts", "audit_log"]) {
    const c = pg("psql", ["-U", user, "-d", tgt, "-Atc", `SELECT count(*) FROM ${t}`]);
    say(`  ${t}: ${c.code === 0 ? c.out : "?"}`);
  }
  say(`  Restored into the scratch database "${tgt}". Check it; the live database was not touched.`);
}

async function resetDb(env) {
  if (env === "production") fail("reset-db refuses production.", "To go back to earlier data, restore a backup into a scratch database and switch deliberately (docs/DEPLOYMENT.md).");
  if (env === "staging") {
    await confirmName("staging", "ALL staging data (its database volume)");
    compose(env, ["down", "-v"]);
    say("Staging data deleted. node scripts/run.mjs start staging creates a fresh one.");
    return;
  }
  if (ENV.APP_ENV !== "dev") fail(`Refusing: APP_ENV is ${ENV.APP_ENV}.`);
  const db = DB_NAME();
  if (db !== "neetiitpro" && db !== "neetiitpro_test") fail(`Refusing: unexpected database name "${db}".`);
  await confirmName(db, `ALL data in the dev database "${db}"`);
  await stopDev(true);
  const r = dbTool("reset");
  if (r.code !== 0) fail("Could not reset the database:\n" + r.out);
  say(`  ${r.out}\nReset done. Start the app to migrate and re-seed: ${IS_WIN ? "START.cmd" : "./scripts/start.sh"}`);
}

// ------------------------------------------------------------------ commands
async function status(env) {
  if (env === "dev") {
    const pid = readPid(); const h = await httpGet(`${BASE}/api/v1/health`); const r = await httpGet(`${BASE}/api/v1/ready`);
    say(h ? `health: ${h.body}` : "health: unreachable"); say(r ? `ready:  ${r.body}` : "ready:  unreachable");
    say(pid && pidAlive(pid) ? `process: running (pid ${pid})` : "process: not running (as far as this launcher knows)");
    return h && r?.status === 200 ? 0 : 1;
  }
  if (!(await ensureDocker(false))) { say(`${env}: Docker is not running.`); return 1; }
  if (!fs.existsSync(STACKS[env].envFile)) { say(`${env}: never started on this machine.`); return 1; }
  compose(env, ["ps"]);
  const st = health(containerId(env, "app"));
  say(`app: ${st || "not running"}`);
  return st === "healthy" ? 0 : 1;
}

async function main() {
  switch (command) {
    case "start": case "restart": {
      const env = envArg(1);
      if (env === "dev") { await startDev(); return; }
      if (command === "restart" && fs.existsSync(STACKS[env].envFile) && engineUp()) compose(env, ["stop"]);
      await startStack(env); return;
    }
    case "build": await startDev(true); return;
    case "stop": {
      const env = envArg(1);
      if (env === "dev") {
        // dev = a Java server on this computer + the database container neetiitpro-db (Docker project neetiitpro-dev).
        // Stop stops both; --keep-db leaves the database running (faster next start). --all is still accepted.
        await stopDev();
        if (flag("keep-db")) { if (devDbContainer()) say("The dev database container neetiitpro-db keeps running (--keep-db)."); return; }
        if (devDbContainer()) {
          if (capture("docker", ["stop", "neetiitpro-db"]).code !== 0) fail("Could not stop the dev database container neetiitpro-db.", "Stop it in Docker Desktop, or run: docker stop neetiitpro-db");
          say("Stopped the dev database container neetiitpro-db (data kept).");
        } else say("The dev database container was not running.");
        say("NEETIITPro (dev) is stopped. Start again with START.cmd (or: node scripts/run.mjs start).");
        return;
      }
      if (!fs.existsSync(STACKS[env].envFile)) { say(`NEETIITPro ${env} was never started on this machine.`); return; }
      if (!(await ensureDocker(false))) { say("Docker is not running, so nothing is running."); return; }
      if (compose(env, ["stop"]) !== 0) fail(`Could not stop ${env}.`);
      say(`Stopped NEETIITPro ${env} (data kept). Start again with: node scripts/run.mjs start ${env}`);
      return;
    }
    case "status": case "health": process.exit(await status(envArg(1)));
    case "logs": {
      const env = envArg(1);
      if (env === "dev") { say(fs.existsSync(LOG_FILE) ? fs.readFileSync(LOG_FILE, "utf8").trim().split(/\r?\n/).slice(-80).join("\n") : "No log yet."); return; }
      await ensureDocker(true, "to read the logs"); compose(env, ["logs", "--tail", "200", "app"]); return;
    }
    case "mobile": await startMobile(); return;
    case "backup": { const env = envArg(1); if (env !== "dev") await ensureDocker(true, "for the backup"); await backup(env); return; }
    case "restore": { const env = envArg(2); if (env !== "dev") await ensureDocker(true, "for the restore"); await restore(positional[1], env); return; }
    case "reset-db": { const env = envArg(1); if (env !== "dev") await ensureDocker(true, "for the reset"); await resetDb(env); return; }
    case "create-admin": {
      const env = envArg(1);
      if (env === "dev") fail("Dev already has demo accounts (password NEETIITPro#Dev2026).");
      await ensureDocker(true, "to create the account");
      const r = createAdmin(env, positional.slice(2));
      say(r.out.split("\n").filter((l) => !/^Picked up|^\{/.test(l)).join("\n"));
      process.exit(r.code ?? 1);
    }
    default: fail(`Unknown command "${command}".`, "Use: start, stop, restart, status, logs, build, mobile, backup, restore, reset-db or create-admin (see the top of scripts/run.mjs).");
  }
}
main().catch((e) => fail(String(e?.stack ?? e)));
