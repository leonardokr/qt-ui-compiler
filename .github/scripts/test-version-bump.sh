#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "$0")/version-bump.sh"

expect_bump() {
    local expected=$1 actual
    shift
    actual=$(printf '%s\0' "$@" | determine_version_bump)
    if [[ $actual != "$expected" ]]; then
        printf 'Expected %s, got %s for: %s\n' "$expected" "$actual" "$*" >&2
        exit 1
    fi
}

expect_bump major 'fix!: remove legacy support'
expect_bump major 'build(runtime)!: require a newer runtime'
expect_bump major 'docs!: change the documented contract'
expect_bump major $'fix: update format\n\nBREAKING CHANGE: old files are no longer supported'
expect_bump major $'refactor: simplify\n\nBREAKING-CHANGE: change the public API'
expect_bump major 'feat!: remove support' 'feat: add support' 'fix: repair support'
expect_bump minor 'fix: repair support' 'feat(ui): add support'
expect_bump patch 'build: update dependencies'
expect_bump patch 'perf(ui): reduce work'
expect_bump none $'docs: describe an example\n\nfeat: this is only text in the body'
expect_bump none 'chore: tidy files'
[[ $(determine_version_bump </dev/null) == none ]]
printf 'All version bump tests passed.\n'
