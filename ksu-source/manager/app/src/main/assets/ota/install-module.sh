#!/system/bin/sh
#
# ModifyVIVO · 模块刷入器（管理器 App 调用，root 执行）
#
# 用途：把内置的 KSU/Magisk 模块包解压进 /data/adb/modules/<id>，
#       并把「安装器本该做的事」补上。
#
# 为什么不能只是解压：
#   本模块的 system.prop 在包里只是一句注释，真正的版本号由 customize.sh
#   在安装时调用 lib/vivo_state.sh 的 render_system_prop 生成；
#   直接拷目录 → system.prop 空 → 模块等于没装。
#   所以这里复刻 customize.sh 的非交互部分（安装器弹不出按键选择，按默认「修复」走）。
#
# 用法： sh install-module.sh <模块zip> <目标目录，如 /data/adb/modules/block_vivo_ota>
# 输出： 成功最后一行是 MVIVO_OK；失败是 MVIVO_FAIL: 原因
#

set -u

# 以 root 运行时的 PATH 可能被裁过：显式补齐（am / sqlite3 / settings / pidof / unzip 都在 /system/bin）
PATH=/system/bin:/system/xbin:/data/adb/ksu/bin:/data/adb/magisk:$PATH
export PATH

ZIP=${1:-}
MODDIR=${2:-}

fail() {
  echo "MVIVO_FAIL: $1"
  exit "${2:-1}"
}

case "$MODDIR" in
  /data/adb/modules/?*) ;;
  *) fail "目标目录不合法（只允许 /data/adb/modules/<id>）" 2 ;;
esac

ID=$(basename "$MODDIR")
case "$ID" in
  ''|*[!A-Za-z0-9._-]*) fail "模块 id 不合法：$ID" 2 ;;
esac

[ -f "$ZIP" ] || fail "找不到模块包：$ZIP" 3
[ "$(id -u)" = 0 ] || fail "需要 root" 4
[ -d /data/adb/modules ] || fail "没有 /data/adb/modules（未安装 KernelSU / Magisk）" 5
command -v unzip >/dev/null 2>&1 || fail "系统缺少 unzip" 6

STAGE=/data/local/tmp/mvivo_ota_stage
BAK=/data/local/tmp/mvivo_ota_bak_$(date +%s)

rm -rf "$STAGE"
mkdir -p "$STAGE" || fail "建暂存目录失败" 7

unzip -o -q "$ZIP" -d "$STAGE" || fail "解压失败" 8
[ -f "$STAGE/module.prop" ] || fail "模块包里没有 module.prop" 9

ZIP_ID=$(sed -n 's/^id=//p' "$STAGE/module.prop" | head -1 | tr -d '\r')
[ "$ZIP_ID" = "$ID" ] || fail "包内 id（$ZIP_ID）与目标目录（$ID）不一致" 10

if [ -d "$MODDIR" ]; then
  rm -rf "$BAK"
  mv "$MODDIR" "$BAK" || fail "备份旧模块失败（目标目录被占用？）" 11
  echo "已备份旧模块 → $BAK"
fi

mv "$STAGE" "$MODDIR" || fail "移动到模块目录失败" 12
chown -R 0:0 "$MODDIR" 2>/dev/null

# 权限：一律 755（脚本必须可执行；KSU 不看文件权限的细粒度差别）
chmod -R 0755 "$MODDIR" 2>/dev/null

# 旧模块记过真实版本号就沿用，避免把「已伪装的版本」当成真实版本
if [ -f "$BAK/real-version" ]; then
  cp -f "$BAK/real-version" "$MODDIR/real-version" 2>/dev/null && \
    echo "已沿用旧模块记录的真实版本号"
fi

# ---- 复刻 customize.sh 里真正干活的部分 ----
cd "$MODDIR" || fail "进不去模块目录" 13

MODDIR="$MODDIR" VIVO_CONFIG_BACKEND=file sh -c '
  set -u
  . ./lib/vivo_state.sh || exit 21
  initialize_config_backend || exit 22

  _reported=$(getprop ro.vivo.product.version.incremental 2>/dev/null)
  _real=$(resolve_install_real_version "$_reported") || exit 23
  [ -n "$_real" ] || exit 23
  preserve_real_version "$_real" || exit 24

  config_set ota_enabled 1 || exit 25
  case "$(detect_device_status)" in
    normal)   config_set device_enabled 0; config_set device_ui_locked 1 ;;
    abnormal) config_set device_enabled 1; config_set device_ui_locked 0 ;;
    *)        config_set device_enabled 0; config_set device_ui_locked 1 ;;
  esac
  case "$(detect_space_status)" in
    abnormal) config_set space_enabled 1 ;;
    *)        config_set space_enabled 0 ;;
  esac

  render_system_prop "$_real" || exit 26
  refresh_description || exit 27

  echo "真实版本: $_real"
  _forged=$(sed -n "s/^ro.vivo.product.version.incremental=//p" system.prop | head -1)
  echo "伪装版本: ${_forged:-（空）}"
' || fail "模块初始化失败（版本号没生成出来）" 14

[ -s "$MODDIR/system.prop" ] || fail "system.prop 为空，模块不会生效" 15

# 署名：把打包时的占位名换成实际作者（refresh_description 只改 description，author 不动）
if grep -q '你的名字' "$MODDIR/module.prop" 2>/dev/null; then
  sed -i 's/移植：你的名字\/ID/移植：小星/g; s/你的名字\/ID/小星/g' "$MODDIR/module.prop" 2>/dev/null
  echo "已替换署名为：移植：小星"
fi

# KSU 的停用 / 卸载标记：新装就是启用状态
rm -f "$MODDIR/disable" "$MODDIR/remove" 2>/dev/null

command -v restorecon >/dev/null 2>&1 && restorecon -R "$MODDIR" >/dev/null 2>&1

echo "模块目录: $MODDIR"
echo "包版本: $(sed -n 's/^version=//p' "$MODDIR/module.prop" | head -1 | tr -d '\r')"
echo "MVIVO_OK"
exit 0
