#!/usr/bin/env bash
# Gets main ready for its next release when the version in buildspec.json has already been
# released: picks the next version from what CHANGELOG.md's [Unreleased] section lists
# (anything Added or Changed: the next MINOR; only Fixed, or nothing: the next PATCH), writes it
# into buildspec.json, and turns [Unreleased] into that version's section, dated today.
# Prints the new version. A pre-release version (0.2.0-beta1) is bumped to its release (0.2.0).
set -euo pipefail
root="${1:-.}"
spec="${root}/buildspec.json" log="${root}/CHANGELOG.md"
ver="$(jq -r .version "${spec}")"
[[ "${ver}" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)(-[0-9A-Za-z.]+)?$ ]] || { echo "::error::bad version ${ver}" >&2; exit 1; }
maj="${BASH_REMATCH[1]}" min="${BASH_REMATCH[2]}" pat="${BASH_REMATCH[3]}" pre="${BASH_REMATCH[4]}"
# what [Unreleased] holds, up to the next version's heading
unreleased="$(awk '/^## \[Unreleased\]/ { on = 1; next } on && /^## \[/ { exit } on { print }' "${log}")"
if [[ -n "${pre}" ]]; then next="${maj}.${min}.${pat}"
elif grep -qE '^### (Added|Changed|Removed|Deprecated)' <<<"${unreleased}"; then next="${maj}.$((min + 1)).0"
else next="${maj}.${min}.$((pat + 1))"; fi
# nothing listed: say so, so the release notes aren't empty
if ! grep -qE '^- ' <<<"${unreleased}"; then
	note=$'\n\n### Changed\n- Small updates and fixes.'
else note=""; fi
tmp="$(mktemp)"
# only the project's own "version" line (four spaces in), so the file keeps its layout
sed -i -E "s/^    \"version\": \"${ver}\"/    \"version\": \"${next}\"/" "${spec}"
[[ "$(jq -r .version "${spec}")" == "${next}" ]] || { echo "::error::couldn't write ${next} into buildspec.json" >&2; exit 1; }
awk -v v="${next}" -v d="$(date -u +%Y-%m-%d)" -v note="${note}" '
	!done && /^## \[Unreleased\]/ { print; print ""; print "## [" v "] - " d note; done = 1; next }
	{ print }' "${log}" > "${tmp}" && mv "${tmp}" "${log}"
echo "${next}"
