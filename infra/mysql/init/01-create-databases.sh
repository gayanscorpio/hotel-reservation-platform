#!/bin/bash
# =============================================================================
# Runs ONCE, the first time the MySQL container starts with an EMPTY data volume
# (MySQL's image runs every file in /docker-entrypoint-initdb.d/ at that moment only).
# It creates one database and one limited user per service.
# Why separate databases and users? Each service owns its data; no service can read another's tables.
# =============================================================================

# Stop at the first error, treat unset variables as errors.
set -euo pipefail

# Helper: create database $1 and user $2 with password $3, and give that user full rights on that database only.
# (Flyway, which runs each service's schema migrations, needs rights to CREATE/ALTER tables in its own database.)
create_db () {
  local db="$1" user="$2" pass="$3"
  # Connect as root (password comes from the container's environment) and run the SQL below.
  mysql -uroot -p"${MYSQL_ROOT_PASSWORD}" <<SQL
-- Create the database if it does not exist yet, with full Unicode (emoji, macrons in Māori place names).
CREATE DATABASE IF NOT EXISTS \`${db}\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
-- Create the service user, allowed to connect from any container on the Docker network ('%').
CREATE USER IF NOT EXISTS '${user}'@'%' IDENTIFIED BY '${pass}';
-- Allow that user to do everything, but ONLY inside its own database.
GRANT ALL PRIVILEGES ON \`${db}\`.* TO '${user}'@'%';
SQL
}

# One call per service. Passwords come from env/mysql.env via docker-compose "env_file:" (created by infra/scripts/make-env.sh).
create_db auth_db         auth_user         "${AUTH_DB_PASSWORD}"
create_db hotel_db        hotel_user        "${HOTEL_DB_PASSWORD}"
create_db booking_db      booking_user      "${BOOKING_DB_PASSWORD}"
create_db payment_db      payment_user      "${PAYMENT_DB_PASSWORD}"
create_db notification_db notification_user "${NOTIFICATION_DB_PASSWORD}"

# Make the new privileges active immediately.
mysql -uroot -p"${MYSQL_ROOT_PASSWORD}" -e "FLUSH PRIVILEGES;"
echo "All service databases and users created."
