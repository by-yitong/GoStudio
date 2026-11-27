#!/usr/bin/env bash
# check_plugin_abi.sh 的自测:用构造的映射文件验证判定逻辑(不改任何真实产物)。
# 通过: mappings 全保留 -> 0;外部类改名进保留包 / R8 删除 / 改名 -> 1;
#       合成类($$ExternalSynthetic)改名不算违例;icons 包不检查。

set -u

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
CHECK="$SCRIPT_DIR/check_plugin_abi.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

failures=0

expect_exit() {
  local expected="$1" desc="$2" mapping="$3"
  local actual
  bash "$CHECK" "$mapping" >"$WORK/out.txt" 2>&1
  actual=$?
  if [ "$actual" -eq "$expected" ]; then
    echo "ok   $desc (exit=$actual)"
  else
    echo "FAIL $desc (期望 exit=$expected,实际 exit=$actual)"
    cat "$WORK/out.txt"
    failures=$((failures + 1))
  fi
}

# 1) 全部保留:通过
cat > "$WORK/clean.txt" <<'EOF'
com.example.App -> com.example.App:
com.jmwl.gostudio.pluginapi.GostudioPlugin -> com.jmwl.gostudio.pluginapi.GostudioPlugin:
    java.lang.String name -> name
kotlin.jvm.internal.Intrinsics -> kotlin.jvm.internal.Intrinsics:
kotlinx.coroutines.Job -> kotlinx.coroutines.Job:
androidx.compose.runtime.Composer -> androidx.compose.runtime.Composer:
androidx.compose.material.icons.Icons -> androidx.compose.material.icons.Icons:
androidx.compose.material.icons.a -> b:
com.google.android.material.button.MaterialButton -> com.google.android.material.button.MaterialButton:
androidx.appcompat.app.AppCompatActivity -> androidx.appcompat.app.AppCompatActivity:
androidx.core.content.ContextCompat -> androidx.core.content.ContextCompat:
androidx.activity.ComponentActivity -> androidx.activity.ComponentActivity:
androidx.lifecycle.Lifecycle -> androidx.lifecycle.Lifecycle:
androidx.drawerlayout.widget.DrawerLayout -> androidx.drawerlayout.widget.DrawerLayout:
com.android.apksig.ApkSigner -> com.android.apksig.ApkSigner:
EOF
expect_exit 0 "全保留映射通过" "$WORK/clean.txt"

# 2) 保留包类被改名:失败
sed 's|kotlinx.coroutines.Job -> kotlinx.coroutines.Job:|kotlinx.coroutines.Job -> kotlinx.coroutines.a:|' \
  "$WORK/clean.txt" > "$WORK/renamed.txt"
expect_exit 1 "保留包类改名失败" "$WORK/renamed.txt"

# 3) R8 删除标记:失败
sed 's|androidx.drawerlayout.widget.DrawerLayout -> androidx.drawerlayout.widget.DrawerLayout:|androidx.drawerlayout.widget.DrawerLayout -> R8$$REMOVED$$.a:|' \
  "$WORK/clean.txt" > "$WORK/removed.txt"
expect_exit 1 "R8 删除失败" "$WORK/removed.txt"

# 4) 合成类改名不算违例:通过
cat >> "$WORK/clean.txt" <<'EOF'
androidx.compose.runtime.Composer$$ExternalSyntheticLambda0 -> androidx.compose.a.a:
EOF
cp "$WORK/clean.txt" "$WORK/synthetic.txt"
expect_exit 0 "合成类改名放行" "$WORK/synthetic.txt"

# 5) 外部类改名进保留包:失败
cat > "$WORK/into_keep.txt" <<'EOF'
com.example.ThirdPartyThing -> kotlin.jvm.internal.Injected:
EOF
expect_exit 1 "外部类改名进保留包失败" "$WORK/into_keep.txt"

# 6) 成员行(带 -> 但不以冒号结尾)不参与类检查:通过
cat > "$WORK/members.txt" <<'EOF'
com.jmwl.gostudio.pluginapi.GostudioPlugin -> com.jmwl.gostudio.pluginapi.GostudioPlugin:
    void onLoad(com.jmwl.gostudio.pluginapi.PluginContext) -> onLoad
    1:1:void onLoad(com.jmwl.gostudio.pluginapi.PluginContext):0:0 -> onLoad
EOF
expect_exit 0 "成员行不误报" "$WORK/members.txt"

# 7) 缺映射文件参数:失败
bash "$CHECK" > "$WORK/out.txt" 2>&1
actual=$?
if [ "$actual" -ne 0 ]; then
  echo "ok   缺参数失败 (exit=$actual)"
else
  echo "FAIL 缺参数应失败"
  failures=$((failures + 1))
fi

if [ "$failures" -gt 0 ]; then
  echo "自测失败:$failures 项"
  exit 1
fi
echo "自测全部通过"
