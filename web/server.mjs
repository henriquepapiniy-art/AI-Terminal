import http from "node:http";
import fs from "node:fs/promises";
import path from "node:path";
import os from "node:os";
import { fileURLToPath } from "node:url";

const ROOT = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC = path.join(ROOT, "public");
const HOST = "127.0.0.1";
const PORT = Number(process.env.AI_TERMINAL_WEB_PORT || 4173);
const CONFIG_DIR = path.join(os.homedir(), ".config", "ai-terminal");
const CONFIG_FILE = path.join(CONFIG_DIR, "web-config.json");
const MAX_BODY = 1024 * 1024;
const mime = { ".html":"text/html; charset=utf-8", ".css":"text/css; charset=utf-8", ".js":"text/javascript; charset=utf-8", ".svg":"image/svg+xml", ".png":"image/png" };

async function readConfig() {
  try {
    const value = JSON.parse(await fs.readFile(CONFIG_FILE, "utf8"));
    return { baseUrl: typeof value.baseUrl === "string" ? value.baseUrl : "http://127.0.0.1:3001/v1", apiKey: typeof value.apiKey === "string" ? value.apiKey : "" };
  } catch { return { baseUrl:"http://127.0.0.1:3001/v1", apiKey:"" }; }
}
async function writeConfig(config) {
  await fs.mkdir(CONFIG_DIR, { recursive:true, mode:0o700 });
  await fs.writeFile(CONFIG_FILE, JSON.stringify(config, null, 2), { mode:0o600 });
  await fs.chmod(CONFIG_FILE, 0o600);
}
function send(res, status, data, type="application/json; charset=utf-8") {
  res.writeHead(status, { "Content-Type":type, "Cache-Control":"no-store", "X-Content-Type-Options":"nosniff", "Referrer-Policy":"no-referrer", "Content-Security-Policy":"default-src 'self'; connect-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; base-uri 'none'; frame-ancestors 'none'" });
  res.end(type.startsWith("application/json") ? JSON.stringify(data) : data);
}
function readBody(req) {
  return new Promise((resolve,reject) => {
    let body = "";
    req.on("data", chunk => { body += chunk; if (Buffer.byteLength(body) > MAX_BODY) { reject(new Error("Corpo muito grande.")); req.destroy(); } });
    req.on("end", () => { try { resolve(JSON.parse(body || "{}")); } catch { reject(new Error("JSON inválido.")); } });
    req.on("error", reject);
  });
}
function validOrigin(req) {
  if (!req.headers.origin) return true;
  try { const u = new URL(req.headers.origin); return ["127.0.0.1","localhost"].includes(u.hostname); } catch { return false; }
}
function upstreamUrl(base, suffix) {
  const u = new URL(base);
  if (!["http:","https:"].includes(u.protocol) || !["127.0.0.1","localhost","::1"].includes(u.hostname)) throw new Error("Por segurança, use um endpoint FreeLLMAPI local.");
  return new URL(suffix, u.toString().replace(/\/?$/, "/"));
}

const server = http.createServer(async (req,res) => {
  try {
    const pathname = new URL(req.url, "http://" + HOST + ":" + PORT).pathname;
    if (req.method === "GET" && pathname === "/api/config") {
      const c = await readConfig(); return send(res,200,{baseUrl:c.baseUrl,hasKey:Boolean(c.apiKey)});
    }
    if (req.method === "POST" && pathname === "/api/config") {
      if (!validOrigin(req)) return send(res,403,{error:"Origem não permitida."});
      const body = await readBody(req);
      const baseUrl = String(body.baseUrl || "http://127.0.0.1:3001/v1").trim().replace(/\/+$/,"");
      const u = new URL(baseUrl);
      if (!["http:","https:"].includes(u.protocol) || !["127.0.0.1","localhost","::1"].includes(u.hostname)) return send(res,400,{error:"Use um endereço local, como http://127.0.0.1:3001/v1."});
      const old = await readConfig();
      const apiKey = body.clearKey === true ? "" : (typeof body.apiKey === "string" && body.apiKey.trim() ? body.apiKey.trim() : old.apiKey);
      await writeConfig({baseUrl,apiKey});
      return send(res,200,{ok:true,baseUrl,hasKey:Boolean(apiKey)});
    }
    if (req.method === "GET" && pathname === "/api/health") {
      const c = await readConfig();
      if (!c.apiKey) return send(res,200,{connected:false,reason:"Configure a chave unificada do FreeLLMAPI."});
      try {
        const r = await fetch(upstreamUrl(c.baseUrl,"models"),{headers:{Authorization:"Bearer " + c.apiKey},signal:AbortSignal.timeout(10000)});
        return send(res,200,{connected:r.ok,status:r.status});
      } catch(e) { return send(res,200,{connected:false,reason:e.message}); }
    }
    if (req.method === "GET" && pathname === "/api/models") {
      const c = await readConfig();
      if (!c.apiKey) return send(res,401,{error:"Configure a chave unificada do FreeLLMAPI."});
      const r = await fetch(upstreamUrl(c.baseUrl,"models"),{headers:{Authorization:"Bearer " + c.apiKey},signal:AbortSignal.timeout(15000)});
      const data = await r.json().catch(()=>({}));
      return send(res,r.status,data);
    }
    if (req.method === "POST" && pathname === "/api/chat") {
      if (!validOrigin(req)) return send(res,403,{error:"Origem não permitida."});
      const c = await readConfig();
      if (!c.apiKey) return send(res,401,{error:"Configure a chave unificada do FreeLLMAPI nas configurações."});
      const body = await readBody(req);
      if (!Array.isArray(body.messages) || body.messages.length < 1 || body.messages.length > 40) return send(res,400,{error:"Histórico de conversa inválido."});
      const messages = body.messages.map(m=>({role:["system","user","assistant"].includes(m?.role)?m.role:"user",content:String(m?.content ?? "").slice(0,30000)}));
      const model = String(body.model || "auto").slice(0,160);
      const r = await fetch(upstreamUrl(c.baseUrl,"chat/completions"),{method:"POST",headers:{Authorization:"Bearer " + c.apiKey,"Content-Type":"application/json"},body:JSON.stringify({model,messages,stream:false}),signal:AbortSignal.timeout(120000)});
      const data = await r.json().catch(()=>({error:{message:"Resposta inválida do provedor."}}));
      return send(res,r.status,data);
    }
    if (req.method !== "GET" && req.method !== "HEAD") return send(res,405,{error:"Método não permitido."});
    const requested = pathname === "/" ? "/index.html" : decodeURIComponent(pathname);
    const target = path.resolve(PUBLIC,"." + requested);
    if (!target.startsWith(PUBLIC + path.sep)) return send(res,403,{error:"Acesso negado."});
    const data = await fs.readFile(target);
    return send(res,200,data,mime[path.extname(target)] || "application/octet-stream");
  } catch(e) { if (!res.headersSent) send(res,500,{error:e.message || "Erro interno."}); else res.destroy(); }
});
server.listen(PORT,HOST,()=>{ console.log("AI-Terminal Web: http://" + HOST + ":" + PORT); console.log("Somente acesso local (localhost)."); });
