#!/bin/sh
set -eu
cd "$(dirname "$0")"
if [ -x .runtime/jdk/bin/java ]; then JAVA_HOME="$PWD/.runtime/jdk"; fi
"$JAVA_HOME/bin/java" Setup.java offline
case "${1:-}" in
 fast) exec sh mvnw -q test ;;
 full) sh mvnw -q verify && "$JAVA_HOME/bin/java" -cp "target/classes:.runtime/bench/*" book.Latency ;;
 *) exit 2 ;;
esac
