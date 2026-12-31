#!/usr/bin/env bash
set -Eeuo pipefail
REPO="henriquepapiniy-art/AI-Terminal"
BRANCH="feat/hybrid-ai-core"
DEST="$HOME/AI-Terminal"
fail(){ echo "[ERRO] $*" >&2; exit 1; }
info(){ echo "[AI-Terminal] $*"; }
[[ "$(uname -m)" == "x86_64" ]] || fail "Este instalador Debian foi preparado para x86_64."
command -v apt-get >/dev/null 2>&1 || fail "Use este instalador em Debian/Ubuntu."
info "Instalando ferramentas de compilação..."
sudo apt-get update
sudo apt-get install -y git gh curl build-essential pkg-config libssl-dev libsqlite3-dev rustc cargo nodejs npm
if ! gh auth status >/dev/null 2>&1; then gh auth login; fi
gh auth setup-git
if [[ -d "$DEST/.git" ]]; then
  [[ "$(git -C "$DEST" remote get-url origin)" == "https://github.com/$REPO.git" || "$(git -C "$DEST" remote get-url origin)" == "git@github.com:$REPO.git" ]] || fail "$DEST já contém outro repositório."
  git -C "$DEST" fetch origin "$BRANCH"
  git -C "$DEST" checkout "$BRANCH"
  git -C "$DEST" pull --ff-only origin "$BRANCH"
else
  [[ ! -e "$DEST" ]] || fail "$DEST existe e não é um clone Git. Faça backup ou renomeie a pasta."
  gh repo clone "$REPO" "$DEST" -- --branch "$BRANCH"
fi
cd "$DEST"
info "Executando testes do núcleo e compilando AI-Terminal..."
cargo test --workspace
cargo build --release --workspace
mkdir -p "$HOME/.local/bin"
ln -sfn "$DEST/target/release/ai-terminal" "$HOME/.local/bin/ai-terminal"
if ! grep -q 'HOME/.local/bin' "$HOME/.profile" 2>/dev/null; then echo 'export PATH="$HOME/.local/bin:$PATH"' >> "$HOME/.profile"; fi
cat <<EOF

AI-Terminal instalado no Debian.
Execute: source ~/.profile && ai-terminal
Projeto: $DEST
Interface web: cd "$DEST" && bash scripts/start-web.sh
EOF
