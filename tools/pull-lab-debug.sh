#!/bin/sh
# デバッグ版アプリに残した検査結果の写真と読み取り結果を PC に取り出す。
#   sh tools/pull-lab-debug.sh           取り出す（端末のデータはそのまま）
#   sh tools/pull-lab-debug.sh --delete  端末のデータをすべて消す
# 患者の情報が写っていることがあるので、保存先はリポジトリの外にしてある。
set -eu
PKG=com.keiichi.medguidelines
ADB=$(command -v adb || echo "$HOME/Android/Sdk/platform-tools/adb")
OUT=${LAB_DEBUG_DIR:-$HOME/lab_debug}

if [ "${1:-}" = "--delete" ]; then
    "$ADB" shell run-as "$PKG" rm -rf no_backup/lab_debug
    echo "端末のデータを消しました"
    exit 0
fi
if ! "$ADB" shell run-as "$PKG" ls no_backup/lab_debug >/dev/null 2>&1; then
    echo "端末に保存データがありません（まだ撮影していないか、デバッグ版ではありません）"
    exit 1
fi
mkdir -p "$OUT"
chmod 700 "$OUT"
"$ADB" exec-out run-as "$PKG" tar -C no_backup/lab_debug -cf - . | tar -C "$OUT" -xf -
echo "$OUT"
ls "$OUT"
