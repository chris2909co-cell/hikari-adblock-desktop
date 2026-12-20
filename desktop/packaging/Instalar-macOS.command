#!/usr/bin/env bash
set -euo pipefail

DIR="$(cd "$(dirname "$0")" && pwd)"
echo "========================================================"
echo "     Hikari AdBlock Desktop v1.0.1 - macOS"
echo "========================================================"
echo ""

if ! command -v java >/dev/null 2>&1; then
  echo "[!] Java 21 no está instalado en tu Mac."
  echo "    Instálalo desde: https://adoptium.net/temurin/releases/?version=21"
  open "https://adoptium.net/temurin/releases/?version=21" || true
  exit 1
fi

INSTALL_DIR="$HOME/Applications/HikariAdBlock"
mkdir -p "$INSTALL_DIR"
cp "$DIR/Hikari-AdBlock-Desktop-1.0.1.jar" "$INSTALL_DIR/Hikari-AdBlock-Desktop.jar"

cat > "$INSTALL_DIR/Abrir-Hikari-AdBlock.command" <<'EOF'
#!/usr/bin/env bash
exec java -jar "$HOME/Applications/HikariAdBlock/Hikari-AdBlock-Desktop.jar"
EOF
chmod +x "$INSTALL_DIR/Abrir-Hikari-AdBlock.command"

echo "[OK] Instalado en: $INSTALL_DIR"
echo "     Para abrirlo: haz doble clic en $INSTALL_DIR/Abrir-Hikari-AdBlock.command"
echo "     Para puerto DNS 53 automático: sudo java -jar \"$INSTALL_DIR/Hikari-AdBlock-Desktop.jar\""
echo ""
echo "Abriendo Hikari AdBlock Desktop..."
exec java -jar "$INSTALL_DIR/Hikari-AdBlock-Desktop.jar"
