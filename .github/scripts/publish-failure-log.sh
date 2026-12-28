#!/usr/bin/env bash
# On a red CI job, copy the end of the build log to the public ci-logs branch.
# This makes failures readable without a GitHub login. It never touches main or tags.
set -u
name="${1:-job}"
log="${2:-build.log}"
if [ ! -f "$log" ]; then
  echo "No log file $log to publish."
  exit 0
fi
if [ -z "${GH_TOKEN:-}" ]; then
  echo "No token available to publish failure log."
  exit 0
fi
work="$(mktemp -d)"
tail -c 350000 "$log" > "$work/$name.log" || true
(
  cd "$work" || exit 0
  git init -q
  git checkout -q -b ci-logs
  git add "$name.log"
  git -c user.name="ci-debug" -c user.email="ci-debug@users.noreply.github.com" commit -qm "CI failure log: $name" || exit 0
  git push -f "https://x-access-token:${GH_TOKEN}@github.com/${GITHUB_REPOSITORY}.git" HEAD:refs/heads/ci-logs >/dev/null 2>&1 || true
)
rm -rf "$work"
exit 0
