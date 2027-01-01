#!/bin/bash
# =============================================================================
# Restores a backup made by db-backup.sh into the running docker-compose MySQL.
# WARNING: this REPLACES the data in the five service databases.
# Usage:   ./infra/scripts/db-restore.sh ./backups/hotel-platform-2026-12-21-160500.sql.gz
# Stop the application services first:   docker compose stop auth-service hotel-service booking-service
# =============================================================================
set -euo pipefail

# The backup file must be given as the first argument.
FILE="${1:?Usage: db-restore.sh <backup.sql.gz>}"

# Safety question before anything is overwritten.
read -r -p "This overwrites the platform databases with $FILE. Type YES to continue: " ANSWER
[ "$ANSWER" = "YES" ] || { echo "Cancelled."; exit 1; }

# Decompress the file and feed it to the mysql client inside the container.
gunzip -c "$FILE" | docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD"'

echo "Restore finished. Start the services again:  docker compose start"
