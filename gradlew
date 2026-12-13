#!/bin/sh
#
# Gradle launcher for Single App Cast.
# This is a small, readable equivalent of the standard Gradle wrapper script:
# it only needs to find a JVM and hand over to gradle/wrapper/gradle-wrapper.jar.
#
# If you prefer the byte-for-byte script that `gradle wrapper` generates, run:
#   gradle wrapper --gradle-version 8.9
# It overwrites this file and gradlew.bat with Gradle's own versions.

set -e

APP_HOME=$(cd -P "$(dirname "$0")" > /dev/null 2>&1 && pwd)
CLASSPATH="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"

if [ ! -f "$CLASSPATH" ]; then
    echo "ERROR: gradle/wrapper/gradle-wrapper.jar is missing." >&2
    echo "       Restore it with: gradle wrapper --gradle-version 8.9" >&2
    exit 1
fi

if [ -n "$JAVA_HOME" ]; then
    if [ -x "$JAVA_HOME/bin/java" ]; then
        JAVACMD="$JAVA_HOME/bin/java"
    else
        echo "ERROR: JAVA_HOME points at $JAVA_HOME but $JAVA_HOME/bin/java does not exist." >&2
        exit 1
    fi
else
    if ! command -v java > /dev/null 2>&1; then
        echo "ERROR: no 'java' on PATH. Install JDK 17 (Android Studio bundles one)." >&2
        exit 1
    fi
    JAVACMD=java
fi

# A JDK 17 or newer is required by Android Gradle Plugin 8.x.
JAVA_MAJOR=$("$JAVACMD" -version 2>&1 | awk -F '"' '/version/ {print $2}' | cut -d. -f1)
case "$JAVA_MAJOR" in
    ''|*[!0-9]*) : ;;
    *) if [ "$JAVA_MAJOR" -lt 17 ]; then
           echo "WARNING: Java $JAVA_MAJOR detected. Android Gradle Plugin 8.7 needs JDK 17+." >&2
       fi ;;
esac

exec "$JAVACMD" \
    -Dorg.gradle.appname=gradlew \
    "-Xmx2048m" "-Dfile.encoding=UTF-8" \
    ${JAVA_OPTS:-} ${GRADLE_OPTS:-} \
    -classpath "$CLASSPATH" \
    org.gradle.wrapper.GradleWrapperMain \
    "$@"
