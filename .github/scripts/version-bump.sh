#!/usr/bin/env bash

# Read NUL-separated full commit messages (git log -z --format=%B).
determine_version_bump() {
    local message header bump=none
    local breaking='^[a-z][a-z0-9-]*(\([^)]+\))?!:'
    local feature='^feat(\([^)]+\))?:'
    local patch='^(fix|perf|refactor|build)(\([^)]+\))?:'
    while IFS= read -r -d '' message; do
        header=${message%%$'\n'*}
        header=${header,,}
        if [[ $header =~ $breaking ]] || grep -qiE '^BREAKING[ -]CHANGE:' <<< "$message"; then
            bump=major
        elif [[ $bump != major && $header =~ $feature ]]; then
            bump=minor
        elif [[ $bump == none && $header =~ $patch ]]; then
            bump=patch
        fi
    done
    printf '%s\n' "$bump"
}
