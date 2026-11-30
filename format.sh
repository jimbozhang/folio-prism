#!/bin/bash
# Format all Kotlin sources with ktfmt (default Meta style, 2-space
# indent), then run the unit tests. Usage: ./format.sh
#
# Check-only (no writes, exits 1 if anything would change):
#   ./format.sh --check
set -euo pipefail

cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-$HOME/.local/opt/jdk-17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/.local/share/android-sdk}"

# Launch ktfmt with the project JDK.
KT_FMT_JAR="${KT_FMT_JAR:-/usr/share/java/ktfmt/ktfmt.jar}"
if [ ! -f "$KT_FMT_JAR" ]; then
  echo "ktfmt jar not found at $KT_FMT_JAR (set KT_FMT_JAR to override)" >&2
  exit 1
fi

ktfmt() {
  "$JAVA_HOME/bin/java" \
    --add-exports jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED \
    --add-exports jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED \
    --add-exports jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED \
    --add-exports jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED \
    --add-exports jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED \
    --add-exports jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED \
    -jar "$KT_FMT_JAR" "$@"
}

files=()
while IFS= read -r -d '' f; do
  files+=("$f")
done < <(find app/src -name '*.kt' -not -path '*/build/*' -print0)

if [ "${1:-}" = "--check" ]; then
  ktfmt --dry-run --set-exit-if-changed "${files[@]}"
  echo "All ${#files[@]} Kotlin files are formatted."
  exit 0
fi

ktfmt "${files[@]}"
echo "Formatted ${#files[@]} Kotlin files."

./gradlew :app:testDebugUnitTest
