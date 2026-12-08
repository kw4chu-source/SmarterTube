# Updating SmarterTube to a new official SmartTube release

The mod is a set of commits on the `kamil/mod` branch, on top of `upstream/master`
(https://github.com/yuliskov/SmartTube). An update means moving those commits onto the new upstream
(rebase) and building. The built-in updater is off in the `stkamilmod` flavor, so the app
never installs the official APK over the mod.

## One command
```powershell
powershell -ExecutionPolicy Bypass -File mod-tools\update.ps1 -Install -Box <box IP>
```
* `-CheckOnly`: only says whether a new version is out (exit code 10 = yes, 0 = no).
* Without `-Install`: build only. APK: `smarttubetv\build\outputs\apk\stkamilmod\debug\SmarterTube_kamilmod_<ver>_arm64-v8a.apk`.
* Before every rebase the previous mod gets a tag `mod-backup-<version>-<date>`. Going back:
  `git reset --hard <tag>`.
* On a conflict the script aborts the rebase (nothing changes) and lists the files. Then resolve by
  hand (`git rebase upstream/master`) or ask Claude.

## Rules that keep updates easy
* Mod code lives in its own files (`.../mod/` packages, `mod_*.xml`, the `stkamilmod` flavor);
  upstream files get only short hooks marked `// MOD`. Conflicts then show up only in those hooks.
* One commit per feature (`feat(mod): ...`), no mixing with upstream changes.
* Requirements: JDK 17 (`%USERPROFILE%\.jdks\jdk-17.0.21+9`; JDK 21 crashes D8), `keystore.properties`
  (own key, outside git), adb in PATH.

## History
* 2026-12-08: ported from 32.74 (`kamil/ui-mod`, kept as is) to 32.93; the old approximate
  Compressor & Wider replaced by the bit-exact port + HF reconstruction + pseudo-stereo.
