// APK Explorer MCP server (Streamable HTTP, JSON responses). Reads ZIP by HTTP Range.
const MAX = 30e6, dec = new TextDecoder();
const u16 = (d, p) => d[p] | (d[p + 1] << 8);
const u32 = (d, p) => (u16(d, p) | (u16(d, p + 2) << 16)) >>> 0;

async function open(url) {
  if (!url?.startsWith("https://")) throw new Error("url must start with https://");
  let full;
  const get = async (range) => {
    const r = await fetch(url, { headers: { Range: "bytes=" + range, "User-Agent": "apk-mcp" } });
    if (!r.ok) throw new Error("HTTP " + r.status);
    if (r.status !== 206 && Number(r.headers.get("content-length") || MAX + 1) > MAX) throw new Error("Server ignores Range and file is too large");
    return r;
  };
  const first = await get("-65557");
  let tail = new Uint8Array(await first.arrayBuffer()), size;
  if (first.status === 206) size = Number(first.headers.get("content-range").split("/")[1]);
  else { full = tail; size = full.length; }
  const read = async (a, n) => {
    if (n > MAX) throw new Error("Entry too large");
    if (full) return full.subarray(a, a + n);
    return new Uint8Array(await (await get(`${a}-${a + n - 1}`)).arrayBuffer());
  };
  let e = tail.length - 22;
  while (e >= 0 && u32(tail, e) !== 0x06054b50) e--;
  if (e < 0) throw new Error("Not a ZIP/APK file");
  const cd = await read(u32(tail, e + 16), u32(tail, e + 12)), entries = new Map();
  for (let p = 0; p + 46 <= cd.length && u32(cd, p) === 0x02014b50;) {
    const n = u16(cd, p + 28), name = dec.decode(cd.subarray(p + 46, p + 46 + n));
    entries.set(name, { method: u16(cd, p + 10), csize: u32(cd, p + 20), size: u32(cd, p + 24), offset: u32(cd, p + 42) });
    p += 46 + n + u16(cd, p + 30) + u16(cd, p + 32);
  }
  const file = async (name) => {
    const f = entries.get(name);
    if (!f) throw new Error("Entry not found: " + name);
    if (f.size > MAX) throw new Error("Entry too large");
    const h = await read(f.offset, 30);
    const data = await read(f.offset + 30 + u16(h, 26) + u16(h, 28), f.csize);
    if (f.method === 0) return data;
    const s = new Blob([data]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
    return new Uint8Array(await new Response(s).arrayBuffer());
  };
  return { size, entries, file };
}

export function axml(d) {
  let s = [], out = "", depth = 0;
  const esc = (v) => String(v).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/"/g, "&quot;");
  for (let p = 8; p + 8 <= d.length;) {
    const type = u16(d, p), len = u32(d, p + 4);
    if (len < 8) break;
    if (type === 1) {
      const n = u32(d, p + 8), utf8 = u32(d, p + 16) & 256, base = p + u32(d, p + 20);
      s = Array.from({ length: n }, (_, i) => {
        let q = base + u32(d, p + 28 + i * 4), l;
        if (utf8) {
          if (d[q++] & 128) q++;
          l = d[q++]; if (l & 128) l = ((l & 127) << 8) | d[q++];
          return dec.decode(d.subarray(q, q + l));
        }
        l = u16(d, q); q += 2;
        if (l & 0x8000) { l = ((l & 0x7fff) << 16) | u16(d, q); q += 2; }
        return new TextDecoder("utf-16le").decode(d.subarray(q, q + l * 2));
      });
    } else if (type === 0x102) {
      out += "  ".repeat(depth++) + "<" + s[u32(d, p + 20)];
      let a = p + 16 + u16(d, p + 24);
      for (let i = u16(d, p + 28); i > 0; i--, a += 20) {
        const raw = u32(d, a + 8), t = d[a + 15], v = u32(d, a + 16);
        const val = raw !== 0xffffffff ? s[raw] : t === 3 ? s[v] : t === 18 ? v !== 0 : t === 16 ? v | 0 : (t === 1 ? "@0x" : "0x") + v.toString(16);
        out += ` ${u32(d, a) !== 0xffffffff ? "android:" : ""}${s[u32(d, a + 4)]}="${esc(val)}"`;
      }
      out += ">\n";
    } else if (type === 0x103) out += "  ".repeat(--depth) + "</" + s[u32(d, p + 20)] + ">\n";
    p += len;
  }
  return out;
}

const tool = (name, description, props) => ({ name, description, inputSchema: { type: "object", properties: { url: { type: "string", description: "Direct https URL of an APK" }, ...props }, required: ["url", ...Object.keys(props).filter((k) => k === "path")] } });
const TOOLS = [
  tool("apk_overview", "Size, file count, DEX, native ABIs and decoded AndroidManifest", {}),
  tool("apk_list", "List files inside an APK", { filter: { type: "string" } }),
  tool("apk_read", "Read one file (binary XML is decoded)", { path: { type: "string" } }),
];

const DEVICE = [["ls","List a folder or zip","path,entry?"],["read","Read a file or zip entry (binary XML decoded); offset/length for big files","path,entry?,base64?,offset?,length?"],["write","Create or overwrite a file or zip entry","path,content,entry?,base64?"],["mkdir","Create folder","path"],["delete","Delete file, folder or zip entry","path,entry?"],["copy","Copy; entry extracts from a zip, to+toEntry adds into a zip","path,to,entry?,toEntry?"],["move","Move or rename","path,to"],["zip","Compress to a new zip","path,to"],["unzip","Extract zip","path,to"],["search","Find files by name","path,query"],["apps","List installed apps and APK paths","query?"],["shell","Run a shell command through Shizuku","cmd"],["sign","Sign an APK with the app signing key","path,to"],["open","Open an APK in the app explorer UI","path"],["stat","File info","path"],["append","Append text to a file or zip entry","path,content,entry?"],["replace","Find and replace text in a file or zip entry","path,find,with?,entry?,regex?"],["grep","Search text in files, folders and zips","path,query,regex?"],["hash","SHA-256 (or algo) of a file or entry","path,algo?,entry?"],["pack","Zip a folder at root level, the APK build step","path,to"],["align","Zip-align an APK","path,to"],["apk_info","Package, version and permissions of an APK","path"],["dex2smali","Disassemble a dex or APK into smali","path,to,dex?"],["smali2dex","Assemble a smali folder into a dex","path,to"],["install","Install an APK through Shizuku","path"],["app","Package actions: info, launch, stop, uninstall, clear, enable, disable","package,action?"],["device","Device, storage and permission status",""],["scan_apk","One-call readable report of an APK: manifest, risks, libraries, native libs, packages. src = phone path, https URL (read by ranges, nothing saved) or app:package","src"],["scan_manifest","Readable manifest summary: permissions, components, exported flags, risks","src"],["scan_dex","Java-like class outline from DEX. Without filter gives a package overview; with filter (package or class) gives code outlines","src,filter?,limit?,dex?"],["scan_libs","Bundled libraries with versions, detected SDKs, native libs","src"],["scan_secrets","Find URLs, IPs, API keys and tokens in dex, assets and resources","src,limit?"],["lib_search","Search Maven Central for libraries","query,limit?"],["lib_info","Library POM: description, license, dependencies, sources availability (Google Maven, Maven Central, JitPack)","coord"],["lib_source","List or read the source code of a library straight from the repository, no download","coord,path?,filter?"],["settings","Set app look: accent 0-7, amoled true/false","accent?,amoled?"]];
for (const [n, d, spec] of DEVICE) {
  const keys = spec ? spec.split(",") : [];
  const ty = (k) => ({ "base64?": "boolean", "amoled?": "boolean", "regex?": "boolean", "accent?": "integer", "offset?": "integer", "length?": "integer", "limit?": "integer" })[k] || "string";
  TOOLS.push({ name: "phone_" + n, description: d, inputSchema: { type: "object", properties: Object.fromEntries(keys.map((k) => [k.replace("?", ""), { type: ty(k) }])), required: keys.filter((k) => !k.endsWith("?")) } });
}

// Relay between MCP clients and the phone (the phone long-polls).
export class Relay {
  constructor() { this.queue = []; this.idle = []; this.pending = new Map(); this.auth = new Map(); this.seen = 0; }
  wait(ms, register) {
    return new Promise((resolve) => { const t = setTimeout(() => resolve(null), ms); register((v) => { clearTimeout(t); resolve(v); }); });
  }
  push(job) { const w = this.idle.shift(); if (w) w(job); else this.queue.push(job); }
  async fetch(req) {
    const url = new URL(req.url), path = url.pathname;
    if (path === "/poll") {
      this.seen = Date.now();
      let done;
      const job = this.queue.shift() || (await this.wait(25000, (f) => this.idle.push((done = f))));
      this.idle = this.idle.filter((f) => f !== done);
      return job ? Response.json(job) : new Response(null, { status: 204 });
    }
    const body = await req.json();
    if (path === "/auth/new") {
      if (Date.now() - this.seen > 40000) return Response.json({ offline: true });
      const id = crypto.randomUUID(), code = String(100000 + (crypto.getRandomValues(new Uint32Array(1))[0] % 900000));
      this.auth.set(id, { state: "pending", t: Date.now(), ...body, code });
      this.push({ id, name: "auth", client: body.client, code });
      return Response.json({ id });
    }
    if (path === "/auth/confirm") {
      const r = this.auth.get(body.id);
      if (!r || Date.now() - r.t > 180000) { this.auth.delete(body.id); return Response.json({ state: "expired" }); }
      if (r.state === "denied") { this.auth.delete(body.id); return Response.json({ state: "denied" }); }
      if (String(body.code).trim() === r.code) { this.auth.delete(body.id); return Response.json({ state: "approved", rec: r }); }
      r.tries = (r.tries || 0) + 1;
      if (r.tries >= 5) { this.auth.delete(body.id); return Response.json({ state: "denied" }); }
      return Response.json({ state: "pending", left: 5 - r.tries });
    }
    if (path === "/result") {
      if (body.auth) { const r = this.auth.get(body.id); if (r) r.state = "denied"; }
      else this.pending.get(body.id)?.(body);
      return new Response("ok");
    }
    if (!this.pending.size && Date.now() - this.seen > 40000) return Response.json({ error: true, text: "Phone is offline. Start MCP in the app." });
    const id = crypto.randomUUID(), job = { id, ...body };
    const result = this.wait(90000, (f) => this.pending.set(id, f));
    this.push(job);
    const r = await result;
    this.pending.delete(id);
    this.queue = this.queue.filter((j) => j.id !== id);
    return Response.json(r || { error: true, text: "Timed out; the phone may still be working." });
  }
}

async function run(name, a) {
  const z = await open(a.url), names = [...z.entries.keys()];
  if (name === "apk_list") {
    const m = names.filter((n) => n.toLowerCase().includes((a.filter || "").toLowerCase()));
    return `${m.length} files\n` + m.slice(0, 500).map((n) => `${n}\t${z.entries.get(n).size}`).join("\n");
  }
  if (name === "apk_read") {
    const d = await z.file(a.path);
    if (d[0] === 3 && d[1] === 0 && d[2] === 8) return axml(d).slice(0, 60000);
    if (d.subarray(0, 4000).includes(0)) return "Binary, hex of first 512 bytes:\n" + [...d.subarray(0, 512)].map((b) => b.toString(16).padStart(2, "0")).join(" ");
    return dec.decode(d.subarray(0, 60000));
  }
  if (name !== "apk_overview") throw new Error("Unknown tool");
  const abis = [...new Set(names.filter((n) => n.startsWith("lib/")).map((n) => n.split("/")[1]))];
  return JSON.stringify({ size: z.size, files: names.length, dex: names.filter((n) => n.endsWith(".dex")), abis }, null, 2) + "\n\n" + axml(await z.file("AndroidManifest.xml")).slice(0, 40000);
}

const RO = new Set(["apk_overview", "apk_list", "apk_read", "phone_ls", "phone_stat", "phone_read", "phone_grep", "phone_hash", "phone_search", "phone_apps", "phone_apk_info", "phone_device", "phone_scan_apk", "phone_scan_manifest", "phone_scan_dex", "phone_scan_libs", "phone_scan_secrets", "phone_lib_search", "phone_lib_info", "phone_lib_source"]);
for (const t of TOOLS) t.annotations = { title: t.name, readOnlyHint: RO.has(t.name), destructiveHint: !RO.has(t.name), openWorldHint: !t.name.startsWith("phone_") || /^phone_(scan|lib)_/.test(t.name) };

const CORS = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "Authorization, Content-Type, Accept, Mcp-Session-Id, MCP-Protocol-Version", "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS", "Access-Control-Expose-Headers": "WWW-Authenticate, Mcp-Session-Id" };
const withCors = (r) => { const o = new Response(r.body, r); for (const k in CORS) o.headers.set(k, CORS[k]); return o; };
const te = new TextEncoder();
const b64u = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const unb64u = (s) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
async function hmac(env, data) {
  const k = await crypto.subtle.importKey("raw", te.encode("oauth:" + env.MCP_TOKEN), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return b64u(await crypto.subtle.sign("HMAC", k, te.encode(data)));
}
const sign = async (env, o) => { const p = b64u(te.encode(JSON.stringify(o))); return p + "." + (await hmac(env, p)); };
async function verify(env, t) {
  const [p, s] = String(t || "").split(".");
  if (!p || !s) return null;
  const good = await hmac(env, p);
  let d = good.length ^ s.length;
  for (let i = 0; i < good.length; i++) d |= good.charCodeAt(i) ^ (s.charCodeAt(i) || 0);
  if (d) return null;
  try { const o = JSON.parse(new TextDecoder().decode(unb64u(p))); return o.exp > Date.now() / 1000 ? o : null; } catch { return null; }
}
function okRedirect(x) {
  try {
    const u = new URL(x);
    if (["javascript:", "data:", "vbscript:", "file:", "blob:", "about:"].includes(u.protocol)) return false;
    return u.protocol !== "http:" || ["localhost", "127.0.0.1", "[::1]"].includes(u.hostname);
  } catch { return false; }
}
async function getClient(env, cid) {
  try {
    if (String(cid).startsWith("https://")) {
      const r = await fetch(cid, { headers: { Accept: "application/json" }, signal: AbortSignal.timeout(4000) });
      const d = await r.json();
      if (!r.ok || d.client_id !== cid || !Array.isArray(d.redirect_uris)) return null;
      return { name: String(d.client_name || cid).slice(0, 80), ru: d.redirect_uris };
    }
    const o = await verify(env, cid);
    return o && { name: o.cn, ru: o.ru };
  } catch { return null; }
}
const html = (title, body, status = 200, script = "") => new Response(`<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1"><title>${esc(title)}</title><body style="font-family:system-ui;background:#0f172a;color:#e2e8f0;max-width:420px;margin:12vh auto;padding:0 20px;text-align:center"><h2 style="color:#22d3ee">${esc(title)}</h2>${body}<script>${script}</script>`, { status, headers: { "Content-Type": "text/html;charset=utf-8", "Cache-Control": "no-store" } });

async function oauth(req, env, u, relay) {
  const o = u.origin, p = u.pathname;
  if (p.startsWith("/.well-known/oauth-protected-resource")) return Response.json({ resource: o + "/mcp", authorization_servers: [o], bearer_methods_supported: ["header"], scopes_supported: ["mcp"] });
  if (p.startsWith("/.well-known/oauth-authorization-server") || p.startsWith("/.well-known/openid-configuration")) return Response.json({ issuer: o, authorization_endpoint: o + "/authorize", token_endpoint: o + "/token", registration_endpoint: o + "/register", response_types_supported: ["code"], grant_types_supported: ["authorization_code", "refresh_token"], code_challenge_methods_supported: ["S256"], token_endpoint_auth_methods_supported: ["none"], scopes_supported: ["mcp"], client_id_metadata_document_supported: true });
  if (p === "/register" && req.method === "POST") {
    const b = await req.json().catch(() => ({}));
    const ru = Array.isArray(b.redirect_uris) ? b.redirect_uris : [];
    if (!ru.length || !ru.every(okRedirect)) return Response.json({ error: "invalid_redirect_uri" }, { status: 400 });
    const name = String(b.client_name || "AI client").slice(0, 80);
    const client_id = await sign(env, { cn: name, ru, exp: Date.now() / 1000 + 3.2e8 });
    return Response.json({ client_id, client_name: name, redirect_uris: ru, grant_types: ["authorization_code", "refresh_token"], response_types: ["code"], token_endpoint_auth_method: "none", client_id_issued_at: Math.floor(Date.now() / 1000) }, { status: 201 });
  }
  if (p === "/authorize") {
    const q = u.searchParams, c = await getClient(env, q.get("client_id"));
    if (!c || !c.ru.includes(q.get("redirect_uri"))) return html("Invalid request", "<p>Unknown client or redirect address.</p>", 400);
    if (!q.get("code_challenge") || q.get("code_challenge_method") !== "S256" || q.get("response_type") !== "code") return html("Invalid request", "<p>PKCE (S256) is required.</p>", 400);
    const r = await (await relay().fetch("https://relay/auth/new", { method: "POST", body: JSON.stringify({ client: c.name, cid: q.get("client_id"), ru: q.get("redirect_uri"), ch: q.get("code_challenge"), st: q.get("state") || "" }) })).json();
    if (r.offline) return html("Phone is offline", "<p>Open APK Explorer 404, go to Settings, MCP, start the MCP service, then reload this page.</p>", 503);
    const page = '<p>A code was sent as a notification to your phone.</p><p>Type it below to let <b>' + esc(c.name) + '</b> use APK Explorer 404.</p><input id=k inputmode=numeric maxlength=6 autocomplete=off autofocus style="font-size:32px;letter-spacing:6px;text-align:center;width:8em;padding:8px;border-radius:10px;border:1px solid #334155;background:#1e293b;color:#fff"><p><button id=b style="font-size:18px;padding:10px 28px;border-radius:10px;border:0;background:#22d3ee;color:#0f172a">Allow</button></p><p id=s></p>';
    const js = 'const id=' + JSON.stringify(r.id) + ',k=document.getElementById("k"),s=document.getElementById("s");' +
      'async function go(){s.textContent="Checking...";try{const r=await(await fetch("/authorize/confirm",{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({id,code:k.value.trim()})})).json();' +
      'if(r.redirect){s.textContent="Approved. Returning...";location.href=r.redirect}else if(r.state==="pending"){s.textContent="Wrong code. "+r.left+" tries left.";k.select()}' +
      'else{s.textContent=r.state==="denied"?"Denied, or too many wrong codes.":"Request expired. Close this page and try again.";k.disabled=true}}catch(e){s.textContent="Network error"}}' +
      'document.getElementById("b").onclick=go;k.addEventListener("keydown",function(e){if(e.key==="Enter")go()});';
    return html("Connect " + c.name, page, 200, js);
  }
  if (p === "/authorize/confirm" && req.method === "POST") {
    const b = await req.json().catch(() => ({}));
    const s = await (await relay().fetch("https://relay/auth/confirm", { method: "POST", body: JSON.stringify({ id: String(b.id || ""), code: String(b.code || "") }) })).json();
    if (s.state !== "approved") return Response.json({ state: s.state, left: s.left });
    const code = await sign(env, { t: "c", cid: s.rec.cid, ru: s.rec.ru, ch: s.rec.ch, exp: Date.now() / 1000 + 120 });
    const to = new URL(s.rec.ru);
    to.searchParams.set("code", code);
    if (s.rec.st) to.searchParams.set("state", s.rec.st);
    return Response.json({ state: "approved", redirect: to.toString() });
  }
  if (p === "/token" && req.method === "POST") {
    const ct = req.headers.get("content-type") || "";
    const b = ct.includes("json") ? await req.json().catch(() => ({})) : Object.fromEntries(new URLSearchParams(await req.text()));
    const err = (e, d) => Response.json({ error: e, error_description: d }, { status: 400 });
    const now = Date.now() / 1000;
    const issue = async (cid) => Response.json({ access_token: await sign(env, { t: "a", cid, exp: now + 28800 }), token_type: "Bearer", expires_in: 28800, refresh_token: await sign(env, { t: "r", cid, exp: now + 15552000 }), scope: "mcp" });
    if (b.grant_type === "authorization_code") {
      const c = await verify(env, b.code);
      if (!c || c.t !== "c" || c.cid !== b.client_id || c.ru !== b.redirect_uri) return err("invalid_grant", "Bad or expired code");
      if (!b.code_verifier || b64u(await crypto.subtle.digest("SHA-256", te.encode(b.code_verifier))) !== c.ch) return err("invalid_grant", "PKCE verification failed");
      return issue(c.cid);
    }
    if (b.grant_type === "refresh_token") {
      const r = await verify(env, b.refresh_token);
      return r && r.t === "r" ? issue(r.cid) : err("invalid_grant", "Bad refresh token");
    }
    return err("unsupported_grant_type", "Use authorization_code or refresh_token");
  }
  return null;
}

async function rpc(m, env, relay) {
  if (m.id === undefined || m.id === null && !m.method) return null;
  if (m.id === undefined) return null;
  const ok = (result) => ({ jsonrpc: "2.0", id: m.id, result });
  if (m.method === "initialize") return ok({ protocolVersion: m.params?.protocolVersion || "2025-06-18", capabilities: { tools: { listChanged: false } }, serverInfo: { name: "apk-explorer-404", title: "APK Explorer 404", version: "2.0.0" }, instructions: "Controls files, zips, APKs and apps on the user's Android phone. phone_* tools need the phone app running with MCP started." });
  if (m.method === "ping") return ok({});
  if (m.method === "tools/list") return ok({ tools: TOOLS });
  if (m.method === "tools/call") {
    const name = m.params?.name || "";
    if (name.startsWith("phone_")) {
      const r = await (await relay().fetch("https://relay/call", { method: "POST", body: JSON.stringify({ name, args: m.params.arguments || {} }) })).json();
      return ok({ content: [{ type: "text", text: String(r.text ?? "") }], isError: !!r.error });
    }
    try { return ok({ content: [{ type: "text", text: await run(name, m.params.arguments || {}) }] }); }
    catch (e) { return ok({ content: [{ type: "text", text: e.message }], isError: true }); }
  }
  return { jsonrpc: "2.0", id: m.id, error: { code: -32601, message: "Method not found" } };
}

async function route(req, env) {
  const u = new URL(req.url), relay = () => env.RELAY.get(env.RELAY.idFromName("phone"));
  const bearer = (req.headers.get("authorization") || "").replace(/^Bearer /i, "");
  if (u.pathname === "/poll" || u.pathname === "/result") {
    if (!env.MCP_TOKEN || (u.searchParams.get("key") || bearer) !== env.MCP_TOKEN) return new Response("Unauthorized", { status: 401 });
    return relay().fetch(req);
  }
  const o = await oauth(req, env, u, relay);
  if (o) return o;
  if (u.pathname !== "/mcp") return new Response("APK Explorer 404 MCP. Add " + u.origin + "/mcp as a connector in your AI app.");
  const owner = env.MCP_TOKEN && (u.searchParams.get("key") || bearer) === env.MCP_TOKEN;
  const t = owner ? null : await verify(env, bearer);
  if (!owner && !(t && t.t === "a")) return new Response("Unauthorized", { status: 401, headers: { "WWW-Authenticate": `Bearer resource_metadata="${u.origin}/.well-known/oauth-protected-resource"` } });
  if (req.method === "GET") return (req.headers.get("accept") || "").includes("text/event-stream") ? new Response(null, { status: 405, headers: { Allow: "POST" } }) : new Response("APK Explorer MCP is online. Connect an MCP client to this URL.");
  if (req.method === "DELETE") return new Response(null, { status: 200 });
  if (req.method !== "POST") return new Response(null, { status: 405 });
  let m;
  try { m = await req.json(); } catch { return Response.json({ jsonrpc: "2.0", id: null, error: { code: -32700, message: "Parse error" } }, { status: 400 }); }
  const batch = Array.isArray(m);
  const out = (await Promise.all((batch ? m : [m]).map((x) => rpc(x, env, relay)))).filter(Boolean);
  return out.length ? Response.json(batch ? out : out[0]) : new Response(null, { status: 202 });
}

export default {
  async fetch(req, env) {
    if (req.method === "OPTIONS") return withCors(new Response(null, { status: 204 }));
    try { return withCors(await route(req, env)); }
    catch (e) { return withCors(new Response("Server error: " + e.message, { status: 500 })); }
  },
};
