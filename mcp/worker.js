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

const DEVICE = [["ls","List a folder or zip","path,entry?"],["read","Read a file or zip entry (binary XML decoded); offset/length for big files","path,entry?,base64?,offset?,length?"],["write","Create or overwrite a file or zip entry","path,content,entry?,base64?"],["mkdir","Create folder","path"],["delete","Delete file, folder or zip entry","path,entry?"],["copy","Copy; entry extracts from a zip, to+toEntry adds into a zip","path,to,entry?,toEntry?"],["move","Move or rename","path,to"],["zip","Compress to a new zip","path,to"],["unzip","Extract zip","path,to"],["search","Find files by name","path,query"],["apps","List installed apps and APK paths","query?"],["shell","Run a shell command through Shizuku","cmd"],["sign","Sign an APK with the app signing key","path,to"],["open","Open an APK in the app explorer UI","path"],["stat","File info","path"],["append","Append text to a file or zip entry","path,content,entry?"],["replace","Find and replace text in a file or zip entry","path,find,with?,entry?,regex?"],["grep","Search text in files, folders and zips","path,query,regex?"],["hash","SHA-256 (or algo) of a file or entry","path,algo?,entry?"],["pack","Zip a folder at root level, the APK build step","path,to"],["align","Zip-align an APK","path,to"],["apk_info","Package, version and permissions of an APK","path"],["dex2smali","Disassemble a dex or APK into smali","path,to,dex?"],["smali2dex","Assemble a smali folder into a dex","path,to"],["install","Install an APK through Shizuku","path"],["app","Package actions: info, launch, stop, uninstall, clear, enable, disable","package,action?"],["device","Device, storage and permission status",""],["settings","Set app look: accent 0-7, amoled true/false","accent?,amoled?"]];
for (const [n, d, spec] of DEVICE) {
  const keys = spec ? spec.split(",") : [];
  const ty = (k) => ({ "base64?": "boolean", "amoled?": "boolean", "regex?": "boolean", "accent?": "integer", "offset?": "integer", "length?": "integer" })[k] || "string";
  TOOLS.push({ name: "phone_" + n, description: d, inputSchema: { type: "object", properties: Object.fromEntries(keys.map((k) => [k.replace("?", ""), { type: ty(k) }])), required: keys.filter((k) => !k.endsWith("?")) } });
}

// Relay between MCP clients and the phone (the phone long-polls).
export class Relay {
  constructor() { this.queue = []; this.idle = []; this.pending = new Map(); this.seen = 0; }
  wait(ms, register) {
    return new Promise((resolve) => { const t = setTimeout(() => resolve(null), ms); register((v) => { clearTimeout(t); resolve(v); }); });
  }
  async fetch(req) {
    const path = new URL(req.url).pathname;
    if (path === "/poll") {
      this.seen = Date.now();
      let done;
      const job = this.queue.shift() || (await this.wait(25000, (f) => this.idle.push((done = f))));
      this.idle = this.idle.filter((f) => f !== done);
      return job ? Response.json(job) : new Response(null, { status: 204 });
    }
    const body = await req.json();
    if (path === "/result") { this.pending.get(body.id)?.(body); return new Response("ok"); }
    if (!this.pending.size && Date.now() - this.seen > 40000) return Response.json({ error: true, text: "Phone is offline. Start MCP in the app." });
    const id = crypto.randomUUID(), job = { id, ...body };
    const result = this.wait(90000, (f) => this.pending.set(id, f));
    const w = this.idle.shift();
    if (w) w(job); else this.queue.push(job);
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

export default {
  async fetch(req, env) {
    const u = new URL(req.url);
    if (!["/mcp", "/poll", "/result"].includes(u.pathname)) return new Response("APK Explorer MCP: POST /mcp");
    const key = u.searchParams.get("key") || req.headers.get("authorization")?.replace("Bearer ", "");
    if (!env.MCP_TOKEN || key !== env.MCP_TOKEN) return new Response("Unauthorized", { status: 401 });
    const relay = () => env.RELAY.get(env.RELAY.idFromName("phone"));
    if (u.pathname !== "/mcp") return relay().fetch(req);
    if (req.method !== "POST") return new Response("APK Explorer MCP is online. Connect an MCP client to this URL.");
    let m;
    try { m = await req.json(); } catch { return new Response("Bad JSON", { status: 400 }); }
    if (m.id === undefined) return new Response(null, { status: 202 });
    const ok = (result) => Response.json({ jsonrpc: "2.0", id: m.id, result });
    if (m.method === "initialize") return ok({ protocolVersion: m.params?.protocolVersion || "2025-06-18", capabilities: { tools: {} }, serverInfo: { name: "apk-explorer", version: "1.0.0" } });
    if (m.method === "ping") return ok({});
    if (m.method === "tools/list") return ok({ tools: TOOLS });
    if (m.method === "tools/call") {
      if (m.params.name.startsWith("phone_")) {
        const r = await (await relay().fetch("https://relay/call", { method: "POST", body: JSON.stringify({ name: m.params.name, args: m.params.arguments || {} }) })).json();
        return ok({ content: [{ type: "text", text: r.text }], isError: !!r.error });
      }
      try { return ok({ content: [{ type: "text", text: await run(m.params.name, m.params.arguments || {}) }] }); }
      catch (e) { return ok({ content: [{ type: "text", text: e.message }], isError: true }); }
    }
    return Response.json({ jsonrpc: "2.0", id: m.id, error: { code: -32601, message: "Method not found" } });
  },
};
