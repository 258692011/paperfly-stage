#!/usr/bin/env bash
set -euo pipefail

project_dir=$(cd -- "$(dirname -- "$0")" && pwd)
deveco_app=${DEVECO_APP:-/Applications/DevEco-Studio.app/Contents}
hvigor="$deveco_app/tools/hvigor/bin/hvigorw"
if [[ ! -x "$hvigor" ]]; then
  printf 'DevEco Studio 的 Hvigor 未找到：%s\n' "$hvigor" >&2
  exit 1
fi

# Hvigor requires an ASCII project path, including all parent directories.
staged=$(mktemp -d /tmp/open-workbench-harmony.XXXXXXXX)
trap 'rm -rf -- "$staged"' EXIT
rsync -a --exclude='.DS_Store' --exclude='.idea/' --exclude='.hvigor/' \
  --exclude='.preview/' --exclude='build/' --exclude='oh_modules/' \
  --exclude='local.properties' "$project_dir/" "$staged/"

export DEVECO_SDK_HOME="$deveco_app/sdk"
export NODE_HOME="$deveco_app/tools/node"
export JAVA_HOME="$deveco_app/jbr/Contents/Home"
export PATH="$NODE_HOME/bin:$deveco_app/tools/ohpm/bin:$PATH"

cd "$staged"
"$hvigor" assembleHap --mode module -p product=default -p module=entry@default \
  -p buildMode=debug --no-daemon

output_dir=entry/build/default/outputs/default
mkdir -p "$project_dir/$output_dir"
for hap in "$output_dir"/*.hap; do
  cp "$hap" "$project_dir/$output_dir/"
  printf '%s\n' "$project_dir/$hap"
done
