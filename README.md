# GT7 Inženjer – Android pomoćnik za Gran Turismo 7 (PS4/PS5)

Aplikacija čita službenu UDP telemetriju koju Gran Turismo 7 šalje na lokalnoj mreži,
prikazuje dashboard i glasovno (na bosanskom/hrvatskom) javlja važne informacije tokom trke.

## Instalacija na telefon (najlakše)
1. Na telefonu otvori stranicu ovog repozitorija → **Releases** → najnovija verzija.
2. Preuzmi **GT7-Inzinjer.apk**.
3. Otvori preuzeti fajl. Android će tražiti dozvolu "Instaliraj nepoznate aplikacije" za preglednik ili Fajlove – dozvoli.
4. Ako Play Protect upozori, izaberi "Ipak instaliraj" (aplikacija nije s Play Storea).

APK se automatski sastavlja (GitHub Actions) pri svakoj promjeni koda.

## Kako sastaviti APK ručno
1. Instaliraj **Android Studio** (Ladybug ili noviji).
2. File → Open → izaberi folder `GT7Inzinjer`.
3. Sačekaj Gradle sinhronizaciju (preuzima biblioteke, potreban internet).
4. Build → Build App Bundle(s) / APK(s) → **Build APK(s)**, ili pokreni direktno na telefonu (USB debugging).

## Korištenje
1. Telefon i PS4 na **istoj Wi-Fi/LAN mreži** (PSN prijava nije potrebna za telemetriju).
2. IP konzole: PS4 → Postavke → Mreža → Pregled statusa veze. Ili ostavi polje prazno za automatsku pretragu.
3. Pritisni **Poveži**, pa uđi u vožnju u GT7 (podaci stižu samo dok si na stazi).
4. Za glas na bosanskom/hrvatskom: Android Postavke → Pretvaranje teksta u govor → instaliraj hrvatski jezik (Google TTS).

## Šta prikazuje
Brzina, stepen prenosa i preporučeni stepen, obrtaji (sa shift-lampicom), gas/kočnica, krug x/y,
startna pozicija, doba dana na stazi, najbolji/zadnji krug i razlika, gorivo %, potrošnja po krugu,
preostali krugovi goriva, temperature sve 4 gume (boja: hladna/optimalna/pregrijana),
temperatura vode i ulja, turbo, TCS/ASM.

## Glasovne upute
- Start trke i startna pozicija
- Vrijeme svakog kruga + razlika u odnosu na najbolji krug, "novi najbolji krug"
- Gorivo: za koliko krugova ima goriva, upozorenje ako neće biti dovoljno do kraja
- "Još 3/2 kruga", "Posljednji krug!"
- Pregrijavanje / hladne gume (svaka guma posebno)
- Blokiranje prednjih kotača pri kočenju

## Ograničenja službene telemetrije GT7
Paket koji GT7 šalje sadrži samo podatke **o tvom autu**. U njemu ne postoje:
istrošenost guma, vrsta guma, trenutna pozicija tokom trke (samo startna), razmak do auta
ispred ili do lidera, vremenska prognoza i incidenti drugih vozača (sudari, izlijetanja).
Te funkcije se ne mogu pouzdano izvesti iz ovih podataka.

## Struktura koda
- `Salsa20.java`, `GT7Packet.java` – dešifrovanje i parsiranje paketa (port 33740, heartbeat na 33739)
- `TelemetryClient.kt` – UDP veza i automatska pretraga konzole
- `RaceEngineer.kt` – logika glasovnih uputa (Android TextToSpeech)
- `MainActivity.kt` – ekran (Jetpack Compose)
