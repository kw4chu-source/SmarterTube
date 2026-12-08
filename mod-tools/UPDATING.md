# Aktualizacja SmarterTube do nowej oficjalnej wersji SmartTube

Mod to zestaw commitów na gałęzi `kamil/mod`, położonych na `upstream/master`
(https://github.com/yuliskov/SmartTube). Aktualizacja = przeniesienie tych commitów na nowy upstream
(rebase) i build. Wbudowany updater jest w wariancie `stkamilmod` wyłączony, więc aplikacja nigdy
nie zainstaluje oficjalnego APK na moda.

## Automatycznie (główna droga): GitHub Actions + przycisk w aplikacji
Repo: https://github.com/kw4chu-source/SmarterTube (gałąź `main` = nasza `kamil/mod`).
* `.github/workflows/smartertube.yml` codziennie o 04:17 UTC sprawdza oficjalny SmartTube. Gdy jest
  nowa wersja: rebase naszych commitów, build release podpisany naszym kluczem (sekrety
  `KEYSTORE_B64`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), release `v<wersja>.m<build>`
  z APK i `smartertube.json`.
* Aplikacja (wbudowany updater, `common/src/stkamilmod/res/values/update_urls.xml`) czyta
  `releases/latest/download/smartertube.json`, pokazuje „Dostępna aktualizacja” przy starcie
  i w „O aplikacji”, instaluje jednym przyciskiem.
* Każdy push na `main` też buduje nową wersję. Ręcznie: zakładka Actions → SmarterTube build →
  Run workflow.
* Konflikt: workflow kończy się błędem (mail z GitHuba), nic nie jest publikowane, aplikacja zostaje
  na starej wersji. Wtedy rozwiązujemy go lokalnie i pushujemy.
* Bot przepisuje `main` przy rebase: przed lokalną pracą zawsze `git pull --rebase`.
* Numeracja: versionCode = oficjalny × 1000 + numer buildu. Lokalne buildy mają numer 0, więc są
  „starsze” od buildów z chmury – na boxie po buildzie z chmury instaluj tylko z chmury
  (albo `adb uninstall` przed instalacją lokalnego).

## Lokalnie, jedną komendą (zapas)
```powershell
powershell -ExecutionPolicy Bypass -File mod-tools\update.ps1 -Install -Box <IP boxa>
```
* `-CheckOnly`: tylko sprawdza, czy jest nowa wersja (kod wyjścia 10 = jest, 0 = nie ma).
* Bez `-Install`: sam build. APK: `smarttubetv\build\outputs\apk\stkamilmod\debug\SmarterTube_kamilmod_<wersja>_armeabi-v7a.apk` (box ma 32-bitowy system).
* Przed każdym rebase poprzedni mod dostaje tag `mod-backup-<wersja>-<data>`. Powrót:
  `git reset --hard <tag>`.
* Przy konflikcie skrypt wycofuje rebase (nic się nie zmienia) i wypisuje pliki. Wtedy rozwiąż ręcznie
  (`git rebase upstream/master`) albo poproś Claude.

## Zasady, dzięki którym aktualizacje są łatwe
* Kod moda siedzi we własnych plikach (pakiety `.../mod/`, `mod_*.xml`, wariant `stkamilmod`);
  w plikach upstreamu tylko krótkie wpięcia oznaczone `// MOD`. Konflikty mogą wtedy wyjść tylko tam.
* Jeden commit na funkcję (`feat(mod): ...`), bez mieszania ze zmianami upstreamu.
* Wymagania: JDK 17 (`%USERPROFILE%\.jdks\jdk-17.0.21+9`; na JDK 21 D8 się wysypuje),
  `keystore.properties` (własny klucz, poza gitem), adb w PATH.

## Historia
* 2026-12-08: przeniesienie z 32.74 (`kamil/ui-mod`, zostawiona bez zmian) na 32.93; stary,
  przybliżony Compressor & Wider zastąpiony wersją zgodną co do bitu + odtwarzanie wysokich tonów
  + pseudo-stereo.
