# SpinShot

Nagrywasz obiekt, obchodząc go z telefonem, a potem przewijasz klatki palcem.
Działa w pełni offline (brak uprawnienia INTERNET). Android 8.0+ (API 26).

## Suwak Płynnie – Ostro

| Poziom | Klatka | Co ile | JPEG | Maks. klatek |
|---|---|---|---|---|
| 1 (płynnie) | 540×720 | 1,5° / 100 ms | 75 | 250 |
| 2 | 720×960 | 2° / 150 ms | 80 | 200 |
| 3 (domyślny) | 960×1280 | 2,5° / 200 ms | 88 | 160 |
| 4 | 1080×1440 | 3° / 250 ms | 92 | 130 |
| 5 (ostro) | 1200×1600 | 4° / 300 ms | 95 | 100 |

Rozmiar to górny limit: jeśli aparat daje mniejszy obraz, nie jest powiększany.

## Eksport MP4

W przeglądarce nagrania: **Zapisz film w galerii** → `Movies/SpinShot/`. H.264, pętla
tam i z powrotem, 15–24 fps, bez dźwięku, dłuższy bok do 1280 px, co najmniej ok. 6 s.
Z długich serii wybieranych jest równomiernie 120 klatek. Limit czasu eksportu: 2 minuty.
Android 8–9 poprosi o dostęp do pamięci. Nie zamykaj aplikacji w trakcie eksportu.

## APK z GitHub Actions

1. Wrzuć zawartość tego folderu do repozytorium na GitHubie (razem z ukrytym `.github/`).
   ```
   git init && git add . && git update-index --chmod=+x gradlew
   git commit -m "SpinShot" && git branch -M main
   git remote add origin <adres repozytorium> && git push -u origin main
   ```
2. Zakładka **Actions** → ostatni przebieg → artefakt **spinshot-debug-apk**.
3. Rozpakuj i zainstaluj `app-debug.apk` (zezwól na instalację z nieznanych źródeł).

Każdy przebieg CI podpisuje APK nowym kluczem debug, więc przed instalacją nowszego
buildu może być trzeba odinstalować poprzedni (to usuwa nagrania).

## Budowanie lokalne

JDK 17 i Android SDK 36 (Android Studio wystarczy): `./gradlew testDebugUnitTest assembleDebug`

## Jak działa

- **Nagrywanie:** klatka co kilka stopni obrotu (game rotation vector); kończy się po
  90°, 180° lub 360°. Cofanie i drżenie ręki nie dodają klatek. Samo przesuwanie telefonu
  w bok, bez obracania, nie dodaje klatek. Bezpiecznik: limit klatek i 2 minuty.
- **Brak żyroskopu:** klatka co 100–300 ms (włącza się samo, gdy nie ma czujnika).
  Przesunięcie suwaka jakości ustawia pasujący odstęp; można go potem zmienić.
- **Siatka 3×3** jest tylko na podglądzie, nie trafia do zdjęć ani filmu.
- **Zapis:** `filesDir/captures/<id>/frame_NNNN.jpg` + `manifest.json`.
  Przerwane nagrania (`*.tmp`) są usuwane przy starcie.
- **Ustawienia** są zapamiętywane.
- **Przeglądanie:** przeciągnięcie przez całą szerokość = cała sekwencja, z bezwładnością.
  „Odwróć kierunek” zmienia stronę przewijania (np. dla panoramy robionej w miejscu).

```json
{ "version": 1, "id": "...", "createdAtMillis": 0, "mode": "rotation",
  "width": 960, "height": 1280, "sweepDegrees": 92.5,
  "frames": [ { "file": "frame_0000.jpg", "timeMs": 0, "yawDeg": 0.0 } ] }
```

Poziomy jakości są w `core/CaptureSettings.kt`.

## Do sprawdzenia na telefonie

Nagranie w obie strony, przewijanie zgodne z ruchem palca, przejście do tła w trakcie
nagrywania, odmowa uprawnienia do aparatu, usuwanie z galerii, eksport na każdym końcu
suwaka (kolory i proporcje filmu), widoczność filmu w galerii telefonu.
