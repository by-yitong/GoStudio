#!/usr/bin/env bash
# 插件 ABI 发版检查。
#
# 用法: check_plugin_abi.sh <mapping.txt> [<apk>...]
#   1) 遍历 mapping.txt 里「原名 -> 新名」的类行:原名落在插件依赖的保留包里时,
#      新名必须与原名完全相同,且不得是 R8$$REMOVED$$ 开头;外部类也不得被改名
#      进保留包(会顶替插件要用的同名类);保留类块下的成员行(方法/字段)同样
#      不得改名(防 keep 规则的 { *; } 被删掉后内联改签名)。带行号的方法行按
#      caller range 分组(R8 里同一 caller range 的连续几行是一组,组内最后一行
#      是外层帧),目标名相同的相邻行也算同一组(同一方法的多段 caller range);
#      只要求组内最后一帧不改名,前面的内联帧不管;后面紧跟「synthesized」元数据的
#      合成成员跳过。没有 caller range 的成员行仍逐行检查。发现违例逐条打印并以 1 退出。
#   2) 给了 APK 参数时(可以多个),逐个解出全部 classes*.dex,确认插件引用的关键
#      类真实存在。找不到 dexdump 时打印提示并跳过;设 PLUGIN_ABI_STRICT=1 则改为失败。
#   保留包清单必须与 app/proguard-rules.pro 的「插件 ABI」段落同步维护。

set -u

usage() {
  echo "用法: check_plugin_abi.sh <mapping.txt> [<apk>...]" >&2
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
  "androidx.cardview."
  "com.android.apksig."
)

COMPOSE_ICONS_PREFIX="androidx.compose.material.icons."

violation_count=0

check_mappings() {
  awk -v icons_prefix="$COMPOSE_ICONS_PREFIX" -v prefix_list="$(printf '%s\n' "${KEEP_PREFIXES[@]}")" '
    BEGIN {
      n = split(prefix_list, prefixes, "\n")
      bad = 0
      in_kept = 0
      current_class = ""
    }
    function in_kept_package(name,    i) {
      if (index(name, icons_prefix) == 1) return 0
      for (i = 1; i <= n; i++) {
        if (index(name, prefixes[i]) == 1) return 1
      }
      return 0
    }
    function member_name(left,    k, parts, token, paren) {
      k = split(left, parts, " ")
      token = parts[k]
      paren = index(token, "(")
      if (paren > 1) return substr(token, 1, paren - 1)
      sub(/:[0-9]+(:[0-9]+)?$/, "", token)
      return token
    }
    function is_synthetic_or_frame(name, target) {
      if (index(name, ".") > 0) return 1
      if (name == "<init>" || name == "<clinit>") return 1
      if (target == "<init>" || target == "<clinit>") return 1
      if (index(name, "$r8$") > 0) return 1
      if (index(name, "$$ExternalSynthetic") > 0) return 1
      if (index(name, "access$") == 1) return 1
      if (index(name, "-$$Nest$") == 1) return 1
      return 0
    }
    function check_member(name, target) {
      if (name == "" || target == name || is_synthetic_or_frame(name, target)) return
      printf("违例: 保留包类的成员被改名 %s:%s -> %s\n", current_class, name, target)
      bad++
    }
    function flush_pending() {
      if (!pending_valid) return
      pending_valid = 0
      if (pending_synth) return
      check_member(pending_name, pending_rest)
    }
    function same_group(lead_a, target_a, lead_b, target_b) {
      if (target_a == target_b) return 1
      if (lead_a != "" && lead_a == lead_b) return 1
      return 0
    }
    {
      if ($0 ~ /^[ \t]*#/) {
        if (index($0, "synthesized") > 0 && pending_valid) pending_synth = 1
        next
      }
      idx = index($0, " -> ")
      if (idx == 0) next
      original = substr($0, 1, idx - 1)
      rest = substr($0, idx + 4)
      sub(/[ \t].*$/, "", rest)
      if (index(original, icons_prefix) == 1) { flush_pending(); in_kept = 0; next }
      if (rest ~ /:$/) {
        flush_pending()
        sub(/:$/, "", rest)
        current_class = original " -> " rest
        in_kept = in_kept_package(original) && original !~ /\$\$ExternalSynthetic/
        if (in_kept_package(original)) {
          if (original !~ /\$\$ExternalSynthetic/ && (rest != original || index(rest, "R8$$REMOVED$$") == 1)) {
            printf("违例: 保留包类被改动 %s -> %s\n", original, rest)
            bad++
          }
        } else {
          for (i = 1; i <= n; i++) {
            if (index(rest, prefixes[i]) == 1) {
              printf("违例: 外部类被改名进保留包 %s -> %s\n", original, rest)
              bad++
              break
            }
          }
        }
      } else if (in_kept) {
        trim = original
        sub(/^[ \t]+/, "", trim)
        lead = ""
        if (match(trim, /^[0-9]+:[0-9]+:/)) lead = substr(trim, RSTART, RLENGTH - 1)
        name = member_name(trim)
        if (lead == "") {
          flush_pending()
          check_member(name, rest)
        } else if (pending_valid && same_group(pending_lead, pending_rest, lead, rest)) {
          pending_lead = lead
          pending_name = name
          pending_rest = rest
          pending_synth = 0
        } else {
          flush_pending()
          pending_lead = lead
          pending_name = name
          pending_rest = rest
          pending_synth = 0
          pending_valid = 1
        }
      }
    }
    END { flush_pending(); exit bad > 0 ? 1 : 0 }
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
    if [ "${PLUGIN_ABI_STRICT:-0}" = "1" ]; then
      echo "违例: 找不到 dexdump,且 PLUGIN_ABI_STRICT=1 不允许跳过 APK 类存在性检查(设置 ANDROID_HOME 或安装 build-tools 后重试)" >&2
      return 1
    fi
    echo "提示: 找不到 dexdump(未设置 ANDROID_HOME/ANDROID_SDK_ROOT 且 local.properties 无 sdk.dir),跳过 APK 类存在性检查(设 PLUGIN_ABI_STRICT=1 可让这一步直接失败)"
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
  shift
  for apk in "$@"; do
    if ! check_apk "$apk"; then
      violation_count=$((violation_count + 1))
    fi
  done
fi

if [ "$violation_count" -gt 0 ]; then
  echo "插件 ABI 检查未通过($MAPPING_FILE)"
  exit 1
fi
echo "插件 ABI 检查通过($MAPPING_FILE)"
exit 0
