#!/usr/bin/env bash
set -euo pipefail

mode="${1:?save or load}"
archive="${2:?cache archive path}"
case "$mode" in save|load) ;; *) echo "Unknown image operation: $mode" >&2; exit 2 ;; esac
image_list=$(docker compose -f docker-compose.e2e.yml config --images)
mapfile -t images <<< "$image_list"
if [[ -z "$image_list" ]]; then
    echo "::error::No test stack images were resolved"
    exit 1
fi

# A partial cache hit for the same pinned tags can also seed a new cache.
if [[ -s "$archive" ]]; then
    if ! docker load -i "$archive"; then
        echo "::warning::Cached test images could not be loaded; pulling missing images"
    fi
    # Do not keep the large archive on the emulator runner after import.
    rm -f "$archive"
fi

# Pull only the missing tag, retaining any successful pulls between retries.
for image in "${images[@]}"; do
    if docker image inspect "$image" >/dev/null 2>&1; then continue; fi
    for wait_seconds in 0 20 60 120 240 360; do
        sleep "$wait_seconds"
        if docker pull "$image"; then break; fi
    done
    docker image inspect "$image" >/dev/null || {
        echo "::error::Could not obtain pinned test image $image"
        exit 1
    }
done
if [[ "$mode" == save ]]; then
    docker save -o "$archive" "${images[@]}"
fi
