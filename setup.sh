#!/usr/bin/env bash
#
# Unpack the vendored VCDS installations for local development.
#
# Unpacks vendor/vcds-{en,ru}.zip (Git LFS archives) for local development.
# For normal use, `vagcan setup` reads an installation directly from disk.
#
set -euo pipefail

cd "$(dirname "$0")/vendor"

if ! command -v git-lfs >/dev/null 2>&1; then
    echo "git-lfs is not installed; the archives are LFS pointers without it." >&2
    echo "Install it (https://git-lfs.com) and run 'git lfs pull', then re-run." >&2
    exit 1
fi

for lang in en ru; do
    archive="vcds-$lang.zip"
    if [ ! -f "$archive" ]; then
        echo "$archive is missing." >&2
        continue
    fi
    # An LFS pointer is a few hundred bytes; the real archive is tens of MB. If
    # the file is tiny, LFS has not fetched it yet, and unzip would fail with a
    # confusing error instead of a useful one.
    if [ "$(wc -c < "$archive")" -lt 1000000 ]; then
        echo "$archive looks like an unfetched LFS pointer. Run 'git lfs pull'." >&2
        continue
    fi
    echo "unpacking $archive …"
    rm -rf "vcds-$lang"
    unzip -q "$archive"
done

echo "done. The installations are under vendor/vcds-en and vendor/vcds-ru."
