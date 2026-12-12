#!/system/bin/sh
#
# 清除 vivo / iQOO 系统更新提醒
#
# 等价于：蓝河工具箱 → 高级 → 「清除更新提醒」
# 本质：  settings put system bbk_update_notice -1
#
# 用法：
#   sh clear-update-notice.sh          # 清除（写 -1）
#   sh clear-update-notice.sh 1        # 恢复（写 1，红点回来）
#   sh clear-update-notice.sh --get    # 只查看当前值
#
# 需要 shell 权限：root / adb / Shizuku 任一。
# 不改系统分区，不动任何应用，写回 1 即可还原。
#

set -u

# 以 root 运行时的 PATH 可能被裁过：显式补齐（am / sqlite3 / settings / pidof / unzip 都在 /system/bin）
PATH=/system/bin:/system/xbin:/data/adb/ksu/bin:/data/adb/magisk:$PATH
export PATH

NS=system
KEY=bbk_update_notice
SCRIPT_DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)

# ---------- 工具函数 ----------

get_val() {
  settings get "$NS" "$KEY" 2>/dev/null
}

# 为 content --bind 语法转义：反斜杠、冒号
# printf 补一个 _ 哨兵，防止命令替换吃掉结尾换行
esc() {
  _v=$(printf '%s_' "$1" | sed 's/\\/\\\\/g; s/:/\\:/g') || return 1
  printf '%s' "${_v%_}"
}

# 路径 1：走 ContentProvider 直写（和 App 的 wrapper 同一条路）
put_via_content() {
  command -v content >/dev/null 2>&1 || return 1

  _n=$(esc "$KEY") || return 1
  _v=$(esc "$TARGET") || return 1

  content insert \
    --uri "content://settings/$NS" \
    --bind "name:s:$_n" \
    --bind "value:s:$_v" >/dev/null 2>&1
}

# 路径 2：直接调真正的 settings
put_via_settings() {
  settings put "$NS" "$KEY" "$TARGET" >/dev/null 2>&1
}

die() {
  echo "错误：$*" >&2
  exit 1
}

# ---------- 参数处理 ----------

case "${1:-}" in
  --get|-g)
    echo "$(get_val)"
    exit 0
    ;;
  -h|--help)
    sed -n '2,16p' "$0" 2>/dev/null || echo "用法: sh $0 [-1|1|--get]"
    exit 0
    ;;
esac

TARGET=${1:--1}

# 只允许整数，避免把乱七八糟的东西写进 SettingsProvider
case "$TARGET" in
  -1|0|1) ;;
  *) die "只接受 -1 / 0 / 1，收到: $TARGET" ;;
esac

# 确认有 settings 可用
command -v settings >/dev/null 2>&1 || die "找不到 settings 命令，请确认 /system/bin/settings 存在"

# ---------- 主流程 ----------

BEFORE=$(get_val)
echo "命名空间 : $NS"
echo "键       : $KEY"
echo "执行前   : $BEFORE"
echo "目标值   : $TARGET"

if [ "$BEFORE" = "$TARGET" ]; then
  echo "已经是目标值，无需写入。"
  exit 0
fi

AFTER="$BEFORE"

# 先试 content（兼容非 root 的特权通道）
if put_via_content; then
  AFTER=$(get_val)
fi

# content 没成功就用 settings
if [ "$AFTER" != "$TARGET" ]; then
  echo "content 路径未生效，回退到 settings put"
  put_via_settings
  AFTER=$(get_val)
fi

echo "执行后   : $AFTER"
echo "---"

if [ "$AFTER" = "$TARGET" ]; then
  case "$TARGET" in
    -1)
      echo "OK：已写入 -1，更新提醒（红点）应已清除。"
      echo "     若红点还在，重启一次「系统升级」或等它下次刷新即可。"
      ;;
    1)
      echo "OK：已写入 1，已恢复「有可用更新」状态。"
      ;;
    *)
      echo "OK：已写入 $TARGET。"
      ;;
  esac
  exit 0
else
  echo "FAIL：写入没有生效。" >&2
  echo "" >&2
  echo "常见原因：" >&2
  echo "  1. 当前不是 shell/root 身份（比如在普通 App 里跑）" >&2
  echo "  2. 没有 WRITE_SECURE_SETTINGS / 特权通道" >&2
  echo "" >&2
  echo "改用：" >&2
  echo "  adb shell sh $0 $TARGET" >&2
  echo "或 Shizuku 授权后重跑。" >&2
  exit 1
fi
