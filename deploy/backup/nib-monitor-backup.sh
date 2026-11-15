#!/usr/bin/env bash
# =====================================================================================
# NiB Monitor — nightly encrypted MySQL backup (run by nib-monitor-backup.timer).
#
# Configuration: /etc/nib-monitor/backup.env (root:root 600)
#   BACKUP_DIR=/var/backups/nib-monitor
#   DB_NAME=niB_mOnitor
#   MYSQL_DEFAULTS_FILE=/etc/nib-monitor/backup.my.cnf   # [client] user=nib_backup password=... host=...
#   KEY_FILE=/etc/nib-monitor/backup.key                  # openssl rand -base64 48 > backup.key; chmod 600
#   RETENTION_DAYS=14
#
# Restore (test it regularly, on a scratch server):
#   openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass file:/etc/nib-monitor/backup.key \
#     -in nib-monitor_<db>_<timestamp>.sql.gz.enc | gunzip | mysql --defaults-extra-file=<admin.cnf> <scratch_db>
# The key file is as sensitive as the database: keep a copy in the bank's key escrow.
# =====================================================================================
set -euo pipefail
umask 077

CONF="${NIB_BACKUP_CONF:-/etc/nib-monitor/backup.env}"
# shellcheck source=/dev/null
source "$CONF"
: "${BACKUP_DIR:?}" "${DB_NAME:?}" "${MYSQL_DEFAULTS_FILE:?}" "${KEY_FILE:?}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"

mkdir -p "$BACKUP_DIR"
stamp="$(date +%Y%m%d_%H%M%S)"
target="$BACKUP_DIR/nib-monitor_${DB_NAME}_${stamp}.sql.gz.enc"

mysqldump --defaults-extra-file="$MYSQL_DEFAULTS_FILE" \
    --single-transaction --quick --no-tablespaces --routines --triggers --events --hex-blob \
    --set-gtid-purged=OFF "$DB_NAME" \
  | gzip -6 \
  | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass "file:$KEY_FILE" -out "$target.part"

mv "$target.part" "$target"
sha256sum "$target" > "$target.sha256"
find "$BACKUP_DIR" -maxdepth 1 -name 'nib-monitor_*.sql.gz.enc*' -mtime +"$RETENTION_DAYS" -delete

size="$(du -h "$target" | cut -f1)"
logger -t nib-monitor-backup "backup completed: $target ($size)"
echo "backup completed: $target ($size)"
