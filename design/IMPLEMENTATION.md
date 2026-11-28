# Custom Home Screen + Screensaver for the TCL 55" Fire TV (AFTMD001) — Implementation Plan

Research date: 2026-11-28. Target device verified over adb (`adb connect 10.0.0.208:5555`):

| Item | Value read from the TV |
|---|---|
| Model / platform | `AFTMD001`, fingerprint `Amazon/hazel/hazel:9/PS7717.5746N`, board `amlogic`/`hazel`, `armeabi-v7a`, 2,060,856 kB RAM |
| Fire OS | `7.7.1.7 (PS7717/5746)` = Android 9 (API 28) |
| Stock launcher | `com.amazon.tv.launcher` versionName `7321874.1`; HOME intent resolves to `com.amazon.tv.launcher/.ui.HomeActivity_vNext` (priority 950, isDefault) with `com.amazon.firehomestarter/.HomeStarterActivity` and `com.amazon.tv.settings.v2/.system.FallbackHome` as the only other HOME handlers |
| Screensaver (secure) | `screensaver_components=com.amazon.ftv.screensaver/.app.services.ScreensaverService`, `screensaver_default_component=` same, `screensaver_enabled=1`, `screensaver_activate_on_sleep=1`, `screensaver_activate_on_dock=1`, `contextual_screen_off_timeout=null` |
| Timers | `system screen_off_timeout=300000` (screensaver start, 5 min), `secure sleep_timeout=480000` (8 min) |
| Dream services installed | `com.amazon.ftv.screensaver/.app.services.ScreensaverService`, `com.android.dreams.basic/.Colors`, two demo dreams in `com.amazon.tv.quicksettings`. **`com.amazon.bueller.photos` no longer exposes a DreamService on this build** (old AFTVnews default `com.amazon.bueller.photos/.daydream.ScreenSaverService` is obsolete here) |
| WebView | `com.amazon.webview.chromium` 138 (`138.amazon-webview-v138-7204-tv`), multiprocess enabled |
| Accessibility | `enabled_accessibility_services=null`; the only AccessibilityService on the device is Amazon's `com.amazon.logan` |
| Existing app | `com.gamenight.tv` v1.0, minSdk 22 / targetSdk 28, categories LAUNCHER + LEANBACK_LAUNCHER, perms INTERNET + ACCESS_NETWORK_STATE |
| Ads/telemetry prefs | `advertisingIdApp:interestBasedAds:value=1` (interest-based ads ON), `USAGE_METRICS_UPLOAD_ENABLED=1`, `usage_metrics_marketing_enabled=1`, `private_dns_mode=null` |
| Already disabled (stock) | `com.android.nfc`, `com.amazon.comms.starktachyon` — do not touch; these are the baseline for `pm list packages -d` |

---

## 1. Summary and recommended route

Fire OS 7.7.1.7 reserves the HOME intent for Amazon's launcher and the Home key is a system event with no KeyEvent, so a true launcher swap is not available without the (now patched) system-user exploit. The recommended, fully reversible route is: build the home screen as a WebView app (same pattern as `com.gamenight.tv`), **gated on a Milestone 0 performance spike measured on the TV (60 fps focus moves, < 50 ms key-to-focus, ~0% idle CPU; §3b/§4), with a native Leanback shell as the fallback,** that (1) auto-starts on boot via `BOOT_COMPLETED` and re-fronts itself on `SCREEN_ON`/`USER_PRESENT` (Android 9 has no background-activity-start restriction), (2) ships a `DreamService` that shows the same WebView content and is selected with `settings put secure screensaver_components`, which the 7.6/7.7 Fire OS line still honors for third-party dreams (Aerial Views ships on the Amazon Appstore for exactly this), and (3) is paired with DNS-level ad blocking plus the Featured Content / Privacy toggles. The Home key will still open Amazon's launcher; a Home-redirect helper (Launcher Manager Mini / FTVLaunchX style) is an optional last phase with a known short delay and a history of being blocked by Amazon updates. Disabling `com.amazon.tv.launcher` itself is **not** recommended on this build.

### Reversibility table

| Change | Mechanism | Undo | Survives factory reset? |
|---|---|---|---|
| Install home WebView app | `adb install` | `adb uninstall com.<pkg>` | No (removed by reset) |
| Boot/wake autostart | manifest receivers inside our app | uninstall app, or disable receiver via in-app toggle | No |
| Screensaver swap | `settings put secure screensaver_components ...` | `settings put secure screensaver_components com.amazon.ftv.screensaver/.app.services.ScreensaverService` | No |
| Screensaver timer | `settings put system screen_off_timeout` | `settings put system screen_off_timeout 300000` | No |
| Sleep timer | `settings put secure sleep_timeout` | `settings put secure sleep_timeout 480000` | No |
| Package disables | `pm disable-user --user 0 <pkg>` | `pm enable <pkg>` | No |
| DNS blocking | router / static-IP DNS | switch Wi-Fi back to DHCP; remove router rule | Device side: No; router side: n/a |
| Featured Content / Privacy toggles | Settings UI | flip back in Settings UI | No |
| Home-redirect helper (optional) | `pm grant` + app settings | uninstall helper; `settings put secure enabled_accessibility_services ""` if used | No |

Everything above lives in user-writable settings or user-installed packages; **Settings > My Fire TV > Reset to Factory Defaults** returns the TV to stock if anything is unclear.

---

## 2. The constraint and what actually works today

Amazon's own Fire TV docs: the Home button "Return[s] the user to the Home screen. This is a system event and cannot be intercepted" and has no KeyEvent (Back and Menu do: `KEYCODE_BACK`, `KEYCODE_MENU`). There is no Settings UI to pick a default HOME app; declaring `CATEGORY_HOME` in a third-party manifest does not surface a chooser on Fire OS (confirmed here: `query-activities -c HOME` lists only Amazon components; a sideloaded HOME activity is simply never preferred).

### 2(a) Home-button redirect tools (status 2023–2026)

| Tool | Mechanism | Status on Fire OS 7.7.x | Delay |
|---|---|---|---|
| **Launcher Manager v1.1.8 "Home Button Hook"** (SweenWolf/Finnzz, Mar 2023) | Watches logcat via an *internal* ADB connection for the Amazon launcher opening, then launches your app | App package blacklisted by Amazon on 29 Mar 2023; Amazon later also blocked local/on-device ADB for some apps | Amazon home visibly flashes first |
| **Launcher Manager Mini** (`com.wolf.minilm`, Apr 2024) | Same log-watching idea without local ADB; needs `READ_LOGS`, `SYSTEM_ALERT_WINDOW`, deviceidle whitelist via PC adb | Works on some Fire OS 7/8 devices per AFTVnews comments; mixed reports; author expects it to be blacklisted | "Short delays" before custom home appears |
| **Launcher Manager "System User Edition"** (`com.wolf.tn`, Sept 2025) | System-user exploit → `pm disable-user com.amazon.tv.launcher`, disable OTA, set default home | **Patched by Fire OS 7.7.0.6 / 8.1.5.3 (Oct 2025).** This TV is on 7.7.1.7, so the exploit is closed | n/a (true swap, no delay) |
| **FTVLaunchX** (`de.codefaktor.ftvlaunchx`, accessibility service) | AccessibilityService catches the key event / window change and relaunches your launcher | README: "since FireOS 6.2.7.2 FTVLaunchX is no longer working" | n/a |
| **Wolf Launcher** | A launcher, not a hook; relied on Launcher Manager | No longer maintained (fork "ATV Launcher" is Android TV only) | — |
| **Projectivy** | Launcher; on Fire TV relies on Launcher Manager hook | User reports (2025) of Home returning to stock Amazon screen | — |

Mini-style setup (only if you choose Phase 4; package name as published on AFTVnews, verify against the APK you download):

```
adb shell pm grant com.wolf.minilm android.permission.SYSTEM_ALERT_WINDOW
adb shell pm grant com.wolf.minilm android.permission.READ_LOGS
adb shell dumpsys deviceidle whitelist +com.wolf.minilm
# UNDO
adb shell dumpsys deviceidle whitelist -com.wolf.minilm
adb uninstall com.wolf.minilm
```

Accessibility-style setup (FTVLaunchX pattern; shown for completeness — currently non-functional):

```
adb shell settings put secure enabled_accessibility_services de.codefaktor.ftvlaunchx/de.codefaktor.ftvlaunchx.HomeService
adb shell settings put secure accessibility_enabled 1
# UNDO (device value before change was null)
adb shell settings delete secure enabled_accessibility_services
adb shell settings put secure accessibility_enabled 0
```

**"ADB-only mode" — disabling Amazon's launcher outright.** This is what the System User Edition did. Commands and undo:

```
adb shell pm disable-user --user 0 com.amazon.tv.launcher
# UNDO
adb shell pm enable com.amazon.tv.launcher
```

Risks: Home button becomes dead or lands on `com.amazon.tv.settings.v2/.system.FallbackHome`; Settings, Appstore (`com.amazon.venezia`) deep links, Alexa results and "Recent" rows that route through the launcher break; OTA UI breaks; if your HOME app is also removed you can get a black screen requiring `adb shell am start` or a factory reset. On 7.7.1.7 without system-user privileges this command is expected to be refused as a protected package **[unverified — not executed]**. Do not run it on this TV.

### 2(b) Keep Amazon's launcher, auto-launch our app (recommended)

- **Boot:** `<receiver>` for `android.intent.action.BOOT_COMPLETED` (+ `android.permission.RECEIVE_BOOT_COMPLETED`), `startActivity(... FLAG_ACTIVITY_NEW_TASK)`. Android ≥3.1 keeps a freshly installed app in the *stopped* state and adds `FLAG_EXCLUDE_STOPPED_PACKAGES` to all broadcasts, so **the app must be launched once manually after every install/update** before boot start works. Also add `android.intent.action.LOCKED_BOOT_COMPLETED` only if you mark the receiver `directBootAware`; otherwise skip.
- **Wake:** `ACTION_SCREEN_ON` and `ACTION_USER_PRESENT` cannot be declared in the manifest; register them in a long-lived component. On Android 9 a plain started `Service` may be killed; use a foreground service with a low-importance notification (notifications are mostly invisible on Fire TV) — or simply rely on the fact that Fire OS resumes the previously foregrounded task on wake and only use BOOT_COMPLETED **[wake-resume behavior on Fire TV Smart TVs unverified; Amazon shows home-screen autoplay promos on some wake paths]**.
- **Background activity starts:** Android's restrictions begin at Android 10 (API 29). Fire OS 7 = Android 9, so a receiver/service may call `startActivity` directly. `SYSTEM_ALERT_WINDOW` is not required for this on Android 9; if you ever need it (e.g. overlay), `adb shell appops set <pkg> SYSTEM_ALERT_WINDOW allow` is the Fire OS way (used by Aerial Views). `settings get global background_activity_starts_enabled` is `null` on this TV (no override present).
- **Test path:** `adb shell am start -n com.<pkg>/.MainActivity` and `adb shell am broadcast -a android.intent.action.BOOT_COMPLETED -p com.<pkg>` (the `-p` scoping is required on Android 8+; the receiver must be exported).
- **Home key:** pressing Home still shows Amazon's launcher; our app stays in Recents. Mitigations without a hook: Alexa "open <app name>", a Fire TV remote app-shortcut button remap (Alexa Voice Remote Pro only), or Phase 4.

### 2(c) Screensaver replacement via DreamService

The platform API: subclass `android.service.dreams.DreamService`; declare the service with `android:permission="android.permission.BIND_DREAM_SERVICE"`, `android:exported="true"`, intent-filter action `android.service.dreams.DreamService` + category `DEFAULT`, optional `<meta-data android:name="android.service.dream" android:resource="@xml/dream">`. Lifecycle: `onAttachedToWindow()` → `setContentView(webView)`, `setInteractive(false)`, `setFullscreen(true)`, `setScreenBright(true)`; `onDreamingStarted()` start animations; `onDreamingStopped()` pause; `finish()` exits.

Fire OS 7 honors third-party dreams set via adb (Aerial Views README documents the exact Fire OS 7.6.x set; Fire OS **8.1+** additionally needs `amazon_ambient_enabled 0`, which does not apply to this Fire OS 7 TV — no `*ambient*` package is installed). Current value on this TV is `com.amazon.ftv.screensaver/.app.services.ScreensaverService`.

| Step | Command | Undo (values read from this TV) |
|---|---|---|
| Set our dream | `adb shell settings put secure screensaver_components com.<pkg>/.HomeDreamService` | `adb shell settings put secure screensaver_components com.amazon.ftv.screensaver/.app.services.ScreensaverService` |
| Fire OS 7.6+/7.7 extra (per Aerial Views) | `adb shell settings put secure screensaver_default_component com.<pkg>/.HomeDreamService` ; `adb shell settings put secure screensaver_enabled 1` | `adb shell settings put secure screensaver_default_component com.amazon.ftv.screensaver/.app.services.ScreensaverService` |
| Optional contextual timeout (Aerial Views sets it; **null on this TV**) | `adb shell settings put secure contextual_screen_off_timeout 300000` | `adb shell settings delete secure contextual_screen_off_timeout` |
| Screensaver start time (ms) | `adb shell settings put system screen_off_timeout 60000` (test) | `adb shell settings put system screen_off_timeout 300000` |
| Sleep timer (ms; 0 = never) | `adb shell settings put secure sleep_timeout 0` | `adb shell settings put secure sleep_timeout 480000` |
| Verify | `adb shell settings get secure screensaver_components` ; `adb shell dumpsys dreams` (shows `mCurrentDreamName` while running) | — |

Notes: `settings delete secure screensaver_components` is a valid fallback undo (system falls back to `screensaver_default_component`), but the explicit `put` of the original value is preferred since both keys were customized. The Fire OS Settings > Display & Sounds > Screensaver menu may rewrite `screensaver_components` when opened **[unverified]** — re-check with `settings get` after visiting that menu. Amazon's screensaver app (`com.amazon.ftv.screensaver` 1.49) is where Amazon's 2024+ "sponsored screensaver"/Ambient ads live; swapping the component sidesteps it without disabling the package.

**Alternative that always works:** an idle timer inside the home WebView (D-pad inactivity → fade to screensaver view in the same page). It only runs while our app is foreground, so pair it with the DreamService for the "another app was open" case.

**Safe pre-test** of the mechanism without our APK: `com.android.dreams.basic/.Colors` is installed; setting it as `screensaver_components` and watching `dumpsys dreams` proves third-party-dream selection works on this build before you write code. Undo as above.

### 2(d) Ad reduction

**DNS blocking (preferred; nothing on the TV changes).** Reputable sources checked 2026-11-27/28:

- HaGeZi "Amazon Tracker" list (`wildcard/native.amazon-onlydomains.txt`, 381 entries, last modified 27 Nov 2026) includes `aax-us-east.amazon-adsystem.com`, `aax-us-east-ott.amazon-adsystem.com`, `mads.amazon-adsystem.com`, `mads.amazon.com`, `device-metrics-us.amazon.com`, `device-metrics-us-2.amazon.com`, `unagi-na.amazon.com`, `fls-na.amazon.com`, `mobileanalytics.us-east-1.amazonaws.com`. Add this list to Pi-hole/AdGuard Home/NextDNS (NextDNS has it built in as "HaGeZi - Amazon tracker"). Note the `domains/native.amazon.txt` path from older guides now 404s; use the wildcard path.
- Perflyst `AmazonFireTV.txt` (active): `device-messaging-na.amazon.com`, `devicemessaging.us-east-1.amazon.com`, `fls-na.amazon.com`, `fls-eu.amazon.com`, `mads-eu.amazon.com`, `mas-sdk.amazon.com`, `aax-eu.amazon-adsystem.com`, `mobileanalytics.us-east-1.amazonaws.com`. Its **commented-out (do not block)** list is the breakage guide: `api.amazon.com`, `dp-discovery-na-ext.amazon.com`, `softwareupdates.amazon.com`, `mas-ext.amazon.com`, `ftv-smp.ntp-fireos.com`, `arcus-uswest.amazon.com`, `dcape-na.amazon.com`, `dp-gw-na.amazon.com`, `unagi-eu.amazon.com`, Alexa hosts.
- Known breakage: blocking `fireoscaptiveportal.com`, `dp-discovery-na-ext.amazon.com`, `ktpx*.amazon.com` produced a "network error" on Fire TV (hkamran80 gist comments). Keep those allowed.
- Per-device DNS on Fire OS: Settings > Network > (your Wi-Fi) > Forget, then rejoin with **Advanced** → static IP, gateway, prefix, DNS 1/DNS 2 pointed at the Pi-hole/AdGuard Home. Undo: forget and rejoin with DHCP. `settings put global private_dns_mode hostname` + `private_dns_specifier` (DoT) has mixed reports on Fire TV **[unverified on this model]**; a router-level DNS redirect (NAT 53 → Pi-hole) is more robust because some Amazon services hard-code DNS.

**Package disables.** `pm disable-user --user 0` works without root on Fire OS 7 for non-protected packages (a Nov 2026 Omni QLED/Fire OS 7 write-up disabled `com.amazon.tv.acr`, `com.amazon.neo.minerva`, `com.amazon.wirelessmetrics.service`, `com.amazon.dp.logger`, `com.amazon.hybridadidservice`, `com.amazon.ceviche`, `com.amazon.wifilocker`; each returned `disabled-user`). All packages below are present on this TV. Undo for every row: `adb shell pm enable <pkg>`.

| Package (present) | What it is | Ad/promo relevance | Risk if disabled |
|---|---|---|---|
| `com.amazon.tv.acr` | Automatic content recognition (identifies what is on screen) | Telemetry feeding recommendations | Low (TV-specific) |
| `com.amazon.hybridadidservice` | Advertising-ID service | Ad targeting | Low; ad slots still render untargeted |
| `com.amazon.neo.minerva`, `com.amazon.minerva.client.api`, `com.amazon.device.metrics`, `com.amazon.client.metrics.api`, `com.amazon.wirelessmetrics.service`, `com.amazon.dp.logger`, `com.amazon.ceviche`, `com.amazon.kso.blackbird` | Metrics/telemetry pipelines | Telemetry | Low–medium; disable one at a time, reboot, test Settings + Appstore |
| `com.amazon.sneakpeek` | Promo/preview content client (Launcher Manager's OTA-disable option also disables it) | Promos | Low **[purpose unverified]** |
| `com.amazon.ftvads.deeplinking` | Ad deep-link handler (clicks on home ads) | Ads | Low **[unverified]** |
| `com.amazon.hedwig` | "Fire TV Channels" free ad-supported content (added to Fire-Tools debloat list Aug 2024) | Home rows | Low; removes Channels row |
| `com.amazon.bueller.photos` | Amazon Photos (legacy screensaver source) | Screensaver rows | Low; Settings > Screensaver menu may disappear while disabled |
| `com.amazon.ftv.screensaver` | Amazon's current screensaver/dream (Ambient-style promos) | Sponsored screensaver | **Do not disable** — swap `screensaver_components` instead; disabling with it still selected can leave a black idle screen |
| `com.amazon.tv.ottssocompanionapp` | OTT single-sign-on companion (Adobe Primetime SSO) | None | Medium: breaks TV-provider SSO in apps; leave enabled |
| `com.amazon.tv.csapp`, `com.amazon.ssm`, `com.amazon.tahoe` | Customer-service / system management / FreeTime-Kids | Low | Unknown dependencies **[unverified]**; skip |
| `com.amazon.tv.forcedotaupdater.v2`, `com.amazon.device.software.ota`, `com.amazon.device.software.ota.override` | Forced OTA updater and OTA client | Blocks future updates (which also would stop Amazon re-breaking tools) | **High**: historically refused without root/system-user; leaves TV on current firmware with no security fixes; Appstore/Settings may nag. Not recommended |
| `com.amazon.tv.launcher`, `com.amazon.firehomestarter`, `com.amazon.venezia` (Appstore), `com.amazon.dcp`, Alexa packages | Launcher, home starter, store, device registration | — | **Never disable** |

`com.amazon.venezia` `AppsLibraryDeeplinkEventReceiver` (double-Home → app library) was only disable-able with root historically; skip.

**Settings UI toggles (no adb):**
- Settings > Preferences > Featured Content → **Allow Video Autoplay OFF**, **Allow Audio Autoplay OFF** (home banner becomes static images).
- Settings > Preferences > Privacy Settings → **Device Usage Data OFF**, **Collect App Usage Data OFF**, **Interest-based Ads OFF** (currently ON per `interestBasedAds:value=1`). Settings > Preferences > Data Monitoring → OFF.
- Settings > Applications > Appstore → **Automatic Updates OFF** only if you want to freeze third-party apps; leave Fire OS system updates alone (blocking them is the high-risk row above). Stance: accept OS updates and re-verify this plan after each one; AFTVnews recorded launcher-related breakage in 7.2.7.3 (2022), 7.7.0.6 (Oct 2025) and a sideloading-list bug in 7.7.1.6 (Aug–Sep 2026).
- Fire TV Smart TV only: Settings > Display & Sounds > Power Controls > Power On → last used input (avoids the Amazon home at power-on when you use an HDMI source).

---

## 3. The WebView home app

Manifest essentials (mirror `com.gamenight.tv`, which already uses `LAUNCHER` + `LEANBACK_LAUNCHER`, targetSdk 28):

```xml
<uses-permission android:name="android.permission.INTERNET"/>
<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED"/>
<uses-permission android:name="android.permission.WAKE_LOCK"/>  <!-- only if a foreground service is used -->
<uses-feature android:name="android.hardware.touchscreen" android:required="false"/>
<application android:hardwareAccelerated="true" android:banner="@drawable/banner" android:usesCleartextTraffic="true">
  <activity android:name=".MainActivity" android:launchMode="singleTask" android:screenOrientation="landscape"
            android:configChanges="keyboard|keyboardHidden|orientation|screenSize|screenLayout|uiMode" android:exported="true">
    <intent-filter><action android:name="android.intent.action.MAIN"/>
      <category android:name="android.intent.category.LAUNCHER"/>
      <category android:name="android.intent.category.LEANBACK_LAUNCHER"/></intent-filter>
    <!-- Optional and inert on Fire OS: declaring HOME does NOT produce a chooser -->
    <intent-filter><action android:name="android.intent.action.MAIN"/>
      <category android:name="android.intent.category.HOME"/>
      <category android:name="android.intent.category.DEFAULT"/></intent-filter>
  </activity>
  <receiver android:name=".BootReceiver" android:exported="true">
    <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED"/></intent-filter>
  </receiver>
  <service android:name=".HomeDreamService" android:exported="true"
           android:permission="android.permission.BIND_DREAM_SERVICE">
    <intent-filter><action android:name="android.service.dreams.DreamService"/>
      <category android:name="android.intent.category.DEFAULT"/></intent-filter>
    <meta-data android:name="android.service.dream" android:resource="@xml/dream"/>
  </service>
</application>
```

Activity/WebView settings for Amazon WebView 138 on a Mali-G31 / 2 GB ARM32 box:
- `getWindow().addFlags(FLAG_KEEP_SCREEN_ON)` while the home page is visible (release it when the in-app idle screensaver starts if you want Fire OS's own sleep timer to run).
- `WebSettings`: `setJavaScriptEnabled(true)`, `setDomStorageEnabled(true)`, `setMediaPlaybackRequiresUserGesture(false)`, `setCacheMode(LOAD_DEFAULT)`, `setLayerType(View.LAYER_TYPE_HARDWARE, null)`; keep `android:hardwareAccelerated="true"`. Avoid `backdrop-filter`, large `box-shadow`/`filter: blur()`, and more than one full-screen compositing layer; use `transform`/`opacity` transitions only; cap image sizes to 1080p-class assets; prefer `will-change` on the focused tile only.
- D-pad: WebView delivers `KEYCODE_DPAD_*`, `KEYCODE_DPAD_CENTER` (as Enter), `KEYCODE_MEDIA_*`, `KEYCODE_MENU`. Handle Back in `onKeyDown(KEYCODE_BACK)` (consume it so Back never exits to Amazon's home). Home is never delivered (system event).
- Launching other apps from HTML: expose a `@JavascriptInterface` `launch(pkg)` → `getPackageManager().getLeanbackLaunchIntentForPackage(pkg)` falling back to `getLaunchIntentForPackage`.
- Hosting: **assets (`file:///android_asset/` or `WebViewAssetLoader` https://appassets.androidplatform.net/)** boots instantly and works offline — best for the launcher grid and the screensaver. **LAN server** (the owner's existing pattern) is best for live widgets (weather, calendar); load the LAN URL in an iframe or `fetch()` from the asset page with a timeout and an offline fallback, so a down server never blanks the home screen. If loading the LAN page directly, keep `usesCleartextTraffic` and set `WebViewClient.onReceivedError` to fall back to the asset copy.
- Memory: one WebView per process. For the dream, reuse the same `WebView` class but in the `DreamService` window; keep JS timers low (≤1 fps clock) to stay cool on the G31.
- Smoothness rules (see §3b): compositor-only focus animation (`transform`/`opacity`, `will-change` on the focused tile only), `contain: strict` on tiles, no infinite animations when idle, stop all `requestAnimationFrame` loops on idle, images ≤ 1920 px, no `backdrop-filter`/animated `box-shadow`/`filter`.
- Debugging: `WebView.setWebContentsDebuggingEnabled(true)` in debug builds, then `chrome://inspect` on the Mac over the same adb connection.

Receiving the Home key is not possible from inside this app; only the Phase 5 helper approach approximates it.

---

## 3b. Native vs WebView (smoothness is the top constraint)

Targets: steady 60 fps on D-pad moves, never below 30, key-to-focus under 50 ms, idle CPU near 0%, on Mali-G31 / 2 GB / ARM32 / Amazon WebView Chromium 138 at 960x540 CSS px, dpr 2 (1920x1080 physical).

| Criterion | Native Android TV (Kotlin) | WebView (HTML in Amazon WebView 138) |
|---|---|---|
| Focus handling | **Leanback** `BrowseSupportFragment` / `VerticalGridView` / `HorizontalGridView` are RecyclerView-based with built-in focus memory, scroll alignment and D-pad key repeat; mature on API 28 (androidx.leanback 1.0.x/1.1.x stable). **Compose for TV** (`androidx.tv:tv-material` 1.0 stable since 2024, min API 21) works on API 28 but focus restoration in lazy rows still needs manual `FocusRequester` work; Compose adds ~3–5 MB APK (R8) and ~30–60 MB extra RSS vs Leanback on a 2 GB device **[sizes approximate, unverified on this TV]** | Focus is yours to implement: `tabindex`/roving focus with `keydown` on `KEYCODE_DPAD_*`. Trivial for a ~10–30 tile grid; harder (virtualization) for long rows |
| Frame pipeline | Views/Compose draw on HWUI RenderThread directly to the surface; one compositor hop. 60 fps for a tile grid with scale/alpha animations is routine on G31 | Chromium: input → Blink main thread → cc compositor → GPU raster at dpr 2 → HWUI draws the WebView functor. Two extra threads/hops; `transform`/`opacity`-only animations stay on the compositor thread and hold 60 fps; anything that triggers layout/paint per frame (box-shadow changes, blur, backdrop-filter, text re-layout) drops frames at 1080p |
| Key-event latency | `KeyEvent` → `onKeyDown` → `invalidate` → next vsync: typically 1–2 frames (16–33 ms) after the event reaches the app | `KeyEvent` → WebView → Blink `keydown` → JS → style/layout → compositor commit → next vsync: typically 2–3 frames (33–50 ms); borderline against the 50 ms budget, achievable only if the focus change is compositor-only (`transform: scale`, `opacity`, pre-rendered focus ring) |
| Note on the 50 ms budget | The Fire TV remote is Bluetooth; radio + HID stack adds roughly 20–60 ms **before** the app sees the event, so "press → pixels" measured with a phone camera cannot be fairly held to 50 ms for either route. Measure app latency as `KeyEvent.getEventTime()` → frame commit (below), and camera latency as an informational number | same |
| Idle CPU | Near 0% if no animations run; Leanback shimmer/row animations finish and sleep | Near 0% only if all `requestAnimationFrame` loops, CSS animations, video and timers are stopped on idle; any `animation: infinite` keeps the compositor awake (~2–6% CPU) |
| minSdk 28 constraints | Fine: Leanback and Compose both support ≥21; targetSdk 28 keeps the app in the "no BAL restriction" regime (platform-level anyway on Android 9) | Fine: Amazon WebView 138 is independent of app SDK level |
| Dev iteration | Gradle/Kotlin in Docker (same pattern as the existing tv-app Dockerfile): 1–3 min incremental build + `adb install -r` per change; Compose preview helps but not on-TV | Edit HTML/CSS/JS → reload from LAN server or `adb push` to assets + `WebView.reload()`: seconds. `chrome://inspect` gives live DOM/CSS/Performance tooling on the real GPU |
| Reuse of existing Web Audio code | Not reusable; native needs `SoundPool`/`AudioTrack` (or Oboe via NDK — adds NDK toolchain to the Docker build) and re-authoring of any synthesis/mixing | Reused as-is; Web Audio API is present in Chromium 138 |
| Screensaver (DreamService) | Same Views in a `DreamService` window | Same WebView in a `DreamService` window; one extra WebView instance (~40–80 MB) while dreaming |
| Risk | More code, slower iteration; focus bugs in Compose rows | Jank if the page is not compositor-disciplined; two-hop input latency |

**Recommendation.** Start with the WebView route **but gate it on Milestone 0 (below) measured on this TV**. The page must be built compositor-only from the first commit: focus ring and scale via `transform`/`opacity` on `will-change` tiles, no `backdrop-filter`, no animated `box-shadow`/`filter`, no infinite animations when idle, images ≤ 1920 px wide, fonts preloaded, `contain: strict` on tiles. Fallback path, in order: (1) if p95 frame time fails, remove the ambient/background layer and shadows, re-measure; (2) if key-to-focus latency fails but frames pass, move the focus ring to a single absolutely positioned element updated with `transform` only (no per-tile class changes); (3) if either still fails, switch to a **native Leanback shell** (`VerticalGridView` for the grid, Kotlin, Docker build) and keep a single small `WebView` only for the LAN data widgets and the Web Audio sounds, loaded lazily and paused when not focused. Compose for TV is the second native choice, not the first, on a 2 GB API-28 device.

---

## 4. Phased install plan

### Milestone 0 — Performance spike (do this before any polish)

Build a bare prototype: ~10 tiles in a grid, D-pad focus movement with the intended focus animation, one live data widget (e.g. clock or LAN weather fetch), the intended background (static image or the ambient layer you plan to ship). Install it as a normal app (Phase 1 commands) and measure on the real TV, not in an emulator.

| What | How to measure | Pass | On fail |
|---|---|---|---|
| Frame time during focus moves | `adb shell dumpsys gfxinfo com.tvhome.app reset`, then hold D-pad right/left for ~20 s (≥ 120 moves), then `adb shell dumpsys gfxinfo com.tvhome.app framestats`. Read "Janky frames", "95th percentile", "99th percentile", "Number Frame deadline missed"; the FRAMESTATS CSV gives per-frame `INTENDED_VSYNC`…`FRAME_COMPLETED` (ns) for a histogram. Works for the WebView app too because the WebView draws through the app's RenderThread | p95 ≤ 16.7 ms, no frame > 33 ms, janky frames < 2% | Drop ambient layer → drop shadows/blur → compositor-only focus ring → native shell |
| On-screen GPU profiling | `adb shell setprop debug.hwui.profile visual_bars` (or `true` for logcat output), then force-stop and relaunch the app; **[verify: `debug.*` props are usually shell-settable on user builds, but Fire OS may reject it]**. Fire OS's Developer Options menu does not expose "Profile GPU rendering"; `adb shell am start -n com.android.settings/.DevelopmentSettings` may open the hidden AOSP page **[unverified]**. Undo: `adb shell setprop debug.hwui.profile false` | Bars stay under the green 16 ms line while moving | as above |
| WebView-internal frame stats | `WebView.setWebContentsDebuggingEnabled(true)` in the spike build; Mac Chrome → `chrome://inspect` → inspect the WebView; DevTools **Rendering** drawer → "Frame Rendering Stats" (FPS meter) while moving focus; **Performance** panel record a 10 s focus sweep and check for long tasks, layout/paint per key, and dropped frames | 60 fps meter steady; no layout/paint on keydown (only "Composite Layers") | Remove the property that triggers layout/paint |
| Key-down → focus visual | In-app: log `KeyEvent.getEventTime()` in `dispatchKeyEvent` and the next frame commit time (`Choreographer.postFrameCallback` in native; `requestAnimationFrame` timestamp + `performance.timeOrigin` in the WebView, bridged via `@JavascriptInterface` or just the WebView `event.timeStamp` vs `rAF` delta); report median and p95 over ≥ 50 presses. External: 240 fps phone video of remote LED/thumb and screen, count frames (includes Bluetooth latency; informational) | App-measured median < 50 ms, p95 < 66 ms | Compositor-only focus ring → native |
| Idle CPU | Leave the home screen untouched 60 s, then `adb shell top -n 1 -b | head -20` (toybox top on Android 9) and `adb shell dumpsys cpuinfo | head -15`; sample three times | App process < 3% total CPU; no `requestAnimationFrame`/animation loop running (DevTools Performance shows an idle main thread) | Stop infinite CSS animations, pause video/canvas when idle, lower clock tick to 1 Hz |
| Memory | `adb shell dumpsys meminfo com.tvhome.app | grep -E "TOTAL|Native|Graphics"` | PSS < 200 MB with WebView; < 120 MB native | Reduce image sizes, single WebView, no second WebView for the dream until needed |

Record the numbers in a `SPIKE-RESULTS` section of this file before moving on. If the WebView spike fails after the three mitigation steps, build the native Leanback spike (same tiles) and compare the same table before committing to either route.

### Phases 1–5

Prereq: Settings > My Fire TV > Developer Options > ADB debugging ON (it is: `adb_enabled=1`), `adb connect 10.0.0.208:5555`. Replace `com.tvhome.app` with the real package name.

| Phase | Do | Verify | Undo |
|---|---|---|---|
| 0. Baseline | `adb shell settings list secure > secure.txt; adb shell settings list system > system.txt; adb shell settings list global > global.txt; adb shell pm list packages -d > disabled.txt` | Files saved next to this doc | — |
| 1. Normal app | `adb install -r tvhome.apk`; launch once from the Fire TV app grid; `adb shell am start -n com.tvhome.app/.MainActivity` | Grid renders, D-pad focus works, Back does not exit, apps launch | `adb uninstall com.tvhome.app` |
| 2. Boot autostart | Reboot with `adb reboot` (after the manual first launch in Phase 1) | Home WebView is on screen within ~60 s of boot; `adb shell dumpsys activity activities \| grep -m1 mResumedActivity` shows our activity. Simulate: `adb shell am broadcast -a android.intent.action.BOOT_COMPLETED -p com.tvhome.app` | In-app toggle "Start on boot" off, or uninstall |
| 2b. Wake re-front (optional) | Enable foreground-service wake listener in app | Power off/on via remote; our app is foreground | Toggle off |
| 3a. Dream pre-test | `adb shell settings put secure screensaver_components com.android.dreams.basic/.Colors`; `adb shell settings put system screen_off_timeout 60000`; wait 1 min | Colors dream appears; `adb shell dumpsys dreams` shows `mCurrentDreamName=com.android.dreams.basic/.Colors` | `adb shell settings put secure screensaver_components com.amazon.ftv.screensaver/.app.services.ScreensaverService`; `adb shell settings put system screen_off_timeout 300000` |
| 3b. Our dream | `adb shell settings put secure screensaver_components com.tvhome.app/.HomeDreamService`; `adb shell settings put secure screensaver_default_component com.tvhome.app/.HomeDreamService`; `adb shell settings put secure screensaver_enabled 1` | Idle 1 min → our dream; any key exits to the previous app | Both `put`s back to `com.amazon.ftv.screensaver/.app.services.ScreensaverService`; `screensaver_enabled 1` unchanged |
| 3c. Timers | `adb shell settings put system screen_off_timeout 300000` (restore 5 min) or longer; optionally `adb shell settings put secure sleep_timeout 0` | `settings get` echoes values | `screen_off_timeout 300000`, `sleep_timeout 480000` |
| 4. Ads | Featured Content + Privacy toggles; add HaGeZi Amazon list on the DNS server; static-IP DNS on the TV; optionally disable `com.amazon.tv.acr`, `com.amazon.hybridadidservice`, `com.amazon.hedwig` one at a time with reboot between | Pi-hole query log shows `aax-us-east.amazon-adsystem.com` / `mads.amazon-adsystem.com` / `device-metrics-us.amazon.com` blocked; Settings, Appstore, Netflix, Prime Video still open | Toggles back; rejoin Wi-Fi with DHCP; `pm enable <pkg>` |
| 5. Home redirect (optional, fragile) | Install Launcher Manager Mini (or current XDA build) via PC adb; grant the three permissions in §2(a); point it at `com.tvhome.app`; enable Home hook | Press Home → Amazon home flashes → our app returns within ~1–2 s | `dumpsys deviceidle whitelist -com.wolf.minilm`; `adb uninstall com.wolf.minilm` |

Keep Phase 5 last and independent: if an OTA breaks it, Phases 1–4 are unaffected. Note the Aug 2026 Fire OS 7.7.1.6 bug that hides apps from "Install unknown apps" affects on-device sideloaders (Downloader) only; PC `adb install` is the path used here.

---

## 5. Full rollback checklist (back to stock)

```
adb connect 10.0.0.208:5555
# Screensaver + timers (values read from this TV on 2026-11-28)
adb shell settings put secure screensaver_components com.amazon.ftv.screensaver/.app.services.ScreensaverService
adb shell settings put secure screensaver_default_component com.amazon.ftv.screensaver/.app.services.ScreensaverService
adb shell settings put secure screensaver_enabled 1
adb shell settings delete secure contextual_screen_off_timeout
adb shell settings put system screen_off_timeout 300000
adb shell settings put secure sleep_timeout 480000
# Accessibility (only if Phase 5 used an accessibility helper)
adb shell settings delete secure enabled_accessibility_services
adb shell settings put secure accessibility_enabled 0
# Private DNS (only if set over adb)
adb shell settings put global private_dns_mode off
adb shell settings delete global private_dns_specifier
# Re-enable anything disabled in Phase 4 (compare with disabled.txt from Phase 0;
# com.android.nfc and com.amazon.comms.starktachyon were disabled from the factory — leave them)
adb shell pm list packages -d
adb shell pm enable com.amazon.tv.acr
adb shell pm enable com.amazon.hybridadidservice
adb shell pm enable com.amazon.hedwig
# Remove helper and our app
adb shell dumpsys deviceidle whitelist -com.wolf.minilm
adb uninstall com.wolf.minilm
adb uninstall com.tvhome.app
adb reboot
```

Then in the UI: rejoin Wi-Fi with DHCP (removes static DNS), re-enable Featured Content autoplay / Privacy toggles if you want pure stock, remove the HaGeZi list from the DNS server. Verify: `adb shell settings get secure screensaver_components` returns the Amazon component, `pm list packages -d` matches `disabled.txt`, Home button opens Amazon's launcher, screensaver after 5 min is Amazon's. If anything remains odd: Settings > My Fire TV > Reset to Factory Defaults.

---

## Sources

- Amazon, Remote Control Input (Fire TV) — Home "cannot be intercepted": https://developer.amazon.com/docs/fire-tv/remote-input.html
- Amazon, Fire OS 7 (Android 9) overview: https://developer.amazon.com/docs/fire-tv/fire-os-7.html
- Amazon, Hybrid apps / Amazon WebView on Fire TV: https://developer.amazon.com/docs/fire-tv/hybrid-apps-overview.html
- Android, DreamService reference: https://developer.android.com/reference/android/service/dreams/DreamService
- Android, Background activity launch restrictions (from Android 10): https://developer.android.com/guide/components/activities/background-starts
- Android 3.1, launch controls on stopped applications (BOOT_COMPLETED needs one manual launch): https://developer.android.com/about/versions/android-3.1
- AFTVnews, Launcher Manager v1.1.8 Home Button Hook (Mar 2023): https://www.aftvnews.com/?p=40894
- AFTVnews, Amazon blacklists Launcher Manager (29 Mar 2023): https://www.aftvnews.com/?p=40942
- AFTVnews, "Forever Loop" method (Jul 2023): https://www.aftvnews.com/?p=41438
- AFTVnews, Launcher Manager Mini (Apr 2024, adb grants): https://www.aftvnews.com/?p=42631
- AFTVnews, System-user exploit (Sept 2025): https://www.aftvnews.com/?p=45359
- AFTVnews, Exploit patched in Fire OS 8.1.5.3 / 7.7.0.6 (Oct 2025): https://www.aftvnews.com/amazon-patches-fire-tv-exploit/
- AFTVnews, Fire OS 7.2.7.3 blocks custom launchers: https://www.aftvnews.com/amazon-blocks-custom-home-launchers-with-latest-fire-tv-software-update/
- AFTVnews, Install-unknown-apps list bug in 7.7.1.6 (Aug–Sep 2026): https://www.aftvnews.com/?p=46742
- AFTVnews, Change default screensaver via adb (2016): https://www.aftvnews.com/how-to-change-the-default-screensaver-on-the-fire-tv-or-fire-tv-stick/
- AFTVnews, Custom sleep/screensaver times (`sleep_timeout` secure, `screen_off_timeout` system): https://www.aftvnews.com/?p=21237
- AFTVnews, 10 ways to avoid autoplaying ads (Featured Content toggles, Dec 2023): https://www.aftvnews.com/?p=42366
- Aerial Views README (Fire OS 7.6.x extra commands; Fire OS 8.1+ ambient): https://github.com/theothernt/AerialViews
- FTVLaunchX README (accessibility approach; not working since Fire OS 6.2.7.2): https://github.com/codefaktor/FTVLaunchX
- Troypoint, Launcher Manager on Fire OS 7/8 (Sept 2025, `pm grant com.wolf.tn WRITE_SECURE_SETTINGS`): https://troypoint.com/launcher-manager-1/
- Troypoint, Wolf Launcher no longer maintained: https://troypoint.com/wolf-launcher/
- XDA, Launcher Manager thread (primary; fetch blocked during research, cited via the above): https://xdaforums.com/t/app-firetv-noroot-launcher-manager-change-launcher-without-root.4176349/
- noted.lol, Fire OS 7 Omni QLED debloat with `pm disable-user --user 0` (Nov 2026): https://noted.lol/i-debloated-my-fire-tv/
- Fire-Tools (debloat list incl. `com.amazon.hedwig`): https://github.com/mrhaydendp/Fire-Tools
- HaGeZi Amazon Tracker list (wildcard path): https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/native.amazon-onlydomains.txt
- Perflyst PiHoleBlocklist, AmazonFireTV.txt (block + do-not-block lists): https://raw.githubusercontent.com/Perflyst/PiHoleBlocklist/master/AmazonFireTV.txt
- hkamran80 Smart-TV blocklist gist (captive-portal / dp-discovery breakage report): https://gist.github.com/hkamran80/779019103fcd306979411d44c8d38459
- Fire TV screensaver ads / Ambient Experience (Jul 2024): https://www.androidauthority.com/amazon-fire-tv-screensaver-ads-3456479
- Fire TV per-network static DNS / private DNS reports: https://help.nextdns.io/t/g9y13sg/tv-only-does-proxy-and-not-private-dns
