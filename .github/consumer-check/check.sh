#!/usr/bin/env bash
#
# Fails if the published jar references a third-party package that an ordinary consumer does not
# receive.
#
# The bug this exists for: Gson was imported by EasyAI.extractErrorMessage and ExtractionEngine from
# the very first commit and declared in no POM. It reached the library's own compiler through the
# OPTIONAL langchain4j-milvus dependency, and optional dependencies are not transitive — so every
# chat-and-tools application got a NoClassDefFoundError on its first provider error, thrown from
# inside a catch block. Four major releases, 293 green tests, and no build ever noticed, because
# every build that mattered had Gson on the classpath by accident.
#
# Runs on a CI runner and in Git Bash. From the repository root:
#   .github/consumer-check/check.sh
#
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
CHECK_DIR="$ROOT/.github/consumer-check"
WORK="$CHECK_DIR/target"

# Windows JVMs want ';' between classpath entries, everything else wants ':'.
case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) SEP=';' ;;
    *)                    SEP=':' ;;
esac

# In Git Bash the shell speaks '/c/...' while the JDK is a Windows program that does not. Hand
# every path to the JVM in a form it can open; a no-op on a CI runner, where cygpath does not exist.
to_jvm_path() {
    if command -v cygpath >/dev/null 2>&1; then
        cygpath -m "$1"
    else
        printf '%s' "$1"
    fi
}

# Package prefixes that are allowed to be unresolved, each for a stated reason.
# Add to this list only with a reason that survives being read out loud.
ALLOWED=(
    # Supplied by any Jakarta EE 11 container. Not verifiable here: jakarta.jakartaee-api 11.0.0 is
    # an empty aggregator jar, so putting it on the classpath would resolve nothing.
    'jakarta.'
    # Optional by design and documented as such: needed only by extract().from(document) and
    # withRag(...), which the README and easyai_guide both say require langchain4j-easy-rag.
    'dev.langchain4j.data.document.parser.apache.tika'
    # Optional by design and documented as such: needed only by withMilvus(...) / indexer().
    'dev.langchain4j.store.embedding.milvus'
)

# Every Maven step logs to a file and prints the tail of it when it fails. A gate that goes red
# without saying why is the first thing a team switches off.
#
# Only the resolved classpath is wiped between runs, never the logs. Wiping everything is what it
# used to do, and it destroyed the evidence of an intermittent failure three times: the run that
# failed wrote its log, and the next run — the one investigating it — deleted that log before anyone
# read it.
rm -rf "$WORK/cp"
mkdir -p "$WORK"

run_mvn() {
    local label="$1" dir="$2" log="$WORK/$3"
    shift 3
    if ! (cd "$dir" && mvn -B -ntp "$@" > "$log" 2>&1); then
        echo "FAIL: $label"
        echo "--- last 40 lines of $log:"
        tail -40 "$log"
        exit 1
    fi
}

echo "==> Resolving the library version"
run_mvn "could not read the project version" "$ROOT" version.log \
    -q help:evaluate -Dexpression=project.version -DforceStdout
VERSION="$(tr -d '\r\n' < "$WORK/version.log")"
[ -n "$VERSION" ] || { echo "FAIL: the project version came back empty"; exit 1; }
echo "    $VERSION"

echo "==> Installing the library into the local repository"
run_mvn "the library itself did not build" "$ROOT" install.log -q clean install -DskipTests

echo "==> Resolving what a consumer receives"
run_mvn "could not resolve the consumer view" "$CHECK_DIR" resolve.log \
    -q -Dtabforge.version="$VERSION" dependency:copy-dependencies -DoutputDirectory="$WORK/cp"

JAR="$ROOT/target/tabforge-ai-$VERSION.jar"
[ -f "$JAR" ] || { echo "FAIL: $JAR was not built"; exit 1; }

# The library itself is the subject of the analysis, not part of its classpath.
rm -f "$WORK/cp/tabforge-ai-$VERSION.jar"

CP=""
for j in "$WORK"/cp/*.jar; do
    CP="$CP$(to_jvm_path "$j")$SEP"
done
echo "    $(ls -1 "$WORK"/cp/*.jar | wc -l) jars on the consumer classpath"

echo "==> Running jdeps over $(basename "$JAR")"
# --multi-release is required: jackson-core is a multi-release jar and jdeps refuses to guess.
jdeps --multi-release 21 -cp "$CP" "$(to_jvm_path "$JAR")" > "$WORK/jdeps.txt" 2>&1 || {
    echo "FAIL: jdeps itself failed"; cat "$WORK/jdeps.txt"; exit 1;
}

# Our own top-level packages, read out of the jar rather than written down here. Hardcoding them
# would make this gate pass silently the day someone adds a new root package: references from it
# would simply fall outside the filter. The list follows the code instead.
OWN_ROOTS="$(jar tf "$(to_jvm_path "$JAR")" | grep '\.class$' | cut -d/ -f1 | sort -u | paste -sd'|' -)"
echo "    our own packages: ${OWN_ROOTS//|/, }"

# jdeps prints one line per source-package -> target-package edge, with 'not found' where the target
# could not be resolved. Keep only edges whose SOURCE is one of our own packages, so unresolved
# references between third-party jars are not our problem.
awk -v roots="^($OWN_ROOTS)(\\\\.|$)" '/not found/ && $1 ~ roots {print $3}' "$WORK/jdeps.txt" \
    | sort -u > "$WORK/unresolved.txt"

UNEXPECTED=""
while read -r pkg; do
    [ -z "$pkg" ] && continue
    ok=""
    for prefix in "${ALLOWED[@]}"; do
        case "$pkg" in "$prefix"*) ok="yes"; break ;; esac
    done
    [ -z "$ok" ] && UNEXPECTED="$UNEXPECTED $pkg"
done < "$WORK/unresolved.txt"

echo
echo "--- unresolved packages, allowlisted:"
comm -23 "$WORK/unresolved.txt" <(printf '%s\n' $UNEXPECTED | sort -u) | sed 's/^/    /'

if [ -n "$UNEXPECTED" ]; then
    echo
    echo "FAIL: the published jar references packages a consumer does not receive:"
    for pkg in $UNEXPECTED; do
        echo "    $pkg"
        echo "      needed by: $(awk -v p="$pkg" '/not found/ && $3 == p {print $1}' "$WORK/jdeps.txt" | sort -u | tr '\n' ' ')"
    done
    echo
    echo "Either declare the dependency in pom.xml (compile scope, not optional), or add the package"
    echo "to the allowlist in this script with a reason — but only if the feature that needs it is"
    echo "documented as requiring an extra dependency."
    exit 1
fi

echo
echo "OK: every third-party package the jar references is either shipped to consumers or"
echo "    allowlisted with a reason."
