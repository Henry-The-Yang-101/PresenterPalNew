# Mobile design audit — November 13, 2026

## Verdict

The main issue was independently styled widgets: hard-coded dark colors,
different corner sizes, and extra decorative layers made a coherent light theme
impossible. Consolidate those into shared tokens while preserving the existing
pairing flow, layout choices, and widget behavior. This pass implements the
requested Stage direction with Margin's beige accent, without a layout redesign.

## Checked scope

- Source: pairing, workspace/layout picker, widget chooser and session menus,
  slide previews/gallery, speaker notes, stopwatch, laser/pen tools, volume
  feedback, and Android/iOS appearance wrappers.
- iOS 27 simulator, iPhone 17 at its default portrait size: unpaired entry,
  connected idle layout picker, widget chooser, and a notes/stopwatch/laser
  workspace. Verified presenting, stopped, disconnected, and reconnected states
  using an isolated synthetic desktop session through the deployed relay. The
  session was ended after verification; no deployment was performed.
- Opposite system appearances: idle app stayed light with system dark; presenting
  app became dark with system light. Status-bar icons followed app appearance.

## Findings

| Priority | Class | Pattern | Evidence | Harm | Correction applied |
|---|---|---|---|---|---|
| P1 | Quality defect | Appearance forced independently of connection state | `ContentView.swift` forced dark; `MainActivity.kt` forced light status icons; `App.kt` used an unconfigured Material theme | Native controls and app surfaces could disagree with the requested lifecycle theme | One `PairingState.usesDarkTheme` predicate drives the shared palette and native appearance |
| P1 | Quality defect | Hard-coded foreground/background pairs | White text in `PacingTimerWidget.kt` and `LaserControls.kt`; fixed dark buttons in `SpeakerNotesWidget.kt`; blue selection and white placeholders in `SlidePreviewCard.kt` | Components could not remain readable when placed on light surfaces | Use semantic theme colors; retain actual deck images and pointer ink colors; check contrast of both palettes |
| P2 | Slop pattern | Extra decorative layers | `Glass.kt` used separate fill and edge gradients; `LaserControls.kt` added colored 12 dp shadows to every swatch | Repeated ornament competes with selected state and adds no control information | Replace gradients with flat fills and a quiet border; remove swatch glow; make selection checkmarks contrast with their swatch |
| P2 | Slop pattern | Nested notes shell | `SpeakerNotesWidget.kt` added a translucent rounded background inside the workspace's existing panel | A second shell adds visual noise without a separate interaction or hierarchy | Remove the inner background and retain reading padding, scrolling, and pinch zoom |
| P2 | Quality defect | Inconsistent geometry | Panel, picker, menu and notes corners previously ranged from 12–28 dp | Related surfaces lack a consistent visual language | Use a shared 7 dp panel shape and reduce workspace gaps/margins from 8 to 6 dp; retain circular swatches and tool controls |
| P2 | Slop pattern | Redundant instructions and labels | “Pick a layout. Then add your widgets.”, “Tap a color to select”, and repeated “Slot N” labels below “Add widget” | Restates the adjacent visible action | Remove these lines, retaining accessible slot descriptions and useful connection/error instructions; avoid an approval prompt while reconnecting |

No marketing-style sample lines from the design proposals were found in the app.
Speaker notes remain actual synchronized deck content; this change does not
filter or rewrite a presenter's notes.

## Verification and unknowns

- Shared/iOS tests and Debug simulator build passed. Tests cover the theme gate,
  presentation lifecycle events and replay after reconnect, shared accent color,
  and key text contrast pairs. The simulator preserved the selected widgets and
  stopwatch elapsed time across theme changes.
- Android build/host tests could not run because the Android SDK is absent.
  Android device behavior, physical iPhone behavior, landscape, and enlarged
  accessibility text were not visually verified in this pass.
- The skill's supplementary `no-ai-design-slop/ARTICLE.md` was unavailable;
  findings use the supplied audit rubric and inspected source/runtime evidence.

The highest-impact correction is the shared, session-driven palette replacing
independent hard-coded widget colors.
