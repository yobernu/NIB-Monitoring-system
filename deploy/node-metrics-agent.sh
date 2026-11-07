#!/usr/bin/env bash
# NiB Monitor — node metrics agent.
# Pushes this host's CPU / memory / disk utilisation to PUT /api/servers/{node}/metrics.
#
# Install on each monitored node (Linux), run every minute from cron or a systemd timer:
#   * * * * * /opt/nib-monitor/node-metrics-agent.sh >> /var/log/nib-metrics-agent.log 2>&1
#
# Configuration: /etc/nib-monitor/agent.env (owner root, chmod 600):
#   NIB_MONITOR_URL=https://nib-monitor.internal          # console base URL (HTTPS)
#   NIB_NODE_NAME=nib-t24-core01                         # node name as registered in the console
#   NIB_AGENT_USERNAME=metrics-t24-core01                # one dedicated account per node, holding SERVERS_MANAGE
#                                                        # (logout revokes all of an account's tokens)
#   NIB_AGENT_PASSWORD=...                               # its password (already changed after first login)
#   NIB_CA_BUNDLE=/etc/nib-monitor/ca.pem                # optional: internal CA certificate
#   NIB_DISK_PATH=/                                      # optional: filesystem to report
set -euo pipefail

ENV_FILE="${NIB_AGENT_ENV:-/etc/nib-monitor/agent.env}"
# shellcheck disable=SC1090
[ -r "$ENV_FILE" ] && . "$ENV_FILE"
: "${NIB_MONITOR_URL:?set NIB_MONITOR_URL}" "${NIB_NODE_NAME:?set NIB_NODE_NAME}"
: "${NIB_AGENT_USERNAME:?set NIB_AGENT_USERNAME}" "${NIB_AGENT_PASSWORD:?set NIB_AGENT_PASSWORD}"

CURL=(curl --silent --show-error --fail --max-time 15)
[ -n "${NIB_CA_BUNDLE:-}" ] && CURL+=(--cacert "$NIB_CA_BUNDLE")

json_escape() { printf '%s' "$1" | sed 's/\\/\\\\/g; s/"/\\"/g'; }

# --- measure ---------------------------------------------------------------
read -r _ u1 n1 s1 i1 w1 x1 y1 z1 _ < /proc/stat
sleep 1
read -r _ u2 n2 s2 i2 w2 x2 y2 z2 _ < /proc/stat
busy=$(( (u2+n2+s2+x2+y2+z2) - (u1+n1+s1+x1+y1+z1) ))
total=$(( busy + (i2+w2) - (i1+w1) ))
cpu=$(awk -v b="$busy" -v t="$total" 'BEGIN { printf "%.1f", (t > 0 ? 100 * b / t : 0) }')
mem=$(awk '/MemTotal/ {t=$2} /MemAvailable/ {a=$2} END { printf "%.1f", (t > 0 ? 100 * (t - a) / t : 0) }' /proc/meminfo)
disk=$(df -P "${NIB_DISK_PATH:-/}" | awk 'NR==2 { gsub("%", "", $5); print $5 }')

# --- authenticate (short-lived token, never written to disk) -----------------
login_body=$(printf '{"username":"%s","password":"%s"}' "$(json_escape "$NIB_AGENT_USERNAME")" "$(json_escape "$NIB_AGENT_PASSWORD")")
token=$("${CURL[@]}" -H 'Content-Type: application/json' -d "$login_body" "$NIB_MONITOR_URL/api/auth/login" \
  | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
[ -n "$token" ] || { echo "$(date -Is) login failed" >&2; exit 1; }

# --- push ---------------------------------------------------------------------
payload=$(printf '{"cpuPercent":%s,"memoryPercent":%s,"diskPercent":%s}' "$cpu" "$mem" "$disk")
"${CURL[@]}" -X PUT -H "Authorization: Bearer $token" -H 'Content-Type: application/json' -d "$payload" \
  "$NIB_MONITOR_URL/api/servers/$NIB_NODE_NAME/metrics" > /dev/null
"${CURL[@]}" -X POST -H "Authorization: Bearer $token" "$NIB_MONITOR_URL/api/auth/logout" > /dev/null || true
echo "$(date -Is) $NIB_NODE_NAME cpu=$cpu mem=$mem disk=$disk"
