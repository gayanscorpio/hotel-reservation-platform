#!/bin/bash
# =============================================================================
# Backs up ALL five service databases from the running docker-compose MySQL
# into ./backups/hotel-platform-<date>.sql.gz
# Usage (from the repository root):   ./infra/scripts/db-backup.sh
# =============================================================================
set -euo pipefail

# Folder for backup files (created if missing).
BACKUP_DIR="${BACKUP_DIR:-./backups}"
mkdir -p "$BACKUP_DIR"

# File name with date and time, e.g. hotel-platform-2026-12-21-160500.sql.gz
FILE="$BACKUP_DIR/hotel-platform-$(date +%F-%H%M%S).sql.gz"

# Run mysqldump INSIDE the mysql container:
#   --databases ...        dump exactly these five databases (and include CREATE DATABASE statements)
#   --single-transaction   take a consistent snapshot without locking tables (works for InnoDB)
#   --routines --events    also save stored procedures and scheduled events
#   --set-gtid-purged=OFF  keep the dump portable
# Then compress the output with gzip and write it to the file.
docker compose exec -T mysql sh -c \
  'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --events --set-gtid-purged=OFF \
   --databases auth_db hotel_db booking_db payment_db notification_db' | gzip > "$FILE"

echo "Backup written to $FILE"
