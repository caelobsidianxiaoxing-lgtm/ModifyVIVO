#!/system/bin/sh
#
# 一键：先清角标，再清更新提醒
#
# 合并了 clear-badge.sh + clear-update-notice.sh，两件事本来就是一条链路：
#
#   系统升级发现了新版本
#        ├─► 写 system/bbk_update_notice = 1        → 「更新提醒」状态
#        └─► 推 badgenumber = 1 给「设置」图标      → 红点角标
#
# 所以顺序是：
#   1) 清更新提醒（settings put system bbk_update_notice -1）
#   2) 清角标（ABE AppBadge.db + 桌面缓存 + 让 ABE 重载）
#      结尾会自动重启桌面进程，强制刷新图标状态 —— 否则红标会一直留着
#   3) 复核两处状态
#
# 用法：
#   sh clear-all.sh            # 清角标 + 清更新提醒
#   sh clear-all.sh --get      # 只查看状态
#
# 需要 root。不重启、不改系统分区。
#

set -u

# 以 root 运行时的 PATH 可能被裁过：显式补齐（am / sqlite3 / settings / pidof / unzip 都在 /system/bin）
PATH=/system/bin:/system/xbin:/data/adb/ksu/bin:/data/adb/magisk:$PATH
export PATH

DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
BADGE="$DIR/clear-badge.sh"
UPDATE="$DIR/clear-update-notice.sh"

[ -f "$BADGE" ]  || { echo "缺少 $BADGE" >&2; exit 1; }
[ -f "$UPDATE" ] || { echo "缺少 $UPDATE" >&2; exit 1; }

PKG=com.android.settings
NS=system
KEY=bbk_update_notice

# ---------- 只查看 ----------
if [ "${1:-}" = "--get" ] || [ "${1:-}" = "-g" ]; then
  echo "==== 更新提醒 ===="
  printf "%-24s %s\n" "$NS/$KEY =" "$(settings get "$NS" "$KEY" 2>/dev/null)"
  printf "%-24s %s\n" "bbk_update_version =" "$(settings get system bbk_update_version 2>/dev/null)"
  echo
  echo "==== 角标 ===="
  sqlite3 -header /data/user_de/0/com.vivo.abe/databases/AppBadge.db \
    "select pkg,num,realNum from AppBadge where pkg='$PKG';" 2>/dev/null
  sqlite3 -header /data/user_de/0/com.bbk.launcher2/databases/launcher.db \
    "select _id,title,notificationNum from attribute where intent like '$PKG/%';" 2>/dev/null
  exit 0
fi

echo "=================================================="
echo " 第一步：清除更新提醒（写 -1）"
echo "=================================================="
sh "$UPDATE" -1
UPDATE_RC=$?

echo
echo "=================================================="
echo " 第二步：清除角标（结束时会自动重启桌面刷新）"
echo "=================================================="
# 放在最后：clear-badge.sh 结尾会 force-stop 桌面，
# 让图标状态从数据库重新读取，红标才会真正消失
sh "$BADGE" "$PKG"
BADGE_RC=$?

echo
echo "=================================================="
echo " 最终状态复核"
echo "=================================================="
printf "%-30s %s\n" "settings system/$KEY =" "$(settings get system "$KEY" 2>/dev/null)"
printf "%-30s %s\n" "ABE AppBadge num/realNum =" \
  "$(sqlite3 /data/user_de/0/com.vivo.abe/databases/AppBadge.db \
     "select num||'/'||realNum from AppBadge where pkg='$PKG';" 2>/dev/null | head -1)"
printf "%-30s %s\n" "桌面 attribute notificationNum =" \
  "$(sqlite3 /data/user_de/0/com.bbk.launcher2/databases/launcher.db \
     "select notificationNum from attribute where intent like '$PKG/%';" 2>/dev/null | head -1)"

echo
if [ "$BADGE_RC" = "0" ] && [ "$UPDATE_RC" = "0" ]; then
  echo "全部完成：角标已清，更新提醒已清。"
  echo "提示：com.bbk.updater 下次检测到可用更新会重新写回，红点可能再出现。"
  exit 0
else
  echo "有步骤未成功：角标 rc=$BADGE_RC，更新提醒 rc=$UPDATE_RC" >&2
  exit 1
fi
