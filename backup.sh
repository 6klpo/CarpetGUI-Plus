#!/bin/bash
# CarpetGUI Plus 发版备份：产物 + 文档 → 带时间戳归档，保留最近 10 份
set -e
SRC=/root/workspace/carpetgui-plus
DEST=/sdcard/Download/DSH-Go
STAMP=$(date +%Y%m%d-%H%M%S)
ARCHIVE="$DEST/CarpetGUI-Plus-backup-$STAMP.tar.gz"
JARS=$(find versions -path '*/build/libs/*.jar' ! -name '*-sources.jar' ! -name '*.tmp*' 2>/dev/null | tr '\n' ' ')
tar -czf "$ARCHIVE" -C "$SRC" $JARS PROJECT.md MAINTENANCE.md CHANGELOG.md README.md gradle.properties settings.gradle.kts stonecutter.gradle.kts
ls -1t "$DEST"/CarpetGUI-Plus-backup-*.tar.gz 2>/dev/null | tail -n +11 | xargs -r rm -f
echo "backup: $ARCHIVE"
ls -lh "$ARCHIVE"
