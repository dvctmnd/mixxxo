#!/bin/sh
# Builds mixxxo-bridge, installs it and the library server (mixxxo-library) to
# ~/.local/bin and starts both now and with every login (systemd user services).
# Undo: systemctl --user disable --now mixxxo-bridge mixxxo-library
set -e
cd "$(dirname "$0")"
cc -O2 -Wall -Wextra -o mixxxo-bridge mixxxo-bridge.c -lasound
install -Dm755 mixxxo-bridge "$HOME/.local/bin/mixxxo-bridge"
install -Dm755 mixxxo-library.py "$HOME/.local/bin/mixxxo-library"
install -Dm644 mixxxo-bridge.service "$HOME/.config/systemd/user/mixxxo-bridge.service"
install -Dm644 mixxxo-library.service "$HOME/.config/systemd/user/mixxxo-library.service"
systemctl --user daemon-reload
systemctl --user enable mixxxo-bridge.service mixxxo-library.service
systemctl --user restart mixxxo-bridge.service mixxxo-library.service
sleep 1
systemctl --user --no-pager --lines=2 status mixxxo-bridge.service | tail -n 2
systemctl --user --no-pager --lines=2 status mixxxo-library.service | tail -n 2
echo "mixxxo-bridge and mixxxo-library are running and start with every login."

# KDE: KWin script that lets the phone give Mixxx's window the focus for
# library moves (Mixxx ignores them while another window is active)
if command -v kpackagetool6 >/dev/null 2>&1; then
    dir="$(cd "$(dirname "$0")" && pwd)/kwin-mixxxo-focus"
    kpackagetool6 --type=KWin/Script -u "$dir" >/dev/null 2>&1 || kpackagetool6 --type=KWin/Script -i "$dir"
    kwriteconfig6 --file kwinrc --group Plugins --key mixxxo-focusEnabled true
    qdbus6 org.kde.KWin /KWin reconfigure >/dev/null 2>&1 || true
    echo "KWin script mixxxo-focus installed"
fi
