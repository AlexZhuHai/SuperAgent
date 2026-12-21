#!/usr/bin/env bash
# Upgrades this installation to a new release, or goes back to the one before.
#   bin/superagent-upgrade.sh <superagent-<version>.tar.gz>   stop, keep the current program in backup/, put the new one in, start
#   bin/superagent-upgrade.sh rollback                       the same, back to the newest program in backup/
# config/superagent.env and data/ are never touched. The database moves forward on the new version's first start
# (tables and columns are only added), so back it up first; a rollback keeps what the newer version added.
# Workers (the embedded one, other machines, employees' computers) follow by themselves: each is offered the new
# Worker program when it reconnects and swaps itself in once none of its runs is going.
set -u

APP_HOME="${SUPERAGENT_UPGRADE_HOME:-$(cd "$(dirname "$0")/.." && pwd)}"
KEEP_BACKUPS=3

# This script's own file is replaced on the way: run from a copy, so bash never reads the new file halfway through.
if [ -z "${SUPERAGENT_UPGRADE_HOME:-}" ]; then
  copy="$(mktemp "${TMPDIR:-/tmp}/superagent-upgrade.XXXXXX")" || exit 1
  cp "$0" "$copy" || exit 1
  SUPERAGENT_UPGRADE_HOME="$APP_HOME" exec bash "$copy" "$@"
fi
SCRATCH="" # unpacked or staged release, removed on exit with this copy of the script
trap 'rm -rf "$SCRATCH"; rm -f "$0"' EXIT

# The tarball as given, from where this was run: superagent-common.sh moves into the install directory.
ARG="${1:-}"
case "$ARG" in
  "" | -h | --help | rollback) ;;
  *) [ -f "$ARG" ] && ARG="$(cd "$(dirname "$ARG")" && pwd)/$(basename "$ARG")" ;;
esac

# shellcheck disable=SC1091
. "$APP_HOME/bin/superagent-common.sh"

die() { echo "Upgrade stopped: $*" >&2; exit 1; }

# The program files of a release: what an upgrade replaces and a backup keeps.
program_files() {
  echo libs bin config/application.yml
  (cd "$1" && ls ./*.md 2>/dev/null | sed 's|^\./||')
}

# The release in directory $1, told apart by its server program's checksum (builds can share a version number).
describe() {
  local jar="$1/libs/superagent.jar" version sum
  [ -f "$jar" ] || { echo "nothing installed"; return; }
  version="$(unzip -p "$jar" META-INF/MANIFEST.MF 2>/dev/null | sed -n 's/^Implementation-Version: *//p' | tr -d '\r')"
  sum="$(sha256sum "$jar" 2>/dev/null | cut -c1-12)"
  echo "${version:-version unknown} (build ${sum:-?})"
}

# Puts the release unpacked at $1 in place of the current program. The current one is kept in a new backup first.
swap_in() {
  local from="$1" stamp backup f
  stamp="$(date '+%Y%m%d-%H%M%S')"
  backup="$APP_HOME/backup/$stamp"
  mkdir -p "$backup/config" || die "can't create $backup"
  for f in $(program_files "$APP_HOME"); do
    [ -e "$APP_HOME/$f" ] && cp -a "$APP_HOME/$f" "$backup/$f"
  done
  echo "Current program kept in backup/$stamp"

  stop_server || die "SuperAgent didn't stop; nothing was changed"

  rm -rf "$APP_HOME/libs" "$APP_HOME/bin"
  for f in $(program_files "$from"); do
    [ -e "$from/$f" ] && cp -a "$from/$f" "$APP_HOME/$f"
  done

  # Older backups go; the newest few stay for a rollback.
  ls -1d "$APP_HOME"/backup/*/ 2>/dev/null | sort | head -n "-$KEEP_BACKUPS" | xargs -r rm -rf
}

# Settings the new release's config/superagent.env has and this one doesn't: listed, never written in.
new_settings() {
  local key
  [ -f "$1/config/superagent.env" ] || return 0
  for key in $(sed -n 's/^[#[:space:]]*\([A-Z][A-Z0-9_]*\)=.*/\1/p' "$1/config/superagent.env" | sort -u); do
    grep -Eq "^[#[:space:]]*$key=" "$APP_HOME/config/superagent.env" 2>/dev/null || echo "  $key"
  done
}

start_new() {
  if ! bash "$APP_HOME/bin/superagent-start.sh"; then
    echo >&2
    echo "The new version didn't start. To go back: bin/superagent-upgrade.sh rollback" >&2
    exit 1
  fi
}

upgrade() {
  local tarball="$1" top added
  [ -f "$tarball" ] || die "no such file: $tarball"
  SCRATCH="$(mktemp -d "$APP_HOME/.upgrade.XXXXXX")" || die "can't unpack into $APP_HOME"
  tar -xzf "$tarball" -C "$SCRATCH" || die "can't unpack $tarball"
  top="$(find "$SCRATCH" -mindepth 1 -maxdepth 1 -type d | head -n 1)"
  for f in libs/superagent.jar libs/superagent-worker.jar bin/superagent-start.sh config/application.yml; do
    [ -f "$top/$f" ] || die "$tarball is not a SuperAgent release (no $f)"
  done
  [ "$(describe "$top")" != "$(describe "$APP_HOME")" ] || die "$tarball is the version already installed: $(describe "$APP_HOME")"
  echo "Upgrading $APP_HOME: $(describe "$APP_HOME") -> $(describe "$top")"
  added="$(new_settings "$top")"
  swap_in "$top"
  if [ -n "$added" ]; then
    echo "The new version has settings this config/superagent.env doesn't mention (defaults apply; see its config/superagent.env):"
    echo "$added"
  fi
  start_new
}

rollback() {
  local last
  last="$(ls -1d "$APP_HOME"/backup/*/ 2>/dev/null | sort | tail -n 1)"
  [ -n "$last" ] || die "no backup to go back to in $APP_HOME/backup"
  last="${last%/}"
  [ -f "$last/libs/superagent.jar" ] || die "$last holds no program"
  echo "Going back to backup/$(basename "$last"): $(describe "$APP_HOME") -> $(describe "$last")"
  SCRATCH="$(mktemp -d "$APP_HOME/.rollback.XXXXXX")" || die "can't stage the rollback"
  cp -a "$last/." "$SCRATCH/" || die "can't read $last"
  rm -rf "$last" # the program now running goes into a new backup in its place
  swap_in "$SCRATCH"
  start_new
}

case "$ARG" in
  "" | -h | --help) sed -n '2,8p' "$APP_HOME/bin/superagent-upgrade.sh" | sed 's/^# \{0,1\}//'; exit 2 ;;
  rollback) rollback ;;
  *) upgrade "$ARG" ;;
esac
