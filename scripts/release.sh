#!/usr/bin/env bash
# Releases FluidMessages: the same as ./scripts/release (see the top of that file for what it does and needs).
#
#   ./scripts/release.sh --notes "What changed"
exec "$(dirname "$0")/release" "$@"
