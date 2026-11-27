#!/usr/bin/env bash
# check_plugin_abi.sh 的自测:用构造的映射文件与构造的 APK 验证判定逻辑(不改任何真实产物)。
# 通过: mappings 全保留 -> 0;外部类改名进保留包 / R8 删除 / 改名 / 保留类成员改名 -> 1;
#       合成类($$ExternalSynthetic)及其成员改名不算违例;icons 包不检查;
#       带 caller range 的方法行按组判定,只有组内最后一帧(外层帧)改名才拦;
#       目标名相同的相邻行算同一组;行后带 synthesized 元数据的 R8 合成成员跳过;
#       APK 分支用桩类构造 classes.dex 验证(缺 dexdump / javac / d8 时跳过并说明)。

set -u

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
CHECK="$SCRIPT_DIR/check_plugin_abi.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

failures=0

expect_exit() {
  local expected="$1" desc="$2" mapping="$3"
  shift 3
  local actual
  bash "$CHECK" "$mapping" "$@" >"$WORK/out.txt" 2>&1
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

# 8) 保留包类的成员被改名:失败(keep 规则的 { *; } 被删、成员被内联改签名)
cat > "$WORK/member_renamed.txt" <<'EOF'
com.jmwl.gostudio.pluginapi.GostudioPlugin -> com.jmwl.gostudio.pluginapi.GostudioPlugin:
    void onLoad(com.jmwl.gostudio.pluginapi.PluginContext) -> a
kotlin.jvm.internal.Intrinsics -> kotlin.jvm.internal.Intrinsics:
    void checkParameterIsNotNull(java.lang.Object, java.lang.String) -> b
    2:2:void foo():0:0 -> foo
EOF
expect_exit 1 "保留包成员改名失败" "$WORK/member_renamed.txt"

# 9) 合成类块下的成员改名放行:通过
cat > "$WORK/synthetic_members.txt" <<'EOF'
kotlinx.coroutines.ThreadPoolDispatcherKt$$ExternalSyntheticLambda0 -> kotlinx.coroutines.a:
    void run() -> b
kotlin.jvm.internal.Intrinsics -> kotlin.jvm.internal.Intrinsics:
EOF
expect_exit 0 "合成类成员改名放行" "$WORK/synthetic_members.txt"

# 9b) 内联帧行(行号前缀/后缀)与 R8 合成成员不误报:通过
cat > "$WORK/frames.txt" <<'EOF'
androidx.activity.ComponentActivity -> androidx.activity.ComponentActivity:
    1:1:void onCreate(android.os.Bundle):0:0 -> <init>
    24:30:void androidx.tracing.Trace.endSection():144 -> reportFullyDrawn
    androidx.savedstate.SavedStateRegistryController$Companion.create(android.os.Bundle):23:23 -> <init>
    androidx.savedstate.SavedStateRegistryController$Companion.create(androidx.savedstate.SavedStateRegistryOwner):47 -> <init>
    <clinit>:56:56 -> getDefaultDarkScrim
    androidx.activity.compose.BackHandlerKt:BackHandler$lambda$0 -> BackHandler
    void $r8$lambda$-abc(java.lang.Object) -> a
    void access$000(androidx.activity.ComponentActivity) -> b
    void -$$Nest$mgetFoo(androidx.activity.ComponentActivity) -> c
    void onLoad(com.jmwl.gostudio.pluginapi.PluginContext) -> onLoad
kotlin.jvm.internal.Intrinsics -> kotlin.jvm.internal.Intrinsics:
EOF
expect_exit 0 "内联帧与合成成员放行" "$WORK/frames.txt"

# 9c) 同一 caller range 连续几行是一组,组内最后一帧是外层帧:外层帧被改名必须拦下
cat > "$WORK/frame_group_renamed.txt" <<'EOF'
kotlin.jvm.internal.Intrinsics -> kotlin.jvm.internal.Intrinsics:
    2:2:void checkNotNull(java.lang.Object):80:80 -> checkNotNull
    2:2:boolean areEqual(java.lang.Object,java.lang.Object):174:174 -> a
EOF
expect_exit 1 "带行号的外层帧改名失败" "$WORK/frame_group_renamed.txt"

# 9d) 组内前面的帧是内联帧、名字随意;不同 caller range 各自成组,只看每组最后一帧
cat > "$WORK/frame_group_ok.txt" <<'EOF'
kotlin.jvm.internal.Intrinsics -> kotlin.jvm.internal.Intrinsics:
    2:2:void inlined(java.lang.Object):80:80 -> whatever
    2:2:boolean areEqual(java.lang.Object,java.lang.Object):174:174 -> areEqual
    7:9:void inlinedToo(java.lang.String):90:90 -> renamed-inline
    7:9:void throwParameterIsNull(java.lang.String):95:95 -> throwParameterIsNull
    void checkParameterIsNotNull(java.lang.Object, java.lang.String) -> checkParameterIsNotNull
EOF
expect_exit 0 "内联帧组放行(每组最后一帧原名)" "$WORK/frame_group_ok.txt"

# 9e) 没有 caller 前缀、只带行号后缀的成员行按普通成员检查:改名拦下
cat > "$WORK/outline_renamed.txt" <<'EOF'
kotlin.jvm.internal.Intrinsics -> kotlin.jvm.internal.Intrinsics:
    boolean areEqual(java.lang.Object,java.lang.Object):174:174 -> a
EOF
expect_exit 1 "带行号后缀的成员行改名失败" "$WORK/outline_renamed.txt"

# 9f) 同一方法的多段 caller range(目标名相同)算一组:前面的内联帧名字随意,最后一帧是外层帧
cat > "$WORK/same_target_group.txt" <<'EOF'
kotlin.jvm.internal.Intrinsics -> kotlin.jvm.internal.Intrinsics:
    3:6:void inlinedHelper():87:87 -> checkParameterIsNotNull
    7:10:void checkParameterIsNotNull(java.lang.Object,java.lang.String):0:0 -> checkParameterIsNotNull
EOF
expect_exit 0 "同目标名的分帧放行" "$WORK/same_target_group.txt"

# 9g) R8 合成的成员(行后带 synthesized 元数据)跳过,不算成员改名
cat > "$WORK/synthesized_member.txt" <<'EOF'
androidx.core.app.CoreComponentFactory -> androidx.core.app.CoreComponentFactory:
    0:16:void joinTo$default(java.lang.Object[],java.lang.StringBuilder,int):0:0 -> A
      # {"id":"com.android.tools.r8.synthesized"}
    0:15:java.lang.String joinToString$default(java.lang.String,java.lang.Object[]):0:0 -> B
      # {"id":"com.android.tools.r8.synthesized"}
EOF
expect_exit 0 "R8 合成成员放行" "$WORK/synthesized_member.txt"

# ===== APK 分支:用桩类构造 classes.dex(缺工具时跳过) =====
find_tool() {
  local name="$1" sdk candidate
  for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$(sed -n 's/^sdk\.dir=//p' "$(dirname "$SCRIPT_DIR")/local.properties" 2>/dev/null | tr -d '\r')"; do
    [ -n "$sdk" ] || continue
    candidate="$(ls -1d "$sdk"/build-tools/*/"$name" 2>/dev/null | sort -V | tail -1)"
    [ -n "$candidate" ] && { echo "$candidate"; return 0; }
  done
  command -v "$name" >/dev/null 2>&1 && { command -v "$name"; return 0; }
  return 1
}

DEXDUMP="$(find_tool dexdump || true)"
D8="$(find_tool d8 || true)"
if command -v javac >/dev/null 2>&1 && command -v zip >/dev/null 2>&1 && [ -n "$DEXDUMP" ] && [ -n "$D8" ]; then
  mkdir -p "$WORK/stub-src" "$WORK/full-classes" "$WORK/partial-classes" "$WORK/apk-full" "$WORK/apk-partial"
  write_stub() {
    mkdir -p "$WORK/stub-src/$(dirname "$2")"
    { echo "package $1;"; echo "public ${3:-class} $(basename "$2") { }"; } > "$WORK/stub-src/$2.java"
  }
  write_stub "com.jmwl.gostudio.pluginapi" "com/jmwl/gostudio/pluginapi/GostudioPlugin" "interface"
  write_stub "kotlin.jvm.internal" "kotlin/jvm/internal/Intrinsics"
  write_stub "androidx.compose.runtime" "androidx/compose/runtime/Composer"
  write_stub "com.google.android.material.button" "com/google/android/material/button/MaterialButton"
  write_stub "androidx.appcompat.app" "androidx/appcompat/app/AppCompatActivity"
  write_stub "androidx.drawerlayout.widget" "androidx/drawerlayout/widget/DrawerLayout"
  write_stub "com.android.apksig" "com/android/apksig/ApkSigner"
  javac -d "$WORK/full-classes" $(find "$WORK/stub-src" -name '*.java')
  javac -d "$WORK/partial-classes" $(find "$WORK/stub-src" -name '*.java' | grep -v DrawerLayout)
  (cd "$WORK/full-classes" && "$D8" --release --min-api 26 --output "$WORK/apk-full" $(find . -name '*.class'))
  (cd "$WORK/partial-classes" && "$D8" --release --min-api 26 --output "$WORK/apk-partial" $(find . -name '*.class'))
  (cd "$WORK/apk-full" && zip -q "$WORK/full.apk" classes.dex)
  (cd "$WORK/apk-partial" && zip -q "$WORK/partial.apk" classes.dex)

  # 10) APK 里关键类齐全:通过
  expect_exit 0 "APK 关键类齐全通过" "$WORK/clean.txt" "$WORK/full.apk"

  # 11) APK 缺少关键类:失败
  expect_exit 1 "APK 缺类失败" "$WORK/clean.txt" "$WORK/partial.apk"

  # 12) 多个 APK 参数逐个检查:齐全 + 缺类 -> 失败;齐全 + 齐全 -> 通过
  expect_exit 1 "多 APK 参数逐一检查失败" "$WORK/clean.txt" "$WORK/full.apk" "$WORK/partial.apk"
  expect_exit 0 "多 APK 参数逐一检查通过" "$WORK/clean.txt" "$WORK/full.apk" "$WORK/full.apk"

  # 13) 严格模式:把脚本复制到没有 local.properties 的目录、清掉环境变量后,找不到 dexdump 必须失败
  mkdir -p "$WORK/isolated"
  cp "$CHECK" "$WORK/isolated/check_plugin_abi.sh"
  env -u ANDROID_HOME -u ANDROID_SDK_ROOT PLUGIN_ABI_STRICT=1 \
    bash "$WORK/isolated/check_plugin_abi.sh" "$WORK/clean.txt" "$WORK/full.apk" >"$WORK/out.txt" 2>&1
  actual=$?
  if [ "$actual" -eq 1 ]; then
    echo "ok   严格模式找不到 dexdump 失败 (exit=$actual)"
  else
    echo "FAIL 严格模式找不到 dexdump 应失败 (实际 exit=$actual)"
    cat "$WORK/out.txt"
    failures=$((failures + 1))
  fi
else
  echo "跳过 APK 分支用例(缺 dexdump / d8 / javac / zip 之一;DEXDUMP=${DEXDUMP:-无} D8=${D8:-无})"
fi

if [ "$failures" -gt 0 ]; then
  echo "自测失败:$failures 项"
  exit 1
fi
echo "自测全部通过"
