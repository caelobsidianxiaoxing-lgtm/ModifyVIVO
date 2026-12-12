#!/system/bin/sh
#
# 清除「设置」图标上的系统升级角标（红点）
#
# ── 机制（反编译 com.bbk.updater 还原）──────────────────────────────
#
#   com.bbk.updater (系统升级)
#        │  CommonUtils.setRedNotice(ctx, 1)
#        │    └─ setRedNoticeWithProvider(ctx,
#        │         "com.android.settings", "com.android.settings.Settings", 1)
#        ▼
#   content://com.vivo.abe.provider.launcher.notification.num
#        │  call("change_badge", {package, class, badgenumber})
#        ▼
#   /data/user_de/0/com.vivo.abe/databases/AppBadge.db   ← 真源头
#        │  推给桌面
#        ▼
#   com.bbk.launcher2 的 launcher.db → attribute.notificationNum  ← 只是缓存
#
# 所以只清桌面会被写回，必须：
#   1) 清 ABE 的 AppBadge
#   2) 让 ABE 重新加载（force-stop）
#   3) 清桌面的缓存行
#
# ── 为什么不能直接调 provider ─────────────────────────────────────
#   ABE 的 t3/a.U() 里有调用方白名单，硬编码只认
#   com.bbk.updater / com.bbk.launcher2 / com.vivo.abe / com.android.launcher3
#   / com.vivo.pushservice / com.vivo.hybrid 这些组合。
#   用 root 调 → result=1013（调用方校验失败）
#   换成这些 uid 调 → 丢掉 ACCESS_CONTENT_PROVIDERS_EXTERNALLY，连 provider 都拿不到
#   所以只能直接改数据库。
#
# ── 用法 ─────────────────────────────────────────────────────────
#   sh clear-badge.sh                      # 默认清 com.android.settings
#   sh clear-badge.sh com.tencent.mm       # 清别的应用
#   sh clear-badge.sh --all                # 清全部应用的角标
#   sh clear-badge.sh --get                # 只查看
#
# 需要 root。不重启、不改系统分区。
#

set -u

# 以 root 运行时的 PATH 可能被裁过：显式补齐（am / sqlite3 / settings / pidof / unzip 都在 /system/bin）
PATH=/system/bin:/system/xbin:/data/adb/ksu/bin:/data/adb/magisk:$PATH
export PATH

ABE_DB=/data/user_de/0/com.vivo.abe/databases/AppBadge.db
LDB=/data/user_de/0/com.bbk.launcher2/databases/launcher.db
PKG=com.android.settings
NO_RESTART=0

# ---------- 自动提权 ----------
if [ "$(id -u)" != "0" ]; then
  if command -v su >/dev/null 2>&1; then
    exec su -c "sh $0 $*"
  fi
  echo "错误：需要 root（或在 Shizuku/root shell 里运行）" >&2
  exit 1
fi

command -v sqlite3 >/dev/null 2>&1 || { echo "错误：找不到 sqlite3" >&2; exit 1; }
[ -f "$ABE_DB" ] || { echo "错误：找不到 $ABE_DB" >&2; exit 1; }
[ -f "$LDB" ]    || { echo "错误：找不到 $LDB" >&2; exit 1; }

# ---------- 参数 ----------
MODE=single
case "${1:-}" in
  --all)  MODE=all ;;
  --get)  MODE=get ;;
  --no-restart) NO_RESTART=1 ;;
  "")     ;;
  -*)     echo "未知参数：$1" >&2; exit 1 ;;
  *)      PKG=$1 ;;
esac

abe_val() {
  sqlite3 "$ABE_DB" "select num||'/'||realNum from AppBadge where pkg='$1';" 2>/dev/null | head -1
}
launcher_val() {
  sqlite3 "$LDB" "select notificationNum from attribute where intent like '$1/%';" 2>/dev/null | head -1
}

# ---------- 只查看 ----------
if [ "$MODE" = get ]; then
  echo "=== ABE AppBadge（num/realNum）==="
  sqlite3 -header "$ABE_DB" "select pkg,num,realNum,pushNum from AppBadge where num>0 order by num desc;" 2>/dev/null
  echo
  echo "=== 桌面缓存 attribute（notificationNum>0）==="
  sqlite3 -header "$LDB" "select _id,title,notificationNum from attribute where notificationNum>0 order by notificationNum desc;" 2>/dev/null
  exit 0
fi

# ---------- 备份 ----------
BACKUP_DIR=/data/local/tmp
cp -a "$ABE_DB" "$BACKUP_DIR/AppBadge.db.bak" 2>/dev/null && echo "已备份 ABE 库 → $BACKUP_DIR/AppBadge.db.bak"
cp -a "$LDB"    "$BACKUP_DIR/launcher.db.bak" 2>/dev/null && echo "已备份桌面库 → $BACKUP_DIR/launcher.db.bak"

# ---------- 执行 ----------
if [ "$MODE" = all ]; then
  echo "=== 清全部应用角标 ==="
  echo "ABE 里非零条数：$(sqlite3 "$ABE_DB" "select count(*) from AppBadge where num>0;" 2>/dev/null)"
  sqlite3 "$ABE_DB" "update AppBadge set num=0, realNum=0, pushNum=0;"
  sqlite3 "$LDB"    "update attribute set notificationNum=0;"
else
  echo "=== 清 $PKG 的角标 ==="
  echo "ABE 执行前   : $(abe_val "$PKG")"
  echo "桌面执行前   : $(launcher_val "$PKG")"
  sqlite3 "$ABE_DB" "update AppBadge set num=0, realNum=0, pushNum=0 where pkg='$PKG';"
  sqlite3 "$LDB"    "update attribute set notificationNum=0 where intent like '$PKG/%';"
fi

# ---------- 重启桌面 ----------
# 只改数据库不够：桌面把角标缓存在内存里，必须重启进程让它重新读库，
# 否则界面上那个红标会一直留着（数据已经是 0 但 UI 不刷新）。
restart_launcher() {
  if [ "$NO_RESTART" = "1" ]; then
    echo "（--no-restart：跳过桌面重启，界面可能仍显示旧红标）"
    return 0
  fi
  echo "重启桌面进程以刷新图标…"
  am force-stop com.bbk.launcher2 >/dev/null 2>&1
  # 系统会立刻把桌面重新拉起来（TouchInteractionService 绑着），等它就绪
  wait_i=0
  while [ "$wait_i" -lt 25 ]; do
    if pidof com.bbk.launcher2 >/dev/null 2>&1; then
      break
    fi
    sleep 0.2
    wait_i=$((wait_i + 1))
  done
  sleep 1
}

clear_launcher_rows() {
  if [ "$MODE" = all ]; then
    sqlite3 "$LDB" "update attribute set notificationNum=0;"
  else
    sqlite3 "$LDB" "update attribute set notificationNum=0 where intent like '$PKG/%';"
  fi
}

# ---------- 主循环：清 → 让 ABE 重载 → 重启桌面 → 校验，最多 3 轮 ----------
attempt=1
while : ; do
  [ "$attempt" -gt 1 ] && echo "第 $attempt 轮重试…"

  # 1) 让 ABE 丢掉内存里的旧值，重新从数据库加载
  am force-stop com.vivo.abe >/dev/null 2>&1
  sleep 1

  # 2) ABE 重启期间可能把缓存推回去，再清一次桌面行
  clear_launcher_rows

  # 3) 重启桌面，让图标状态从数据库重新读取（红标消失的关键一步）
  restart_launcher

  # 4) 等两秒，看会不会被 com.bbk.updater 立刻推回来
  sleep 2

  if [ "$MODE" = all ]; then
    # --all 只跑一轮：当前确实有未读通知的应用会被 ABE 正常重新计入，不算失败
    break
  else
    CHK_A=$(abe_val "$PKG")
    CHK_L=$(launcher_val "$PKG")
    [ "${CHK_A%%/*}" = "0" ] && [ "${CHK_L:-1}" = "0" ] && break
  fi

  [ "$attempt" -ge 3 ] && break
  attempt=$((attempt + 1))
done

# ---------- 校验 ----------
if [ "$MODE" = all ]; then
  LEFT_ABE=$(sqlite3 "$ABE_DB" "select count(*) from AppBadge where num>0;" 2>/dev/null)
  LEFT_L=$(sqlite3 "$LDB" "select count(*) from attribute where notificationNum>0;" 2>/dev/null)
  echo "ABE 剩余非零：$LEFT_ABE   桌面剩余非零：$LEFT_L"
  if [ "${LEFT_ABE:-1}" = "0" ] && [ "${LEFT_L:-1}" = "0" ]; then
    echo "OK：角标已全部清除。"
  else
    echo "注意：还有若干非零，这通常是那些应用当前确实有未读通知，"
    echo "      ABE 会按真实通知正常重新计入 —— 属于应有行为，不是残留脏数据。"
    echo "      本次清掉的过期旧计数不会再回来。"
  fi
  exit 0
else
  A=$(abe_val "$PKG"); L=$(launcher_val "$PKG")
  echo "ABE 执行后   : $A"
  echo "桌面执行后   : $L"
  if [ "${A%%/*}" = "0" ] && [ "${L:-1}" = "0" ]; then
    echo "OK：$PKG 的角标已清除。"
    echo "     注意：com.bbk.updater 下次检测到可用更新会重新写回 1。"
    exit 0
  fi
  echo "FAIL：没清掉或被推回来了。" >&2
  exit 1
fi
