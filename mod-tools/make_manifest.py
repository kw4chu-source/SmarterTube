"""Generuje smartertube.json dla wbudowanego updatera SmartTube (format: AppVersionChecker
w SharedModules/appupdatechecker2). Uzycie (w GitHub Actions):

  python mod-tools/make_manifest.py <versionName> <versionCode> <tag> <repo> <changelog...>
"""
import json
import sys

name, code, tag, repo = sys.argv[1], int(sys.argv[2]), sys.argv[3], sys.argv[4]
changelog = sys.argv[5:]
base = f"https://github.com/{repo}/releases/download/{tag}/"

manifest = {
    "package": {
        # 32-bitowe systemy (wiekszosc boxow z Androidem TV) biora wersje armeabi-v7a
        "downloadUrlList": [base + "smartertube_armeabi-v7a.apk"],
        "downloadUrlList_arm64-v8a": [base + "smartertube_arm64-v8a.apk"],
        "downloadUrlList_x86": [base + "smartertube_x86.apk"],
    },
    name: {
        "versionCode": code,
        "changelog": changelog,
        "changelog_pl": changelog,
    },
}
json.dump(manifest, open("smartertube.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print(json.dumps(manifest, ensure_ascii=False, indent=2))
