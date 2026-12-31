#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PORT="$(printenv AI_TERMINAL_WEB_PORT 2>/dev/null || true)"
[[ -n "$PORT" ]] || PORT=4173
command -v node >/dev/null 2>&1 || { echo "Node.js não encontrado."; exit 1; }
[[ -f "$ROOT/web/server.mjs" ]] || { echo "AI-Terminal não encontrado em $ROOT."; exit 1; }
cd "$ROOT"
if command -v termux-wake-lock >/dev/null 2>&1; then termux-wake-lock || true; fi
echo "AI-Terminal: http://127.0.0.1:$PORT"
exec node web/server.mjs
