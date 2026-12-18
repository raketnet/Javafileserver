#!/bin/sh
set -eu
# Existing prebuilt artifact only. Environment is supplied by the caller.
jar=${RIDDLER_JAR:-/opt/riddler/current/riddler-server.jar}
if [ ! -r "$jar" ]; then
    printf '%s\n' 'Riddler artifact is missing or unreadable' >&2
    exit 1
fi
exec "${JAVA:-/usr/bin/java}" -jar "$jar" "$@"
