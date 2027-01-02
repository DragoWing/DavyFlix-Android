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
  catalogus (`android-shared/src/androidMain/res/values*/strings_catalog.xml`) en "SiloCast" door
  "DavyFlix Cast", behalve "Silo Diagnostics" (de hosted dienst van het Silo-project), strings over Roku
  (de Roku draait de officiële Silo-app) en de boerderij-avatar "silo" (`profiles_farm_silo`, `KEEP_KEYS`
  in het script).
- Hardcoded zichtbare teksten in Kotlin die het script niet bereikt, gemarkeerd met `// DavyFlix`:
  `SettingsAcknowledgements.SOURCE_CODE_URL` (Over → Broncode wijst naar DragoWing/DavyFlix-Android),
  `SILO_TV_NAME` ("DavyFlix TV") en de foutmeldingen die de TV naar de telefoon stuurt
  (`TvSiloCastReceiver`, `RemotePlaybackIdentityManager`). De downloadmap `Movies/Silo/` blijft, anders
  vindt de app bestaande downloads niet meer.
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
  in diezelfde twee activities (`DavyFlixStartupSplash` in plaats van `StartupSplashVideo`); de vaste
  server (zie "Vaste server" hieronder); "DavyFlix" in de versieregel
  van `TvSettingsScreen` en de logo-`contentDescription` in `AuthComponents` en
  `TvChangeAccountScreen`.

Nooit hernoemen: Kotlin-packages en imports (`org.siloserver.silo...`), Gradle-`namespace`,
API-endpoints en `X-Silo-*`-headers, database- en DataStore-namen, de deep-link-schema's
`silo://` en `org.siloserver.silo:/auth/callback`, en `strings_catalog.xml` zelf (wordt bij
elke sync overschreven).

## Vaste server

De apps verbinden altijd met één server en tonen nergens een serveradres. Het adres staat niet in de
code: Gradle leest de omgevingsvariabele `DEFAULT_SERVER_URL` in `BuildConfig.DEFAULT_SERVER_URL`
(DavyFlix-blok in `androidApp/build.gradle.kts` en `androidTvApp/build.gradle.kts`), en de workflow
geeft daarvoor de repository-secret `DEFAULT_SERVER_URL` mee. Een release zonder die secret faalt;
een pull-request- of lokale build zonder adres houdt het gewone serverscherm van upstream.

- `davyflix/kotlin/eu/dragowing/davyflix/DavyFlixServer.kt`: `install` (vanuit `SiloApplication` en
  `SiloTvApplication`), `isFixed`, `matches`. Zet ook `ServerBranding.fixedHostLabel`, zodat elke plek
  die de host van een server toont "DavyFlix" toont.
- Serverscherm (`ServerSetupScreen`, `TvServerSetupScreen`): verbindt direct met het vaste adres en
  toont alleen `DavyFlixServerConnecting` (voortgang, of een fout met "Opnieuw proberen"); daarna het
  inlogscherm. Uitloggen, een verlopen sessie of een verwijderde server komen hier ook langs.
- `MainActivity`/`MainTvActivity`: staat er een andere server actief, dan eerst het serverscherm.
- Weg in vaste modus: "Andere server"-chip en terugknop op het inlogscherm (telefoon), "Server
  toevoegen" in Profielkeuze, Account wisselen en Accounts (telefoon en TV), het serveradres in
  Instellingen. Op het TV-inlogscherm heet "Server wijzigen" "Opnieuw verbinden" (zelfde knop, zodat
  de focuspaden blijven); hij verbindt opnieuw met dezelfde server.
- De TV-inlogcode verwijst nog naar `<server>/activate` (tekst en QR-code): dat adres is nodig om met
  een telefoon in te loggen.
- Nooit een echt serveradres in de repository zetten, ook niet in documentatie of voorbeelden.
- Alle plekken in upstream-bestanden zijn gemarkeerd met `// DavyFlix:`.

## Auto-updater

`davyflix/kotlin/eu/dragowing/davyflix/updater/DavyFlixUpdater.kt`, met de extra manifest
`davyflix/AndroidManifest.xml` (`REQUEST_INSTALL_PACKAGES` en een eigen FileProvider met
authority `${applicationId}.davyflix.updates`).

- Bij de eerste start per proces vraagt hij
  `https://api.github.com/repos/DragoWing/DavyFlix-Android/releases/latest` op (alleen
  gepubliceerde releases, geen prereleases of workflow-artifacts). Instellingen →
  "Controleer op updates" (telefoon en TV: Instellingen → Ondersteuning & Over, blok Over) doet hetzelfde direct en meldt
  ook "nieuwste versie" of een fout. Die knop werkt ook in debug-builds.
- Vergelijking: de workflow zet `<!-- davyflix-version-code: N -->` in de release-notes. De
  release is nieuwer als N groter is dan de geïnstalleerde `versionCode / 2` (telefoon ×2,
  TV ×2+1). Zonder die regel vergelijkt hij de tag (`v1.2.3`) met `versionName` als semver.
- Geforceerd, zonder keuzescherm: bij een nieuwere versie opent hij meteen het schermvullende,
  niet-wegklikbare `DavyFlixUpdateActivity` ("DavyFlix wordt bijgewerkt… 0–100%", Terug doet niets) en
  downloadt `DavyFlix-phone-<versie>.apk` of `DavyFlix-tv-<versie>.apk` naar `cacheDir/davyflix-updates/`
  (een al volledig gedownloade versie wordt hergebruikt). "Sluiten" verschijnt alleen als downloaden
  mislukt of de update niet over de app heen past; een geannuleerde installatie moet opnieuw.
- Toestemming: staat "Onbekende apps installeren" (`canRequestPackageInstalls`) uit, dan legt het scherm
  dat uit en opent één knop `ACTION_MANAGE_UNKNOWN_APP_SOURCES` voor DavyFlix; bij terugkeer start de
  installatie vanzelf.
- Installeren: Android 12+ via een `PackageInstaller`-sessie met `USER_ACTION_NOT_REQUIRED`
  (`UPDATE_PACKAGES_WITHOUT_USER_ACTION`); Android slaat de bevestiging over zodra DavyFlix zijn eigen
  installer of record is, anders toont `DavyFlixInstallStatusReceiver` het bevestigingsscherm van Android.
  Android 11 en ouder (o.a. NVIDIA Shield) via `ACTION_INSTALL_PACKAGE`, met de knop "Openen" aan het eind.
  Een gesideloade app kan de bevestiging van Android niet altijd overslaan.
- Herstart: `DavyFlixPackageReplacedReceiver` (`MY_PACKAGE_REPLACED`) en de status-receiver openen de app
  opnieuw, alleen na een update die de updater startte (`restart_after_update_at` in de prefs). Android 10+
  blokkeert activity-starts vanuit de achtergrond vaak; dan opent de melding "DavyFlix is bijgewerkt" de app.
  Code: `updater/DavyFlixUpdateActivity.kt` en `updater/DavyFlixUpdateReceivers.kt`, ingeschreven in
  `davyflix/AndroidManifest.xml`.
- Ook terwijl de app openblijft (Android TV houdt apps dagen in leven): bij elke terugkeer naar een
  DavyFlix-scherm (`onActivityResumed`, hooguit eens per 2 minuten naar GitHub) en elke 15 minuten zolang
  er een scherm zichtbaar is. Nooit tijdens het kijken: zolang een spelerscherm open is (ook gepauzeerd of
  beeld-in-beeld; `UpdateWaitsForPlayback()` in `PlayerScreen` en `TvPlayerScreen`, gemarkeerd met
  `// DavyFlix:`), een Live TV-speler (`LiveTvPlayerActivity`, `LiveTvTvPlayerActivity`) of de Live
  TV-minispeler (`LiveTvPreview.channel`) speelt, wacht een gevonden update. Hij start zodra de speler
  dicht is en het detail- of startscherm weer voorop staat.
- Debug-builds controleren nooit vanzelf.
- De knoptekst staat in `DavyFlixUpdater.CHECK_LABEL`; de rijen zelf staan in `SettingsSupportAboutHost`
  (`SettingsPages.kt`, telefoon) en `TvDiagnosticsSettingsPane` (TV), gemarkeerd met `// DavyFlix:`.

## Live TV / IPTV (DavyFlix-afwijking)

Live TV / IPTV is in DavyFlix wél toegestaan, ook waar AGENTS.md of upstream iets anders zegt.
DavyFlix wordt nooit upstream ge-PR'd. De server (DragoWing/DavyFlix) levert alles via
`/api/v2/iptv/*` (zie daar `docs/architecture/live-tv.md`); de app doet alleen de client-kant.

- Code staat in `davyflix/kotlin/eu/dragowing/davyflix/livetv/`:
  `IptvApi.kt` (endpoints en modellen, via de gedeelde Ktor-client met `authScope`),
  `LiveTvScreen.kt` (zenders en gids op één scherm: per zender een rij met de programma's
  op een tijdlijn; favorieten, categorieën, regio's, zoeken; telefoon),
  `LiveTvTvLayout.kt` (TV: groepen links, info en live preview bovenaan, gids eronder),
  `LiveTvPreview.kt` (de preview- en mini-speler van de TV-app, zie hieronder),
  `LiveTvActivity.kt` (TV: het scherm als eigen activity), `LiveTvPlayerActivity.kt`
  (ExoPlayer, HLS met TS als terugval, bediening als een IPTV-box: zie hieronder),
  `LiveTvPlayerPanels.kt` (zenderlijst links en tv-gids met live preview in de speler),
  `LiveTvSubtitles.kt` (CC-paneel, ondertitelingssporen, tekststijl) en `LiveCaptions.kt`
  (Live Captions: spraak naar tekst op het geluid van de stream, Android 13+),
  `IptvSettingsActivity.kt` (Xtream Codes of M3U + EPG bekijken, invoeren, testen, opslaan,
  verwijderen) en `LiveTv.kt` (labels en starters). De activities staan in
  `davyflix/AndroidManifest.xml`.
- In het menu heet het "Live" (zoals bij Silo), op telefoon en TV. De gidsgroep met eigen zenders heet "DavyFlix Live".
- `LiveTvFeed.kt` bepaalt wat de gedeelde Live-speler (preview, mini-speler, volledig scherm) afspeelt. Een IPTV-zender
  speelt de stream van de server; pauze en terugspoelen (30 s per stap, tot 30 minuten) schakelen naar de opname van de
  server (`timeshift_url`). Een zender uit de bibliotheek (`IptvChannel.isLibrary`) vraagt `/channels/{id}/on-air` en speelt
  die titel vanaf de juiste plek met een gewone afspeelsessie via `PlaybackRepository`, bewust niet via
  `PlaybackSessionManager`, want die hoort bij de filmspeler. Voortgang is `ProgressPersistenceV3.CLIENT`: kijken op zo'n
  zender verandert nooit de geschiedenis. 30 s voor het einde start hij de sessie van het volgende programma alvast.
  Is de titel eerder klaar dan zijn plek, dan start het volgende programma meteen (`upcoming=true`) in plaats van te wachten
  tot zijn plek begint; de kijker loopt dan iets voor op de zender, en meer dan één plek voor wacht hij weer (`stillOn`).
  Zelfde regels als `web/src/livetv/libraryChannel.ts` in de server-fork; wijzig ze samen.
- `LiveTvOnNow.kt`: "Nu op tv" (telefoon: rij boven de gids; TV: eigen groep met kaarten), ook als groep in de speler.
- Teksten zijn Nederlands en staan in die bestanden zelf, niet in `strings_catalog.xml`.
  Alleen het tablabel voor de telefoon is een resource: `davyflix_live_tv` in
  `davyflix/updater-res/values/davyflix_strings.xml`.
- Menu-uitzondering: de vaste tabvolgorde uit AGENTS.md geldt hier niet. Telefoon: tab
  "Live" tussen Agenda en Downloads (`Tab.LiveTv` in `BottomNavBar.kt`, `Route.LiveTv`,
  `visibleMobileTabs`, de tak in `MainScreen` en `MobileMediaTabsTest`). TV: tab "Live"
  rechts van Agenda in `TvTopMenuBar` (opent `LiveTvActivity`) en een rij in het profielmenu
  van `TvMainShell`.
- Instellingen → "IPTV / Live-instellingen" staat in Ondersteuning & Over, blok Over: `SettingsSupportAboutHost`
  in `SettingsPages.kt` (telefoon) en `TvDiagnosticsSettingsPane` (TV). Al deze plekken zijn gemarkeerd met `// DavyFlix:`; zet ze na een
  sync terug als upstream ze verplaatst.
- De TV-app krijgt `ktor-client-core` via het DavyFlix-blok in `androidTvApp/build.gradle.kts`.
- Wachtwoord en playlist-adres komen nooit terug van de server; een leeg veld bij opslaan
  houdt de opgeslagen waarde.
- Afstandsbediening in de speler (TiviMate-stijl, eigen DavyFlix-design): omhoog/omlaag zapt naar
  de vorige/volgende zender (Channel Up/Down naar het volgende/vorige nummer), links of Terug opent de
  halfdoorzichtige zender- en groepenlijst links (Favorieten, Recent bekeken, Alle zenders, de groepen
  van de provider; de lijst volgt de gefocuste groep), OK of Guide opent de tv-gids met de stream als
  live preview rechtsboven (dezelfde PlayerView, verkleind), rechts of Info toont de info-balk onderin.
  Terug in de lijst sluit hem; nog een keer Terug binnen 2,5 s verlaat de speler. Geopend vanuit de
  preview van het TV-scherm gaan Terug en OK juist terug naar de gids (zie hieronder) en opent Guide
  de gids in de speler. Rechts of Info opent op TV de info-balk met knoppen die de D-pad bereikt:
  Ondertiteling (CC), Zenderlijst, Tv-gids en Klein beeld. Menu/Captions of de rij in de lijst opent
  de ondertiteling ook. Telefoon: knoppen Zenderlijst, Gids en CC in de overlay.
- Snel zappen: de streamlinks van de zenders erboven en eronder worden vooraf opgehaald
  (`LiveTvSession.cachedStream`), en ExoPlayer start na 1 s buffer (`DefaultLoadControl`).
- Recent bekeken: na 8 s afspelen `PUT /api/v2/iptv/recent/{id}`; de lijst komt van
  `GET /api/v2/iptv/recent` (per profiel, gedeeld met de website). Een oudere server zonder die
  endpoints geeft gewoon een lege lijst. Wissen: `DELETE /api/v2/iptv/recent` (telefoon: chip
  "Wissen" naast Recent bekeken; TV: rij "Recent bekeken wissen" onder de groep).
- Favorieten staan op de server per profiel (`/api/v2/iptv/favorites`, `is_favorite` in de
  zenderlijst), dezelfde lijst als de website. Telefoon: hartje links van elke zender. TV: geen
  hartjesknop (die zat steeds in de weg), lang OK op de zender zet hem aan of uit, met een melding;
  een klein hartje achter de naam toont een favoriet.
- TV-scherm (`LiveTvTvLayout`): links de groepen (Zoeken, Favorieten, Recent bekeken, Alle zenders,
  de groepen van de provider, instellingen); de gids volgt de gefocuste groep. Bovenaan de info van
  het gefocuste programma en rechts de live preview. OK op een zender speelt hem in de preview, nog
  een keer OK opent de volledige speler. Het scherm start de laatst bekeken zender in de preview.
- Klein ↔ groot zonder herladen: de volledige speler gebruikt dezelfde ExoPlayer als de preview
  (`LiveTvPreview.takeOver`/`release`). Vanuit de preview opent `LiveTv.playFromPreview` de
  doorzichtige `LiveTvTvPlayerActivity` (zelfde code als `LiveTvPlayerActivity`, ander thema) met de
  plek van de preview (`previewBounds`); het beeld zoomt van daar naar volledig scherm, zonder
  opnieuw te tunen. Terug of OK zoomt terug in de preview, die gewoon doorspeelt. Live Captions
  luisteren mee via `LiveTvPreview.audioTap`.
- Preview en mini-speler (`LiveTvPreview`): één ExoPlayer voor het hele proces. Verlaat je Live TV,
  dan speelt de zender door als mini-speler rechtsonder in de TV-app (`LiveTvMiniPlayer`, niet
  focusbaar). Play/Pause of Stop sluit hem, Channel Up/Down zapt, Guide/TV opent Live TV
  (`liveTvMiniKeys` op de root). Hij stopt als de volledige Live TV-speler start (die neemt het over
  en geeft de zender bij Terug weer terug aan de preview, pas nadat hij zijn stream heeft losgelaten),
  als de videospeler van de app start, of als de app naar de achtergrond gaat. Bedrading, gemarkeerd
  met `// DavyFlix:`: `MainTvActivity` (mini-speler en toetsen) en `TvPlayerScreen` (stoppen).
- Ondertiteling: de stijl is de gedeelde profielinstelling `playback.subtitle_appearance`
  (via `PlayerSettingsStore` en `SubtitleManager`), of de systeemstijl (CaptioningManager)
  als "Systeeminstellingen gebruiken" aan staat. TS-streams tonen CEA-608 ook zonder
  caption-descriptor (`setTsSubtitleFormats`). Teletekst-ondertiteling kan Media3 niet lezen.

## Admin / Serverbeheer (DavyFlix-afwijking)

Een ingebouwd Admin-scherm is in DavyFlix wél toegestaan, ook waar AGENTS.md ("Current Product
Exposure": geen STATS, users, sessions of andere admin-schermen) of upstream iets anders zegt.
Het gebruikt alleen de bestaande admin-API van de server (DragoWing/DavyFlix,
`contracts/api/v2/openapi.json`); de server controleert de admin-rol bij elk verzoek.

- Code staat in `davyflix/kotlin/eu/dragowing/davyflix/admin/`: `AdminApi.kt` (endpoints en
  modellen, via de gedeelde Ktor-client met `authScope`), `DavyFlixAdmin.kt` (label, starter en
  `rememberIsServerAdmin`), `AdminActivity.kt` (één activity met tabbladen, telefoon en TV),
  `AdminComponents.kt` (D-pad-vriendelijke bouwstenen met witte focusrand) en per tabblad een
  bestand: `AdminStatusTab.kt`, `AdminUsersTab.kt`, `AdminLibrariesTab.kt`, `AdminSettingsTabs.kt`
  (Addons, Kwaliteit, Algemeen) en `AdminTasksTab.kt`. De activity staat in `davyflix/AndroidManifest.xml`.
- Endpoints: `/admin/server/status`, `/admin/system/build`, `/admin/server/restart`;
  `/admin/users` (+ `/{id}`, `/{id}/password-reset`); `/libraries` (+ `/{id}`,
  `/{id}/refresh-metadata`) en `/scan`; `/admin/settings/effective`, `PUT /admin/settings` en
  `/admin/settings/check/virtual_library`; `/admin/tasks` (+ `/{key}/run`, `/{key}/cancel`).
- Addons: de server heeft één Stremio-manifest (`virtual_library.manifest_url`), geen lijst. Kies je
  in Kwaliteit een preset, dan wist de app `virtual_library.quality_profiles` of
  `virtual_library.custom_formats`, zodat de server zijn eigen presetdefinitie gebruikt. Regels en
  gewichten per stuk bewerk je op de website.
- Zichtbaarheid: de menuknop "Admin / Serverbeheer" verschijnt alleen als `/auth/me` `role = admin`
  geeft en het actieve profiel het hoofdprofiel is (geen huishoud- of kinderprofiel). Telefoon:
  bovenaan in `ProfileMenu` (onder de kop). TV: in `TvProfileDropdown` van `TvMainShell`, direct
  boven Geschiedenis. Beide plekken zijn gemarkeerd met `// DavyFlix:`; zet ze na een sync terug
  als upstream ze verplaatst.
- Teksten zijn Nederlands en staan in die bestanden zelf, niet in `strings_catalog.xml`.
- Verandert de admin-API op de server, werk dan `AdminApi.kt` bij.

## AI-ondertiteling (Nederlands)

De server (DragoWing/DavyFlix) maakt ondertitels met Whisper (spraak naar tekst) en een LLM zoals
Google Gemini (vertaling) via `POST /api/v2/subtitles/ai/translate` en `/subtitles/ai/jobs/{id}`.
De upstream-speler biedt dat als formulier; DavyFlix voegt er één knop
"AI Nederlands maken (synchroon)" aan toe (zelfde tekst als de website, `AI_DUTCH_SYNC_LABEL`).
De knop maakt altijd een nieuwe, synchrone Nederlandse ondertitel, ook als er al een Nederlands spoor
is (bijvoorbeeld een OpenSubtitles-bestand dat niet synchroon loopt): `plan(replaceExisting = true)`
slaat stap 1 hieronder over. Kan de server vertalen, dan stuurt de knop precies wat de server-fork
voor de Android-apps documenteert: `{"kind":"translate","source_index":-1,"target_language":"nl",
"session_id":…}` (`DutchAiSubtitles.serverPickPlan`); de server kiest dan zelf de bron, embedded eerst.
Weigert de server dat (een server zonder die functie, of geen tekstspoor), dan stuurt de app één keer
zijn eigen plan (`plan()` hieronder). Het AI-vangnet stuurt meteen het eigen plan, zoals de website.

- Keuze van het verzoek en de voortgangskaart: `davyflix/kotlin/eu/dragowing/davyflix/aisubs/DutchAiSubtitles.kt`.
  Dezelfde route als de website (`web/src/player/components/davyflixAiSubtitles.ts` in de
  server-fork), snelste eerst:
  1. bestaat er al een Nederlands spoor (ook een eerder door de server gemaakte), dan zet de knop
     dat aan ("Nederlandse ondertiteling aanzetten");
  2. anders vertaalt de tekstprovider (Gemini) een bestaande tekstondertitel (`translate`),
     embedded of extern (Stremio/AIOStreams): Engels eerst, volledige sporen vóór forced, embedded
     vóór extern of gedownload (embedded zit in de video en loopt dus synchroon), nooit een spoor dat al
     Nederlands is;
  3. alleen zonder bruikbare ondertitel transcribeert Whisper de audio (Engelse audio eerst, dan
     de standaard) en vertaalt het transcript (`transcribe_translate`).
  Kan de server geen van drieën, dan verschijnt de knop niet. Taalcodes worden genormaliseerd
  zoals op de website, zodat de server dezelfde job (zelfde bron, doeltaal en model) hergebruikt
  en een al gemaakte ondertitel meteen teruggeeft. Wijzigt de website deze route, pas dan ook
  `plan()` aan.
- Bronnen precies zoals de website: `DutchAiSubtitles.isTextSource` gebruikt de codeclijsten van de
  website (ook `pgssub`, `vobsub` en `dvb_teletext` tellen als beeld). De audio-`source_index` is de
  positie in de audiolijst van het bestand (`FileVersion.audioTracks`), niet de Media3-index van de
  TV-speler, want die telt bij een transcode maar één spoor.
- Voortgang: `SubtitlesRepository.pollJob` vraagt de job elke seconde op, de eerste keer direct. De job
  draait op de server; de app wacht niet op één lang verzoek, dus HTTP-timeouts spelen niet. Eén
  onleesbaar statusantwoord breekt de job niet meer af, pas vijf op rij (`// DavyFlix:` in
  `SubtitlesRepository`); een gewisseld account of profiel stopt hem direct.
- Versturen, pollen en de klare ondertitel aanzetten doen de upstream view models
  (`PlayerViewModel.startAiJob`, `TvPlayerViewModel.submitAiTranslate`), zodat de Nederlandse
  ondertitel vanzelf aangaat zodra de server klaar is. Upstream pauzeert de video tot de eerste regels er zijn; onze
  knop en het AI-vangnet geven `davyflixPlaysOn = true` mee, zodat de video doorspeelt (`LiveSubtitleCoordinator.begin`).
- Telefoon: knop bovenaan het ondertitelmenu in `TracksSheet` (boven Uit en de sporen), logica en
  kaart in `PlayerOverlay`.
- TV: het ondertitelmenu van upstream (`HudSubtitlesMenu` in `TvPlayerHud`, sinds de sync van 17 december 2026)
  krijgt de rij als eerste in "Meer zoeken" (de startrij als er nog geen sporen zijn) en bovenaan de
  sporenpagina; OK start hem. De knop Ondertiteling in de bedieningsbalk opent dat menu al bij upstream. De rij toont het percentage. De TV-only code staat in
  `davyflix/kotlin-tv/eu/dragowing/davyflix/aisubs/TvDutchAiSubtitles.kt` (eigen `srcDir` in het
  DavyFlix-blok van `androidTvApp/build.gradle.kts`, omdat hij TV-spelerklassen gebruikt) en wordt
  aangeroepen vanuit `TvPlayerScreen`.
- Alle plekken in upstream-bestanden zijn gemarkeerd met `// DavyFlix:`; zet ze na een sync terug
  als upstream ze verplaatst. Teksten zijn Nederlands en staan in `DutchAiSubtitles.kt`.
- Live regels tijdens de job: de server vertaalt vanaf de kijkpositie in kleine stappen en bewaart de regels van
  een job met `session_id`. `AiLiveCueOverlay` (`davyflix/kotlin/eu/dragowing/davyflix/aisubs/AiLiveCues.kt`) leest
  ze elke seconde met `GET /api/v2/subtitles/ai/jobs/{id}?cues_since=N` en tekent ze onderin het beeld, op de positie
  van de speler (`ActivePlayerHolder`), tot de job klaar is en de upstream view model het complete spoor aanzet. Een
  server zonder die functie geeft geen regels; dan verschijnt er niets extra. Job-id: telefoon
  `subtitleTools.activeJob`, TV `AiJobPhase.Running.jobId` (`// DavyFlix:` in `TvPlayerViewModel`). Aangeroepen uit
  `PlayerOverlay` (telefoon) en `TvPlayerScreen` (TV). Upstream toont zulke regels sinds december 2026 zelf via het
  realtime-kanaal (`LiveSubtitleCoordinator`); heeft die een spoor, of koos de kijker een andere ondertitel
  (`davyflixDismissed`), dan blijft onze overlay weg.

## Nederlandse ondertitels automatisch

Is de voorkeurstaal voor ondertitels van het profiel Nederlands, dan regelt de speler bij het starten
van een film of aflevering zelf Nederlandse ondertitels, zonder knoppen:

1. zit er al een Nederlands spoor in (embedded, extern of eerder gedownload) en staat er nog geen
   Nederlands spoor aan, dan zet hij dat aan (volledige sporen vóór forced);
2. anders zoekt hij op de achtergrond via de server ("Ondertitels zoeken", `POST /subtitles/search`
   met taal `nl`), kiest het beste Nederlandse resultaat (hoogste matchscore op releasenaam/hash,
   dan niet-SDH, dan meeste downloads) en downloadt dat via de bestaande downloadroute van de
   speler, die het spoor laadt en aanzet.

Het begint al vóór het afspelen: opent iemand de pagina van een film of aflevering (TV: bij een serie
de volgende aflevering), dan zoekt `DutchSubtitlePrefetchEffect` op de achtergrond en laat de server het
beste resultaat al downloaden (`DutchAutoSubtitles.prefetch`, eerst `GET /subtitles/{id}` voor een eerder
gedownload Nederlands spoor; één keer per bestand per app-proces; bestand = laatst gespeelde versie, anders
de eerste). De speler vindt het dan als bestaand spoor; is de download nog bezig, dan wacht de speler erop,
laadt de sporenlijst opnieuw en zet hem aan. Aangeroepen uit `ItemDetailScreen` (telefoon) en
`TvItemDetailScreen` (TV), gemarkeerd met `// DavyFlix:`. Zonder zo'n paginabezoek start het zoeken direct bij het openen van de speler, parallel aan het opstarten, en de controle op
een bestaand spoor gebeurt zodra de sessie en de sporenlijst er zijn (hooguit 1 seconde wachten op
de lijst). Het aanzetten wacht tot de speler zijn eerste beeld toont (`playerReady`, TV:
`!awaitingFirstFrame`), omdat de TV-speler een keuze van vóór het koppelen van de speler kon laten vallen;
staat het spoor na 5 seconden nog niet aan en is er niets anders gekozen, dan vraagt hij het één keer
opnieuw (`SELECT_CONFIRM_MS`). Daarnaast bewaakt een tweede effect twee minuten lang (`ENSURE_ON_MS`) dat er echt een
spoor aan komt: staat er nog niets aan terwijl er een volledig spoor in de taal is (ook een dat later binnenkomt, of bij
de volgende aflevering in dezelfde speler), dan vraagt hij het opnieuw aan, hooguit vier keer
(`ENSURE_ON_ATTEMPTS`). Zodra er een spoor aan staat stopt hij. Dit gebeurt één keer per bestand per spelerscherm; zet iemand daarna de ondertitels uit,
dan blijven ze uit. Een gedownloade ondertitel blijft op de server staan, dus de volgende keer is
het stap 1 en staat hij meteen aan. Zonder providers of zonder resultaat gebeurt er
niets, behalve het AI-vangnet hieronder.

Stap 3, het AI-vangnet (zelfde keten als de website, `startAutoDutchAiSubtitles` in de server-fork):
vindt de achtergrondzoektocht geen Nederlandse ondertitel (of mislukt hij), dan start de speler zelf een
AI-job met `DutchAiSubtitles.plan` (vertaling van een tekstspoor, embedded eerst; anders Whisper +
vertaling), via dezelfde route als de knop. Een kaartje "Nederlandse ondertitel wordt klaargezet…" met
voortgang staat bovenin tot de upstream view model het klare spoor aanzet. Alleen een volledig
Nederlands spoor telt als "er is al Nederlands" (forced niet); bij meerdere wint embedded, daarna het
spoor waarvan de naam het best bij de afspelende release past (releasegroep 4, bron zoals WEB-DL/BluRay 2,
resolutie 1; `DutchAutoSubtitles.releaseMatchScore`, zoals `refinePreferredMatch` op de website). Staat er al
een Nederlands spoor aan, dan wisselt hij alleen naar embedded of naar een beter passend spoor van dezelfde
bron. De releasenaam is `file_name` van de afspelende versie, anders `edition_raw`; bij een AIOStreams-versie (`virtual://`) altijd `edition_raw` (`DutchAutoSubtitles.playingRelease`). Het matchen van
zoekresultaten op releasenaam en hash doet de server (matchscore). Telefoon:
`onAiPlan` in `PlayerOverlay`; TV: `TvDutchAutoSubtitles(viewModel, state, aiTranslate) { … }` in
`TvPlayerScreen`, met `preparing` op `TvDutchAiSubtitleOverlay`.

Stap 1 en 2 gelden voor elke voorkeurstaal, niet alleen Nederlands (Engels profiel: Engels spoor aan of
Engelse ondertitel downloaden); prefetch op de pagina en het AI-vangnet zijn alleen voor Nederlands. Alleen
een volledig spoor met een echte taalcode in de voorkeurstaal telt (`DutchAutoSubtitles.targetLanguage`,
`DutchAiSubtitles.normalize`): een naamloos of onbekend spoor ("Subtitle 2", `und`) houdt het zoeken niet
tegen. Op TV tellen ook de sporen die alleen de speler in de stream vindt en waar geen serverrij bij hoort
(`TvInBandSubtitles.playerOnly`, bijv. een AIOStreams-stream zonder door de server gelijste ingebouwde sporen): staat zo'n
spoor in de taal erin of aan, dan zoekt, downloadt en vertaalt hij niets (`playerOnlyLanguages`, `playerOnlySelected`).
Alleen zo'n spoor in de voorkeurstaal telt als "staat al aan": Media3 zet bij het laden zelf het spoor aan dat het
bestand als standaard markeert, vaak een naamloos "Subtitle 2", en dat hield de hele keten tegen tot je de aflevering
opnieuw startte.

Naamloze sporen ("Subtitle 1/2", `und`, geen taalcode) zet de speler nooit zelf aan; de ondertitels blijven dan even
uit tot er een spoor in de voorkeurstaal is (`DutchAutoSubtitles.hasLanguage`). TV: `TvAutoSubtitleGuard`
(`davyflix/kotlin-tv/.../aisubs/`) maakt van zo'n automatische keuze Uit (`applyAutomaticSubtitleSelection`) en neemt
een spoor dat Media3 zelf aanzette niet over als het naamloos is of een volledig spoor in een andere taal dan die van
het profiel (`reconcileExternallySelectedSubtitle`); dan zet hij de vastgelegde keuze terug. Telefoon:
`resolveMobileAutoSubtitleSelection` geeft dan Uit. In `DutchAutoSubtitlesEffect` telt een naamloos spoor dat aan
staat als "niets aan" (`selectedKnown`), en komt het spoor in de taal binnen terwijl er gezocht of gedownload wordt,
dan zet hij het meteen aan (`selectArrived`), zonder herstart. Een keuze van de kijker blijft altijd mogelijk.
Plekken in upstream-bestanden zijn gemarkeerd met `// DavyFlix:`.

De automatische download gaat via `downloadSubtitle(result, automatic = true)` (telefoon en TV): sinds upstream #1194
weigert `downloadSubtitle` stil elk resultaat dat niet uit de eigen zoeklijst van de speler komt, en het resultaat van
de automatische ondertitels komt uit de zoektocht van de pagina. Daardoor kwam de ondertitel tijdens het kijken nooit
binnen, alleen na opnieuw starten. Op TV wacht een download daarna op de realtime `subtitle_ready`-rij; komt die niet
binnen 6 s (de server stuurt hem alleen naar een sessie met open realtimeverbinding), dan laadt `davyflixAwaitReadyRow`
de sporenlijst van de sessie opnieuw (`subtitle_inventory_changed`).
Meldt de TV-speler binnen 5 seconden na het aanzetten dat het spoor niet laadt (`subtitleFailureId`,
`failureNonce`), dan telt het niet en zoekt hij alsnog. Modus "Uit" (`subtitleMode`) slaat alles over.

Code: `davyflix/kotlin/eu/dragowing/davyflix/aisubs/DutchAutoSubtitles.kt`
(`DutchAutoSubtitlesEffect`), aangeroepen uit `PlayerOverlay` (telefoon) en via `TvDutchAutoSubtitles`
in `TvDutchAiSubtitles.kt` uit `TvPlayerScreen` (TV), gemarkeerd met `// DavyFlix:`.

## Watch Companion (overgenomen van Silo)

"Catch me up" op de pagina van een serie, aflevering of film (menu Meer en het menu van een afleveringskaart) en de knop
"Catch Up" in de speler met "Previously on", "So far" en "Just said", op telefoon en TV. De server doet het werk; zie "Watch
Companion" in CLAUDE.md van de server-fork. Staat het daar uit (Understory), dan verschijnt er in de apps niets.

- De code is Silo's eigen pull request (Silo-Server/silo-android #1589), overgenomen vóór Silo hem uitbracht: `companion/` en
  `WatchCompanionV2Api.kt` in `shared`, `common/companion/` in `android-shared`, `CatchMeUpSheet.kt` en `CatchUpSheet.kt`
  (telefoon), `TvCatchMeUpPanel.kt` en `TvCompanionReader.kt` (TV). Komt hij met een sync binnen, dan wint upstream,
  behalve het punt hieronder.
- Eigen toevoeging: `davyflix/kotlin/eu/dragowing/davyflix/companion/CatchMeUpFooter.kt` zegt onder Catch me up dat de
  samenvatting van de afleveringsbeschrijvingen komt als er nergens ondertitels waren (zelfde tekst als
  `web/src/davyflix/companion.ts`). Gemarkeerd met `// DavyFlix:`.
- "Ask" (een vraag stellen) is er alleen op de website; Silo's apps hebben het ook niet.

## Tip voor jou (DavyFlix-afwijking)

Een profiel tipt een film of serie aan een ander profiel. De server regelt wie wie mag tippen, de melding en de rij "Getipt door
Davy" op Home; zie "Tip voor jou" in CLAUDE.md van de server-fork. Een oudere server kent `/api/v2/davyflix/tips` niet: dan meldt
het venster dat de profielen niet geladen konden worden en blijft de titelpagina zoals hij was.

- Gedeeld: `davyflix/kotlin/eu/dragowing/davyflix/tips/` (`TipsApi.kt`, `Tips.kt` met de teksten, dezelfde als op de website).
- Telefoon (`davyflix/kotlin-phone/.../tips/PhoneTips.kt`): "Tip sturen" in het kaartmenu en het menu Meer, met een berichtje;
  op de titelpagina staat van wie de tip kwam, met een kruisje om hem weg te halen.
- TV (`davyflix/kotlin-tv/.../tips/TvTips.kt`): "Tip sturen" in het menu Meer van de titelpagina, zonder berichtje (typen met een
  afstandsbediening is niet prettig). Een ontvangen tip staat over de afbeelding rechtsboven, zodat de vaste hoogte van de
  titelpagina klopt (`davyFlixNote` in `TvDetailHero.kt`).
- Bedrading, gemarkeerd met `// DavyFlix`: `MainActivity.kt`, `MainTvActivity.kt`, `MediaCardActions.kt`,
  `DetailSharedComponents.kt`, `MovieDetailContent.kt`, `SeriesDetailContent.kt`, `TvItemDetailScreen.kt`, `TvDetailHero.kt`,
  en voor de melding `InboxFormatters.kt`, `TvInboxFormatters.kt` en `PushNotificationPresenter.kt`.

## Ondertitelsynchronisatie onzichtbaar

De server synchroniseert gedownloade ondertitels vanzelf met het geluid (ook bij AIOStreams). De volle kaart
rechtsboven leidt dan alleen af: `QuietSubtitleSync.visible`
(`davyflix/kotlin/eu/dragowing/davyflix/aisubs/QuietSubtitleSync.kt`) laat alleen een waarschuwing (sync
mislukt) door; een lopende sync toont alleen een klein, half-doorzichtig label met het percentage
(`QuietSubtitleSyncChip`, `QuietProgressChip`). De AI-voortgangskaart (`DutchAiSubtitleProgressCard`) gebruikt
hetzelfde label ("Nederlandse ondertitel 42%"); alleen een fout toont de volle kaart. De rij Timing in het
spelermenu toont nog alles. Plekken, gemarkeerd met `// DavyFlix:`:
`SubtitleSyncCard` in `PlayerOverlay` (telefoon) en `TvSubtitleSyncCard` in `TvPlayerScreen` (TV).

## Audiotaal bij AIOStreams-streams

De server (DragoWing/DavyFlix) kiest bij een automatische start en als standaardversie op de detailpagina een
stream in de voorkeurs-audiotaal van het profiel (`playback.audio_language`, bijv. Duits: German, Deutsch,
GER/DEU, DL, Multi met Duits) en vraagt het passende audiospoor. De app doet de rest in
`davyflix/kotlin/eu/dragowing/davyflix/audio/PreferredAudioLanguage.kt`:

- `PreferredAudioTrackEffect`: speelt een multi-audio stream 1,5 s na het eerste beeld nog een spoor in een
  andere taal terwijl er een in de voorkeurstaal is (ook herkend aan de titel, bijv. `und` met "Deutsch"), dan
  zet hij dat spoor één keer per bestand per spelerscherm aan. Een latere keuze van de kijker blijft staan.
  Op TV kijkt hij ook naar de taal die Media3 echt speelt (`playingLanguage`): start een direct afgespeeld bestand
  op zijn standaardspoor in een andere taal (bijv. een Turkse dub) terwijl het plan van de server Engels noemt, dan
  schakelt hij meteen zodra de sporen bekend zijn, zonder de 1,5 s te wachten.
- `subtitleTarget`: speelt er geen dub (het spelende spoor heeft een bekende andere taal) en heeft het profiel
  geen eigen ondertiteltaal, dan krijgt `DutchAutoSubtitlesEffect` de audiotaal als ondertiteltaal: bestaand
  spoor aan, anders zoeken en downloaden, en voor Nederlands het AI-vangnet. Zelfde regel als de webspeler
  (`davyflixAudioFallbackSubtitle.ts`).
- Versiekeuze: de server markeert versies in de voorkeurstaal met `davyflix_audio_language_match`
  (`FileVersion.davyflixAudioLanguageMatch`). Auto kiest eerst daaruit, ook als een andere versie een hogere resolutie
  heeft (`preferAudioLanguageMatches` in `PlaybackVersionSelector.kt`, gebruikt door `selectPlaybackVersion` en
  `autoFile` in `DetailVersionSelector.kt`); binnen die selectie volgt Auto de servervolgorde (upstream #1133). De server laat `last_file_id` weg als die versie niet in de voorkeurstaal is
  en een andere wel; de app doet hetzelfde met een `lastFileId` uit andere bronnen (startscherm, Doorgaan met kijken)
  via `keepsPreferredAudioLanguage`. Een vastgezette keuze (pin) wint nog steeds. Zonder versie in de voorkeurstaal kiest
  de server het spoor in de originele taal, niet het standaardspoor (vaak een dub).
- Plekken (gemarkeerd met `// DavyFlix:`): `PlayerOverlay` (telefoon, `onSelectAudio`) en `TvDutchAutoSubtitles`
  in `TvDutchAiSubtitles.kt` (TV, `selectAudioOption`).

## Herstel tijdens het afspelen

- Vraagt de speler de server om een andere vorm (herstel, andere kwaliteit) terwijl er een ondertitel uit de stream zelf aan staat
  (`TvInBandSubtitles`), dan stuurt hij geen ondertitel mee. De server leest dat als "ongewijzigd" en houdt zijn eigen ondertitel. Upstream
  keurde dat antwoord af, en dan stopte de film met "Afspelen mislukt". Nu telt alleen bij een spoorwissel (`track_change`) een niet
  gevraagde ondertitel als fout (`PlaybackSessionManager`, `subtitleMismatch`).
- Direct play stopt niet meer omdat het geplande audiospoor na 5 s niet te herkennen is, zolang er geluid in de goede (of een onbekende)
  taal speelt en de kijker niet zelf koos (`davyflixKeepsUnmatchedAudio` in `AudioReconcile.kt`, gebruikt door telefoon en TV).
- De server logt bij "playback replan decided" de reden van de speler (`failure_classification`).
- Na een pauze of de screensaver opent de eerste fout van de speler dezelfde stream opnieuw (`DavyFlixPauseRecovery` in
  `davyflix/kotlin-shared/.../player/`, telefoon en TV). Tijdens een pauze verbreekt de server de stille verbinding, verloopt de
  downloadlink of pakt Android de decoder of het HDMI-geluid af; upstream vroeg dan de server om een andere vorm, die de goede stream
  als mislukt telt, tot er na een paar pauzes "Afspelen mislukt" stond. Een fout achter de screensaver wacht tot de app weer voorop
  staat. Een tweede fout na dezelfde pauze en een HTTP-fout gaan de gewone weg. Niet in een Watch Party.

## Snelle start van films en series

`PlaybackBufferPolicy` (gedeeld, telefoon en TV) start direct play en remux na 0,5 s buffer, zoals upstream, en een
transcode na 1 s (`TRANSCODE_START_MS`, upstream 1,5 s), zodat een Real-Debrid/AIOStreams-stream sneller beeld geeft.
Gemarkeerd met `// DavyFlix:`; zet het na een sync terug als upstream het wijzigt.

## Ondertitels op het detailscherm

De catalogus kent alleen de sporen die de server in het bestand heeft gezien. Een stream die pas bij
het afspelen wordt bekeken, of een ondertitel die de server downloadde (OpenSubtitles, het automatische
Nederlandse zoeken), ontbrak daardoor in de pop-up ONDERTITELS op de pagina van een film of aflevering.
`davyflix/kotlin/eu/dragowing/davyflix/aisubs/DetailSubtitles.kt` voegt onder Automatisch en Uit toe:

- elke ondertitel die de server voor het bestand bewaart (`GET /subtitles/{media_file_id}`), opnieuw
  geladen zodra `DutchAutoSubtitles.prefetch` klaar is;
- de zoekresultaten van "Ondertitels zoeken" (OpenSubtitles, SubDL, SubSource) in het Nederlands en de
  taal van het profiel, gezocht zodra de pagina opent (`DetailSubtitles.search`, één keer per bestand
  per app-proces, gedeeld met de automatische Nederlandse download), hoogstens 8 per taal; kies je er
  een, dan downloadt de server hem en zet de speler hem aan (ook als de download pas klaar is na de start);
- als de catalogus geen sporen heeft: elk spoor dat de speler eerder in deze app-sessie voor het
  bestand toonde (ingebouwd, extern, gedownload), bijgehouden door `DutchAutoSubtitlesEffect`.

Kies je een rij uit deze lijst, dan start het afspelen op Automatisch en onthoudt de app de keuze per bestand; de
speler zet dat spoor aan zodra het geladen is (hooguit 30 seconden wachten). Kies je Uit op de pagina,
dan zet de speler ook geen automatische Nederlandse ondertitels aan. Plekken (gemarkeerd met
`// DavyFlix:`): `SubtitleSelectorRow` in `MediaSelectors.kt`, `MovieDetailContent` en
`SeriesDetailContent` (telefoon), `TvPlaybackActionSelectors` in `TvPlaybackSelectorRow.kt` (TV).

## Automatische ondertitels op TV (alle talen)

De detailpagina geeft de speler zijn Auto-keuze mee. Die kent alleen de sporen uit de catalogus, en een
stream die pas bij het afspelen wordt opgezocht (AIOStreams, `virtual://`) heeft daar geen, dus Auto
was altijd "Geen" en de ondertitels bleven de hele film uit. Een Auto-keuze "Geen" (`autoResolved`, -1)
telt daarom niet als besluit: `resolvePendingInitialSubtitle` in `TvPlayerViewModel` laat dan de
gewone Auto-keuze van de speler beslissen over de sporen van de sessie (gemarkeerd met `// DavyFlix:`).
Een expliciet gekozen "Uit" blijft uit.

Ingebouwde ondertitels speelt de TV-speler uit de stream zelf, niet uit de kopie van de server. Bij een
stream die de server niet als origineel bestand doorgeeft (AIOStreams, relay of remux) leest de server een
ingebouwd spoor in tijdvensters uit het externe bestand; die liepen achter, dus de ondertitel viel weg na
terugspoelen en kwam later terug. Media3 kent dezelfde sporen in de stream. `TvInBandSubtitles`
(`davyflix/kotlin-tv/.../aisubs/`) koppelt elke ingebouwde sidecar-rij aan het streamspoor met dezelfde taal,
forced, SDH en tekstformaat (de n-de met de n-de, alleen bij gelijke aantallen). Het menu toont dan één rij
met de serverlabel die het streamspoor speelt (de Engelstalige dubbelingen onderaan verdwijnen), en elke keuze
(Auto, hersteld, zelf gekozen, de Nederlandse keten) gaat naar dat streamspoor. Plekken, gemarkeerd met
`// DavyFlix:`: `buildTvSubtitleHudOptions` in `TvSubtitleHudState`, `applyAutomaticSubtitleSelection` en
`selectSubtitleOption` in `TvPlayerViewModel`.

## Intro overslaan (TheIntroDB)

De server zoekt de intro van een aflevering op bij TheIntroDB als het afspelen start; bij AIOStreams-streams
komt dat antwoord pas na de stream-probe. De speler krijgt het via `markers_updated` of leest de markers opnieuw
als de control-socket opent. `davyflix/kotlin/eu/dragowing/davyflix/markers/DavyFlixMarkerCatchUp.kt` leest ze
bij een aflevering zonder intro daarnaast na 15, 40 en 90 seconden opnieuw (`reconcileMarkers`), zodat de knop
"Intro overslaan" ook verschijnt als de socket laat of niet verbindt. Aangeroepen uit `start()` van
`PlaybackRealtimeController` (telefoon) en `TvPlaybackRealtimeController` (TV), gemarkeerd met `// DavyFlix:`.

## Seizoensnamen (anthologieseries)

De server (DragoWing/DavyFlix) bewaart echte seizoensnamen zoals "Murder House" en laat ze niet meer
overschrijven door "Season 1". De seizoenskiezer van de TV-app (`tvSeasonPickerLabel` in `TvSeasonPicker.kt`,
gemarkeerd met `// DavyFlix:`) toont zo'n naam; een genummerde vervanger ("Season 3", "Seizoen 3") toont hij als
het vertaalde "Seizoen 3".

## Watch Party (protocolnaam)

De DavyFlix-server erfde van kipsilabs/vio de room-socketnaam `vio.room.v2` in plaats van
`silo.room.v2`; daardoor meldde de app "Deze server ondersteunt Watch Party nog niet". De server
zegt weer `silo.room.v2`, maar de app accepteert beide (`WATCH_PARTY_SOCKET_PROTOCOLS` in
`WatchPartyCapabilities.kt`) en biedt bij het verbinden de naam aan die het ticket noemt
(`WatchTogetherRealtimeClient`). Gemarkeerd met `// DavyFlix:`.

TV-knoppen (`TvPartyButton` in `TvWatchPartyStyle.kt`): gefocust altijd witte capsule met donkere
tekst op volle sterkte; een niet-bruikbare primaire knop rust in de donkere chrome-stijl.

## Live sessie-overzicht (appnaam en voortgang)

Het Admin-overzicht van de server (Now Playing en Live Activity) toont per kijker de afspeeltijd live per seconde.
Daarvoor stuurt de speler sneller voortgang:

- `PlaybackSessionLifecycle.PROGRESS_REPORT_INTERVAL_MS` is 3 s (upstream 10 s). Pauze, hervatten en een sprong
  van meer dan 5 s ten opzichte van gewoon doorspelen (seek) maken de reporter direct wakker
  (`davyflixNudgeOnChange`, na 300 ms rust één melding). Telefoon en TV delen deze code.
- Gaat de TV-app naar de achtergrond (Home, screensaver), dan pauzeert `TvAwayPause` de speler zonder `isPaused` te
  wijzigen, zodat hij bij terugkomst verder speelt. De server krijgt die pauze apart (`onDavyFlixAwayPause` in
  `TvPlayerViewModel`, `davyflixReportPaused`); anders staat zo'n TV in Admin als spelend.
- Appnaam: `X-Silo-Client` is "DavyFlix Android" of "DavyFlix Android TV" (`clientNameFor` in
  `AndroidDeviceMetadataProvider`), met de versie in `X-Silo-Client-Version`. De User-Agent begint met
  `DavyFlix-Android` of `DavyFlix-Android-TV` (`SiloUserAgent.install` in `SiloApplication`/`SiloTvApplication`). De workflow zet het kanaal op
  `release` voor een release en `dev` voor andere builds, dus "(sideload)" verschijnt niet meer.
- Gemarkeerd met `// DavyFlix:`; zet het na een sync terug als upstream het verplaatst.

## DavyFlix Control (DavyFlix-afwijking)

Verder kijken op een ander scherm, op meer schermen tegelijk, en elk scherm op afstand bedienen. De basis is Silo
Control (Silo-Server/silo-android #1308 en #1558): `common/remote/` in `android-shared`, `RemotePlayback.kt` in `shared`
en de kiezers `RoomsPickerSheet` (telefoon) en `TvRoomsPicker` (TV). De server levert het via
`POST /api/v2/playback/remote/{sync,operations,responses}`; zie "DavyFlix Control" in CLAUDE.md van de server-fork.

- Eigen toevoeging, niet in Silo: volume, dempen, snelheid, kwaliteit, audio en ondertitels van een scherm via de server
  (actie `tune`). Silo kan dat alleen via SiloCast op het thuisnetwerk. Modellen: `DavyFlixRemoteTuning.kt` in `shared`.
  `RemoteDevices` stuurt de stand van de speler mee (`controls`, hooguit elke 0,5 s) en voert opdrachten uit
  (`takeTunings`). De speler zelf: `davyflix/kotlin-tv/.../control/TvPlayerTuning.kt` en
  `davyflix/kotlin-phone/.../control/PhonePlayerTuning.kt`. Een groep speelt altijd op 1×.
- `davyflix/kotlin-phone` is een extra `srcDir` van alleen de telefoon-app (`androidApp/build.gradle.kts`).
- Telefoon en tablet: `DavyFlixRemote.kt` is het schermvullende afstandsbedieningsscherm, met de volumetoetsen voor het
  andere scherm; sluiten laat dat scherm doorspelen. `OpenScreens.kt` toont in "DavyFlix Control" de geopende schermen die
  niets spelen, ook op een ander netwerk, en speelt er een titel op af. `DavyFlixRemoteHost` staat in `RemoteOverlays`.
- Een AIOStreams-stream (`virtual://`) mag op het andere scherm met een andere release van dezelfde titel starten
  (`DavyFlixRemoteStart.kt`, gebruikt in `MobileVideoPlaybackStarter` en `TvVideoPlaybackStarter`); een gewoon bestand niet.
- Tik je op iets dat op een ander scherm speelt, dan opent altijd `DavyFlixRemote` (via de server), ook op je eigen wifi.
- Glas: `SiloGlass.kt` en `SiloGlassSheet` zijn sinds de sync van 25 december 2026 ongewijzigd van upstream (Haze 2, met
  lichtbreking). `DavyFlixRemote` en `OpenScreens` gebruiken ze; onze eigen versie met Haze 1.6 is weg. Op TV is er geen glas.
- Een film of aflevering speelt op de telefoon in een eigen venster (`PlayerActivity`), dat klein kan doorspelen terwijl je
  bladert. Alles wat over speler én app moet verschijnen staat daarom in `RemoteOverlays.kt`; `DavyFlixPresence` telt alle
  zichtbare vensters mee, en een Live TV-zender openen pauzeert de kleine video (`LiveTvPlayerActivity.onStart`).
- Alle plekken in upstream-bestanden zijn gemarkeerd met `// DavyFlix:`; zet ze na een sync terug.

## Live online- en bladerstatus

De server (DragoWing/DavyFlix) toont onder Admin → Users en op het dashboard wie er nu online is en wat ze doen.
`davyflix/kotlin/eu/dragowing/davyflix/presence/DavyFlixPresence.kt` (gestart vanuit `SiloApplication` en
`SiloTvApplication`) stuurt zolang er een DavyFlix-scherm op de voorgrond staat elke 15 seconden en bij elke
schermwissel `PUT /api/v2/davyflix/presence` met een Nederlandse status, en `DELETE` zodra de app naar de achtergrond
gaat. App ("DavyFlix Android" / "DavyFlix Android TV") en apparaat leest de server uit de `X-Silo-*`-headers.

- De status komt, meest specifiek eerst, van: een scherm dat zichzelf meldt (`DavyFlixPresence.Report`: detail en
  persoon "Bekijkt details van: …", zoeken "Zoekt naar: …", speler "Kijkt nu: Serie S01E03", Live TV-speler "Kijkt nu
  live: zender"), de DavyFlix-activity bovenop (Live TV, Serverbeheer, IPTV-instellingen), of de navigatieroute
  (`TrackNavigation` met `routeStatus`: startscherm, Films, Series, Voor jou, agenda, instellingen, …). Op TV volgt hij
  zowel de buitenste graph (`shell = true`, "main" laat de tabs beslissen) als de tab-graph in `TvMainShell`.
- Plekken in upstream-bestanden, gemarkeerd met `// DavyFlix:`: `AppNavigation`, `TvAppNavigation`, `TvMainShell`,
  `ItemDetailScreen`, `TvItemDetailScreen`, `PlayerScreen`, `TvPlayerScreen`, `SearchScreen`, `TvSearchScreen`,
  `PersonDetailScreen`, `TvPersonDetailScreen`. Verplaatst upstream ze, zet de regels terug.
- Serverbeheer → Gebruikers in de app toont dezelfde stip en status (`AdminApi.presence`, elke 5 s).

## DavyFlix Wrapped (jaaroverzicht)

Het jaaroverzicht per profiel van de website, met dezelfde scènes, ook op telefoon en TV. De server (DragoWing/DavyFlix, "DavyFlix
Wrapped" in CLAUDE.md daar) rekent alles uit; de app toont het alleen: `GET /api/v2/history/wrapped`,
`/history/wrapped/capabilities` en de uitnodiging op `/history/wrapped/invitation`.

- Code: `davyflix/kotlin/eu/dragowing/davyflix/wrapped/`. `WrappedApi.kt` (modellen en endpoints), `WrappedFacts.kt` (teksten,
  kijkstijl, welke scènes er zijn, seizoen), `WrappedStory.kt` (de scènes), `WrappedCard.kt` (de deelbare afbeelding) en
  `DavyFlixWrapped.kt` (activity, pop-up, `rememberWrappedAvailable`). Dezelfde regels als `web/src/components/wrapped/` in de
  server-fork (o.a. `wrappedStyle.ts`); wijzig ze samen. "Server Wrapped" voor de admin staat alleen op de website.
- `davyflix/assets/` (extra assets-map van beide apps): het lettertype Plus Jakarta Sans (OFL, licentie ernaast) en het DF-icoon.
- Openen: rij "DavyFlix Wrapped" in het profielmenu, telefoon (`ProfileMenu`) en TV (`TvProfileDropdown`, onder Geschiedenis). Een
  server zonder Wrapped geeft geen rij en geen pop-up.
- Pop-up op het startscherm (`WrappedInvitation` in `HomeScreen` en `TvHomeScreen`), 17 december t/m 16 januari. De server geeft hem
  één keer per profiel per jaar, voor website, telefoon en TV samen; vraag hem daarom pas aan als het startscherm echt voorop staat.
- TV: rechts of OK is verder, links terug, omhoog naar het jaar (OK wisselt dit jaar en vorig jaar), Terug sluit. Afbeelding opslaan
  en delen kan alleen op de telefoon. De afbeelding bevat geen namen, titels of datums.
- Plekken in upstream-bestanden zijn gemarkeerd met `// DavyFlix`.

## Titels vooraf klaarzetten

De server (DragoWing/DavyFlix) zoekt en controleert de stream al vóór Afspelen, zodat een titel snel start; zie "Titels
vooraf klaarzetten" in CLAUDE.md van de server-fork. De app geeft alleen door om welke titel het gaat, via de
presence-melding: `item_id` van de geopende titel en van wat er speelt (dan maakt de server de volgende aflevering klaar),
en op TV de kaart waar de focus op rust (`DavyFlixPresence.focusRests`, aangeroepen in `TvSkylineSectionFeed`, gemarkeerd
met `// DavyFlix:`; na 0,6 s, de zichtbare status blijft gelijk). De telefoon heeft geen focus: daar meldt
`DavyFlixPresence.preparesInView` (in `MediaRow`, start- en bibliotheekrijen, niet in rasters) de kaarten die 0,6 s in beeld
blijven, één voor één en hooguit 6 tegelijk. De detailpagina's die de app vooruit leest starten op de
server geen zoekopdracht. Haal `item_id` dus niet uit de melding.
Op een detailpagina is `item_id` de film of de aflevering die Afspelen opent, en `file_id` de versie daarvan (Auto van de app
kan een andere kiezen dan de server). De server zet dan precies die versie klaar: link, begin, index en hervatpunt. Beide
meldingen staan in `ItemDetailScreen` en `TvItemDetailScreen`; wijzigt upstream de versiekeuze, pas ze dan ook aan.

De starttijd in Admin (Insights → Playback) telt vanaf het moment dat de speler om de titel vraagt (`DavyFlixStartClock`, in
`VideoPlaybackSessionCoordinator` en `PlaybackSessionManager`), niet pas vanaf het antwoord van de server.

## Thema's (kleurthema per profiel)

Elk profiel kiest een donker kleurthema: DavyFlix Emerald (standaard), Midnight Blue, Crimson Cinema,
Royal Amethyst, Amber Gold of Rose Pink. De keuze is de serverinstelling `ui.davyflix_theme` (profielscope, in het
settings-contract van DragoWing/DavyFlix), dus dezelfde op de website, de telefoon en de TV.

- Kleuren: `davyflix/kotlin-shared/eu/dragowing/davyflix/theme/DavyFlixPalette.kt` (`DavyFlixThemeId`,
  `DavyFlixPalette`, `DavyFlixThemeState`). Die map is een extra `srcDir` van `android-shared`
  (DavyFlix-regel onderaan `android-shared/build.gradle.kts`), zodat gedeelde componenten zoals de
  voortgangsbalk (`WatchProgressBar`) de accentkleur ook lezen. Houd de waarden gelijk aan
  `web/src/davyflix/theme/` in de server-fork.
- Laden en opslaan: `davyflix/kotlin/eu/dragowing/davyflix/theme/DavyFlixThemeController.kt`, gestart
  vanuit `SiloApplication` en `SiloTvApplication`. Toont meteen het laatst gebruikte thema (per server +
  profiel in SharedPreferences), vraagt de server bij elke terugkeer naar de voorgrond (hooguit eens per
  minuut) en na een profielwissel. Een server zonder de instelling laat het thema staan.
- Kiezen: `DavyFlixThemeActivity` (telefoon en TV), rij "Thema" in Ondersteuning & Over, blok Over
  (`SettingsSupportAboutHost` in `SettingsPages.kt`, `TvDiagnosticsSettingsPane`).
- Toepassing: de upstream-kleurtokens zijn getters op `DavyFlixThemeState` geworden (snapshot-state, dus
  alles hertekent bij een wissel): telefoon `ui/theme/Color.kt` (pagina, oppervlakken, `SiloPrimary`,
  schakelaars) en `Theme.kt`; de actieve tab in de onderbalk (`tint` in `BottomNavBar.kt`) (colorScheme per thema); TV `ui/theme/Color.kt`
  (achtergrond, `FocusedContainer`/`FocusedContent`, focusrand `AccentLavender`, gloed `SiloBlueGlow`,
  actieve tab, hero-scrims), `FocusModifier.kt` (`CardOutline`: focusrand en gloed van kaarten) en
  `Theme.kt`. Verder de Afspelen-knop (`PrimaryPillButton` telefoon, `TvHeroActionPill` TV), de tabs in
  `TvTopMenuBar` en Live TV (`LiveTv.kt`: accent, achtergrond, EPG-voortgang en de nu-lijn).
- `SiloBackground` (telefoon) en alle spelers blijven zwart.
- Alle plekken in upstream-bestanden zijn gemarkeerd met `// DavyFlix:`; zet ze na een sync terug als
  upstream ze verplaatst.

## Gekleurde instellingen-iconen op TV

Bij Silo heeft alleen de telefoon een kleur per instellingencategorie; DavyFlix doet dat op TV ook, met dezelfde
kleuren (`SiloAccent` in `Color.kt` van de telefoon). Een gefocuste rij houdt het donkere icoon op de witte
achtergrond. Kleuren: `davyflix/kotlin-tv/eu/dragowing/davyflix/settings/TvSettingsAccent.kt`; wijzigt upstream
de telefoonkleuren, pas ze daar aan. Plekken, gemarkeerd met `// DavyFlix:`: `TvSettingsScreen` en `TvAccountsScreen`.

Het profielmenu op TV (`TvProfileDropdown` in `TvMainShell`, `iconTint` op `ProfileDropdownRow`) heeft per rij de kleur
van `ProfileMenu` op de telefoon. Geschiedenis (amber) en Live TV (roze) staan niet in het telefoonmenu en hebben een
eigen kleur. Verandert een kleur op de telefoon, pas hem dan ook hier aan.

## Welkomsttour en smaakkiezer (DavyFlix-afwijking)

Upstream heeft de tour alleen op de telefoon en zonder films kiezen; bij DavyFlix kijken de meeste mensen in de apps.
Code: `davyflix/kotlin/eu/dragowing/davyflix/tour/`.

- Tour: alleen voor een profiel dat hem nog op geen enkel apparaat deed (`/api/v2/onboarding/*`). Telefoon: het
  upstream-scherm `OnboardingTourScreen`, vóór het startscherm. TV: `DavyFlixTourActivity`, geopend vanaf het startscherm.
- Smaakkiezer ("Wat vind je leuk?"): elk profiel kiest één keer minstens drie titels, ook als de tour al lang gedaan of
  overgeslagen is. Niet over te slaan; Terug verlaat de app. Bij een laad- of opslagfout is er "Later". Een profiel met al
  drie favorieten (bijv. gekozen op de website) krijgt hem niet. Zelfde endpoints als de website
  (`/recommendations/taste-seed`): de keuzes worden favorieten en de server ververst de aanbevelingen.
- "Gedaan" staat op de server als laatste tourstap (`davyflix-taste-done`), zodat één apparaat genoeg is; de server laat
  een afgeronde tour daarbij afgerond. Staan aanbevelingen op de server uit, dan ontbreekt de stap `handoff-taste` en is er
  geen smaakkiezer.
- De server stuurt de tourteksten in het Engels; `DavyFlixTourTexts` geeft per stap-id Nederlands op een Nederlandstalig
  apparaat. Verandert `internal/onboarding/steps.go` in de server-fork, werk ze dan bij.
- Instellingen → Ondersteuning & Over, blok Over: "Kies wat je leuk vindt" en "Rondleiding bekijken" (zonder
  instelstappen; legt niets vast).
- Een andere pop-up op het startscherm wacht op `DavyFlixTour.awaitNothingToOpen()`, zodat er nooit twee tegelijk komen.
- Plekken in upstream-bestanden, gemarkeerd met `// DavyFlix:`: `AppNavigation` en `TvMainShell` (`DavyFlixTour.Host`),
  `OnboardingTourScreen` en `OnboardingTourViewModel`, `SettingsPages` en `TvDiagnosticsSettingsPane`.

## Genre op de poster

Elke poster toont het eerste genre van de titel als label (badge-id `genre`, standaard aan, rechtsonder), op telefoon en TV. Aan, uit en
de plek komen van de server (website: Admin → Settings → Appearance, of per profiel). Code, gemarkeerd met `// DavyFlix`: `OverlayTypes.kt`,
`OverlayData.kt`, `OverlayDataExtractor.kt` en `OverlayRegistry.kt` in `shared/.../overlays/`. In de stijl Band
komt een genre dat niet op de regel past op een eigen regel (`BandStrip` in `CardOverlays.kt`). Zelfde label als
`web/src/davyflix/overlays/genreBadge.ts` in de server-fork; wijzig ze samen.

De badgestijl "Kleur" (`PresetId.Color`) geeft elke badge een verloop en elk genre een eigen kleur en icoon. Kleuren en iconen staan in
`DavyFlixColorBadges.kt` (zelfde map), tekenen gebeurt in `OverlayBadge.kt` en `CardOverlays.kt` (`WideColorBadges` voor brede kaarten).
Dezelfde tabellen als `colorBadges.ts` en `genreStyle.ts` in de server-fork; wijzig ze samen.
Hetzelfde geldt voor de stijlen "Glas" (`PresetId.Glass`) en "Strak wit" (`PresetId.Clean`, met `CleanBottom` in `CardOverlays.kt` voor
het genre onderaan een poster). Een zelf gekozen tekstkleur geldt in deze stijlen alleen waar hij leesbaar is.

## Label "Niet beschikbaar"

Een titel waarvan de server bevestigd geen stream vond, krijgt het label "Niet beschikbaar" op de poster en een regel op de titelpagina, op
telefoon en TV. De server beslist (`overlay_summary.davyflix_unavailable`; zie "Label Niet beschikbaar" in CLAUDE.md van de server-fork); de
app toont het alleen. Een oudere server stuurt het veld niet, dan verschijnt er niets.

- Badge-id `davyflix_unavailable` (`OverlayId.Unavailable`), bedraad in `OverlayTypes.kt`, `OverlayData.kt`, `OverlayDataExtractor.kt`,
  `OverlayRegistry.kt` en `DavyFlixColorBadges.kt`. Teksten: `DavyFlixUnavailable.kt` in dezelfde map, gelijk aan
  `web/src/davyflix/overlays/unavailable.ts` in de server-fork; wijzig ze samen.
- Titelpagina: `davyflix/kotlin-phone/.../unavailable/UnavailableNote.kt` (in `MovieDetailContent` en `SeriesDetailContent`) en
  `davyflix/kotlin-tv/.../unavailable/TvTitleNotes.kt` (over de afbeelding, samen met een ontvangen tip; in `TvItemDetailScreen`).

## Avatars

De server (DragoWing/DavyFlix, "Avatars" in CLAUDE.md daar) geeft elk profiel zonder eigen avatar vanzelf een ingebouwde
(`preset:farm-davyflix-…`, een PNG onder `/profile-avatars/`); de app hoeft daar niets voor te doen.

- "Avatar kiezen": `davyflix/kotlin/eu/dragowing/davyflix/avatar/DavyFlixAvatarActivity.kt` (telefoon en TV), voor het actieve
  profiel zelf, ook als het niet het hoofdprofiel is. Lijst: `GET /api/v2/profiles/avatar-catalog`. Openen: het profielmenu en
  Instellingen → Ondersteuning & Over, blok Over. Een eigen foto uploaden kan alleen op de telefoon (`AvatarPhoto.kt` in
  `davyflix/kotlin-phone` en `davyflix/kotlin-tv`). Een personage uit een film of serie uitsnijden kan op de website.
- De lijst van de server bevat ook Bottts Neutral en Fun Emoji (DiceBear). `isDavyflixGenerated` in `AvatarCatalog.kt` laat die door;
  upstream toont alleen `farm-*`. De plaatjes komen rechtstreeks van api.dicebear.com.
- `davyflixPresetPicture` in `ProfileAvatarSupport` toont oude genummerde en DiceBear-avatars als PNG, want de app kan geen SVG tekenen.
- Plekken in upstream-bestanden zijn gemarkeerd met `// DavyFlix:`.

## Feestdag-thema's

Kerst (6 t/m 27 december), Oud & Nieuw (28 december t/m 2 januari), Valentijnsdag (7 t/m 14 februari), Pasen
(Palmzondag t/m tweede paasdag, elk jaar berekend) en Halloween (25 oktober t/m 1 november)
vervangen tijdelijk het profielthema van iedereen; daarna geldt weer het eigen thema. De admin kiest de modus
(serverinstelling `branding.davyflix_holiday_theme`: `auto`, `off` of een feestdag forceren) op de website
(Admin → Uiterlijk) of in de app (Admin / Serverbeheer → Algemeen → Thema's).

- `davyflix/kotlin-shared/eu/dragowing/davyflix/theme/DavyFlixHoliday.kt`: feestdagen, vensters en kleuren
  (gelijk aan `web/src/davyflix/theme/` en `internal/branding/davyflix_holiday.go` in de server-fork).
  `DavyFlixThemeState.holiday` gaat voor op het profielthema.
- `DavyFlixHolidayController` (gestart vanuit `DavyFlixThemeController.install`): leest het publieke
  `GET /api/v2/davyflix/holiday-theme`, bewaart de modus en bepaalt `auto` op de datum van het apparaat
  (elke minuut opnieuw).
- `DavyFlixHolidayEffects`: zesarmige sneeuwvlokjes (draaiend), vierpuntige gouden sterren die op hun plek twinkelen (alleen sneeuw valt), kloppende hartjes tussen omhoog zwevende hartjes, wiegende paaseitjes boven hoppende konijntjes, of overvliegende vleermuisjes met kleine opstijgende vleermuisjes; elke feestdag zijn eigen beweging, nergens stipjes (vooraf gebouwde `Path`s) op één Canvas (max. 30 fps, alleen de tekenfase
  leest de klok), zonder pointer- of focus-modifiers, dus nooit in de weg van aanraken of de D-pad. Staat in
  `MainActivity` en `MainTvActivity`; `HideHolidayEffects()` in `PlayerScreen` en `TvPlayerScreen` zet hem uit
  zolang er video speelt. Uit als de systeemanimaties uit staan.
- Feestdag-animaties per apparaat (`DavyFlixHolidayMotion.kt`, keuze in Thema onder de themakaarten): Volledig,
  Licht of Uit; de feestdagkleuren blijven altijd. Standaard Licht op weinig werkgeheugen: tv-kastjes (leanback)
  onder ~3,5 GB RAM, telefoons onder ~2,5 GB, of `isLowRamDevice`, ≤ 2 cores of < 49 Hz; een NVIDIA Shield altijd
  Volledig. Anders Volledig. Daarnaast meet `HolidayJankMeter` in Volledig de frametijden: duurt na 5 s opstarten
  meer dan een vijfde van de frames in 15 s langer dan 2,5 schermframes, dan gaat het apparaat vanzelf en blijvend
  naar Licht (`auto_light`, ook bij veel RAM; niet op een Shield en niet als iemand zelf een stand koos). Een keuze van vóór `CHOICE_VERSION` 2 is één keer gewist, zodat de nieuwe aanbeveling geldt. Volledig blijft ook tijdens
  het navigeren bewegen. Licht: per feestdag zijn eigen figuurtje uit een vooraf getekende bitmap, zonder draaien (12 vallende sneeuwvlokjes, 12 twinkelende sterren, 12 zwevende hartjes, 12 paaseitjes of 12 opstijgende vleermuisjes) op 20 fps zonder gloed, stil tijdens D-pad- of aanraakinvoer
  (`onHolidayEffectsUserInput` in `dispatchKeyEvent`/`dispatchTouchEvent` van `MainActivity` en `MainTvActivity`,
  hervat na 0,9 s) en zolang een dialoog, sheet of menu het venster de focus afneemt. In de lichte stand
  (`DavyFlixHolidayMotionSettings.lightUi`) vervallen op TV ook de gloed rond de gefocuste kaart
  (`CardOutline.shadowElevation`) en de rustschaduwen in `TvDetailEpisodeRail` en `TvDetailTrailersSection`.
- Plekken in upstream-bestanden zijn gemarkeerd met `// DavyFlix:`.

## Foutrapporten en privacy

Foutrapporten (Instellingen → Ondersteuning & Over → Diagnostiek) gaan alleen naar de eigen DavyFlix-server, nooit
naar Silo Diagnostics (`diagnostics.siloserver.org`): `DiagnosticsSettingsStore(selfHostedOnly = true)` in
`DiagnosticsModule`, ook als er eerder Silo Diagnostics gekozen was. De keuzerij "Rapporten versturen naar" is weg uit
`DiagnosticsSettingsScreen` (telefoon) en `TvDiagnosticsSettingsPane` (TV). De server bewaart ze (Admin → Diagnostics,
instelling `diagnostics.uploads_enabled`). Kinderprofielen kunnen geen rapport sturen. De upstream-tests draaien met
`selfHostedOnly = false`.

"Privacybeleid" opent `davyflix/kotlin/eu/dragowing/davyflix/privacy/DavyFlixPrivacyActivity.kt` in plaats van het beleid
van Silo. Gebruikt de app of server een nieuwe dienst van buiten, werk dan die tekst bij. Plekken gemarkeerd met `// DavyFlix:`.

## Aanvraagstatus (geen download)

De virtuele bibliotheek downloadt niets: een aanvraag in de wachtrij wacht tot de titel thuis te kijken is (digitale
release). `davyflix/updater-res/values{,-nl}/davyflix_strings.xml` overschrijft daarom `requests_long_queued`
("Wacht op release") en de stap `requests_stage_downloading` ("Klaarzetten") uit `strings_catalog.xml`. Komt zo'n key
ooit ook in de gegenereerde branding-overlay (een "Silo"-tekst), haal hem dan hier weg en zet de tekst in het script.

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
  - push naar `dev`: de beta (zie "Beta voor testers"), nooit een gewone release.
- `versionCode` is `10000 + run-nummer` (telefoon ×2, TV ×2+1), dus elke build is hoger dan de vorige.
- Signing via de secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
  Gebruik altijd dezelfde keystore; met een andere sleutel installeert een update niet meer
  over de bestaande app heen.
- De upstream-workflows (`release.yml`, `promote.yml`, `published.yml`, `discord-commits.yml`,
  `contribution-gate.yml`, `evidence-deadline.yml`) zijn voor Silo zelf. Zet ze in GitHub uit
  (Actions → workflow → Disable workflow) in plaats van de bestanden te wijzigen.
- Maven Central weigert de runners van GitHub soms (429), en Gradle stopt dan. `settings.gradle.kts` en de testtaken in
  `build.gradle.kts` (Robolectric) proberen daarom eerst Google's kopie van Maven Central. Zet dat na een sync terug.

## Beta voor testers

- Een riskante wijziging gaat eerst naar de branch `dev`; pas na akkoord van Davy gaat hij met een PR naar `main`. Voeg
  `main` na elke merge weer samen in `dev` (merge commit, geen force-push): een tester volgt alleen de beta, en die moet een
  hoger buildnummer hebben dan de gewone release om eroverheen te kunnen.
- Er is geen aparte app. Zet Davy voor een profiel "Beta Tester" aan (website, Admin → Users → account → Access), dan werkt de
  gewone app met dat profiel zichzelf bij naar de beta en verbindt hij met de testserver (`:dev`, zelfde accounts en gegevens;
  zie "Testserver" in CLAUDE.md van de server-fork). Een beheerder zet hem voor zichzelf ook zo aan.
- De andere profielen van het account blijven op de gewone versie: bij een profielwissel vraagt de app het meteen opnieuw en
  gaat hij terug naar de gewone server. Een apparaat heeft één app voor al zijn profielen, dus een apparaat waarop in de laatste
  14 dagen ook een niet-tester keek (bijv. de tv in de woonkamer) blijft helemaal op de gewone app; dat beslist de server.
- `davyflix/kotlin/eu/dragowing/davyflix/beta/DavyFlixBeta.kt` vraagt elke 5 minuten `GET /api/v2/davyflix/beta` aan de
  gewone server (ook als de testserver stuk is; 404 = oude server, dan aan de testserver). Het adres wisselt bij het
  opstarten; de app herstart daarvoor zelf, nooit tijdens het kijken. Is de testserver onbereikbaar, dan gebruikt een tester de gewone server.
  Uitgelogd is altijd de gewone server.
- De server houdt zijn lokale id bij het wisselen (`AndroidServerRegistry.davyflixCurrentUrl`), zodat inlog, downloads en
  instellingen blijven. SiloCast van telefoon naar TV accepteert dat id bij beide adressen (`isSameServer`).
- Zet Davy het uit, dan gaat de app direct terug naar de gewone server; de beta-app zelf maakt plaats bij de volgende gewone release.
- Bouwen: `DAVYFLIX_BETA=true` (branch `dev`) legt `davyflix/beta/res` bovenop de branding: de naam "DavyFlix Beta" en alle
  logo's met BETA (gegenereerd door `generate_branding.py`). De APK's staan op één vaste prerelease met tag `beta`;
  `DavyFlixUpdater` leest die alleen bij een tester. `BETA_SERVER_URL` is een optionele secret; zonder is het adres dat van
  `DEFAULT_SERVER_URL` met `beta` als eerste deel van de hostnaam.

## Upstream bijhouden

- De modules zijn gewone Android-modules (geen Kotlin Multiplatform meer): het DavyFlix-blok in de Gradle-bestanden voegt
  mappen toe met `android.sourceSets.getByName("main").kotlin.directories`. Een extra dependency vraagt ook regels in
  `gradle.lockfile` van die module.
- Sync met Silo-Server/silo-android via GitHub "Sync fork" of een merge commit; nooit rebasen.
- Na elke sync: `python3 davyflix/scripts/generate_branding.py`, en commit de gewijzigde
  overlay als er nieuwe of andere "Silo"-strings zijn.
- Zoek na een sync naar nieuwe hardcoded zichtbare teksten:
  `git diff <oude-main>..HEAD -- '*.kt' | grep -E '^\+.*"[^"]*\bSilo\b'`.
- Verplaatst upstream `MainActivity`, `MainTvActivity` of de ServerSetup-ViewModels, zet de
  DavyFlix-regels dan op de nieuwe plek terug.
