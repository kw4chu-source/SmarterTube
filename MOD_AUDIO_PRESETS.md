# Presety audio: Compressor & Wider 1.1 (M. Pesch, 2003)

Dane do własnej implementacji przetwornika audio w SmarterTube. Wartości odczytane z `dsp_compwide.dll`;
kod wtyczki nie jest kopiowany, algorytm piszemy od zera według poniższego opisu.

## Presety

Wartości surowe to pozycje suwaków 0..100 w kolejności zapisu w pliku:
`stereo_width, treble, amp_max, amp_up, amp_dwn, threshold`.

| Preset | Stereo | Sopran | Maks. wzm. | Narastanie | Redukcja | Próg | Surowe |
|---|---|---|---|---|---|---|---|
| Simple normalize | normal | 0 | 8,0x (18,1 dB) | 5665 ms | 0,23 ms | off | 0,0,78,5,5,100 |
| Careful compression (Classic) | normal | 0 | 8,0x (18,1 dB) | 3320 ms | 1,03 ms | -4,0 dB | 0,0,78,29,82,26 |
| Forced compression (Pop) | 15 % | 1,0 | 8,0x (18,1 dB) | 123 ms | 0,46 ms | -1,0 dB | 30,10,78,82,55,79 |
| Bass friendly | 15 % | 1,0 | 8,0x (18,1 dB) | 964 ms | 1,03 ms | -1,0 dB | 30,10,78,47,82,79 |
| Maximum loud | 25 % | 2,4 | 10,0x (20,0 dB) | 78 ms | 0,71 ms | off | 50,24,100,92,72,100 |
| Standard | 10 % | 0 | 6,0x (15,6 dB) | 227 ms | 0,81 ms | -1,0 dB | 20,0,56,70,76,79 |

## Przeliczniki suwak -> parametr

- Maks. wzmocnienie: `maxGain = 1 + 0.09 * amp_max` (100 -> 10x = 20 dB).
- Narastanie, krok wzmocnienia na próbkę: `up = ((amp_up / 100)^4 * 0.0004 + 0.000004) * 44100 / sampleRate`.
  Wyświetlany czas to `1000 / (up * sampleRate)` ms, czyli czas wzrostu wzmocnienia o 1,0.
- Redukcja, krok na próbkę: `down = (0.001 * (100 - amp_dwn) + 0.004) * 44100 / sampleRate`.
- Próg: 100 = wyłączony; inaczej poziom `32767 - (100 - threshold) * 164` (w skali 16 bit).
- Stereo: wyświetlane `stereo_width / 2` %. Sopran: wyświetlane `treble / 10`.

## Działanie

Od wersji z `CwDsp.java` przetwarzanie jest **bit w bit** zgodne z oryginalną wtyczką
(zweryfikowane testem null względem `dsp_compwide.dll`, projekt `compwide`, plik `re/NOTES.md`).
Skrót: stereo `L -= w*R/200`, `R -= w*L/200` → filtr sopranów `y = x - t*y[n-2]/200 - t*y[n-1]/400`
→ obcięcie do ±32766 → `out = (int)(x * gain)` (obcięcie w stronę zera) i sterowanie wzmocnieniem
z podglądem próbek 15/16 bufora do przodu. Jeden bufor dekodera = jedno wywołanie `ModifySamples()`.

- Wybór presetu resetuje wzmocnienie do 1 (jak w oryginale), włącz/wyłącz go nie resetuje.
- `audio_fx_srate_scaling` (domyślnie tak): kroki × 44100/częstotliwość, jak oryginał po otwarciu okna ustawień.
- `audio_fx_fix_overflow` (domyślnie nie): naprawa trzasków oryginału przy nagłym głośnym wejściu po ciszy.
- Zrzut PCM do testu na urządzeniu: plik-wyzwalacz `cw_dump` w `Android/data/<app>/files/`.
