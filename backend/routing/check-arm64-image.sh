#!/usr/bin/env bash
set -euo pipefail

IMAGE="${OSRM_IMAGE:-ghcr.io/project-osrm/osrm-backend:v26.10.0}"

if ! command -v docker >/dev/null 2>&1; then
  echo "Docker is required to inspect the pinned OSRM image manifest." >&2
  exit 1
fi
if ! docker buildx version >/dev/null 2>&1; then
  echo "Docker Buildx is required to inspect multi-platform image manifests." >&2
  exit 1
fi

MANIFEST="$(docker buildx imagetools inspect "$IMAGE")"
if ! grep -Eq '^Platform:[[:space:]]+linux/arm64([[:space:]]|$)' <<<"$MANIFEST"; then
  echo "The pinned OSRM image does not advertise linux/arm64: $IMAGE" >&2
  exit 1
fi

echo "PASS: $IMAGE advertises linux/arm64."
