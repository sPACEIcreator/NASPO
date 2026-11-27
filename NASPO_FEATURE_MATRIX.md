# NASPO feature matrix

| Capability | Included in this source | Boundary |
|---|---|---|
| Five coordinated agent roles | Yes | Role prompts coordinated through one task record |
| Online model endpoint | Yes | Provider key must be configured on backend |
| Offline model endpoint | Yes | A local OpenAI-compatible inference server/model must be installed separately |
| Local fallback | Yes | Templates/status only, not generative intelligence |
| Background Android task | Yes | WorkManager; Android battery/network policies apply |
| Save generated files to phone | Yes | User chooses folder and grants access |
| Requirement tracking | Yes | Nova acceptance criteria + Sentinel review |
| Automatic repair pass | Yes | One repair attempt |
| Browser-based Pixel QA | Yes | Playwright; HTML projects only |
| Native game visual QA | Partial | Requires emulator/device runner; otherwise NOT TESTED |
| Task history | Yes | Backend JSON task records and listing endpoint |
| Project archive/history | Yes | Backend stores project files by ID |
| Notifications | Yes | Android task completion/failure |
| Email report | Optional | SMTP settings required |
| APK build | CI workflow | Must run GitHub Actions or build with Android SDK |
| Full model weights bundled | No | Model files are large and device-specific |
| Silent app installation | No | Android security requires user confirmation |
