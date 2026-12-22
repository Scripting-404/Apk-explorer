#!/bin/bash
# Deploy via Cloudflare API (wrangler does not run natively on Termux)
set -e
cd "$(dirname "$0")"
NAME=apk-explorer-mcp
[ -n "$CF_ACCOUNT_ID" ] || read -rp "Cloudflare Account ID: " CF_ACCOUNT_ID
[ -n "$CF_API_TOKEN" ] || { read -rsp "Cloudflare API Token: " CF_API_TOKEN; echo; }
F=~/.apkx_token; [ -s $F ] || (umask 077; head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n' > $F); TOKEN=$(cat $F)
API=https://api.cloudflare.com/client/v4/accounts/$CF_ACCOUNT_ID/workers
AUTH="Authorization: Bearer $CF_API_TOKEN"
SUBAPI=https://api.cloudflare.com/client/v4/accounts/$CF_ACCOUNT_ID/workers/subdomain
SUB=$(curl -sS "$SUBAPI" -H "$AUTH" | sed -n 's/.*"subdomain": *"\([^"]*\)".*/\1/p')
if [ -z "$SUB" ]; then
  SUB=scripting404-$(head -c 3 /dev/urandom | od -An -tx1 | tr -d ' \n')
  R=$(curl -sS -X PUT "$SUBAPI" -H "$AUTH" -H "Content-Type: application/json" -d '{"subdomain":"'$SUB'"}')
  echo "$R" | grep -q '"success": *true' || { echo "$R"; exit 1; }
  echo "Created workers.dev subdomain: $SUB"
fi
META='{"main_module":"worker.js","compatibility_date":"2026-01-01","bindings":[{"type":"secret_text","name":"MCP_TOKEN","text":"'$TOKEN'"},{"type":"durable_object_namespace","name":"RELAY","class_name":"Relay"}]'
up(){ curl -sS -X PUT "$API/scripts/$NAME" -H "$AUTH" -F "metadata=$1;type=application/json" -F "worker.js=@worker.js;type=application/javascript+module"; }
R=$(up "$META,\"migrations\":{\"new_tag\":\"v1\",\"new_sqlite_classes\":[\"Relay\"]}}")
echo "$R" | grep -q '"success": *true' || R=$(up "$META}")
echo "$R" | grep -q '"success": *true' || { echo "$R"; exit 1; }
curl -sS -X POST "$API/scripts/$NAME/subdomain" -H "$AUTH" -H "Content-Type: application/json" -d '{"enabled":true}' >/dev/null
echo "Phone app URL (Settings > MCP URL): https://$NAME.$SUB.workers.dev/mcp?key=$TOKEN"
echo "AI connector URL (Claude, Gemini, ChatGPT...): https://$NAME.$SUB.workers.dev/mcp"
