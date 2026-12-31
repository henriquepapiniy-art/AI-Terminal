#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail
ROOT="$HOME/AI-Terminal"
PORT=4173
if [ -n "$AI_TERMINAL_WEB_PORT" ]; then PORT="$AI_TERMINAL_WEB_PORT"; fi
command -v node >/dev/null 2>&1 || { echo "Node.js não encontrado."; exit 1; }
[[ -f "$ROOT/web/server.mjs" ]] || { echo "AI-Terminal não encontrado em $ROOT."; exit 1; }
cd "$ROOT"
if command -v termux-wake-lock >/dev/null 2>&1; then termux-wake-lock || true; fi
echo "AI-Terminal: http://127.0.0.1:$PORT"
exec node web/server.mjs
