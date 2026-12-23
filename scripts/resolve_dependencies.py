#!/usr/bin/env python3
# MIT License
#
# Copyright (c) 2026 microProject
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to deal
# in the Software without restriction, including without limitation the rights
# to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
# copies of the Software, and to permit persons to whom the Software is
# furnished to do so, subject to the following conditions:
#
# The above copyright notice and this permission notice shall be included in all
# copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

"""Downloads the Gradle dependencies before the build, and waits out temporary repository failures.

Maven Central limits the shared addresses of hosted runners (HTTP 429). Only such temporary failures are
retried, a few times and with long pauses; every other failure ends at once. The later Gradle steps of the
same job then read the dependencies from the local cache.
"""

import os
import re
import subprocess
import sys
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
WAITS_SECONDS = (60, 120)
TEMPORARY = re.compile(
    r"status code (?:429|5\d\d)\b|Connection (?:reset|refused|timed out)|(?:Read|connect) timed out|"
    r"Remote host terminated the handshake|Temporary failure in name resolution",
    re.IGNORECASE)
# A checksum or signature mismatch must never be hidden by a retry.
PERMANENT = re.compile(r"Dependency verification failed", re.IGNORECASE)
DOWNLOAD = re.compile(r"^Downloading (\S+)", re.MULTILINE)


def is_temporary(output):
    return bool(TEMPORARY.search(output)) and not PERMANENT.search(output)


def run_gradle():
    """Runs one attempt and returns its exit code and complete output."""
    wrapper = ["cmd", "/c", "gradlew.bat"] if os.name == "nt" else ["bash", "./gradlew"]
    completed = subprocess.run(
        wrapper + ["resolveDependencies", "--console=plain", "--info"], cwd=REPO_ROOT,
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, encoding="utf-8", errors="replace", check=False)
    return completed.returncode, completed.stdout


def resolve(run=run_gradle, wait=time.sleep, log=print):
    attempts = len(WAITS_SECONDS) + 1
    for attempt in range(1, attempts + 1):
        code, output = run()
        downloads = DOWNLOAD.findall(output)
        log(f"Attempt {attempt} of {attempts}: exit code {code}, {len(downloads)} files downloaded.")
        for url in downloads:
            log(f"  {url}")
        if code == 0:
            return 0
        log("\n".join(output.splitlines()[-60:]))
        if not is_temporary(output):
            log("This is not a temporary repository failure, so it is not retried.")
            return code
        if attempt < attempts:
            pause = WAITS_SECONDS[attempt - 1]
            log(f"Temporary repository failure. Trying again in {pause} seconds.")
            wait(pause)
    return code


if __name__ == "__main__":
    sys.exit(resolve())
