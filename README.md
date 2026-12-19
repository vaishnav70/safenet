# SafeNet — Native Android App (Real App, v1)

Real native Android app for SafeNet. **Not a prototype, not a web wrapper, no demo mode.**
Kotlin + Jetpack Compose, package `com.vaishnav.safenet`.

> Your voice. Your safety. Help on the way.

## What works in this build

- **Opening animation**: SafeNet logo (S-arc), safety ring, name + slogan (~2 seconds), then login/home.
- **Login**: Continue with Google (Supabase OAuth, returns via `com.vaishnav.safenet://login-callback`),
  Continue with phone OTP (wired to Supabase phone auth; shows an honest message until the SMS
  provider is enabled), email login for testing, and a **Call 112 button visible before login**.
- **Session**: tokens encrypted with AndroidKeyStore (AES-GCM); profile fetched/upserted after login
  (profile row is auto-created by a database trigger).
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
- **Voice trigger listening** has consent + phrase settings; always-on hotword detection
  and the ring/pendant wearable are future phases. Guardian Call works by tap today.
- SafeNet supports the user and her circle; **it does not replace 112**.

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
  service/JourneyService.kt Foreground monitoring service (visible notification, Stop)
  ui/Theme.kt              Minimal teal theme, large text, high contrast
app/src/test/...           Unit tests for incident logic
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
