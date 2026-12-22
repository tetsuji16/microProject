#!/usr/bin/env bash
# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
set -euo pipefail

dest=${1:?Destination directory is required}
shift
# Use the application modules also required for the Windows package, plus
# ZIP filesystem support. MPXJ loads MacRoman even when opening a native MPO.
modules=java.compiler,java.datatransfer,java.desktop,java.logging,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.sql,java.xml,java.xml.crypto,jdk.charsets,jdk.localedata,jdk.unsupported,jdk.zipfs
jpackage --type app-image --name microProject --vendor 'microProject contributors' \
  --description 'microProject desktop project management software' \
  --main-jar microproject_ui.jar --main-class com.microproject.ui.app.Main \
  --add-modules "$modules" --dest "$dest" "$@"

if [[ -d "$dest/microProject.app" ]]; then
  release="$dest/microProject.app/Contents/runtime/Contents/Home/release"
else
  release="$dest/microProject/lib/runtime/release"
fi
if ! grep -Eq '^MODULES="([^"]* )?jdk\.charsets( |")' "$release"; then
  printf 'Packaged runtime is missing jdk.charsets: %s\n' "$release" >&2
  exit 1
fi
if ! grep -Eq '^MODULES="([^"]* )?jdk\.localedata( |")' "$release"; then
  printf 'Packaged runtime is missing jdk.localedata: %s\n' "$release" >&2
  exit 1
fi
