const $ = id => document.getElementById(id);
const history = [];
let busy = false;

function setStatus(online, text) {
  document.querySelector(".connection").classList.toggle("online", online);
  $("status-text").textContent = text;
  $("provider-status").textContent = online ? "Conectado" : "Não conectado";
  $("provider-status").style.color = online ? "#68c99b" : "#d9b77e";
}
function showView(name) {
  document.querySelectorAll(".view").forEach(el => el.classList.toggle("active", el.id === "view-" + name));
  document.querySelectorAll(".nav-item[data-view]").forEach(el => el.classList.toggle("active", el.dataset.view === name));
  $("page-title").textContent = ({chat:"Panzer",providers:"Modelos e provedores",settings:"Configurações"})[name];
  $("sidebar").classList.remove("open");
}
function addMessage(role, content) {
  $("welcome").hidden = true;
  const row = document.createElement("div");
  row.className = "message " + role;
  const avatar = document.createElement("div");
  avatar.className = "avatar";
  avatar.textContent = role === "user" ? "EU" : "P";
  const bubble = document.createElement("div");
  bubble.className = "bubble";
  bubble.textContent = content;
  row.append(avatar,bubble);
  $("messages").append(row);
  row.scrollIntoView({behavior:"smooth",block:"end"});
  return bubble;
}
async function loadModels() {
  try {
    const r = await fetch("/api/models");
    if (!r.ok) return;
    const data = await r.json();
    const select = $("model-select");
    const previous = select.value;
    const models = Array.isArray(data.data) ? data.data : [];
    select.replaceChildren(new Option("Modelo automático","auto"));
    for (const model of models) if (model.id) select.add(new Option(model.id,model.id));
    if ([...select.options].some(option=>option.value===previous)) select.value=previous;
  } catch {}
}
async function refreshHealth() {
  try {
    const r = await fetch("/api/health");
    const data = await r.json();
    setStatus(Boolean(data.connected), data.connected ? "FreeLLMAPI conectado" : "FreeLLMAPI desconectado");
    if (data.connected) await loadModels();
  } catch { setStatus(false,"Servidor local indisponível"); }
}
async function sendMessage(text) {
  if (busy || !text.trim()) return;
  busy = true;
  $("send-button").disabled = true;
  history.push({role:"user",content:text});
  addMessage("user",text);
  $("prompt").value = "";
  const output = addMessage("assistant","A Panzer está consultando o modelo...");
  output.classList.add("typing");
  try {
    const response = await fetch("/api/chat",{
      method:"POST",
      headers:{"Content-Type":"application/json"},
      body:JSON.stringify({model:$("model-select").value,messages:history})
    });
    const data = await response.json();
    if (!response.ok) throw new Error(data?.error?.message || data.error || "Falha na API (" + response.status + ").");
    const answer = data?.choices?.[0]?.message?.content;
    if (typeof answer !== "string") throw new Error("O provedor não retornou uma resposta de texto.");
    output.textContent = answer;
    output.classList.remove("typing");
    history.push({role:"assistant",content:answer});
  } catch(error) {
    output.textContent = "Não foi possível obter uma resposta: " + error.message;
    output.classList.remove("typing");
    history.pop();
  } finally {
    busy = false;
    $("send-button").disabled = false;
    $("prompt").focus();
  }
}
async function loadConfig() {
  const r = await fetch("/api/config");
  const config = await r.json();
  $("base-url").value = config.baseUrl;
  $("api-key").placeholder = config.hasKey ? "Chave salva (digite outra para substituir)" : "Cole sua chave unificada aqui";
  await refreshHealth();
}
document.querySelectorAll(".nav-item[data-view]").forEach(button=>button.addEventListener("click",()=>showView(button.dataset.view)));
$("menu-button").addEventListener("click",()=>$("sidebar").classList.toggle("open"));
function resetChat() {
  history.length = 0;
  $("messages").replaceChildren();
  $("welcome").hidden = false;
  showView("chat");
}
$("new-chat").addEventListener("click",resetChat);
$("new-chat-top").addEventListener("click",resetChat);
$("chat-form").addEventListener("submit",event=>{event.preventDefault();sendMessage($("prompt").value);});
$("prompt").addEventListener("keydown",event=>{
  if(event.key==="Enter"&&!event.shiftKey){event.preventDefault();$("chat-form").requestSubmit();}
});
document.querySelectorAll("[data-prompt]").forEach(button=>button.addEventListener("click",()=>sendMessage(button.dataset.prompt)));
$("settings-form").addEventListener("submit",async event=>{
  event.preventDefault();
  const message = $("settings-message");
  message.textContent = "Salvando...";
  try {
    const r = await fetch("/api/config",{
      method:"POST",
      headers:{"Content-Type":"application/json"},
      body:JSON.stringify({baseUrl:$("base-url").value,apiKey:$("api-key").value})
    });
    const data = await r.json();
    if(!r.ok) throw new Error(data.error || "Não foi possível salvar.");
    $("api-key").value = "";
    $("api-key").placeholder = data.hasKey ? "Chave salva (digite outra para substituir)" : "Cole sua chave unificada aqui";
    message.textContent = "Configurações salvas.";
    await refreshHealth();
  } catch(error) { message.textContent = error.message; }
});
$("clear-key").addEventListener("click",async()=>{
  if(!confirm("Remover a chave unificada salva neste dispositivo?")) return;
  try {
    const r = await fetch("/api/config",{
      method:"POST",
      headers:{"Content-Type":"application/json"},
      body:JSON.stringify({baseUrl:$("base-url").value,clearKey:true})
    });
    const data = await r.json();
    $("api-key").value = "";
    $("api-key").placeholder = "Cole sua chave unificada aqui";
    $("settings-message").textContent = data.ok ? "Chave removida." : (data.error || "Falha ao remover.");
    await refreshHealth();
  } catch(error) { $("settings-message").textContent = error.message; }
});
loadConfig().catch(()=>setStatus(false,"Não foi possível carregar a configuração"));