#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."

git pull
mvn package -DskipTests
sudo install -o root -g showcase -m 640 \
  target/showcase-0.0.1-SNAPSHOT.jar /opt/springboot-showcase/target/

# Capture the journal position before restarting to retain early startup logs.
cursor=$(sudo journalctl -u springboot-showcase -n 0 --show-cursor --no-pager |
  sed -n 's/^-- cursor: //p')
if [[ -z "$cursor" ]]; then
  printf 'Could not read the service journal cursor.\n' >&2
  exit 1
fi

sudo systemctl restart springboot-showcase
printf '\nNext 15 service log lines (Ctrl+C to stop watching):\n'

# head closes the pipe after 15 lines; journalctl may then exit with SIGPIPE.
set +o pipefail
sudo journalctl -u springboot-showcase --after-cursor="$cursor" \
  --follow --no-pager -o short-iso | head -n 33
