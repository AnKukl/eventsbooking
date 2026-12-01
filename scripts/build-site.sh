#!/usr/bin/env bash
# Builds the GitHub Pages site into _site/: the pages from site/, the README screenshots and the API contract.
# Fails when a page links to a local file that is not in the site.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
out="${1:-$root/_site}"

rm -rf "$out"
mkdir -p "$out/screenshots"
cp "$root"/site/*.html "$root"/site/*.css "$out/"
cp "$root"/docs/screenshots/*.png "$out/screenshots/"
cp "$root/docs/openapi.json" "$out/openapi.json"
touch "$out/.nojekyll"

missing=0
for page in "$out"/*.html; do
  # local targets of href, src and spec-url; skip absolute URLs, anchors and mail links
  for target in $(grep -oE '(href|src|spec-url)="[^"#]+' "$page" | sed -E 's/^[a-z-]+="//' \
      | grep -vE '^(https?:|mailto:|//)' | sort -u); do
    [ "$target" = "./" ] && target="index.html"
    if [ ! -e "$out/$target" ]; then
      echo "$(basename "$page"): link to missing file $target" >&2
      missing=1
    fi
  done
done
[ "$missing" -eq 0 ] || exit 1
echo "Site built in $out"
