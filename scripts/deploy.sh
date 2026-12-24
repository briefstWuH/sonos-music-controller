#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
UNIT_SRC="${REPO_ROOT}/deployment/sonos-music-controller.service"
UNIT_DST="${HOME}/.config/systemd/user/sonos-music-controller.service"

mkdir -p "${HOME}/.config/systemd/user"
cp "$UNIT_SRC" "$UNIT_DST"
chmod 600 "$UNIT_DST"

systemctl --user daemon-reload
systemctl --user enable --now sonos-music-controller.service
systemctl --user restart sonos-music-controller.service
sleep 2
systemctl --user --no-pager status sonos-music-controller.service | head -n 20
curl -sS --max-time 5 http://127.0.0.1:8780/api/v1/health
echo
