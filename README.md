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

## Ekran (samo vodoravno)
- **Gornja traka:** status veze, IP konzole, POVEŽI/STOP, GLAS, RADIO efekat, INFO interval (5/10/15/20/30 s/isklj.),
  GUME TRAJU (kalibracija procjene u krugovima), NOVE GUME (ručni reset nakon promjene guma).
- **Gume:** procijenjeno stanje u % (zelena >60, žuta 30–60, narandžasta 10–30, crvena <10), temperatura, potrošnja po krugu.
- **Centar:** shift lampice, brzina, stepen i preporuka, gas/kočnica, TCS/ASM/limiter, voda/ulje.
- **Trka:** pozicija, krug, najbolji/zadnji krug, razlika, krugova do kraja, max brzina, doba dana.
- **Radio traka:** zadnja poruka inženjera; crveno trepćuće **BOX BOX** kad treba u box.

## Glasovni inženjer
Glas zvuči kao radio veza iz boxa (može se isključiti). Svakih ~10 s javlja novu informaciju ili savjet, plus događaje:
- start, vrijeme kruga, novi najbolji krug, "Ritam ti je odličan, samo nastavi", "Odlično ti ide, samo vozi dalje"
- "Trenutno si na poziciji X" (kad GT7 šalje poziciju)
- "Još N krug/kruga/krugova do kraja", pola trke, posljednji krug
- gorivo i rezerva, štednja goriva
- **"Box, box!"** u dužim trkama (5+ krugova) kad gorivo ili neka guma neće izdržati još jedan krug, uz najavu krug ranije
- "Prednja lijeva/desna guma se ubrzano troši, pripazi u zavojima"
- "Staza je jako klizava, razmisli o zamjeni guma"
- blokiranje kotača, limiter, TCS, gas i kočnica istovremeno, vruće/hladne gume, temperatura motora

## Procjena istrošenosti guma
GT7 ne šalje istrošenost guma, pa je aplikacija **procjenjuje** iz pređenog puta, proklizavanja i temperature
svake gume. Podesi **GUME TRAJU** na broj krugova koliko set guma traje u toj trci (vidiš u igri), pa procjena prati
tvoju vožnju. Nakon pit stopa s dolijevanjem goriva gume se automatski resetuju ako su bile istrošene;
inače pritisni **NOVE GUME**.

## Ograničenja službene telemetrije GT7
Paket koji GT7 šalje sadrži samo podatke **o tvom autu**. U njemu ne postoje:
stvarna istrošenost guma (zato procjena), vrsta guma, trenutna pozicija u većini trka, razmak do auta
ispred ili do lidera, vremenska prognoza i incidenti drugih vozača (sudari, izlijetanja).
Te funkcije se ne mogu pouzdano izvesti iz ovih podataka.

## Struktura koda
- `Salsa20.java`, `GT7Packet.java` – dešifrovanje i parsiranje paketa (port 33740, heartbeat na 33739)
- `TelemetryClient.kt` – UDP veza i automatska pretraga konzole
- `RaceEngineer.kt` – procjena guma/goriva, box, glasovne upute
- `Speaker.kt`, `RadioFx.java` – govor i radio efekat
- `App.kt` – veza živi na nivou aplikacije
- `Ui.kt` – responzivni landscape ekran (Jetpack Compose)
