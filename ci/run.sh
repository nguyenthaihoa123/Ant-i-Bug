#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
exec mvn -B -ntp -f ant-reactor.xml -pl ant-web -am test \
  -Dsurefire.failIfNoSpecifiedTests=false -Dtest=AntExecution "$@"
