#!/usr/bin/env bash
# 一键: 创建 GitHub 仓库 -> 推送 Android 工程 -> 触发 Actions 编译 APK
# 用法: GITHUB_TOKEN=xxxx bash push_and_build.sh
set -euo pipefail

TOKEN="${GITHUB_TOKEN:-}"
if [ -z "$TOKEN" ]; then
  echo "错误: 请设置 GITHUB_TOKEN 环境变量"
  exit 1
fi

OWNER="${GH_OWNER:-Ma-space}"
REPO="onenet-temp-humi-android"
PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"

echo "==> 1/4 创建仓库 $OWNER/$REPO"
curl -sS -X POST https://api.github.com/user/repos \
  -H "Authorization: Bearer $TOKEN" \
  -H "Accept: application/vnd.github+json" \
  -d "{\"name\":\"$REPO\",\"private\":false,\"auto_init\":false,\"description\":\"STM32+ESP01S+SHT40 -> OneNET Android client\"}" \
  | grep -E '"full_name"|message' || true

echo "==> 2/4 初始化本地 git"
cd "$PROJECT_DIR"
git init -q 2>/dev/null || true
git config user.name "Ma-space"
git config user.email "1572094247@qq.com"
git checkout -b main 2>/dev/null || git branch -M main

echo "==> 3/4 提交"
git add -A
git commit -m "Add Android client with GitHub Actions APK build" -q || true

echo "==> 4/4 推送 (会触发 Actions 自动编译)"
git remote remove origin 2>/dev/null || true
git remote add origin "https://${TOKEN}@github.com/${OWNER}/${REPO}.git"
git push -u origin main --force

echo ""
echo "完成! 打开查看编译进度:"
echo "  https://github.com/$OWNER/$REPO/actions"
echo "编译完成后 APK 在 Releases 页面:"
echo "  https://github.com/$OWNER/$REPO/releases/tag/apk-latest"
