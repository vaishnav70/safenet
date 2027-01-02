# SafeNet — Native Android App (Real App, 1.6.0)

Real native Android app for SafeNet. **Not a prototype, not a web wrapper, no demo mode.**
Kotlin + Jetpack Compose, package `com.vaishnav.safenet`. Version 1.6.0 (versionCode 11). Map main-frame intercept fix (raw WebView error page), CARTO→OSM tile fallback, voice test auto Hindi/English retry with partial-result help detection, live Home location refresh, header/watermark/appearance UX fixes.

> Your voice. Your safety. Help on the way.

## 3.2.0 (versionCode 28) - Watch Center
Separate **Watch tab** (not buried in More): live heart-rate graph,
blood pressure (BLE 0x1810) and SpO2 (BLE 0x1822) when the watch
exposes standard Bluetooth vitals, phone motion sensor, high-priority
notification mirror test, QR scan connect (MAC direct BLE connect or
watch-app link e.g. NoiseFit to pair + enable notifications), honest
Tier 0 phone-only / Tier 1 live vitals / Tier 2 Health Connect
delayed / Tier 3 notification-only status. Closed watches (many
Noise models) do not expose sensors to other apps: SafeNet labels
that honestly and guides enabling SafeNet in watch-app notifications
so alerts reach the wrist. Vitals are supporting signals only.
Phone+watch test pending.

## 3.1.0 (versionCode 27) - Universal Watch + Child Mode
One model for any watch/band (Noise or other): BLE scan/connect, live
heart-rate BPM + graph via standard Bluetooth Heart Rate Service
(0x180D) when the watch exposes it; Health Connect fallback (delayed,
labelled) + notification-mirroring test when the watch is closed.
Iris Monitor fuses heartbeat + motion — BPM alone never reaches
ORANGE, with struggle/impact it speeds escalation; incident packet
includes fresh BPM. Child Mode (parent control): visible monitoring,
auto chain + silent rescue forced on, lower Iris risk thresholds.
Women Mode unchanged: control stays with her. Phone+watch test pending.

## 3.0.0 (versionCode 26) - Iris Monitor
Risk bands GREEN/YELLOW/ORANGE/RED fuse impact, fall, inactivity, struggle, route stop/deviation, check-in miss and battery. ORANGE/RED alert ALL guardians in parallel with a pre-filled incident packet. Watch Me (15 min): no check-in escalates. Honest risk line on Home; score is a heuristic, not proof of attack.

## 2.9.0 (versionCode 25) - Silent Rescue Engine

Scenario: user cannot say "help" (mouth covered, hit, knocked down,
phone in pocket). No voice needed:
- **Impact + inactivity:** hard impact >3g (no free-fall needed) starts a
  discreet 20s countdown; no cancel + no movement -> automatic SOS
  guardian chain. Sustained movement (got up) cancels silently.
- **Struggle pattern:** sustained erratic jerks start a Guardian Call
  check; silence escalates to takeover.
- **Duress PIN:** second PIN that looks like it cancels (screen says
  stood down) while the alert secretly stays active and guardians keep
  being contacted. Set safe + duress PINs in More (stored hashed).
- **Journey check-in miss:** expected arrival + 5 min with no check-in
  alerts guardians automatically, once per journey.
- **Honest armed status:** Home Iris card states exactly what is armed /
  not armed / may-not-be-armed (stale heartbeat), never false "protected".
Heuristics only; runs while monitoring is visibly on. Phone test pending.

## 2.5.0 (versionCode 21) - safer escalation + reliability (AI team)

- **Automatic escalation opt-in, OFF by default** (More -> Privacy &
  voice trigger, with warning): a blind 30s timer can interrupt a
  guardian who actually answered, and Android cannot reliably tell
  whether a human picked up. Default is the big manual
  **Call next guardian** button (lock-screen takeover + Home).
  Opt-in ON restores guardian 1 -> 2 -> 3 every 30s.
- **Persisted incident/escalation state:** takeover id/start commit to
  disk immediately; an escalation snapshot (next guardian, deadline,
  last attempt, ack/stand-down) is saved on every step and restored
  after process death/reboot with an honest resume timeline line.
- **Heartbeat armed health:** monitoring service writes a heartbeat
  every 15s; Home shows Monitoring healthy / may-be-dead with
  **Tap to re-arm** instead of falsely claiming armed.
- **Honest statuses, separate counts:** prepared/opened (not sent) vs
  sent/placed (delivery not confirmed) vs acknowledged are never
  merged. Call placed != answered; WhatsApp opened != sent.
- **Private notification, truthful wording:** lock screen still shows
  only neutral "SafeNet / Open SafeNet"; unlocked shade says what is
  really on (Journey listening / location sharing / contacting
  guardians / safe check). No secret/hidden/invisible claims.

## 2.4.0 (versionCode 20) - guardian escalation chain

- **Why guardian 2 was never called:** takeover placed exactly one SIM
  call (guardian 1) and then only repeated SMS/audit cycles.
- **Fix:** guardian 1 call -> no acknowledgement in 30s -> Iris
  automatically calls guardian 2 -> guardian 3 ... in priority order.
  Acknowledgement or stand-down stops the chain; manual "No answer"
  moves on immediately. Timeline + Home status show chain progress.
  Reassurance now starts only after the whole chain was called.
- **WhatsApp:** WhatsApp gives SafeNet no official API to send directly
  to a registered user, so the cure is a prepared (pre-filled) message
  per guardian in the chain (More toggle, on by default) - one tap on
  Send in WhatsApp. Optional accessibility auto-send remains consent-only.
- Honest limit: Android cannot reliably tell SafeNet whether a human
  answered a SIM call, so the chain runs on acknowledgement, not on
  guessed call state. Direct-call consent + CALL_PHONE permission make
  each chain call hands-free; without them the dialer opens pre-filled.

## 2.3.0 (versionCode 19) - AI-team policy/safety changes (demo-safe)

- Lock-screen notifications: `VISIBILITY_SECRET` + neutral public version
  ("SafeNet / Open SafeNet") on monitoring, fall, Guardian Call and
  takeover notifications — no incident details on the lock screen.
- `FLAG_SECURE` on MainActivity + GuardianCallActivity: sensitive
  screens cannot be screenshotted/recorded or previewed in Recents.
- Location honesty: every fix shows its age; fixes 5+ min old are
  marked "STALE — not live" (Home + full map).
- Guardian add requires consent checkbox (guardian agreed to emergency
  contact/location). Clear voice-consent text in More.
- Emergency disclaimer + Call 112 card on Home; disclaimer also in
  More privacy summary and footer. SafeNet never guarantees delivery.
- In-app Privacy summary (location/mic/notifications/screenshots/
  guardians/WhatsApp/data) and Delete all data (confirm dialog, stops
  monitoring, wipes phone data, signs out).
- Practice guarantee banner in tutorial + Test Center: nothing is sent.
- Reassurance shows factual status only (acknowledged / call placed /
  queued-not-confirmed), never "help is coming".
- Map attribution always visible: © OpenStreetMap contributors ·
  OpenFreeMap · MapLibre. WhatsApp prepared message stays primary;
  optional accessibility auto-send carries an explicit warning.

## 2.2.0 (versionCode 18) - QS tile, widget, trigger safety

- Quick Settings SOS tile + home-screen SOS widget: one tap starts
  Iris takeover without opening the app (add tile via QS edit;
  widget via long-press home screen).
- Duplicate-trigger protection: repeated triggers within 60s / during
  an active incident do not create duplicate incidents or re-dispatch.
- Owner voice is a confidence signal only - it never blocks SOS.
  Non-owner/uncertain voice still opens a Guardian Call check;
  tap/PIN always work.
- WhatsApp prepared message is the primary path; accessibility
  auto-send remains optional, explicit-consent only.
- Clear incident status line (active / acknowledged / stood down).

## 2.1.0 (versionCode 17) - neutral notification, Journey-only listening

- Ongoing notification is neutral: "SafeNet" / "SafeNet - Journey
  active" - no listening/guardian/fall wording for onlookers.
- Wake-phrase listening runs only during Safe Journey by default;
  Guardian Mode alone uses no microphone (no green dot), while fall
  detection and gestures still work. More -> Privacy & voice trigger ->
  "Always wake listening" re-enables always listening with a warning.
- No volume muting; on-device recognizer still preferred.

## 2.0.1 (versionCode 16) — notifications never silenced

- **Volume muting removed completely:** SafeNet never changes any
  stream volume; phone notifications never go silent because of
  SafeNet. Wake listening prefers the on-device speech recognizer
  (API 31+, no beep, offline) when the phone offers it, otherwise
  the regular recognizer with longer sessions + silence backoff.
  Only the wake phrase activates; other speech is ignored.

## 2.0.0 (versionCode 15) — core freeze
- **Custom gestures (More → Custom gestures):** triple-tap handle
  on/off, shake SOS, volume-down double/long press (accessibility key
  filter, single press still lowers volume), floating handle
  size/side/height, 60s practice mode (no alert), HyperOS setup steps
  (Autostart, No battery restrictions, Accessibility, Full-screen).
  Honest limit: some HyperOS builds block key events with screen off.
- **UI contrast pass:** WCAG-AA-targeted text pairs light/dark,
  >=48dp touch targets, animated cards, watermark overlap removed.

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

### APK signing — why updates now install over the old app

Android only updates an app in place when the new APK has the **same package
name, a higher versionCode, and the same signing key**. Earlier GitHub debug
builds could get a fresh temporary debug key, so the phone refused to update
over the installed app.

From 1.2.1, GitHub Actions signs every APK with one permanent SafeNet
keystore. The keystore and passwords live only in GitHub Secrets
(`SAFENET_KEYSTORE_BASE64`, `SAFENET_KEYSTORE_PASSWORD`, `SAFENET_KEY_ALIAS`,
`SAFENET_KEY_PASSWORD`) — never in this repo. `app/build.gradle.kts` reads
them from environment variables; a local build without them still works with
the normal debug key.

**One-time note:** the first permanently-signed APK may not install over an
older temporary-debug-signed install (signature mismatch). If Android refuses,
uninstall the old SafeNet once, install the new APK, and log in again. After
that, every update installs over the old app and your data stays.

**Keep a private backup of the keystore + passwords.** If they are lost, no
future APK can update the installed app; users would have to uninstall first.

## What works in this build

- **1.2.0 prototype UI + map**: refreshed Home with the in-app OpenStreetMap,
  Iris control timeline, and a **hands-free setup checklist** that shows exactly
  which setup steps are done (guardians, permissions, Guardian Mode, battery
  unrestricted, full-screen alerts, plus optional accessibility triple-tap,
  default assistant and SMS fallback).
- **Fuzzy Hindi/English voice matching**: "madad", "help", "bachao" and safe
  answers ("main theek hoon" / "I am safe") are recognised even when the speech
  recogniser spells them differently ("maddad", "madat", "bachaao", "halp"),
  in romanised Hindi, English and Devanagari (मदद / बचाओ / मैं ठीक हूँ).
  "Not safe" / "theek nahi hoon" / ठीक नहीं हूँ are never read as safe.
- **Fall → Iris takeover dispatch**: after a suspected fall, a 30-second
  countdown asks "are you safe?"; a safe answer cancels, "madad" fires
  immediately, and no answer means Iris takes over automatically and contacts
  **all guardians in priority order**, cycling until one acknowledges —
  acknowledgement stops further contacting.
- **Triple-tap SOS**: three taps within 1.5 seconds (in-app target, and via the
  optional accessibility service) trigger SOS without speaking.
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
- **Automatic SMS/voice/push alerts** to guardians need the SMS/telephony provider,
  Firebase (FCM) and Supabase Edge Functions. Until that provider is connected,
  Iris auto-call and server-sent SMS/voice alerts are **`provider_pending`**:
  the dispatch sequence, audit timeline and escalation are real, but no
  provider call is placed and the app never shows a fake "calling/connected"
  state. What works today: direct SMS from the user's own phone during a
  takeover **only** when both the Android SMS permission and the in-app
  SMS-fallback consent are on (normal SMS charges apply, delivery is not
  confirmed), otherwise a queued one-tap SMS intent, plus one-tap
  call/WhatsApp/SMS fallback buttons.
- **Guardian acknowledgement from their phones** needs guardian invite acceptance
  (sign up with the invited number) + push. Backend tables/policies already exist.
- **Google login is in Testing mode**: only test users added in Google Cloud can sign in
  until the consent screen is published with a privacy policy.
- **Evidence vault** is local-only and not yet encrypted cloud storage.
- **Wake-phrase listening** uses the phone's speech-recognition service while the
  visible monitoring notification is on. On most phones that recogniser
  **needs internet** (offline Hindi/English recognition depends on the
  language packs installed on the phone), it may beep, and Android / the phone
  maker can stop background microphone access **when the screen locks** or
  battery optimisation kills the service — even with battery set to
  Unrestricted, some makers (Xiaomi, Vivo, Oppo, Samsung) also need their
  autostart / "allow background activity" setting for SafeNet. It is a helpful
  extra, **not a guaranteed always-on hotword** like the built-in assistant;
  test it on your own phone with the screen locked (voice test below), and
  keep triple-tap / the SOS button / 112 as fallbacks. The ring/pendant
  wearable is a future phase.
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

## Exact setup steps (1.2.0 hands-free protection)

Do these in order. The **Hands-free setup** checklist on Home turns each step
green as you finish it. Steps 1–6 are essential; 7–9 are optional extras.
Menu names vary a little by phone maker — the Android Settings search bar
(top of Settings) finds every screen named below.

### 1. Add guardians first
Circle tab → add at least 2–3 guardians with correct mobile numbers, in
priority order (1 = contacted first). Iris contacts **all** of them in that
order during a takeover and stops when one acknowledges.

### 2. Permissions
Home → **Grant location, mic & notification permission** → **Allow** each one:
- **Location**: choose **Precise** and **While using the app** (monitoring runs
  as a visible foreground service you start; SafeNet does not ask for
  background location).
- **Microphone**: Allow (Guardian Call answers + wake phrase).
- **Notifications**: Allow (monitoring, fall countdown, lock-screen alerts).
- **SMS** (optional, asked separately): only needed for direct SMS from your
  phone during a takeover, together with the in-app SMS-fallback consent
  (More → Privacy). Without both, SMS is queued as a one-tap send instead.

### 3. Guardian Mode (voice trigger + fall detection)
More → Privacy → set your trigger phrase (default "SafeNet madad") → Save →
turn on **Voice trigger consent** and/or **Fall detection consent** →
**Start fall / wake-phrase monitoring**. Confirm the visible SafeNet
monitoring notification appears — if it is not visible, monitoring is not
running. Consent alone does not arm protection; the service must be running.
Stop anytime from the notification's **Stop monitoring** action or
More → Stop monitoring. If you enabled Guardian Mode, it restarts after a
reboot/app update only while a consent is still on.

### 4. Battery unrestricted
Android Settings → **Apps → SafeNet → Battery → Unrestricted**
(some phones: App battery usage → Allow background usage → Unrestricted).
The checklist's **Open** button jumps to this screen. On Xiaomi/Vivo/Oppo/
Samsung phones, also allow **Autostart** / "allow background activity" for
SafeNet if that option exists, or the maker may still kill monitoring.

### 5. Full-screen / lock-screen alerts
- Android Settings → **Apps → SafeNet → Notifications** → turn notifications
  **on**, and set **Lock screen** to show SafeNet notifications.
- Android 14+: Android Settings → **Apps → SafeNet → Full-screen
  notifications** → **Allow**. Without this, the fall countdown / Guardian
  Call screen may only appear as a heads-up notification over the lock screen
  instead of opening full-screen. SafeNet never dismisses your secure lock;
  the alert shows over it and you can answer without unlocking.

### 6. Voice test (do this before relying on it)
1. Start Guardian Mode (step 3), keep the phone near you, screen on.
2. Say your phrase clearly: **"SafeNet madad"** (or मदद / बचाओ / "help").
   A help phrase goes straight to takeover; a neutral phrase first asks
   "Are you safe?" — answer **"main theek hoon"** (safe, stands down) or
   **"madad"** (help). Silence also alerts your circle.
3. Repeat with the **screen locked**, then once with **internet off**.
   Note honestly what your phone does: many recognisers need internet, and
   some phones stop listening when locked (see Honest limits). If locked/
   offline voice fails on your phone, triple-tap (step 7) and the SOS button
   are your reliable triggers.
4. Fall test: do NOT drop your phone. The detector needs free-fall + hard
   impact + stillness, so a gentle toss onto a bed may not trigger — that is
   expected. When it does trigger, you get a 30-second countdown: tap or say
   "I am safe" to cancel; no answer = Iris takeover dispatch to all guardians.

### 7. Accessibility triple-tap (optional)
Android Settings → **Accessibility → Installed apps → SafeNet** → turn it
**On** → **Allow** on the confirmation screen. Then **triple-tap** (three
quick taps within about 1.5 seconds) triggers SOS without speaking. The
accessibility service is only for this trigger; turn it off in the same
screen anytime. If SafeNet is not listed under Installed apps, that build
does not include the accessibility service yet — use the in-app triple-tap
target / SOS button instead.

### 8. Default assistant (optional)
Android Settings → **Apps → Default apps → Digital assistant app → SafeNet**
(some phones: Settings → Apps → Choose default apps → Assist app). Then the
phone's assistant gesture (usually long-press Home, or long-press Power on
some phones) opens SafeNet instead of the built-in assistant. This replaces
your current assistant for that gesture — switch back in the same screen
anytime. If SafeNet is not offered as a choice, that build does not include
the assistant role yet.

### 9. Map + offline area, dispatch check
- Home → your location card shows the OpenStreetMap. Tap **Download current
  area** once on Wi-Fi; status shows tiles/MB cached. Test offline: airplane
  mode → reopen Home → map still shows your area. **Clear** removes the cache.
- Dispatch check with family only: Guardian Call → "Madad". The incident card
  lists the dispatch queue per guardian in priority order; auto-call shows
  **provider_pending** (honest — no provider call is placed yet). Use the
  Call / WhatsApp / SMS fallbacks and mark **No answer** / **Answered**;
  marking Answered stops further contacting.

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
- [ ] Hands-free setup checklist on Home: each finished step turns green;
      battery Unrestricted + full-screen notifications allowed
- [ ] Voice answers: "madad" / मदद / बचाओ → help; "main theek hoon" /
      मैं ठीक हूँ → safe stand-down; "theek nahi hoon" → help, never safe
- [ ] Triple-tap (3 taps within ~1.5 s) → SOS; accessibility service on/off
      in Settings → Accessibility → Installed apps → SafeNet
- [ ] Default assistant set to SafeNet → assistant gesture opens SafeNet
      (or note that the option is not offered on this build/phone)
- [ ] Fall countdown: "I am safe" cancels; no answer → Iris takeover
      contacts all guardians in priority order; Answered stops the rest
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
  domain/IncidentLogic.kt  L1–L4 escalation, Guardian Call, fuzzy Hindi/English/
                           Devanagari voice answers, fall takeover decision,
                           guardian dispatch sequence + ack-stop (unit-tested)
  domain/StandoutLogic.kt  Pure logic: OSM tiles, fall detector, fuzzy wake
                           phrase, dispatch escalation, inline map HTML
  domain/HandsFreeLogic.kt Triple-tap detector + setup checklist status
  domain/UpdateLogic.kt    AppVersion constant (1.2.0 / code 3) + version.json parsing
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


## 1.7.0
Discreet/silent mode default ON, reassurance call, tutorial, offline map pack export/import (Drive), Google Maps alternative. No billing.

## 1.8.0
Real map via MapLibre Android SDK 13.8.0 (OpenGL variant, open source) +
OpenFreeMap Liberty style — free, no API key, no billing. Google Maps
offline data is proprietary and cannot be reused. Location marker, trail,
zones, safe points, zoom/centre controls, MapLibre offline region download
for the current area; raster tile-pack Drive export/import kept as backup.
Style-failure fallback panel + Open in Google Maps. Discreet mode, tutorial
and reassurance call unchanged.


## 1.9.0
Owner-voice enrollment (record phrase 3x, on-device profile only, speaker
check not bank-grade biometrics, other voices ignored, tap/PIN fallback);
automated Iris reassurance call screen 25s after guardian call placed with
no acknowledgement/stand-down (discreet silent default); WhatsApp auto-send
with explicit consent + accessibility Send tap (UI mismatch = manual
prefilled fallback); interactive game-like tutorial with practice steps,
progress dots, skip/replay, no real alerts in practice.
