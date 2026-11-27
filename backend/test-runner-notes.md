# Pixel test runner notes

The backend uses Playwright for generated HTML projects:
- loads the discovered HTML entry point,
- captures browser console and page errors,
- discovers buttons and role=button elements,
- attempts a click on up to 30 controls,
- captures a screenshot in backend storage.

Clicking controls can trigger project actions. Run generated projects only in an isolated environment. This runner is not a full visual-regression engine and does not prove every game mechanic works.

For Android native apps, use a dedicated emulator runner in CI and project-specific instrumentation tests. Pixel must label that category NOT TESTED if no runner is attached.
