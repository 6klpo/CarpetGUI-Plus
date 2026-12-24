#!/bin/bash
# B1 周巡检一键脚本：构建冒烟 + 备份 + 输出简报
set -e
cd /root/workspace/carpetgui-plus
export JAVA_HOME=/opt/jdk25/jdk-25.0.5.1
export PATH=$JAVA_HOME/bin:$PATH
echo "== build smoke"
/opt/gradle2/gradle-9.8.2/bin/gradle :1.21.1:build :1.20.1:build --no-daemon --console=plain -Dorg.gradle.jvmargs=-Xmx2g 2>&1 | tail -3
echo "== backup"
bash backup.sh
echo "== known issues (PROJECT.md)"
sed -n '/## 已知问题清单/,/^## /p' PROJECT.md | head -12
