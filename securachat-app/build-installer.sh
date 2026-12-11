#!/usr/bin/env bash
# Сборка EXE-установщика SecuraChat (jpackage).
#
#   ./build-installer.sh 1.0.3
#
# ВАЖНО: UPGRADE_UUID зафиксирован и НЕ меняется между версиями — именно он
# позволяет новому .exe устанавливаться поверх старой версии без удаления.
# Меняйте только номер версии (первый аргумент). Версия должна расти.
set -e

VER="${1:?Укажите версию, например 1.0.9}"
UPGRADE_UUID="b7e4c9a2-1f3d-4a6b-9c8e-5d2a1c34f7e0"

: ${JAVA_HOME:?"Укажите путь к JDK 21 в JAVA_HOME"}
APP_DIR="$(cd "$(dirname "$0")" && pwd)"
OUT="$APP_DIR/target/installer"
STAGE="$APP_DIR/target/jpackage-input"

export PATH="$JAVA_HOME/bin:${WIX_DIR:+$WIX_DIR:}$PATH"

echo ">> Сборка jar…"
mvn -q -B -f "$APP_DIR/pom.xml" clean package

echo ">> Упаковка установщика v$VER…"
mkdir -p "$STAGE" "$OUT"
cp "$APP_DIR/target/securachat.jar" "$STAGE/"
java "$APP_DIR/tooling/MakeIco.java" "$APP_DIR/src/main/resources/logo.png" "$APP_DIR/target/logo.ico"

jpackage --type exe --name SecuraChat --app-version "$VER" \
  --win-upgrade-uuid "$UPGRADE_UUID" \
  --input "$STAGE" --main-jar securachat.jar --main-class com.securachat.Launcher \
  --icon "$APP_DIR/target/logo.ico" --dest "$OUT" \
  --vendor "SecuraChat" --description "Zashchishchennyi steganographic messenger" \
  --win-shortcut --win-menu --win-menu-group "SecuraChat" --win-dir-chooser --win-per-user-install \
  --add-modules java.base,java.desktop,java.datatransfer,java.naming,java.logging,java.management,java.security.sasl,java.sql,java.xml,java.prefs,jdk.unsupported,jdk.crypto.ec,jdk.crypto.cryptoki

echo ">> Готово: $OUT/SecuraChat-$VER.exe"
