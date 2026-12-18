#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 scripts/prepare.py "$@"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
mkdir -p app/compile-libs
cat > "$temp/CriticalNative.java" <<'STUB'
package dalvik.annotation.optimization;
import java.lang.annotation.*;
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface CriticalNative {}
STUB
javac -d "$temp" "$temp/CriticalNative.java"
jar cf app/compile-libs/critical-native-stub.jar -C "$temp" dalvik/annotation/optimization/CriticalNative.class
