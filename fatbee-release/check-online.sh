#!/bin/sh
# 上线后核对：官网的版本文件跟仓库里的一样；官网下载到的安装包跟本机这个一样。
# 用法：sh fatbee-release/check-online.sh 本机的安装包路径 [官网地址]
# 只读公开网址，不需要任何密码。
set -eu
APK="${1:?用法：sh fatbee-release/check-online.sh 本机的安装包路径 [官网地址]}"
SITE="${2:-https://fatbeecloud.com}"
HERE="$(cd "$(dirname "$0")" && pwd)"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
fail() { echo "✗ $1"; exit 1; }

curl -fsS -H 'Cache-Control: no-cache' -o "$TMP/v.json" "$SITE/downloads/android-version.json" || fail "读不到官网的版本文件"
cmp -s "$TMP/v.json" "$HERE/android-version.json" || fail "官网的版本文件跟仓库里的不一样"
echo "✓ 版本文件一致：$(tr -d '\n' < "$TMP/v.json" | sed 's/  */ /g' | cut -c1-70)…"

CODE="$(curl -sSL -o "$TMP/got.apk" -w '%{http_code}' "$SITE/download/android")"
[ "$CODE" = "200" ] || fail "下载地址返回 $CODE"
A="$(shasum -a 256 "$APK" | cut -d' ' -f1)"; B="$(shasum -a 256 "$TMP/got.apk" | cut -d' ' -f1)"
[ "$A" = "$B" ] || fail "官网下到的安装包跟本机的不一样（本机 $A，官网 $B）"
echo "✓ 安装包一致：$(wc -c < "$TMP/got.apk" | tr -d ' ') 字节，SHA-256 $A"

# 1.3.0 起：版本文件里的 apk 地址要能下到同一个包，旁边的 .sha256 要对得上（一键升级靠它）
APKURL="$(sed -n 's/.*"apk": *"\([^"]*\)".*/\1/p' "$HERE/android-version.json")"
if [ -n "$APKURL" ]; then
  C="$(curl -sS -o "$TMP/direct.apk" -w '%{http_code}' "$APKURL")"
  [ "$C" = "200" ] || fail "版本文件里的 apk 地址返回 $C：$APKURL"
  D="$(shasum -a 256 "$TMP/direct.apk" | cut -d' ' -f1)"
  [ "$A" = "$D" ] || fail "apk 地址下到的安装包跟本机的不一样（$APKURL）"
  curl -fsS -o "$TMP/sum" "$APKURL.sha256" || fail "读不到校验文件 $APKURL.sha256"
  S="$(tr -s ' \t*' '\n\n\n' < "$TMP/sum" | grep -iE '^[0-9a-f]{64}$' | head -1 | tr 'A-F' 'a-f')"
  [ "$S" = "$A" ] || fail "校验文件里的值（$S）跟安装包（$A）对不上"
  echo "✓ 一键升级地址和 .sha256 校验文件都对：$APKURL"
fi
