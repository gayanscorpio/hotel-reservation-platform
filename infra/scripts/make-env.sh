#!/usr/bin/env bash
# =====================================================================================================
# make-env.sh - creates the secret files env/*.env (one per service) and the committed templates env/*.env.example.
#
# Run it from anywhere:   ./infra/scripts/make-env.sh
#
# Where the values come from, in this order:
#   1. your old .env file, if it exists   -> existing passwords are KEPT, so the MySQL users that were already
#                                           created (MySQL only reads the init script on an EMPTY volume) still match
#   2. otherwise a new random value        -> openssl rand -hex 24 (48 safe characters, no $ or quotes to escape)
# An env file that already exists is NOT overwritten (set FORCE=1 to rewrite it).
# The real files are git-ignored; only the *.env.example templates (with "change-me") go to GitHub.
# =====================================================================================================
set -euo pipefail                                  # stop on any error, on unset variables and on pipe failures

cd "$(dirname "$0")/../.."                         # go to the repository root (two folders above this script)

if [ -f .env ]; then                               # an old .env exists: load its values first
  set -a                                           # every variable assigned from now on is exported
  # shellcheck disable=SC1091
  . ./.env                                         # read the old values
  set +a                                           # stop exporting
fi

gen() { openssl rand -hex 24; }                    # one new random secret

# Use the old value when there is one, otherwise make a new one.
MYSQL_ROOT_PASSWORD="${MYSQL_ROOT_PASSWORD:-$(gen)}"
AUTH_DB_PASSWORD="${AUTH_DB_PASSWORD:-$(gen)}"
HOTEL_DB_PASSWORD="${HOTEL_DB_PASSWORD:-$(gen)}"
BOOKING_DB_PASSWORD="${BOOKING_DB_PASSWORD:-$(gen)}"
PAYMENT_DB_PASSWORD="${PAYMENT_DB_PASSWORD:-$(gen)}"
NOTIFICATION_DB_PASSWORD="${NOTIFICATION_DB_PASSWORD:-$(gen)}"
BOOKING_CLIENT_SECRET="${BOOKING_CLIENT_SECRET:-$(gen)}"
PAYMENT_CLIENT_SECRET="${PAYMENT_CLIENT_SECRET:-$(gen)}"
NOTIFICATION_CLIENT_SECRET="${NOTIFICATION_CLIENT_SECRET:-$(gen)}"

mkdir -p env                                       # the folder for all env files
umask 077                                          # new files are readable by you only (chmod 600)

# write NAME  <<content on stdin>>   -> creates env/NAME.env and env/NAME.env.example
write() {
  local name="$1" file="env/$1.env"
  local content; content="$(cat)"                  # the lines passed to this function
  if [ -f "$file" ] && [ "${FORCE:-0}" != "1" ]; then
    echo "kept     $file (already exists; FORCE=1 to rewrite)"
  else
    printf '%s\n' "$content" > "$file"
    echo "created  $file"
  fi
  # The template: same lines, but every PASSWORD / SECRET value replaced by change-me (safe to commit).
  printf '%s\n' "$content" | sed -E '/(PASSWORD|SECRET)=/ s/=.*/=change-me/' > "$file.example"
}

# ---- one file per container; the same database password appears in mysql.env AND in its service's file ----
write mysql <<EOF
MYSQL_ROOT_PASSWORD=$MYSQL_ROOT_PASSWORD
AUTH_DB_PASSWORD=$AUTH_DB_PASSWORD
HOTEL_DB_PASSWORD=$HOTEL_DB_PASSWORD
BOOKING_DB_PASSWORD=$BOOKING_DB_PASSWORD
PAYMENT_DB_PASSWORD=$PAYMENT_DB_PASSWORD
NOTIFICATION_DB_PASSWORD=$NOTIFICATION_DB_PASSWORD
EOF

write auth <<EOF
SPRING_DATASOURCE_USERNAME=auth_user
SPRING_DATASOURCE_PASSWORD=$AUTH_DB_PASSWORD
BOOKING_CLIENT_SECRET=$BOOKING_CLIENT_SECRET
PAYMENT_CLIENT_SECRET=$PAYMENT_CLIENT_SECRET
NOTIFICATION_CLIENT_SECRET=$NOTIFICATION_CLIENT_SECRET
EOF

write hotel <<EOF
SPRING_DATASOURCE_USERNAME=hotel_user
SPRING_DATASOURCE_PASSWORD=$HOTEL_DB_PASSWORD
EOF

write booking <<EOF
SPRING_DATASOURCE_USERNAME=booking_user
SPRING_DATASOURCE_PASSWORD=$BOOKING_DB_PASSWORD
BOOKING_CLIENT_SECRET=$BOOKING_CLIENT_SECRET
EOF

write payment <<EOF
SPRING_DATASOURCE_USERNAME=payment_user
SPRING_DATASOURCE_PASSWORD=$PAYMENT_DB_PASSWORD
PAYMENT_CLIENT_SECRET=$PAYMENT_CLIENT_SECRET
EOF

write notification <<EOF
SPRING_DATASOURCE_USERNAME=notification_user
SPRING_DATASOURCE_PASSWORD=$NOTIFICATION_DB_PASSWORD
NOTIFICATION_CLIENT_SECRET=$NOTIFICATION_CLIENT_SECRET
EOF

echo
echo "Done. Next:  docker compose config > /dev/null && echo OK   then   docker compose up --build -d"
echo "After you checked that everything starts, delete the old .env (the values now live in env/*.env)."
