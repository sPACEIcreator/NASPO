# NASPO — Native Android AI Project Studio

This is a source project, not a precompiled APK. It contains a native Android client, a multi-agent backend, project storage, persistent task records, notifications, optional email reports, a Playwright web-project test runner, and a GitHub Actions Android build.

## The five agents
- **Nova** coordinates the task and acceptance criteria.
- **Oracle** researches implementation choices and risks.
- **Atlas** creates and repairs project files.
- **Sentinel** compares the result to the original request and checks files.
- **Pixel** runs available automated checks and reports PASS / FAIL / NOT TESTED.

Agents are role-based model calls, not separate conscious beings. They share a task record and the original requirements.

## Online and offline modes
- Online: configure an OpenAI-compatible provider on the backend.
- Offline: configure `NASPO_LOCAL_AI_URL` to a local OpenAI-compatible inference server reachable by the Android phone (for example, a local server on the same device/network). This is a real local-network/offline-provider route, but **this repository does not bundle a language model or inference runtime**. A model must be installed separately and the local endpoint must be running. Without it, offline mode falls back to explicit local templates and reports that AI reasoning is unavailable; it never pretends a template is an AI model.
- The Android settings screen has an Online / Offline / Auto selector and endpoint fields.

## Pixel testing
- Web projects: Playwright can launch the generated web project, inspect pages, click visible controls, capture console/page errors, and take screenshots.
- Android projects: backend attempts a Gradle build when a Gradle project is present. Device/emulator UI interaction is **NOT TESTED** unless an Android emulator runner is configured and the project supplies instrumentation tests. Pixel must report this honestly.
- Arbitrary games cannot be reliably tested by source inspection alone. The report distinguishes executed tests from static checks and NOT TESTED items.

## Run backend
1. Install Node.js 20+.
2. `cd backend && npm install`
3. Copy `.env.example` to `.env`, set `AI_API_KEY` and `AI_MODEL`.
4. Optional: set `NASPO_DEVICE_TOKEN`, `NASPO_LOCAL_AI_URL`, SMTP settings.
5. `npm start`

The backend exposes `/health`, `/api/tasks`, `/api/tasks/:id`, `/api/tasks`, `/api/projects`, and `/api/projects/:id`.

## Build Android app
Open the root folder in Android Studio and build the `app` module. Or push to GitHub and run **Actions → Build NASPO Android APK**. Download the `naspo-debug-apk` artifact. This is a debug APK, not a Play Store release.

## Android setup
1. Install the APK.
2. Enter the backend HTTPS URL and device token if configured.
3. Choose a project folder with **Choose project folder** and grant access.
4. Choose Online / Offline / Auto and submit a task.
5. Enable notifications when Android asks.

For offline local inference, configure the local model server URL in Settings. Android's localhost is the phone itself; if the model server is on another device on your Wi-Fi, use that device's LAN address. Keep the endpoint private and use a token on shared networks.

## Email
Email reports are optional. Configure SMTP environment variables on the backend. NASPO does not ask for email credentials inside the Android app.

## Security
- Never put provider API keys in the Android app.
- Use HTTPS for remote backends.
- Set a strong device token.
- Generated code is untrusted. Review it before running or installing.
- The backend restricts generated file paths and file sizes.
- This project does not silently install APKs or bypass Android permission prompts.

## Current boundaries
A full APK is not included because it must be built with Android SDK/Gradle. A hosted model, model weights, SMTP account, and Android emulator are not bundled. Pixel only reports tests it actually executed. For arbitrary native game UI testing, connect a dedicated emulator/device test runner and provide app-specific test hooks.


## Subscription tiers and project limits (preview implementation)
The Android app now includes a Plans screen with these proposed tiers:
- Free: 3 projects; basic offline mode.
- Regular ($4.99/month): 3 projects.
- Essential ($9.99/month): 4 projects.
- Premium ($19.99/month): 8 projects.

The app currently lets a tester switch tiers locally using **Preview this plan**. This is a UI/behavior preview only: it does not charge money, verify a subscription, or grant secure server-side entitlements. The project counter is a local prototype counter that increments when a task is queued; it is not yet a cloud-synchronized project registry and does not yet support freeing a slot by deleting a project.

**Before public release:** integrate Google Play Billing, validate purchases on the backend, enforce plan entitlements server-side, and implement persistent project create/list/delete operations. Do not treat the local plan selector or counter as payment or access control.
