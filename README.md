# SafeNet — Native Android App (Real App, v1)

Real native Android app for SafeNet. **Not a prototype, not a web wrapper, no demo mode.**
Kotlin + Jetpack Compose, package `com.vaishnav.safenet`.

> Your voice. Your safety. Help on the way.

## Download the APK (no Android Studio needed)

GitHub Actions builds the APK automatically on every push to `main`
(workflow: `.github/workflows/build-apk.yml`).

1. On your Android phone, open:
   https://github.com/vaishnav70/safenet/releases/download/apk-latest/SafeNet.apk
2. Download `SafeNet.apk`, then tap it to install.
3. First time only: Android may ask to allow installing apps from your
   browser/files app — tap **Settings → Allow**, then install.
4. Open SafeNet and grant location, microphone and notification permissions
   when asked (needed for Guardian Call, Safe Journey, fall detection and
   wake phrase).

If that link says "not found", the first Actions build has not finished yet:
open https://github.com/vaishnav70/safenet/actions and wait for
**Build SafeNet APK** to show a green tick, then download again. The APK is
also attached to each workflow run as the `safenet-debug-apk` artifact.

### Updates inside the app

SafeNet checks `version.json` in this repo on launch (and in
**More → Check for updates**). When a newer version is published, the app
shows the changelog and a **Download update** button that opens the latest
`SafeNet.apk` above — no Android Studio, no hunting for files. Android still
asks you to confirm the install (normal for APKs outside the Play Store);
your guardians, settings and login stay as they are.

## What works in this build

- **Opening animation**: SafeNet logo (S-arc), safety ring, name + slogan (~2 seconds), then login/home.
- **Login**: Continue with Google (Supabase OAuth, returns via `com.vaishnav.safenet://login-callback`),
  Continue with phone OTP (wired to Supabase phone auth; shows an honest message until the SMS
  provider is enabled), email login for testing, and a **Call 112 button visible before login**.
- **Session**: tokens encrypted with AndroidKeyStore (AES-GCM); profile fetched/upserted after login
  (profile row is auto-created by a database trigger).
- **In-app OpenStreetMap** (no paid keys, no Google Maps SDK): WebView with inline
  Leaflet-equivalent HTML showing your location, journey/incident trail and safety
  zones, with pan/zoom. **Offline area download**: one tap caches the neighbourhood
  around you (zooms 14–16, max 120 tiles / 25 MB, status + Clear in the UI); cached
  tiles are served to the map so it keeps working without network.
- **Iris dispatch queue**: every incident creates an escalation plan in guardian
  priority order — Iris auto-call → fallback dial → WhatsApp → SMS → no-answer →
  next guardian — saved on the phone, shown step-by-step on Home, and recorded in
  the backend `incident_events` audit timeline when signed in (queued offline
  otherwise). Auto-call honestly shows **"telephony provider pending"** until a
  provider is connected; no fake "calling/connected" state.
- **Fall detection** (opt-in): accelerometer free-fall → impact → stillness in the
  foreground service, then a 30-second **"I am safe"** countdown notification
  (also in-app) before an L3 incident + dispatch is created.
- **Wake phrase** (opt-in): configurable phrase (default "SafeNet madad") listened
  for with Android SpeechRecognizer while the visible monitoring notification is
  on; hearing it creates an L3 incident + dispatch. See honest limits below.
- **In-app update check**: on launch (and More → Check for updates) the app reads
  `version.json` from the GitHub repo and shows changelog + Download when newer,
  so you do not have to hunt for the new APK manually.
- **Home**: safety status, real GPS location + Maps link, permission request
  (location / microphone / notifications), **Guardian Call** with Hindi voice
  ("Main yahin hoon, behan…"), Madad / Main theek hoon / silence paths creating L2/L3 incidents,
  guardian alert buttons (SMS / WhatsApp / call with location), stand-down, incident timeline.
- **Guardians**: add/remove circle members with Indian mobile validation, priority order,
  WhatsApp invite, backend sync to `guardian_links` (offline queue if no network).
- **Safe Journey**: destination + expected minutes, visible foreground-service monitoring
  notification with Stop action, real location updates synced to `location_points`,
  overdue escalation levels (L1 5 min, L2 15 min, L3 30 min), arrived/cancel.
- **Safety zones**: save current location as a named zone (local + backend sync).
- **Safe points**: find police station / hospital near you via Maps (OpenStreetMap data).
- **Evidence notes**: stored on the phone only (labelled honestly; encrypted cloud vault is a later phase).
- **Privacy**: voice-trigger consent toggle + trigger phrase, who-sees-what explanation.
- **Iris control panel screen**: honest status of backend/Iris monitoring + offline queue sync button.
- **Accessibility**: large text and high contrast toggles.
- **Offline-first**: guardians, journey, incidents, zones, notes and a sync queue work without network.

## Honest limits (next phases)

- **Phone OTP** needs the SMS provider (MSG91 + DLT) enabled in Supabase Phone provider.
  Until then the app says so clearly; Google + email testing login work.
- **Automatic SMS/voice/push alerts** to guardians need the SMS provider, Firebase (FCM)
  and Supabase Edge Functions. In v1, alert buttons send SMS/WhatsApp from the user's phone.
- **Guardian acknowledgement from their phones** needs guardian invite acceptance
  (sign up with the invited number) + push. Backend tables/policies already exist.
- **Google login is in Testing mode**: only test users added in Google Cloud can sign in
  until the consent screen is published with a privacy policy.
- **Evidence vault** is local-only and not yet encrypted cloud storage.
- **Wake-phrase listening** uses the phone's speech-recognition service while the
  visible monitoring notification is on. It may need internet, may beep, and
  Android / the phone maker can stop background microphone access when the screen
  locks or battery optimisation kills the service. It is a helpful extra, **not a
  guaranteed always-on hotword**; the ring/pendant wearable is a future phase.
- **Fall detection** is a heuristic (free-fall + impact + stillness), not a medical
  device. Drops that mimic that pattern can false-alarm — that is why there is a
  30-second "I am safe" countdown. A slow slide/faint may not be detected.
- **Iris auto-call** needs a telephony provider (e.g. Exotel / MSG91 voice) + DLT
  registration before Iris can actually place calls. Until then the dispatch queue
  is real and audited, but calls/messages go out via the one-tap fallbacks.
- **Offline map tiles** live in the app cache; Android may clear them under storage
  pressure (the UI shows the true count). Downloads are deliberately one small
  area at a time to respect the OpenStreetMap tile usage policy — not bulk scraping.
- **App updates (sideload)**: Android always asks the user to confirm installing an
  APK downloaded outside the Play Store, and "install unknown apps" must be allowed
  for the browser/files app. SafeNet cannot update itself silently in this mode.
- SafeNet supports the user and her circle; **it does not replace 112**.

## Turn on the standout features (activation steps)

1. **Permissions**: Home → "Grant location, mic & notification permission" → Allow all.
2. **Map + offline area**: Home → your location card shows the OpenStreetMap.
   Tap **Download current area** once on Wi-Fi; status shows tiles/MB cached.
   Test offline: airplane mode → reopen Home → map still shows your area.
   **Clear** removes the cache.
3. **Iris dispatch**: add 2–3 guardians (Guardians tab, priority order), then start
   Guardian Call → "Madad". The incident card lists the dispatch queue per guardian;
   use Call / WhatsApp / SMS fallbacks and mark **No answer** / **Answered**.
4. **Fall detection**: More → Privacy → turn on **Fall detection consent** →
   **Start fall / wake-phrase monitoring** → confirm the notification is visible.
   Safe test: do NOT drop your phone. The detector needs free-fall + hard impact +
   stillness, so a gentle toss onto a bed may not trigger — that is expected.
5. **Wake phrase**: More → Privacy → set your phrase (e.g. "SafeNet madad") →
   Save → turn on **Voice trigger consent** → Start monitoring → say the phrase
   near the phone. An L3 incident + dispatch should appear. If nothing happens,
   check mic permission, internet (many recognisers need it), and that the
   monitoring notification is still visible; some phones stop listening when locked.
6. **Stop anytime**: notification **Stop monitoring**, or More → Stop monitoring.
   Journey/incident monitoring also stops on "I reached safely" / stand-down.

## App updates

- `version.json` at the repo root is the update manifest:
  `versionCode`, `versionName`, `apkUrl`, `changelog`.
- The app fetches
  `https://raw.githubusercontent.com/vaishnav70/safenet/main/version.json`
  on launch and from More → **Check for updates**. If `versionCode` is higher than
  the installed build, it shows the changelog and a **Download update** button
  (opens `apkUrl`, or the GitHub releases page while `apkUrl` is empty).
- **To publish an update**: bump `versionCode`/`versionName` in
  `app/build.gradle.kts` **and** `AppVersion` in `domain/UpdateLogic.kt`, build the
  APK, upload it (e.g. GitHub Release asset), put its direct URL in `apkUrl`,
  update `version.json`, and push. Users then get the prompt in-app; Android still
  asks them to confirm the install (sideload limitation above).
- **Production route — Play In-App Updates**: once SafeNet is on Google Play, replace
  this check with the Play In-App Updates API (`com.google.android.play:app-update`),
  which downloads and installs through Play with flexible/immediate flows and no
  unknown-sources prompt. The GitHub `version.json` check stays useful for
  direct/sideload test builds.

## Run on your phone from Windows (Android Studio + USB)

1. Install **Android Studio** (latest) on your Windows computer.
2. On your Android phone: Settings → About phone → tap **Build number** 7 times.
   Then Settings → Developer options → turn on **USB debugging**.
3. Unzip `safenet-android-native.zip` and open the **`safenet-android-native`** folder
   in Android Studio (File → Open). Let Gradle sync finish (first sync downloads
   dependencies; needs internet on the computer).
4. Connect the phone with a **data USB cable**, accept the "Allow USB debugging?" prompt.
5. Select your phone in the device dropdown (top toolbar) and press **Run ▶**.
6. SafeNet installs and opens with the logo animation, then the login screen.

### Get the SHA-1 for the Google Android OAuth client

In Android Studio: **Gradle panel (right side) → app → Tasks → android → signingReport**,
double-click it. In the Run output, copy the **SHA1** under `Variant: debug`.
Send that SHA-1 to iris — it is not a secret. It is used to create the Android OAuth
client (`com.vaishnav.safenet`) in Google Cloud. Later, repeat for the release keystore
and Play App Signing certificate before public launch.

## Test checklist (first USB run)

- [ ] App opens: logo animation → login screen, **Call 112** visible without login
- [ ] Continue with Google → browser → back into app signed in (test account only)
- [ ] Email testing login: create account → confirm email → sign in
- [ ] Phone OTP shows the honest "not live yet" message (expected until MSG91)
- [ ] Home → grant location/mic/notification permission → location appears
- [ ] Guardians → add a family member → appears in list → WhatsApp invite opens
- [ ] Guardian Call → Hindi voice plays → "Madad" creates L3 incident
- [ ] Incident card → SMS/WhatsApp alert opens with location link (send only to family)
- [ ] "I am safe — stand down" closes the incident, timeline shows events
- [ ] Journey → start 1-minute journey → monitoring notification visible → overdue warning
- [ ] "I reached safely" stops monitoring notification
- [ ] More → save safety zone, evidence note, large text / high contrast toggles
- [ ] Turn on airplane mode, add a guardian, turn it off → More → Sync offline queue
- [ ] Home map shows location/zones; Download current area → tile count rises
- [ ] Airplane mode → map still shows downloaded area; Clear resets count
- [ ] Incident → Iris dispatch queue lists guardians in priority order,
      auto-call shows "provider pending", No answer/Answered update the step
- [ ] More → fall + voice consent on → Start monitoring → notification visible
      and says what is on → Stop monitoring removes it
- [ ] Say wake phrase near phone → L3 incident created (note if your phone
      needs internet / unlocked screen for recognition)
- [ ] More → Check for updates → "latest version" (or update dialog if newer)
- [ ] Sign out → back to login, Call 112 still visible

## Project structure

```
app/src/main/java/com/vaishnav/safenet/
  MainActivity.kt          Compose UI: splash, login, home, guardians, journey, more
  SupabaseConfig.kt        Backend URL + publishable key (RLS-protected; never service-role)
  SafeNetApp.kt            Application wiring
  data/Models.kt           Session, Guardian, Journey, Incident, Zone, queue models
  data/SessionStore.kt     AndroidKeyStore-encrypted session storage
  data/LocalStore.kt       Offline-first local persistence + sync queue
  data/SupabaseClient.kt   Supabase Auth + PostgREST client (OkHttp)
  domain/IncidentLogic.kt  L1–L4 escalation + Guardian Call + mobile validation rules
  domain/StandoutLogic.kt  Pure logic: OSM tiles, fall detector, wake phrase,
                           dispatch escalation, inline map HTML (unit-tested)
  domain/UpdateLogic.kt    AppVersion constant + version.json parsing
  data/TileCache.kt        Offline OSM tile cache (capped, user-initiated)
  data/DispatchManager.kt  Iris dispatch queue + incident_events audit sync
  data/IncidentCreator.kt  Shared incident path (UI / fall / wake phrase)
  data/UpdateChecker.kt    Fetches version.json from GitHub
  ui/SafeNetMap.kt         WebView OSM map, cached-tile interception
  service/JourneyService.kt Foreground service: location sync, fall detection,
                           wake-phrase listening, visible notification + Stop
version.json               Update manifest read by the in-app update check
  ui/Theme.kt              Minimal teal theme, large text, high contrast
app/src/test/...           Unit tests: incident, fall, dispatch, tiles, wake, update
```

## Versions

- Android Gradle Plugin 8.13.2, Kotlin 2.2.10, Compose BOM 2025.09.00, Gradle wrapper 8.13
- compileSdk 36, targetSdk 36, minSdk 26 (Android 8.0+), Java 17
- OkHttp 4.12.0, kotlinx-coroutines 1.10.2, activity-compose 1.11.0, lifecycle 2.9.4

## Backend

Supabase project `safenet` (ref `pcgwhkczwkpalcogicrw`): 11 tables with Row Level Security,
realtime, profile auto-create trigger, overdue-journey cron, Google provider enabled,
app redirect `com.vaishnav.safenet://login-callback` allow-listed.
Schema and docs live in `~/workspace/safenet-backend/`.
