#!/bin/sh
# OpenSCAD in its own container, as a separate process, with no network (AGENTS.md: OpenSCAD only as a separate process).
# usage: openscad.sh FOLDER ARGS...   FOLDER is mounted at /work, which is also the working directory.
# The image is pinned by digest: the amd64 image of openscad/openscad:2021.01 on Docker Hub.
set -eu
image=docker.io/openscad/openscad@sha256:4ddd50a525e89d472d64a73d058fc0842ba886aca64eee85b78a12ad35fe49d7
folder=$1; shift
if command -v docker >/dev/null 2>&1; then
    exec docker run --rm --network none --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$folder:/work" -w /work "$image" openscad "$@"
fi
exec podman run --rm --network none -v "$folder:/work:z" -w /work "$image" openscad "$@"
