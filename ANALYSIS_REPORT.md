# DeepwaveSLM4 — Analysis Report: Customer Use Cases & Basic Security Principles

**Date:** 2026-12-02  
**Scope:** Read-only review of the working tree at `/Users/seungwonlee/Documents/GitHub/DeepwaveSLM4` (branch `A1`), plus local verification runs. No application code was changed.

---

## 1. Executive Summary

DeepwaveSLM4 is a **substantial, coherent prototype** of an offline-first, privacy-preserving Small Language Model (SLM) system: a shared harness specification plus working Web, Android, and iOS/iOS-simulator implementations. The strongest achievements are the real on-device inference paths, the structured-output/retry/context-pruning logic, and a "private by default" design (`offlineStrict = true`, no prompt data sent to any server).

It is **not yet a production-ready customer product**. Several headline capabilities are UI-level or routing-only rather than functional (hybrid cloud escalation, real hot-swap warm-up, actual XR app-intent dispatch, concrete Meta Horizon backend), and the most important feature work is still **uncommitted WIP** on a dirty working tree with no project-owned CI.

| Dimension | Assessment |
| --- | --- |
| Ordinary customer use cases | **4 fully met, 4 partially met, 2 not met** (see §4) |
| Basic security principles | **Good privacy baseline**, but 2 high-priority local hardening gaps and several medium gaps (see §5) |
| Release readiness | **Developer/demo preview: yes. General customer release: no** until §6 P0 items are closed. |

---

## 2. What Has Been Achieved (with evidence)

### 2.1 Shared cross-platform contract
- Five-pillar harness architecture and runtime/hardware matrix: `harness-spec/ARCHITECTURE.md:1-43`.
- Wire/protocol schema covering runtimes, presets, tool calls, routing decisions, telemetry, and session snapshots: `harness-spec/schemas/harness-protocol.schema.json:1-187`.
- Meta Horizon OS Unity C# **reference bridge only**: `harness-spec/unity-horizon/DeepwaveHorizonHarness.cs:1-183`.

### 2.2 Web workbench (`DeepwaveSLM8_Web`) — the most complete path
- Real local inference via `@wllama/wllama` WASM with locally bundled assets and local GGUF file loading: `src/harness/providers/wllamaProvider.ts:1-125`, `src/App.tsx:79-101`.
- Zero-download simulator sandbox so an ordinary user can try the whole harness without model weights: `src/harness/providers/simulatorProvider.ts:8-142`, `src/App.tsx:70-77,266-276`.
- Full orchestration: input guardrails, local TF-IDF memory retrieval, deterministic context pruning, streaming generation, JSON Schema validation with local repair retries, deterministic local tools, output guardrails, routing decision, telemetry, and session persistence: `src/harness/orchestrator.ts:132-315`.
- Presets (assistant / extractor / spatial XR / coding), telemetry strip, structured JSON cards, tool traces, session export/reset: `src/App.tsx:109-113,214-221,242-255,301-370,386-423`.
- COOP/COEP headers enable cross-origin isolation for multi-threaded WASM: `vite.config.ts:4-20`.

### 2.3 Android (`DeepwaveSLM7_LocalLLM`)
- Real llama.cpp JNI engine: `lib/src/main/cpp/ai_chat.cpp:39-506`, `lib/src/main/java/com/arm/aichat/internal/InferenceEngineImpl.kt`.
- Video-to-SLM pipeline (2-second keyframes at 512×512 → JSON schema → one deterministic retry → telemetry HUD): `lib/src/main/java/com/arm/aichat/harness/video/VideoSLMHarness.kt:16-125`, `app/.../VideoTaggerScreen.kt:75-169,218-284`.
- Model manager: drag/drop and Downloads discovery, 64 KB header inspection, RAM preflight (`size × 1.35 > available RAM`), atomic copy and SHA-256 catalog, hot-swap UI: `app/.../ModelManagerScreen.kt:70-214,280-441`, `lib/.../models/ModelPreflightAndInspector.kt:20-30`, `lib/.../models/ModelStorageAndHotSwap.kt:33-97`.
- Thermal/memory scheduler and dual-backend contracts: `lib/.../ThermalAndMemoryScheduler.kt`, `lib/.../SlmBackend.kt`.

### 2.4 iOS / visionOS (`DeepwaveSLM9_iOS`)
- Swift 6 `DeepwaveHarnessKit` package (macOS 14+, iOS 17+, visionOS 2+): `DeepwaveHarnessKit/Package.swift:1-34`; engine and backends: `Sources/DeepwaveHarnessKit/HarnessEngine.swift:1-289`, `SLMBackend.swift:1-84`.
- Apple Foundation Models integration where available (`canImport` + OS 26+ availability): `SLMBackend.swift:25-53`, `VideoSLMProviders.swift:18-75`.
- SwiftUI tabs for Video Tagger, Model Manager, and Text Chat: `llama.swiftui/UI/ContentView.swift:11-85`, `UI/ModelManagerView.swift:33-240`, `UI/VideoTaggerView.swift:70-219`.
- Disk-backed session snapshots, model catalog, RAM preflight, atomic SHA-256 install, inbox scanning: `Sources/DeepwaveHarnessKit/HarnessEngine.swift:15-29`, `ModelCatalog.swift`, `ModelStorageAndHotSwap.swift:75-139`.

### 2.5 Work-in-progress status
The working tree is dirty: **278 files changed (2,331 insertions / 7,144 deletions)**, with the harness spec, Web harness sources, Android/iOS harness sources, demo video, and simulator helper largely modified or untracked. This should be treated as active development, not a tagged release.

---

## 3. Verification Performed

| Check | Result | Notes |
| --- | --- | --- |
| Web `npm run lint` | Pass | No lint errors |
| Web `npm test` | **7/7 pass** | Pruning, memory, schema repair, validation, tools, routing, session persistence |
| Web `npm run build` | Pass | 52 modules; ~393 KB JS + two local WASM assets |
| Android `./gradlew :lib:testDebugUnitTest --offline` | **BUILD SUCCESSFUL** | Tasks reported up-to-date; SDK XML version warning only |
| iOS `swift test` | **Blocked by environment** | Local machine has Command Line Tools only; `XCTest` module unavailable (README already states full Xcode is required) |
| iOS `swift run DeepwaveHarnessCLI` | **17/17 checks pass** | Covers pruning, thermal, schema retry, disk sessions, video budget, MP4 sampling, header/preflight/SHA-256, hot-swap, inbox scan |

The iOS CLI suite is the best available automated evidence for the Swift package on this machine. The Android/iOS tests use synthetic headers and simulated providers; they **do not validate real model weights or native inference**.

---

## 4. Ordinary Customer Use-Case Coverage

Status legend: **Met** = usable end to end; **Partial** = UI/logic exists but a key dependency or behavior is simulated; **Not met** = advertised but not implemented.

| # | Ordinary customer use case | Status | Evidence / gap |
| --- | --- | --- | --- |
| 1 | Chat privately with an on-device model in a browser | **Met** | Real WASM GGUF loading and streaming generation (`wllamaProvider.ts`, `App.tsx:79-101`). |
| 2 | Try the product immediately with no multi-GB download | **Met** | Offline Harness Sandbox with deterministic simulator (`App.tsx:266-276`, `simulatorProvider.ts`). |
| 3 | Extract structured data from text / produce spatial intent JSON | **Partial** | Schema validation + repair works (`schemaValidator.ts`, `tools.ts`), but `dispatch_spatial_action` only returns a success object; no real OS App Intent is invoked (`tools.ts:219-232`). |
| 4 | Tag an MP4 video and get structured actions + telemetry | **Partial** | Pipeline and UI exist on both mobile platforms, but real LiteRT video inference needs user-supplied `.litertlm` weights at hard-coded paths (`LiteRTProvider.kt:64-81`) and Apple Foundation Models need iOS 26+ with A18/A19+; otherwise canned simulators are used. |
| 5 | Drag & drop a model, check safety, then hot-swap without restarting | **Partial** | Inspection, RAM preflight, atomic copy, SHA-256, and registry are real; the "10-token warm-up" is simulated (25 ms delay + fixed tokens) on Android (`ModelStorageAndHotSwap.kt:179-201`) and iOS (`ModelStorageAndHotSwap.swift:225-246`). |
| 6 | See performance/privacy telemetry (TTFT, tok/s, thermal, offline mode) | **Met** | Local telemetry recorder and HUD on all platforms (`orchestrator.ts:289-306`, `VideoTaggerScreen.kt:362-401`, `VideoTaggerView.swift`). |
| 7 | Save, restore, and export a session | **Met** | Web `localStorage` session store + JSON export (`sessionStore.ts:25-51`, `App.tsx:156-184`); iOS disk session store. Note: plaintext storage (§5). |
| 8 | Escalate hard requests to the cloud with explicit opt-in | **Not met** | `Hybrid Escalation` only changes a routing label; no cloud HTTP client exists (`guardrails.ts:95-135`, `App.tsx:214-221`). iOS `privateCloudCompute` is likewise a label (`HarnessEngine.swift:220-236`). |
| 9 | Install and run the app as an ordinary user | **Partial** | No packaged binaries or model weights in git; users must clone `llama.cpp`, use Android Studio/Xcode, or supply their own weights (`README.md:51-75`, `.gitignore:23-27`). |
| 10 | Use the harness on Meta Horizon OS | **Not met** | Reference C# bridge only; no concrete Unity/ONNX/LiteRT backend is supplied (`DeepwaveHorizonHarness.cs:42-62`). |

**Customer-facing takeaway:** the offline, private, structured-output experience is real and demonstrable today. The "hybrid cloud", "real zero-restart weight swap", and "XR action execution" claims are aspirational and must be labeled as such in product messaging.

---

## 5. Basic Security Principles Assessment

There is no account/login system, server API, or role model; this is a local single-user tool, so "authorization" is effectively OS file access. No hardcoded API keys, tokens, or passwords were found. `local.properties` contains only a local Android SDK path.

| Principle | Controls in place | Gaps / risks | Severity |
| --- | --- | --- | --- |
| **Privacy by default / data minimization** | `offlineStrict = true` default (`orchestrator.ts:66-75`); all inference is local; no prompt data network calls; no secrets committed. | PII (email/phone) is only *flagged*, not redacted (`guardrails.ts:34-36`); prompts/system prompts, token IDs, and generated pieces are logged by native code (`ai_chat.cpp:53-60,388,399-403,448-451,553-566`) and iOS `LibLlama.swift:67-101`. | Medium |
| **Secure defaults** | Offline-only default; RAM preflight and thermal throttling prevent resource exhaustion. | Android `android:allowBackup="true"` and `largeHeap="true"` (`AndroidManifest.xml:8-15`); iOS `UIFileSharingEnabled` + `LSSupportsOpeningDocumentsInPlace` true (`Info.plist:21-24`) expose app documents/session data via Finder/backups. | Medium |
| **Input validation** | Empty input and 6000-char bound; prompt-injection markers; strict JSON Schema validation with local repair retries; math tool uses an allowlist parser instead of `eval` (`guardrails.ts:13-68`, `schemaValidator.ts:53-172`, `tools.ts:91-147`). | Injection detection covers only three phrases; PII regex is narrow; `ToolRegistry.execute()` does not validate arguments against advertised parameter schemas (`tools.ts:202-295`) — mitigated in the normal orchestrator path because tools are only dispatched after preset schema validation. | Medium |
| **File ingest / path containment** | 64 KB header inspection, RAM preflight, SHA-256 catalog, atomic copy. | **Android display name is unsanitized**: `uri.lastPathSegment` / `OpenableColumns.DISPLAY_NAME` flows into `File(modelsDir, filename)` and `"$filename.tmp..."`, with destination deletion before rename (`ModelManagerScreen.kt:105-134`, `ModelStorageAndHotSwap.kt:33-67`). A provider-controlled name containing separators/`..` can influence paths or overwrite unintended files inside app storage. iOS uses `lastPathComponent` but still allows overwrite by identical name (`ModelStorageAndHotSwap.swift:84-114`). | **High** |
| **Least privilege / attack surface** | Model import uses OS document pickers and Android content intents. | Exported `MainActivity` with `VIEW` filter for `content`/`file` and a `SEND` filter for `*/*` (`AndroidManifest.xml:20-44`) is broader than the model-file use case; model weights are untrusted native-parser input (llama.cpp). | Medium |
| **Supply-chain integrity** | Local-only WASM assets; SHA-256 recorded after import. | Model catalog contains Hugging Face download URLs, but no pinned checksum/signature verification was found for downloads; weights are parsed by native code with only header inspection before full import. | Medium |
| **Secrets management** | No credentials in source; model weights and build-local paths ignored by git (`.gitignore:11-27`). | `local.properties` is tracked despite being ignored; it currently holds only a SDK path — keep it that way. | Low |
| **Error handling & availability** | `AbortController`, `runCatching`, `LocalizedError`, tool errors returned as `ToolResult.error`; sliding-window pruning, thermal/RAM scaling, retry limits. | Mostly UI-level handling; no centralized redaction of errors that may include prompts or paths. | Low |
| **Secure SDLC / release hygiene** | Automated unit tests and CLI self-checks exist for each active platform. | **No project-owned CI/CD**, no security/lint gate in a pipeline, and most harness code is uncommitted WIP — regressions and hardening changes are easy to lose. | **High (process)** |

---

## 6. Prioritized Recommendations

### P0 — Close before any customer-facing release
1. **Sanitize imported model filenames** on Android and iOS: strip path separators, reject `..`, generate an internal opaque name, enforce canonical-path containment under the models directory, and use unique names/timestamps instead of delete-then-rename.
2. **Tighten the Android intent surface**: narrow or remove the `SEND` `*/*` and `file` scheme filters if not required; keep only explicit model MIME types/extensions.
3. **Protect local data**: disable `allowBackup` for private model/session directories; move iOS session data out of file-shared `Documents` into Application Support or disable file sharing; add an explicit "clear all local data" action and a retention policy for `localStorage` snapshots.
4. **Gate verbose prompt/token logging behind debug builds** and remove prompt content from logs in release builds.
5. **Commit the WIP and add a minimal CI pipeline** running Web lint/test/build, Android JVM tests, and `swift run DeepwaveHarnessCLI` (XCTest on a full Xcode runner when available).

### P1 — Align claims with behavior
6. Either implement real opt-in cloud escalation with explicit consent, data-minimization, and endpoint allowlisting, **or** relabel the feature as "routing preview / no data leaves device".
7. Either implement real weight reload + token warm-up in hot-swap, **or** change UI/README copy from "zero-restart hot-swap with 10-token warm-up" to "configuration hot-swap (simulated validation)".
8. Validate tool arguments against tool parameter schemas inside `ToolRegistry.execute()`, and strengthen injection/PII detection with conservative redaction before persistence.
9. Pin and verify SHA-256 for model downloads in the catalog and cap decompressed/model file sizes before native parsing.

### P2 — Product completeness
10. Implement or remove the LiteRT-LM/AICore `SlmBackend` stubs that currently throw (`SlmBackend.kt:46-70`); finish the concrete Horizon OS backend; add a HarnessKit llama.cpp Metal backend if `ios_llama_cpp_metal` is advertised.
11. Provide a simple onboarding path (prebuilt binaries or documented, verified model download) for non-developer customers.
12. Keep `README.md` in sync with what is actually implemented, especially §79-101 (video pipeline, hot-swap) and the platform matrix.

---

## 7. Recommendation

**Approve as a developer/demo preview; do not approve as a general consumer release yet.** The privacy architecture and offline UX are genuinely achieved, and the automated checks pass on the available toolchain. The blocking items are the local filename/path hardening, data-at-rest exposure through backup/file sharing and plaintext browser storage, prompt logging, and the absence of CI around a largely uncommitted codebase. After the P0 list is closed and feature labels are corrected (P1), the project will be in a defensible position for a limited customer pilot.

---

## 8. Appendix — Key Files Reviewed

- `README.md`, `harness-spec/ARCHITECTURE.md`, `harness-spec/schemas/harness-protocol.schema.json`
- Web: `DeepwaveSLM8_Web/src/App.tsx`, `src/harness/{orchestrator,guardrails,schemaValidator,contextManager,sessionStore,tools,telemetry}.ts`, `src/harness/providers/{wllamaProvider,simulatorProvider}.ts`, `vite.config.ts`, `package.json`
- Android: `DeepwaveSLM7_LocalLLM/app/src/main/AndroidManifest.xml`, `app/.../MainActivity.kt`, `app/.../ModelManagerScreen.kt`, `app/.../VideoTaggerScreen.kt`, `lib/.../harness/**`, `lib/src/main/cpp/ai_chat.cpp`, `lib/src/main/cpp/logging.h`
- iOS: `DeepwaveSLM9_iOS/DeepwaveHarnessKit/Sources/**`, `Tests/**`, `llama.swiftui/UI/**`, `llama.swiftui/Info.plist`, `llama.cpp.swift/LibLlama.swift`
- Repository hygiene: `.gitignore`, `local.properties`, git status/diff stats, `setup_simulators.sh`
