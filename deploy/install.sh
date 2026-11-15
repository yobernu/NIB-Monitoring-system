#!/usr/bin/env bash
# =====================================================================================
# NiB Monitor — install / upgrade on a Linux server (run as root).
#   ./install.sh /path/to/nib-monitor-1.0.0.jar
# Idempotent: re-running upgrades the JAR and unit files and keeps configuration and data.
# =====================================================================================
set -euo pipefail
JAR="${1:?usage: install.sh <nib-monitor.jar>}"
HERE="$(cd "$(dirname "$0")" && pwd)"
[ "$(id -u)" -eq 0 ] || { echo "run as root" >&2; exit 1; }
command -v java >/dev/null || { echo "Java 21 runtime required" >&2; exit 1; }

id nibmon >/dev/null 2>&1 || useradd --system --home-dir /var/lib/nib-monitor --shell /usr/sbin/nologin nibmon

install -d -m 755 -o root   -g root   /opt/nib-monitor /opt/nib-monitor/bin
install -d -m 700 -o root   -g root   /etc/nib-monitor
install -d -m 750 -o nibmon -g nibmon /var/lib/nib-monitor /var/lib/nib-monitor/tmp \
                                      /var/lib/nib-monitor/spool /var/lib/nib-monitor/watch \
                                      /var/lib/nib-monitor/watch/incoming /var/log/nib-monitor
install -d -m 700 -o root   -g root   /var/backups/nib-monitor

if [ -f /opt/nib-monitor/nib-monitor.jar ]; then
  cp -p /opt/nib-monitor/nib-monitor.jar "/opt/nib-monitor/nib-monitor.jar.$(date +%Y%m%d%H%M%S).previous"
fi
install -m 644 -o root -g root "$JAR" /opt/nib-monitor/nib-monitor.jar
install -m 750 -o root -g root "$HERE/backup/nib-monitor-backup.sh" /opt/nib-monitor/bin/
install -m 755 -o root -g root "$HERE/node-metrics-agent.sh" /opt/nib-monitor/bin/
install -m 644 -o root -g root "$HERE/systemd/nib-monitor.service" "$HERE/systemd/nib-monitor-backup.service" \
                               "$HERE/systemd/nib-monitor-backup.timer" /etc/systemd/system/

if [ ! -f /etc/nib-monitor/nib-monitor.env ]; then
  install -m 600 -o root -g root "$HERE/systemd/nib-monitor.env.example" /etc/nib-monitor/nib-monitor.env
  echo ">> Created /etc/nib-monitor/nib-monitor.env from the template: fill in the secrets before starting."
fi

systemctl daemon-reload
echo ">> Installed. Next steps:"
echo "   1. Database: deploy/mysql/01-create-schema-and-accounts.sql (DBA)"
echo "   2. Edit /etc/nib-monitor/nib-monitor.env (secrets, DB URL, bootstrap admin)"
echo "   3. systemctl enable --now nib-monitor && journalctl -u nib-monitor -f"
echo "   4. After the first login: remove NIB_BOOTSTRAP_ADMIN_* from the env file (optional: deploy/mysql/02-grant-runtime-privileges.sql)"
echo "   5. Backups: create /etc/nib-monitor/backup.env, backup.my.cnf, backup.key; systemctl enable --now nib-monitor-backup.timer"
echo "   6. TLS: deploy/nginx/nib-monitor.conf"
