#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "$0")" && pwd)"
echo "========================================================"
echo "     Hikari AdBlock Desktop v1.0.1 - Linux"
echo "========================================================"
echo ""

if ! command -v java >/dev/null 2>&1; then
  echo "[!] Java 21 no está instalado. Instálalo con:"
  echo "    sudo apt install openjdk-21-jre"
  exit 1
fi

INSTALL_DIR="$HOME/.local/share/hikari-adblock"
APP_DIR="$HOME/.local/share/applications"
mkdir -p "$INSTALL_DIR" "$APP_DIR"

cp "$DIR/Hikari-AdBlock-Desktop-1.0.1.jar" "$INSTALL_DIR/Hikari-AdBlock-Desktop.jar"

cat > "$INSTALL_DIR/hikari-adblock.sh" <<'EOF'
#!/usr/bin/env bash
exec java -jar "$HOME/.local/share/hikari-adblock/Hikari-AdBlock-Desktop.jar" "$@"
EOF
chmod +x "$INSTALL_DIR/hikari-adblock.sh"

cat > "$APP_DIR/hikari-adblock.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=Hikari AdBlock
Comment=System-wide ad, tracker and malware blocker
Exec=$INSTALL_DIR/hikari-adblock.sh
Terminal=false
Categories=Network;Utility;
EOF

echo "[OK] Hikari AdBlock instalado en $INSTALL_DIR"
echo "     Acceso directo creado en el menú de aplicaciones."
echo "     Para puerto DNS 53 automático: sudo \"$INSTALL_DIR/hikari-adblock.sh\""
