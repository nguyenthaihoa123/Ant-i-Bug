#!/bin/sh
set -eu
cd "$(dirname "$0")"

command -v java >/dev/null
command -v mvn >/dev/null
repository="$PWD/.ant/repository"
mkdir -p "$repository"

if [ -d .ant-bundle/repository/ant ]; then
  cp -R .ant-bundle/repository/ant "$repository/"
elif [ -f ../../ant-reactor.xml ]; then
  mvn -B -ntp -f ../../ant-reactor.xml -pl ant-web,ant-cli -am \
    "-Dmaven.repo.local=$repository" -DskipTests install
else
  printf '%s\n' 'Use the extracted Quickstart ZIP or run setup inside the Ant source checkout.' >&2
  exit 2
fi

if [ "${ANT_SKIP_CHROMIUM_INSTALL:-0}" != 1 ]; then
  browser_args='install chromium'
  if [ "${ANT_CHROMIUM_WITH_DEPS:-0}" = 1 ]; then
    browser_args='install --with-deps chromium'
  fi
  mvn -B -ntp "-Dmaven.repo.local=$repository" \
    org.codehaus.mojo:exec-maven-plugin:3.8.0:java \
    -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.classpathScope=test \
    "-Dexec.args=$browser_args"
fi

cp "$repository/ant/ant-cli/1.0.0/ant-cli-1.0.0.jar" .ant/ant-cli.jar
printf '%s\n' 'Ready. Run: java -jar .ant/ant-cli.jar test . --json'
