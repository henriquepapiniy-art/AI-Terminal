#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail

REPO_URL="https://github.com/henriquepapiniy-art/AI-Terminal.git"
FREELLMAPI_URL="https://github.com/tashfeenahmed/freellmapi.git"
INSTALL_DIR="${AI_TERMINAL_DIR:-$HOME/AI-Terminal}"
RUNTIME_DIR="$INSTALL_DIR/.runtime/freellmapi"
LOG_DIR="$HOME/.local/state/ai-terminal"
PID_FILE="$LOG_DIR/freellmapi.pid"
LOG_FILE="$LOG_DIR/freellmapi.log"

fail() {
  printf '\n[ERRO] %s\n' "$*" >&2
  exit 1
}
info() { printf '\n[AI-Terminal] %s\n' "$*"; }

[[ -n "${PREFIX:-}" && -d "$PREFIX" ]] || fail "Este instalador deve ser executado dentro do Termux."
command -v pkg >/dev/null 2>&1 || fail "Comando pkg não encontrado. Abra o Termux oficial e tente novamente."

info "Atualizando os pacotes do Termux..."
pkg update -y
pkg upgrade -y
pkg install -y git nodejs-lts rust

command -v git >/dev/null 2>&1 || fail "Git não foi instalado."
command -v node >/dev/null 2>&1 || fail "Node.js não foi instalado."
command -v npm >/dev/null 2>&1 || fail "npm não foi instalado."
command -v cargo >/dev/null 2>&1 || fail "Rust/Cargo não foi instalado."

NODE_MAJOR="$(node -p 'Number(process.versions.node.split(".")[0])')"
NODE_MINOR="$(node -p 'Number(process.versions.node.split(".")[1])')"
if (( NODE_MAJOR < 22 || (NODE_MAJOR == 22 && NODE_MINOR < 13) )); then
  fail "FreeLLMAPI exige Node.js 22.13 ou superior. Versão encontrada: $(node --version)"
fi

if [[ -e "$INSTALL_DIR" ]]; then
  [[ -d "$INSTALL_DIR/.git" ]] || fail "$INSTALL_DIR já existe e não é um repositório Git. Defina AI_TERMINAL_DIR para outro caminho."
  CURRENT_REMOTE="$(git -C "$INSTALL_DIR" remote get-url origin 2>/dev/null || true)"
  [[ "$CURRENT_REMOTE" == "$REPO_URL" ]] || fail "A pasta $INSTALL_DIR pertence a outro repositório."
  info "Atualizando o AI-Terminal..."
  git -C "$INSTALL_DIR" pull --ff-only
else
  info "Baixando o AI-Terminal..."
  git clone "$REPO_URL" "$INSTALL_DIR"
fi

mkdir -p "$(dirname "$RUNTIME_DIR")"
if [[ -e "$RUNTIME_DIR" ]]; then
  [[ -d "$RUNTIME_DIR/.git" ]] || fail "$RUNTIME_DIR existe, mas não é um clone Git do FreeLLMAPI."
  CURRENT_REMOTE="$(git -C "$RUNTIME_DIR" remote get-url origin 2>/dev/null || true)"
  [[ "$CURRENT_REMOTE" == "$FREELLMAPI_URL" ]] || fail "A pasta de runtime já pertence a outro repositório."
  info "Atualizando o FreeLLMAPI..."
  git -C "$RUNTIME_DIR" pull --ff-only
else
  info "Baixando o FreeLLMAPI..."
  git clone "$FREELLMAPI_URL" "$RUNTIME_DIR"
fi

info "Instalando dependências do FreeLLMAPI..."
(
  cd "$RUNTIME_DIR"
  npm install --no-audit --no-fund
)

info "Compilando o núcleo Rust do AI-Terminal..."
(
  cd "$INSTALL_DIR"
  cargo build --release
)

mkdir -p "$LOG_DIR"
if [[ -f "$PID_FILE" ]] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
  info "FreeLLMAPI já está em execução."
else
  info "Iniciando o painel local do FreeLLMAPI..."
  (
    cd "$RUNTIME_DIR"
    nohup npm run dev > "$LOG_FILE" 2>&1 < /dev/null &
    echo "$!" > "$PID_FILE"
  )
  sleep 4
  if ! kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
    rm -f "$PID_FILE"
    tail -n 60 "$LOG_FILE" 2>/dev/null || true
    fail "FreeLLMAPI não iniciou. Consulte o log acima."
  fi
fi

if command -v termux-wake-lock >/dev/null 2>&1; then
  termux-wake-lock || true
fi

cat <<EOF

========================================================
 AI-Terminal + FreeLLMAPI preparados no Termux
========================================================

AI-Terminal: $INSTALL_DIR
FreeLLMAPI:  $RUNTIME_DIR

Painel local: http://127.0.0.1:5173
API local:    http://127.0.0.1:3001/v1

Log: $LOG_FILE
PID: $PID_FILE

Para abrir o núcleo Rust:
  cd "$INSTALL_DIR"
  ./target/release/ai-terminal

Para ver o log do painel:
  tail -f "$LOG_FILE"

Para parar o processo iniciado por este instalador:
  kill "$(cat "$PID_FILE")" && rm -f "$PID_FILE"

Na primeira abertura do painel, crie a conta local e configure os provedores.
Mantenha o painel em localhost; não o exponha diretamente à internet.

ATENÇÃO: o repositório AI-Terminal atual ainda é um cliente CLI Rust.
O painel web iniciado aqui é o painel do FreeLLMAPI; a interface web
própria do AI-Terminal será uma etapa separada de desenvolvimento.
========================================================
EOF
