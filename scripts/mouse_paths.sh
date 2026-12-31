#!/bin/sh
# Run from a clean temporary directory, without installing anything on a device.
set -eu
cd "$(dirname "$0")/.."
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
sdk="${ANDROID_HOME:?Set ANDROID_HOME}/platforms/android-34/android.jar"
bin="${JAVA_HOME:?Set JAVA_HOME to JDK 17}/bin"
"$bin/javac" --release 17 -classpath "$sdk" -sourcepath app/src/main/java \
    -d "$dir" validation/mouse/paths/MousePaths.java
"$bin/java" -cp "$dir:$sdk" cn.paperfly.workbench.external.MousePaths
