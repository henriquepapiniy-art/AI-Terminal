#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail

REPO_ARCHIVE="https://codeload.github.com/henriquepapiniy-art/AI-Terminal/tar.gz/refs/heads/feat/hybrid-ai-core"
FREELLMAPI_ARCHIVE="https://codeload.github.com/tashfeenahmed/freellmapi/tar.gz/refs/heads/main"
INSTALL_DIR="$HOME/AI-Terminal"
RUNTIME_DIR="$INSTALL_DIR/.runtime/freellmapi"
STATE_DIR="$HOME/.local/state/ai-terminal"
mkdir -p "$STATE_DIR"

fail() { printf '\n[ERRO] %s\n' "$*" >&2; exit 1; }
info() { printf '\n[AI-Terminal] %s\n' "$*"; }

[[ -n "${PREFIX:-}" && -d "$PREFIX" ]] || fail "Execute este instalador dentro do Termux."
command -v pkg >/dev/null 2>&1 || fail "Comando pkg não encontrado."

info "Atualizando Termux e instalando requisitos..."
pkg update -y
pkg upgrade -y
pkg install -y curl tar nodejs-lts rust

command -v curl >/dev/null 2>&1 || fail "curl não foi instalado."
command -v tar >/dev/null 2>&1 || fail "tar não foi instalado."
command -v node >/dev/null 2>&1 || fail "Node.js não foi instalado."
command -v npm >/dev/null 2>&1 || fail "npm não foi instalado."
command -v cargo >/dev/null 2>&1 || fail "Rust/Cargo não foi instalado."

NODE_MAJOR="$(node -p 'Number(process.versions.node.split(".")[0])')"
NODE_MINOR="$(node -p 'Number(process.versions.node.split(".")[1])')"
if (( NODE_MAJOR < 22 || (NODE_MAJOR == 22 && NODE_MINOR < 13) )); then
  fail "FreeLLMAPI no Android requer Node.js 22.13 ou superior. Encontrado: $(node --version)"
fi

download_archive() {
  local url="$1" destination="$2" label="$3" temp
  [[ ! -e "$destination" ]] || fail "$destination já existe. Renomeie ou faça backup dessa pasta antes de instalar."
  temp="$(mktemp -d)"
  info "Baixando $label sem GitHub CLI e sem autenticação..."
  if ! curl -fL --retry 3 "$url" -o "$temp/source.tar.gz"; then
    rm -rf "$temp"
    fail "Não foi possível baixar $label. Verifique a conexão e se o repositório é público."
  fi
  mkdir -p "$destination"
  if ! tar -xzf "$temp/source.tar.gz" --strip-components=1 -C "$destination"; then
    rm -rf "$temp" "$destination"
    fail "Não foi possível extrair $label."
  fi
  rm -rf "$temp"
}

if [[ -d "$INSTALL_DIR/.git" ]]; then
  info "Atualizando AI-Terminal pelo Git..."
  git -C "$INSTALL_DIR" fetch origin "feat/hybrid-ai-core"
  git -C "$INSTALL_DIR" checkout "feat/hybrid-ai-core"
  git -C "$INSTALL_DIR" pull --ff-only origin "feat/hybrid-ai-core"
elif [[ -f "$INSTALL_DIR/Cargo.toml" && -f "$INSTALL_DIR/scripts/install-termux.sh" ]]; then
  info "Usando os arquivos AI-Terminal já baixados do arquivo público."
elif [[ ! -e "$INSTALL_DIR" ]]; then
  download_archive "$REPO_ARCHIVE" "$INSTALL_DIR" "AI-Terminal"
else
  fail "$INSTALL_DIR existe, mas não parece conter o AI-Terminal. Faça backup ou renomeie a pasta."
fi

mkdir -p "$(dirname "$RUNTIME_DIR")"
if [[ -d "$RUNTIME_DIR/.git" ]]; then
  info "Atualizando FreeLLMAPI pelo Git..."
  git -C "$RUNTIME_DIR" pull --ff-only
elif [[ ! -d "$RUNTIME_DIR" ]]; then
  download_archive "$FREELLMAPI_ARCHIVE" "$RUNTIME_DIR" "FreeLLMAPI"
else
  fail "$RUNTIME_DIR existe e não é um clone Git."
fi

info "Instalando dependências do FreeLLMAPI..."
(
  cd "$RUNTIME_DIR"
  npm config set fetch-retries 5
  npm config set fetch-retry-mintimeout 20000
  npm config set fetch-retry-maxtimeout 120000
  npm config set fetch-timeout 120000

  installed=0
  for attempt in 1 2 3; do
    info "npm install: tentativa $attempt de 3..."
    if npm install --no-audit --no-fund; then
      installed=1
      break
    fi
    if (( attempt < 3 )); then
      echo "A instalação falhou; aguardando 10 segundos antes de tentar novamente..."
      sleep 10
    fi
  done

  if (( installed == 0 )); then
    echo "Falha ao baixar dependências após 3 tentativas. Isso pode ser uma interrupção de rede (ECONNRESET)."
    echo "Verifique a conexão e tente novamente com:"
    echo "cd \"$RUNTIME_DIR\" && npm install --no-audit --no-fund"
    exit 1
  fi
)

if [[ ! -f "$RUNTIME_DIR/.env" ]] || ! grep -q '^ENCRYPTION_KEY=' "$RUNTIME_DIR/.env"; then
  info "Criando chave local de criptografia do FreeLLMAPI..."
  KEY="$(node -e 'console.log(require("crypto").randomBytes(32).toString("hex"))')"
  if [[ -f "$RUNTIME_DIR/.env" ]]; then
    grep -v '^ENCRYPTION_KEY=' "$RUNTIME_DIR/.env" > "$RUNTIME_DIR/.env.tmp" || true
    mv "$RUNTIME_DIR/.env.tmp" "$RUNTIME_DIR/.env"
  fi
  printf 'ENCRYPTION_KEY=%s\nPORT=3001\n' "$KEY" >> "$RUNTIME_DIR/.env"
  chmod 600 "$RUNTIME_DIR/.env"
fi

info "Compilando o núcleo Rust..."
(
  cd "$INSTALL_DIR"
  cargo test --workspace
  cargo build --release --workspace
)

start_service() {
  local name="$1" dir="$2" cmd="$3"
  local pid_file="$STATE_DIR/$name.pid" log_file="$STATE_DIR/$name.log"
  if [[ -f "$pid_file" ]] && kill -0 "$(cat "$pid_file")" 2>/dev/null; then
    info "$name já está em execução."
    return
  fi
  rm -f "$pid_file"
  info "Iniciando $name..."
  (
    cd "$dir"
    nohup bash -lc "$cmd" > "$log_file" 2>&1 < /dev/null &
    echo "$!" > "$pid_file"
  )
  sleep 3
  if ! kill -0 "$(cat "$pid_file")" 2>/dev/null; then
    rm -f "$pid_file"
    tail -n 50 "$log_file" 2>/dev/null || true
    fail "$name não iniciou. Consulte o log indicado."
  fi
}

start_service "freellmapi" "$RUNTIME_DIR" "npm run dev"
start_service "ai-terminal-web" "$INSTALL_DIR" "node web/server.mjs"

if command -v termux-wake-lock >/dev/null 2>&1; then termux-wake-lock || true; fi

cat <<EOF

====================================================
 AI-Terminal instalado e iniciado
====================================================

Interface AI-Terminal: http://127.0.0.1:4173
Painel FreeLLMAPI:      http://127.0.0.1:5173
API FreeLLMAPI:         http://127.0.0.1:3001/v1

1. Abra o painel FreeLLMAPI e crie sua conta local.
2. Cadastre os provedores e gere uma chave unificada.
3. Abra AI-Terminal em http://127.0.0.1:4173.
4. Entre em Configurações e cole a chave unificada.

Logs:
  tail -f "$STATE_DIR/freellmapi.log"
  tail -f "$STATE_DIR/ai-terminal-web.log"

Para iniciar a interface AI-Terminal novamente:
  cd "$INSTALL_DIR" && bash scripts/start-web.sh

O painel FreeLLMAPI deve ser iniciado separadamente com:
  cd "$RUNTIME_DIR" && npm run dev

Os serviços escutam apenas em localhost. Não exponha essas portas à internet.
====================================================
EOF
