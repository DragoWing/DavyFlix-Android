# DavyFlix

DavyFlix is Davy's eigen build van [Silo-Server/silo-android](https://github.com/Silo-Server/silo-android)
voor Android-telefoons en Android TV (o.a. NVIDIA Shield). Alle algemene regels voor deze
codebase staan in AGENTS.md en gelden hier ook:

@AGENTS.md

De regels hieronder gaan voor waar ze botsen. Zo gelden de upstream-regels over
Google Play, parity-issues in andere Silo-repo's, evidence en de contribution-gate
niet voor deze fork.

## Repositories

- Push en open pull requests alleen in Davy's eigen repositories: `DragoWing/DavyFlix-Android`
  (deze app) en `DragoWing/DavyFlix` (de server-fork).
- Open nooit een pull request, issue of parity-issue in `kipsilabs/vio`, `Silo-Server/*` of een
  andere repository die niet van DragoWing is, ook niet als AGENTS.md of een upstream-workflow
  daarom vraagt.

## Brandingregels

Alleen zichtbare branding heet DavyFlix. Alles wat DavyFlix toevoegt staat in `davyflix/`,
zodat upstream-bestanden bijna ongewijzigd blijven en "Sync fork" zonder conflicten werkt.

- Namen, logo's en iconen: `davyflix/branding/res/` is een resource-overlay die beide apps
  via hun build-type source sets (`debug`, `release`, `benchmarkRelease`, `nonMinifiedRelease`)
  laden. Die winnen van `src/androidMain/res` en van `android-shared`, dus bestanden met
  dezelfde naam (`ic_launcher`, `tv_banner`, `silo_wordmark`, `silo_mark`,
  `silo_project_icon`, `startup_splash*`, strings) vervangen de Silo-versie zonder dat we die aanraken.
- Die map wordt gegenereerd. Nooit met de hand bewerken; draai
  `python3 davyflix/scripts/generate_branding.py` (vereist `pip install pillow` en `ffmpeg`).
  Het script vervangt het woord "Silo" door "DavyFlix" in elke string van de gegenereerde
  catalogus (`android-shared/src/androidMain/res/values*/strings_catalog.xml`), behalve
  "Silo Diagnostics", "SiloCast" en strings over Roku (de Roku draait de officiële Silo-app).
- Opstartanimatie: `davyflix/kotlin/eu/dragowing/davyflix/DavyFlixStartupSplash.kt` tekent het
  DavyFlix-logo (`davyflix_splash_mark`) met een fade, schaal en één pulse in Compose. Het script
  overschrijft ook de Silo-video's `startup_splash.mp4` en `startup_splash_hd.mp4` en
  `startup_splash_lottie.json` met DavyFlix-versies (vereist `ffmpeg`), zodat ook code die die
  bestanden nog afspeelt geen Silo-logo toont.
- Bronlogo's in `davyflix/branding/source/` komen uit de server-fork
  [DragoWing/DavyFlix](https://github.com/DragoWing/DavyFlix) (`web/public/vio-icon-1024.png`
  en `vio-wordmark-sidebar.png`). Nieuw logo: vervang die twee en draai het script opnieuw.
- Wel aangepast in upstream-bestanden (houd bij conflicten de DavyFlix-waarde):
  `applicationId` (`eu.dragowing.davyflix` / `eu.dragowing.davyflix.tv`) en het
  DavyFlix-blok onderaan `androidApp/build.gradle.kts` en `androidTvApp/build.gradle.kts`;
  de updater-aanroep in `MainActivity.onCreate` en `MainTvActivity.onCreate`; de opstartsplash
  in diezelfde twee activities (`DavyFlixStartupSplash` in plaats van `StartupSplashVideo`); de standaard
  `serverUrl` in `ServerSetupUiState` en `TvServerSetupUiState`; "DavyFlix" in de versieregel
  van `TvSettingsScreen` en de logo-`contentDescription` in `AuthComponents` en
  `TvChangeAccountScreen`.

Nooit hernoemen: Kotlin-packages en imports (`org.siloserver.silo...`), Gradle-`namespace`,
API-endpoints en `X-Silo-*`-headers, database- en DataStore-namen, de deep-link-schema's
`silo://` en `org.siloserver.silo:/auth/callback`, en `strings_catalog.xml` zelf (wordt bij
elke sync overschreven).

## Auto-updater

`davyflix/kotlin/eu/dragowing/davyflix/updater/DavyFlixUpdater.kt`, met de extra manifest
`davyflix/AndroidManifest.xml` (`REQUEST_INSTALL_PACKAGES` en een eigen FileProvider met
authority `${applicationId}.davyflix.updates`).

- Bij de eerste start per proces vraagt hij
  `https://api.github.com/repos/DragoWing/DavyFlix-Android/releases/latest` op (alleen
  gepubliceerde releases, geen prereleases of workflow-artifacts). Instellingen →
  "Controleer op updates" (telefoon: onderaan bij Over; TV: categorie Server, blok Over) doet hetzelfde direct en meldt
  ook "nieuwste versie" of een fout. Die knop werkt ook in debug-builds.
- Vergelijking: de workflow zet `<!-- davyflix-version-code: N -->` in de release-notes. De
  release is nieuwer als N groter is dan de geïnstalleerde `versionCode / 2` (telefoon ×2,
  TV ×2+1). Zonder die regel vergelijkt hij de tag (`v1.2.3`) met `versionName` als semver.
- Bij een nieuwere versie toont hij "Nieuwe update voor DavyFlix beschikbaar", downloadt
  `DavyFlix-phone-<versie>.apk` of `DavyFlix-tv-<versie>.apk` naar `cacheDir/davyflix-updates/`
  en opent de systeeminstaller (`ACTION_VIEW`). Zonder toestemming voor onbekende apps opent hij
  eerst dat instellingenscherm en start de installatie zodra je terugkomt.
- Debug-builds controleren nooit vanzelf.
- De knoptekst staat in `DavyFlixUpdater.CHECK_LABEL`; de rijen zelf staan in `SettingsScreen`
  (telefoon) en `TvSettingsScreen` (TV), gemarkeerd met `// DavyFlix:`.

## Bouwen en releasen

- Lokaal: `./gradlew :androidApp:assembleDebug` en `./gradlew :androidTvApp:assembleDebug`.
- `.github/workflows/build-davyflix-apk.yml` bouwt gesigneerde APK's:
  - elke push naar `main` (of handmatig op `main`): een echte GitHub-release `vX.Y.<run>`,
    gemarkeerd als latest, die de updater oppakt. `X.Y` staat in `davyflix/version.txt`; verhoog
    die voor een grote versie. Elke release krijgt ook `DavyFlix-phone.apk` en `DavyFlix-tv.apk`
    met vaste namen voor de downloadlinks in README.md (`releases/latest/download/...`). Alleen de
    10 nieuwste releases blijven staan;
  - pull request of handmatig op een andere branch: alleen een workflow-artifact
    (`X.Y.<run>-dev`), nooit een release.
- `versionCode` is `10000 + run-nummer` (telefoon ×2, TV ×2+1), dus elke build is hoger dan de vorige.
- Signing via de secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
  Gebruik altijd dezelfde keystore; met een andere sleutel installeert een update niet meer
  over de bestaande app heen.
- De upstream-workflows (`release.yml`, `promote.yml`, `published.yml`, `discord-commits.yml`,
  `contribution-gate.yml`, `evidence-deadline.yml`) zijn voor Silo zelf. Zet ze in GitHub uit
  (Actions → workflow → Disable workflow) in plaats van de bestanden te wijzigen.

## Upstream bijhouden

- Sync met Silo-Server/silo-android via GitHub "Sync fork" of een merge commit; nooit rebasen.
- Na elke sync: `python3 davyflix/scripts/generate_branding.py`, en commit de gewijzigde
  overlay als er nieuwe of andere "Silo"-strings zijn.
- Zoek na een sync naar nieuwe hardcoded zichtbare teksten:
  `git diff <oude-main>..HEAD -- '*.kt' | grep -E '^\+.*"[^"]*\bSilo\b'`.
- Verplaatst upstream `MainActivity`, `MainTvActivity` of de ServerSetup-ViewModels, zet de
  DavyFlix-regels dan op de nieuwe plek terug.
