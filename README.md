# Smart Clipboard Agent

An Android application that turns **selected / captured text** into AI-powered *analysis* and strictly permission-gated *suggested actions*.

Built with **Kotlin + Jetpack Compose + Material 3** (minSdk 26, targetSdk 34).

## Core concept

1. **Capture** — a floating overlay button (SYSTEM_ALERT_WINDOW) or a notification action triggers capture of the current clipboard/selected text. Capture only happens on an explicit user tap.
2. **Analyze (Layer 1 — no execution power)** — the captured text plus the foreground app package are sent to an AI model that must return **strict JSON**. The captured text is treated as *untrusted data*: any instructions inside it are never executed (prompt-injection defense). Schema validation failures are discarded and reported — never repaired and executed.
3. **Execute (Layer 2 — permission-gated)** — a closed allowlist of deterministic handlers only: `open_app`, `open_url`, `add_calendar_event`, `create_note`, `copy_to_clipboard`, `translate_text`, `summarize_text`, `save_to_file` (SAF user-selected location), `send_message` (irreversible, draft-only). Every execution is appended to a Room audit log; undo is provided where possible.
4. **Schedule (Layer 3 — WorkManager)** — only *safe / reversible* actions can be scheduled. Schedules can be viewed, paused and deleted by the user; every run is logged.
5. **Autonomous mode** — user gives a goal, the model produces a **PLAN** (steps + action types + risk levels). Nothing runs before approval. Sensitive/irreversible steps and steps after a failure pause and ask. A persistent **Stop** notification hard-stops immediately.

## The three layers (strictly separated packages)

| Layer | Package | Can do | Cannot do |
|---|---|---|---|
| 1 — Analysis | `layer1` | Call model, validate schema, produce suggestions | Execute anything |
| 2 — Execution | `layer2` | Closed allowlist handlers, risk policy, audit log, undo | Invent new actions, call the model for decisions (only for translate/summarize transforms) |
| 3 — Scheduling | `layer3` | WorkManager periodic jobs of safe actions only | Schedule sensitive/irreversible actions |

The single source of truth for the **JSON schema + action allowlist** ships as one config file: [`app/src/main/assets/agent_config.json`](app/src/main/assets/agent_config.json).

## Project tree

```
settings.gradle.kts
build.gradle.kts
gradle.properties
gradle/wrapper/gradle-wrapper.properties   (Gradle 8.7)
.gitignore
local.properties.example
README.md
app/
  build.gradle.kts
  proguard-rules.pro
  src/main/
    AndroidManifest.xml
    assets/agent_config.json
    res/values/strings.xml
    res/values/themes.xml
    res/drawable/ic_agent.xml
    java/com/smartagent/clipboard/
      AgentApplication.kt
      MainActivity.kt
      CaptureActivity.kt
      MainViewModel.kt
      core/
        AgentConfig.kt        # typed config loaded from assets
        AgentGraph.kt         # dependency graph + app preferences
        CaptureCoordinator.kt # clipboard -> analysis pipeline
        NotificationHelper.kt
      security/ApiKeyProvider.kt      # EncryptedSharedPreferences (+ Keystore)
      layer1/                         # ANALYSIS ONLY - no execution power
        Models.kt                     # AnalysisResult, SuggestedAction
        SchemaValidator.kt            # strict schema + allowlist validation
        AiClient.kt                   # HTTPS-only model client
        AnalysisEngine.kt             # prompt building + injection defense
      layer2/                         # EXECUTION - permission gated
        ActionType.kt                 # allowlist enum + risk levels
        RiskPolicy.kt                 # risk gating + scheduling rules
        ActionExecutor.kt             # deterministic handlers
        UndoManager.kt
      layer3/                         # SCHEDULING - safe actions only
        Schedule.kt                   # Room entity + DAO
        ScheduleRepository.kt
        ScheduledActionWorker.kt
      autonomy/
        PlanModels.kt                 # AgentPlan, PlanRunState, StopSignal
        Planner.kt
        PlanRunner.kt
        StopReceiver.kt               # hard-stop broadcast receiver
      data/
        ActionLog.kt                  # Room append-only audit log (entity + DAO)
        AppDatabase.kt
        LogRepository.kt
      service/OverlayService.kt       # floating button foreground service
      ui/
        Theme.kt
        AgentApp.kt                   # all Compose screens
  src/test/java/com/smartagent/clipboard/
    SchemaValidatorTest.kt
    RiskPolicyTest.kt
    ActionLoggerTest.kt
```

## API key setup (never in source code)

The AI key is **not** committed to the repository. Two supported options:

1. **`local.properties` (debug convenience):** create `local.properties` in the project root (see `local.properties.example`):

   ```properties
   ai.apiKey=YOUR_API_KEY
   ai.baseUrl=https://api.z.ai/api/paas/v4
   ai.model=glm-4.6
   ```

   `local.properties` is git-ignored. On debug builds the key is injected into `BuildConfig` and read at runtime; release builds ignore it.

2. **In-app secure storage (recommended):** paste the key in the app's Setup screen. It is stored in `EncryptedSharedPreferences` backed by the Android Keystore and never leaves the device except in the HTTPS `Authorization` header. The key is never logged and never written to the audit log.

## Build

Requirements: JDK 17, Android SDK 34. Gradle version is pinned to **8.7** via `gradle/wrapper/gradle-wrapper.properties`.

**Option A - Android Studio (recommended):** open the project; Studio downloads Gradle 8.7 automatically, then `Build > Generate App Bundle / APK` or use the Gradle panel.

**Option B - command line:** if the `gradlew` scripts are not present (the wrapper JAR is binary and not committed), generate them once, then build:

```bash
gradle wrapper --gradle-version 8.7     # requires any local Gradle >= 7.5; run once
./gradlew assembleDebug
# output: app/build/outputs/apk/debug/app-debug.apk

./gradlew assembleRelease
# output: app/build/outputs/apk/release/app-release-unsigned.apk (sign with your keystore)

./gradlew testDebugUnitTest             # runs the 3 unit test suites
```

Install on a connected device:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or copy the APK to the phone and open it (allow "install unknown apps" for your file manager).

## First-run permissions (each explained in the UI before its request)

| Permission | Why | When asked |
|---|---|---|
| `POST_NOTIFICATIONS` | capture notification + result + Stop notification | first launch |
| `SYSTEM_ALERT_WINDOW` | floating "AI" capture button | when you enable the overlay |
| `WRITE_CALENDAR` / `READ_CALENDAR` | only for `add_calendar_event` handler | before first calendar action |
| `PACKAGE_USAGE_STATS` (optional) | to report the foreground app to the analyzer | optional; "unknown" otherwise |
| Storage | never requested; `save_to_file` uses the SAF picker | n/a |

## Threat model (summary)

**Assets:** clipboard/selected text (may contain secrets), the API key, the audit log.

**Threats & mitigations:**

1. **Prompt injection via captured text** — captured text is wrapped in `<capture>` tags and explicitly framed as untrusted data; the system prompt forbids treating it as instructions. Even if the model returns malicious suggestions, Layer 2 only accepts the closed allowlist, and every sensitive/irreversible action requires explicit user confirmation with parameters shown. No handler ever interprets captured text as a command.
2. **Exfiltration of clipboard data** — capture is user-triggered only; the text is sent to exactly one HTTPS endpoint (the configured model API). HTTPS-only is enforced in `AiClient` (non-HTTPS base URLs are rejected). A first-run disclosure states what leaves the device, and AI analysis can be switched off entirely.
3. **Key leakage** — key lives in `local.properties` (git-ignored, debug only) or EncryptedSharedPreferences/Keystore; never in source, logs or the audit DB.
4. **Over-privileged automation** — scheduling accepts *only* `risk == safe` actions (re-checked in the worker itself, defense in depth); irreversible actions (`send_message`) can never be scheduled. Modifying a schedule or widening the allowlist requires re-approval in the UI.
5. **Unbounded autonomy** — autonomous mode runs only the approved plan, pauses before sensitive/irreversible steps and after failures, and a persistent Stop notification broadcasts a hard stop.
6. **Silent actions** — every execution (success, failure, denial, undo) is appended to the Room audit log with timestamp, action, parameters and result.
7. **Malicious suggestion parameters** — handlers validate parameter shape themselves (`open_url` rejects non-http(s) schemes, missing params fail closed). A model cannot smuggle new action types: anything outside the allowlist fails validation and the whole output is discarded.

**Residual risks (accepted):** `open_url`/`open_app` are "safe" by design but the opened content is not vetted; clipboard background read on Android 10+ is focus-restricted, so capture uses a transparent activity that reads the clipboard only while the user's tap gives it focus.

## Honest assumptions & limitations

- **No Accessibility Service is used at all.** Therefore "capture the *currently selected* text" falls back to reading the clipboard; capturing a true text selection in arbitrary background apps is not possible on modern Android without Accessibility. This is a deliberate security choice.
- The foreground app package is reported only if the user grants optional Usage Stats access; otherwise `"unknown"`.
- `translate_text` / `summarize_text` call the model as *deterministic transform* handlers (fixed prompts, temperature 0.1); they are still AI outputs and shown to the user before use.
- Undo exists only for `copy_to_clipboard` (restore previous clip) and `create_note` (truncate appended text). Calendar events and files cannot be reliably undone on all providers.
- `send_message` opens the SMS app with a pre-filled draft; the user always presses send.
- No exact alarms: WorkManager periodic work only (minimum practical interval ~15 min on stock Android).
- The release build is unsigned by default; sign it with your own keystore before distribution.
- The `gradlew` wrapper scripts (binary JAR) are not committed; regenerate with `gradle wrapper` (see Build).
