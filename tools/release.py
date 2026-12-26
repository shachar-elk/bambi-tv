#!/usr/bin/env python3
"""Locks a built APK and puts it where the app looks for updates: the public bambi-files repository.

    python3 tools/release.py app/build/outputs/apk/release/app-release.apk ../bambi-files/app CODE NAME "NOTES" "NOTES IN ENGLISH" "NOTES IN ARABIC"

The key is in files.key, which is not in any repository; the site hands the same key to TVs whose access is on.
"""
import hashlib
import json
import pathlib
import secrets
import subprocess
import sys


def aes(data, key, start):  # in counter mode locking and unlocking are the same thing
    return subprocess.run(["openssl", "enc", "-aes-256-ctr", "-K", key, "-iv", start], input=data, stdout=subprocess.PIPE, check=True).stdout


def main(apk, folder, code, name, notes, notes_en="", notes_ar=""):
    key = (pathlib.Path(__file__).parent.parent / "files.key").read_text().strip()
    data = pathlib.Path(apk).read_bytes()
    start = secrets.token_hex(16)
    locked = bytes.fromhex(start) + aes(data, key, start)
    assert aes(locked[16:], key, start) == data
    out = pathlib.Path(folder)
    out.mkdir(parents=True, exist_ok=True)
    (out / "BAMBI.TV.bin").write_bytes(locked)
    (out / "version.json").write_text(json.dumps(
        {"versionCode": int(code), "versionName": name, "notes": notes, "notesEn": notes_en, "notesAr": notes_ar, "sha256": hashlib.sha256(data).hexdigest()}, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main(*sys.argv[1:])
