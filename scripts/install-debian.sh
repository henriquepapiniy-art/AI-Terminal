#!/usr/bin/env bash
set -Eeuo pipefail
REPO="henriquepapiniy-art/AI-Terminal"
BRANCH="feat/hybrid-ai-core"
ARCHIVE_URL="https://codeload.github.com/${REPO}/tar.gz/refs/heads/${BRANCH}"
DEST="$HOME/AI-Terminal"
fail(){ echo "[ERRO] $*" >&2; exit 1; }
info(){ echo "[AI-Terminal] $*"; }
[[ "$(uname -m)" == "x86_64" ]] || fail "Este instalador Debian foi preparado para x86_64."
command -v apt-get >/dev/null 2>&1 || fail "Use este instalador em Debian/Ubuntu."
info "Instalando ferramentas de compilação..."
sudo apt-get update
sudo apt-get install -y curl ca-certificates tar build-essential pkg-config libssl-dev libsqlite3-dev rustc cargo nodejs npm
if [[ -d "$DEST/.git" ]]; then
  info "Atualizando AI-Terminal pelo Git..."
  git -C "$DEST" fetch origin "$BRANCH"
  git -C "$DEST" checkout "$BRANCH"
  git -C "$DEST" pull --ff-only origin "$BRANCH"
elif [[ -f "$DEST/Cargo.toml" && -f "$DEST/scripts/install-debian.sh" ]]; then
  info "Usando os arquivos AI-Terminal já baixados do arquivo público."
elif [[ ! -e "$DEST" ]]; then
  TMP="$(mktemp -d)"
  info "Baixando o repositório público sem autenticação..."
  curl -fL --retry 3 "$ARCHIVE_URL" -o "$TMP/ai-terminal.tar.gz" || fail "Falha ao baixar o repositório público."
  mkdir -p "$DEST"
  tar -xzf "$TMP/ai-terminal.tar.gz" --strip-components=1 -C "$DEST" || fail "Falha ao extrair AI-Terminal."
  rm -rf "$TMP"
else
  fail "$DEST existe e não parece conter o AI-Terminal. Faça backup ou renomeie a pasta."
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
