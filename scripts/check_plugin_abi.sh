#!/usr/bin/env bash
# 插件 ABI 发版检查。
#
# 用法: check_plugin_abi.sh <mapping.txt> [<apk>]
#   1) 遍历 mapping.txt 里「原名 -> 新名」的类行:原名落在插件依赖的保留包里时,
#      新名必须与原名完全相同,且不得是 R8$$REMOVED$$ 开头;外部类也不得被改名
#      进保留包(会顶替插件要用的同名类)。发现违例逐条打印并以 1 退出。
#   2) 给了 APK 参数时,解出全部 classes*.dex,确认插件引用的关键类真实存在。
#      找不到 dexdump 时跳过 APK 检查并打印提示。
#   保留包清单必须与 app/proguard-rules.pro 的「插件 ABI」段落同步维护。

set -u

usage() {
  echo "用法: check_plugin_abi.sh <mapping.txt> [<apk>]" >&2
  exit 1
}

[ $# -ge 1 ] || usage

MAPPING_FILE="$1"
if [ ! -f "$MAPPING_FILE" ]; then
  echo "映射文件不存在: $MAPPING_FILE" >&2
  exit 1
fi

# 保留包(映射检查用,含结尾点;androidx.compose 不含 material.icons 扩展图标)
KEEP_PREFIXES=(
  "com.jmwl.gostudio.pluginapi."
  "kotlin."
  "kotlinx.coroutines."
  "androidx.compose."
  "com.google.android.material."
  "androidx.appcompat."
  "androidx.core."
  "androidx.activity."
  "androidx.lifecycle."
  "androidx.drawerlayout."
  "com.android.apksig."
)

COMPOSE_ICONS_PREFIX="androidx.compose.material.icons."

violation_count=0

prefix_of() {
  local name="$1"
  local prefix
  for prefix in "${KEEP_PREFIXES[@]}"; do
    case "$name" in
      "$prefix"*) echo "$prefix"; return 0 ;;
    esac
  done
  return 1
}

check_mappings() {
  awk -v icons_prefix="$COMPOSE_ICONS_PREFIX" -v prefix_list="$(printf '%s\n' "${KEEP_PREFIXES[@]}")" '
    BEGIN {
      n = split(prefix_list, prefixes, "\n")
    }
    function check(original, renamed,    i, kept) {
      if (index(original, icons_prefix) == 1) return
      kept = ""
      for (i = 1; i <= n; i++) {
        if (index(original, prefixes[i]) == 1) { kept = prefixes[i]; break }
      }
      if (kept != "") {
        if (original ~ /\$\$ExternalSynthetic/) return
        if (renamed != original || index(renamed, "R8$$REMOVED$$") == 1) {
          printf("违例: 保留包类被改动 %s -> %s\n", original, renamed)
          bad++
        }
        return
      }
      for (i = 1; i <= n; i++) {
        if (index(renamed, prefixes[i]) == 1) {
          printf("违例: 外部类被改名进保留包 %s -> %s\n", original, renamed)
          bad++
          return
        }
      }
    }
    {
      idx = index($0, " -> ")
      if (idx == 0) next
      original = substr($0, 1, idx - 1)
      rest = substr($0, idx + 4)
      sub(/[ \t].*$/, "", rest)
      if (rest !~ /:$/) next
      sub(/:$/, "", rest)
      check(original, rest)
    }
    END { exit bad > 0 ? 1 : 0 }
  ' "$MAPPING_FILE"
}

# 返回 dexdump 可执行文件路径;找不到返回空串
find_dexdump() {
  local sdk_dirs=() candidate sdk
  [ -n "${ANDROID_HOME:-}" ] && sdk_dirs+=("$ANDROID_HOME")
  [ -n "${ANDROID_SDK_ROOT:-}" ] && sdk_dirs+=("$ANDROID_SDK_ROOT")
  local script_dir repo_root
  script_dir="$(cd "$(dirname "$0")" && pwd)"
  repo_root="$(dirname "$script_dir")"
  if [ -f "$repo_root/local.properties" ]; then
    sdk="$(sed -n 's/^sdk\.dir=//p' "$repo_root/local.properties" | tr -d '\r')"
    [ -n "$sdk" ] && sdk_dirs+=("$sdk")
  fi
  for sdk in "${sdk_dirs[@]}"; do
    candidate="$(ls -1d "$sdk"/build-tools/*/dexdump 2>/dev/null | sort -V | tail -1)"
    if [ -n "$candidate" ]; then
      echo "$candidate"
      return 0
    fi
  done
  return 1
}

check_apk() {
  local apk="$1"
  if [ ! -f "$apk" ]; then
    echo "APK 不存在: $apk" >&2
    return 1
  fi
  local dexdump
  dexdump="$(find_dexdump || true)"
  if [ -z "$dexdump" ]; then
    echo "提示: 找不到 dexdump(未设置 ANDROID_HOME/ANDROID_SDK_ROOT 且 local.properties 无 sdk.dir),跳过 APK 类存在性检查"
    return 0
  fi
  local work_dir
  work_dir="$(mktemp -d)"
  trap 'rm -rf "$work_dir"' RETURN
  unzip -q -o "$apk" "classes*.dex" -d "$work_dir" || { echo "解包 APK 失败: $apk" >&2; return 1; }
  local descriptors
  descriptors="$(
    for dex in "$work_dir"/classes*.dex; do
      "$dexdump" "$dex" 2>/dev/null | grep -o "Class descriptor *: *'[^']*'" | sed "s/^Class descriptor *: *'//; s/'$//"
    done
  )"
  local required missing="" cls
  for cls in \
    "Lcom/jmwl/gostudio/pluginapi/GostudioPlugin;" \
    "Lkotlin/jvm/internal/Intrinsics;" \
    "Landroidx/compose/runtime/Composer;" \
    "Lcom/google/android/material/button/MaterialButton;" \
    "Landroidx/appcompat/app/AppCompatActivity;" \
    "Landroidx/drawerlayout/widget/DrawerLayout;" \
    "Lcom/android/apksig/ApkSigner;"
  do
    if ! printf '%s\n' "$descriptors" | grep -qxF "$cls"; then
      missing="$missing  $cls"$'\n'
    fi
  done
  if [ -n "$missing" ]; then
    echo "违例: APK 里缺少插件依赖的类:"
    printf '%s' "$missing"
    return 1
  fi
  return 0
}

if ! check_mappings; then
  violation_count=$((violation_count + 1))
fi

if [ $# -ge 2 ]; then
  if ! check_apk "$2"; then
    violation_count=$((violation_count + 1))
  fi
fi

if [ "$violation_count" -gt 0 ]; then
  echo "插件 ABI 检查未通过($MAPPING_FILE)"
  exit 1
fi
echo "插件 ABI 检查通过($MAPPING_FILE)"
exit 0
