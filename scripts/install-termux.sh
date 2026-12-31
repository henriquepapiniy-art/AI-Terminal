#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail

REPO_URL="https://github.com/henriquepapiniy-art/AI-Terminal.git"
REPO_BRANCH="feat/hybrid-ai-core"
FREELLMAPI_URL="https://github.com/tashfeenahmed/freellmapi.git"
INSTALL_DIR="$HOME/AI-Terminal"
RUNTIME_DIR="$INSTALL_DIR/.runtime/freellmapi"
STATE_DIR="$HOME/.local/state/ai-terminal"
mkdir -p "$STATE_DIR"

fail() { printf '\n[ERRO] %s\n' "$*" >&2; exit 1; }
info() { printf '\n[AI-Terminal] %s\n' "$*"; }

[[ -n "$PREFIX" && -d "$PREFIX" ]] || fail "Execute este instalador dentro do Termux."
command -v pkg >/dev/null 2>&1 || fail "Comando pkg não encontrado."

info "Atualizando Termux e instalando requisitos..."
pkg update -y
pkg upgrade -y
pkg install -y git gh nodejs-lts rust

command -v git >/dev/null 2>&1 || fail "Git não foi instalado."
command -v gh >/dev/null 2>&1 || fail "GitHub CLI não foi instalado."
if ! gh auth status >/dev/null 2>&1; then
  info "Entre na sua conta GitHub para baixar o repositório privado AI-Terminal..."
  gh auth login
fi
gh auth setup-git
command -v node >/dev/null 2>&1 || fail "Node.js não foi instalado."
command -v npm >/dev/null 2>&1 || fail "npm não foi instalado."
command -v cargo >/dev/null 2>&1 || fail "Rust/Cargo não foi instalado."

NODE_MAJOR="$(node -p 'Number(process.versions.node.split(".")[0])')"
NODE_MINOR="$(node -p 'Number(process.versions.node.split(".")[1])')"
if (( NODE_MAJOR < 22 || (NODE_MAJOR == 22 && NODE_MINOR < 13) )); then
  fail "FreeLLMAPI no Android requer Node.js 22.13 ou superior. Encontrado: $(node --version)"
fi

if [[ -d "$INSTALL_DIR/.git" ]]; then
  [[ "$(git -C "$INSTALL_DIR" remote get-url origin)" == "$REPO_URL" ]] || fail "A pasta $INSTALL_DIR não pertence ao AI-Terminal oficial."
  info "Atualizando AI-Terminal..."
  git -C "$INSTALL_DIR" fetch origin "$REPO_BRANCH"\n  git -C "$INSTALL_DIR" checkout "$REPO_BRANCH"\n  git -C "$INSTALL_DIR" pull --ff-only origin "$REPO_BRANCH"
elif [[ -e "$INSTALL_DIR" ]]; then
  fail "$INSTALL_DIR existe e não é um clone Git. Renomeie a pasta ou faça backup antes de continuar."
else
  info "Baixando AI-Terminal..."
  gh repo clone "henriquepapiniy-art/AI-Terminal" "$INSTALL_DIR" -- --branch "$REPO_BRANCH"
fi

mkdir -p "$(dirname "$RUNTIME_DIR")"
if [[ -d "$RUNTIME_DIR/.git" ]]; then
  [[ "$(git -C "$RUNTIME_DIR" remote get-url origin)" == "$FREELLMAPI_URL" ]] || fail "A pasta FreeLLMAPI existente tem outra origem Git."
  info "Atualizando FreeLLMAPI..."
  git -C "$RUNTIME_DIR" pull --ff-only
elif [[ -e "$RUNTIME_DIR" ]]; then
  fail "$RUNTIME_DIR existe e não é um clone Git."
else
  info "Baixando FreeLLMAPI..."
  git clone "$FREELLMAPI_URL" "$RUNTIME_DIR"
fi

info "Instalando dependências do FreeLLMAPI..."
(
  cd "$RUNTIME_DIR"
  if ! npm install --no-audit --no-fund; then
    if npm approve-scripts esbuild >/dev/null 2>&1; then
      npm install --no-audit --no-fund
    else
      echo "O npm bloqueou um script de dependência. Execute: cd \"$RUNTIME_DIR\" && npm approve-scripts esbuild && npm install"
      exit 1
    fi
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
  cargo test --workspace\n  cargo build --release --workspace
)

start_service() {
  NAME="$1"
  DIR="$2"
  CMD="$3"
  PID_FILE="$STATE_DIR/$NAME.pid"
  LOG_FILE="$STATE_DIR/$NAME.log"
  if [[ -f "$PID_FILE" ]] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
    info "$NAME já está em execução."
    return
  fi
  rm -f "$PID_FILE"
  info "Iniciando $NAME..."
  (
    cd "$DIR"
    nohup bash -lc "$CMD" > "$LOG_FILE" 2>&1 < /dev/null &
    echo "$!" > "$PID_FILE"
  )
  sleep 3
  if ! kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
    rm -f "$PID_FILE"
    tail -n 50 "$LOG_FILE" 2>/dev/null || true
    fail "$NAME não iniciou. Consulte o log indicado."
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
