#!/data/data/com.termux/files/usr/bin/bash
# Lance le serveur MCP Pronote sur le téléphone (Termux) + un tunnel Cloudflare.
# Usage : bash termux.sh            (bash termux.sh --reset pour ressaisir la config)
set -euo pipefail
cd "$(dirname "$0")"

ENV_FILE="$HOME/.pronote-mcp.env"
PORT=8000

if [ "${1:-}" = "--reset" ]; then
  rm -f "$ENV_FILE"
fi

if [ ! -f "$ENV_FILE" ]; then
  echo "Première configuration (enregistrée dans $ENV_FILE, lisible par toi seul)."
  read -r -p "Adresse Pronote élève (…/pronote/eleve.html) : " url
  read -r -p "ENT [ent_94] : " ent
  read -r -p "Identifiant EduConnect / ENT : " user
  read -r -s -p "Mot de passe : " pass
  echo
  secret=$(python -c 'import secrets; print(secrets.token_urlsafe(32))')
  umask 077
  {
    printf 'export PRONOTE_URL=%q\n' "$url"
    printf 'export PRONOTE_ENT=%q\n' "${ent:-ent_94}"
    printf 'export PRONOTE_USERNAME=%q\n' "$user"
    printf 'export PRONOTE_PASSWORD=%q\n' "$pass"
    printf 'export MCP_SECRET=%q\n' "$secret"
  } > "$ENV_FILE"
fi

# shellcheck disable=SC1090
source "$ENV_FILE"
export PORT

command -v termux-wake-lock >/dev/null && termux-wake-lock || true

python server.py > server.log 2>&1 &
SERVER_PID=$!
cloudflared tunnel --no-autoupdate --url "http://localhost:$PORT" > tunnel.log 2>&1 &
TUNNEL_PID=$!
trap 'kill $SERVER_PID $TUNNEL_PID 2>/dev/null; command -v termux-wake-unlock >/dev/null && termux-wake-unlock || true' EXIT

echo "Démarrage du tunnel…"
public=""
for _ in $(seq 60); do
  public=$(grep -o 'https://[a-z0-9-]*\.trycloudflare\.com' tunnel.log | head -1 || true)
  [ -n "$public" ] && break
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then
    echo "Le serveur s'est arrêté :"; tail -n 20 server.log; exit 1
  fi
  sleep 1
done

if [ -z "$public" ]; then
  echo "Pas d'adresse de tunnel :"; tail -n 20 tunnel.log; exit 1
fi

echo
echo "Adresse du connecteur à coller dans Claude (ne la partage pas) :"
echo "  $public/$MCP_SECRET/mcp"
echo
echo "Elle change à chaque lancement. Laisse Termux ouvert ; Ctrl+C pour arrêter."
echo "Journal du serveur : tail -f $(pwd)/server.log"
wait "$SERVER_PID"
