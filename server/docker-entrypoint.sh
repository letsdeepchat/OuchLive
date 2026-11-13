#!/bin/sh
# Mounted disks (Render, Fly, Docker volumes) are often owned by root.
# Make the data directory writable for the unprivileged user, then drop root.
set -e
DATA_DIR="$(dirname "${DB_PATH:-data/ouchlive.db}")"
mkdir -p "$DATA_DIR"
if [ "$(id -u)" = "0" ]; then
  chown -R node:node "$DATA_DIR"
  # busybox su execs the shell directly, which then execs node, so signals reach node.
  exec su node -s /bin/sh -c 'exec "$0" "$@"' -- "$@"
fi
exec "$@"
