# Presenter Pal

Presenter Pal is a mobile app and Chrome extension that let presenters control Google Slides from their phones. Use the phone's volume buttons to change slides, and its motion sensors to point at or draw on details on the presentation screen.

[Project proposal](https://git.uwaterloo.ca/h74yang/cs346project/-/wikis/Project-Proposal) · [Milestones](https://git.uwaterloo.ca/h74yang/cs346project/-/milestones) · [Gantt chart](https://docs.google.com/spreadsheets/d/168nqc8jEklKUQ-sE1ReyCLigvgh3B7EsEH4iC7XyVXU/edit?usp=sharing)

## Description

### Product Vision

Presenter Pal helps students and teachers present confidently using the phone they already have. They can move around the room, change slides, and point to key details without extra equipment.

### Screenshot

<!-- TODO: add a screenshot of the main screen (see final submission instructions), e.g. docs/images/main-screen.png -->

![Presenter Pal main screen](docs/images/main-screen.png)

> **TODO:** Add the main-screen screenshot and confirm the path above.

### Intro Video

[Product Intro Video](https://www.youtube.com/watch?v=mpEh0zhGxzU)

## Team Information

### Team Members

| Name | Username | Contact |
| --- | --- | --- |
| Henry Yang | h74yang | hhenryyangg@gmail.com |
| Thomas Liu | t78liu | samohtliu@gmail.com |
| Weifeng Lu | w8lu | weifenglu7667@gmail.com |
| Charlie Li | c94li | c94li@uwaterloo.ca |

The team communicates through a Discord group chat.

### Team Contract

- Communicate via Discord group chat.
- Attend scheduled team meetings and notify the team in advance if unavailable.
- Complete assigned tasks by the agreed deadlines.
- Communicate early if blocked or unable to complete a task.
- Review major project decisions as a team.
- Remember demos are always 11:45 AM; try not to be late for these.

### Meeting Minutes

We met Wednesdays and Fridays from 11:30 AM to 1:00 PM, except during reading week (2026-10-10 to 2026-10-18).

#### Meeting Minutes: 2026-09-16 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie
This is our first meeting!

* We agreed on the project idea: Presenter Pal, a phone app that acts as a presentation remote and pointer for Google Slides.
* Henry created the GitLab repository, and everyone joined the project.
* Next: draft the project proposal.

#### Meeting Minutes: 2026-09-18 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* We continued planning the proposal: product description, product vision and target users (students and teachers).
* We discussed the team contract and agreed to communicate through a Discord group chat.

#### Meeting Minutes: 2026-09-23 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* We finalized the proposal content and moved it to the project wiki.
* We split up the README: everyone adds their contact info; Wesley writes the team contract; Henry adds the milestones and Gantt chart.

#### Meeting Minutes: 2026-09-25 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Reviewed the README: team details, team contract, milestones, Gantt chart and the proposal wiki link are all in.
* We agreed on the architecture: a Chrome extension on the presenter's laptop, a Ktor backend that pairs and relays, and a Kotlin Multiplatform phone app.
* Initial setup split: Henry takes the Chrome extension, Thomas the backend, Charlie and Wesley the mobile app.

#### Meeting Minutes: 2026-09-30 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Reviewed the first scaffolds: the Chrome extension manifest with an injected toolbar button and popup, the Ktor backend with a WebSocket relay, and the mobile app (recreated with IntelliJ IDEA).
* Next: pairing between desktop and phone, and a dev harness so widgets can be built independently.

#### Meeting Minutes: 2026-10-02 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Charlie set up the dev harness for building features in isolation.
* Henry added temporary pairing sessions, the credential lifecycle, the pairing API and authenticated WebSockets on the backend.
* Next: deploy the backend and start building widgets.

#### Meeting Minutes: 2026-10-07 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Henry deployed the backend as a systemd service with remote update, rollback and per-client rate limits.
* Thomas switched the app to a dark theme and built the Speaker Notes widget UI.
* Wesley built the Next Slide Preview widget and the rotated full-screen slide layout.
* Next: connect pairing end to end and use the volume buttons to change slides.

#### Meeting Minutes: 2026-10-09 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Pairing now works end to end: the extension dialog connects to the deployed backend, and the phone UI unlocks only after approval.
* The backend validates and relays slide commands from the approved phone.
* Thomas built a volume button test UI and Android detection.
* Plan over reading week: relay next/previous slide commands and add volume-button navigation on iOS.

#### Meeting Minutes: 2026-10-21 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Reviewed reading-week work: next/previous relay, iOS volume-button navigation, presentation state relay, and slide previews cached on the phone over WebSocket.
* Thomas merged speaker notes relayed from Google Slides, and fixed an Android connection failure caused by Ktor's OkHttp engine.
* Charlie added the flashlight UI for the laser pointer. Wesley started the Pacing Timer widget.
* Henry now observes the Google Slides player lifecycle and shows presentation status on the phone.

#### Meeting Minutes: 2026-10-23 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Henry made slide preview exports more reliable (retries, pacing, SVG fixes), raised previews to 1600 px and prototyped previews from the Slides filmstrip SVG.
* Charlie added laser pointer unit tests and a per-developer Xcode config for team IDs.
* Next: selectable layouts and a working laser dot.

#### Meeting Minutes: 2026-10-28 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Henry added selectable presentation layouts with a layout picker and edit mode, skipped-slide support, and jumping to a slide by tapping its thumbnail.
* Thomas added the Current Slide widget.
* Charlie mapped phone rotation to laser pointer movement and rendered the dot on the slide.
* Wesley added unit test skeletons for the Next Slide Preview and Pacing Timer widgets.

#### Meeting Minutes: 2026-10-30 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Henry set up versioned GitLab releases that package the extension and an iOS Simulator build.
* Henry kept filmstrip preview rendering working across Google Slides updates.

#### Meeting Minutes: 2026-11-04 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Henry made filmstrip discovery independent of Google's minified code.
* We planned the next features: a pen mode for drawing on slides and an adjustable laser dot size.

#### Meeting Minutes: 2026-11-06 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Wesley expanded the unit tests for the Pacing Timer and Next Slide Preview widgets.
* Henry started Pen mode in the Laser Pointer widget.

#### Meeting Minutes: 2026-11-11 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Merged the pen feature: a Laser/Pen selector, pen colors, and ink drawn in a Presenter Pal overlay on the slide.
* Merged Charlie's dot size control: drag the flashlight to change the dot size.
* Merged Thomas's widget picker changes: icon grid, and hiding widgets already chosen in other slots.
* We replaced GitLab CI with manual local releases and linked the Software Releases wiki. Released v0.4.1.

#### Meeting Minutes: 2026-11-13 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Released v0.5.0, with Charlie's iOS Simulator ZIP on the Releases page.
* Henry restyled the mobile app with session-driven themes.
* Next: save settings on the phone (Thomas) and a laser trail (Charlie).

#### Meeting Minutes: 2026-11-18 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Merged Thomas's SQLite settings database for layouts, laser/pen settings and speaker notes size.
* Merged Charlie's fading laser trail. Wesley added pen undo.
* Henry matched the pairing screen to the mockup and polished presentation feedback. Released v0.5.1.

#### Meeting Minutes: 2026-11-20 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Merged the mobile theme revamp. Released v0.6.0.
* Henry added a volume navigation tip, direct slide jumps without the picker, and fixes for iOS volume buttons.
* Henry now renders filmstrip previews through native scroll events.

#### Meeting Minutes: 2026-11-25 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Thomas prototyped live captions for iPhone and Android.
* Charlie added preview sync progress bars to the extension modal and the Present waiting screen.
* Henry added the new paired-screens logo for the app icons and the Slides toolbar.

#### Meeting Minutes: 2026-11-27 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* Merged Charlie's preview sync progress.
* Thomas set up a laptop relay so the team could test captions, and kept finalized captions visible.
* We discussed the captions prototype: the transcription service had too much latency and dropped words.

#### Meeting Minutes: 2026-12-02 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie

* We decided to cut live captions given the time left; the `phone-captions` branch will not be merged.
* Merged Charlie's first-use walkthroughs for the laser and pen, with a "Show tips again" menu option.
* Next: final polish and the 1.0 release.

#### Meeting Minutes: 2026-12-04 @11:30 AM
Present: Thomas, Henry, Wesley, Charlie
This is our last meeting!

* Released v0.7.0, v1.0.0 and v1.0.1.
* Final polish: the paired phone's name in the extension, laser and pen instructions in one dialog, a trash can for clearing ink, and toast animations.
* Next: final submission documents (README, video, diagrams and reflections).

### Team Reflections

See the [Team Reflections](#team-reflections-1) section below.

## User Documentation

### Installation

Download the latest release assets from the [v1.0.1 release page](https://git.uwaterloo.ca/h74yang/cs346project/-/releases/v1.0.1) (or browse all versions on the [GitLab Releases page](https://git.uwaterloo.ca/h74yang/cs346project/-/releases)):

- **Chrome extension:** Download and unzip `presenter-pal-extension-1.0.1.zip`. Open `chrome://extensions` in Chrome, enable **Developer mode**, click **Load unpacked**, and select the unzipped folder.
- **iOS app:** Download and unzip `presenter-pal-ios-simulator-1.0.1.zip` to run on an Apple Silicon Mac in the iOS Simulator, or open `mobile/PresenterPal/iosApp/iosApp.xcodeproj` in Xcode to install on a physical iPhone.
- **Android app:** Build and install from source in [mobile/PresenterPal](mobile/PresenterPal) using Android Studio or `./gradlew :androidApp:installDebug`.
- **Backend:** No local server setup is needed for normal use. The extension and mobile app connect to the hosted relay at `https://presenter-pal.duckdns.org`. A standalone Java 21 JAR (`presenter-pal-backend-1.0.1.jar`) is included in the release if you want to self-host.

### Supported Platforms and Devices

- **Chrome extension:** Google Chrome 116 or later on desktop, used with Google Slides (`https://docs.google.com/presentation/*`).
- **iOS app:** iPhone running iOS 18.2 or later (also packaged for Apple Silicon iOS Simulator).
- **Android app:** Android 7.0 (API 24) or later (built from source).

### Main Features

- **Pairing:** Open a Google Slides presentation in Chrome and click the **Presenter Pal** button in the Slides toolbar to generate a four-digit code. Enter the code in the phone app, check that the matching phrase is the same on both screens, and approve the connection in Chrome.
- **Slide Navigation:** Advance or go back through slides using the phone's physical volume buttons or the on-screen slide navigation controls.
- **Laser Pointer & Pen:** Switch between **Laser** and **Pen** modes inside the Laser Pointer widget. Aiming the phone moves the dot or cursor on the presentation screen using the phone's gyroscope. In Laser mode, hold to turn on the dot (with a fading trail) and drag vertically on the flashlight body to resize it. In Pen mode, hold the pen to draw ink on the slide, pick ink colors, undo strokes, or clear all ink with the trash button. Use **Recalibrate** at any time to recenter the pointer on the slide, and open the widget's help icon (or **Show tips again** in the menu) to view usage instructions.
- **Current Slide, Next Slide & Slide Gallery:** Slide previews sync automatically from Google Slides to the phone while paired. The **Current Slide** and **Next Slide** widgets follow the active presentation (respecting skipped slides), and the **Slide Gallery** shows a scrollable three-column grid of the full deck so you can tap any slide to jump directly to it.
- **Speaker Notes:** Pulls speaker notes for the active slide directly from Google Slides and supports pinch-to-zoom text scaling, remembered per widget size.
- **Pacing Timer (Stopwatch):** Automatically starts counting up when the Google Slides slideshow begins, pauses when you exit slideshow mode, and resumes if you re-enter, with a **Reset** button to clear the elapsed time.
- **Customizable Layouts & Local Settings:** Pick from eight layouts (full screen, halves, quarters, and mixed splits) and assign widgets to each slot. Selected layouts, slot assignments, laser/pen settings, and speaker notes zoom levels are saved locally on the phone with SQLite, so reopening the app restores your setup and skips the initial layout picker.

### Additional Setup and Usage Information

- Both the presenting computer and the phone need an active internet connection to communicate through the relay server (`https://presenter-pal.duckdns.org`).
- Sign into Google in Chrome before opening your presentation so the extension can read the slide deck and speaker notes.
- Allow the extension's requested host permissions for Google Slides, Google content/fonts (used to render slide previews), and the relay server.
- Physical gyroscope pointing for the laser and pen requires a real phone; simulators and emulators can still be used to test pairing, layouts, slide previews, speaker notes, timer, and slide navigation.

## Design Documents

- [Proposal presentation](https://docs.google.com/document/d/1LCihK2cyhvlZIT7-a1yBGttqRkT6o7gK0-_w2i7j6fk/edit?tab=t.0)
- [Class diagram](docs/CLASS_DIAGRAM.md)
- [ER diagram](docs/ER_DIAGRAM.md)

Further design notes: [slide navigation](docs/SLIDE_NAVIGATION.md), [preview protocol](docs/PREVIEW_PROTOCOL.md), [custom SVG renderer](docs/CUSTOM_SVG_RENDERER.md), [filmstrip compatibility](docs/FILMSTRIP_COMPATIBILITY.md), [pairing lifecycle](mobile/PresenterPal/PAIRING_LIFECYCLE.md).

## Software Releases

See the [Software Releases wiki](https://git.uwaterloo.ca/h74yang/cs346project/-/wikis/Software-Releases) and the [GitLab Releases page](https://git.uwaterloo.ca/h74yang/cs346project/-/releases) for release notes, implemented features, and downloads.

| Version | Date | Page |
| --- | --- | --- |
| v1.0.1 | 2026-12-04 | [Release notes](docs/releases/v1.0.1.md) |
| v1.0.0 | 2026-12-04 | [Release notes](docs/releases/v1.0.0.md) |
| v0.7.0 | 2026-12-04 | [Release notes](docs/releases/v0.7.0.md) |
| v0.6.0 | 2026-11-19 | [Release notes](docs/releases/v0.6.0.md) |
| v0.5.1 | 2026-11-18 | [Release notes](docs/releases/v0.5.1.md) |
| v0.5.0 | 2026-11-12 | [Release notes](docs/releases/v0.5.0.md) |
| v0.4.1 | 2026-11-11 | [Release notes](docs/releases/v0.4.1.md) |

[Manual GitLab releases](releases/README.md) package the Chrome extension and backend from a local checkout and publish them to this project's Releases page.

## Team Reflections

### 1. Proposed vs. Final Features

Our final product stayed close to our original vision of turning a phone into an all-in-one presentation remote for Google Slides, and went a bit further in a few areas. All four core user stories shipped: physical volume-button and touch slide navigation, a gyroscope-controlled laser pointer rendered over the slides, speaker notes with a pacing timer, and a customizable multi-slot layout with large, readable controls. Beyond the proposal, we added a Pen drawing mode (with ink colors, undo, and clear ink), adjustable laser dot size with a fading trail, live current/next slide previews plus a tap-to-jump Slide Gallery, local SQLite persistence so layouts and tool settings survive restarts, and first-use laser/pen tutorials. We also simplified two flows from our original wireframes: speaker notes sync automatically from Google Slides instead of requiring a manual upload, and a four-digit pairing code with a matching phrase replaced the proposed login screen so presenters do not need accounts.

The main feature we cut was live captions (User Story 5, originally a stretch goal). We prototyped it on the `phone-captions` branch in late November, but real-time transcription lagged noticeably and missed words during testing. With only a few days left before the final release, we dropped captions rather than ship an unreliable feature or pull time away from polishing the core app. Multi-user sessions were cut for the same reason.

The features we kept were the most critical ones for presenting, not the easiest to build. Some of the hardest work in the project (extracting live slide previews from Google Slides without a public API, making gyroscope pointing usable without knowing distance to the screen, and supporting physical volume buttons on both iOS and Android) went directly into the core workflow, while the dropped items were secondary stretch goals.

In future projects, we would prototype features that rely on external services (like speech-to-text) much earlier in the term instead of the last two weeks, and freeze feature scope sooner to leave more time for testing on physical Android and iOS devices.

### 2. Use of GenAI

Throughout development, we used GenAI as an implementation tool. It sped up delivery of the final product and let us cheaply prototype alternative designs before committing to one.

Some team members used Anthropic's Claude models through the Claude Code harness, while others used OpenAI's GPT-6 models through Codex. Regardless of tooling, we followed the same iterative workflow for each work item. First, we used a high-reasoning model (such as Opus or SOL) to plan the changes required for each commit. This planning stage was a back-and-forth conversation to make sure every change reflected our intent. Sometimes we came in with a design already in mind and had the model critique and refine it; other times we asked it to propose a set of options to choose from.

Once the plan was settled, we had the harness spawn subagents running a cheaper, faster model (such as Sonnet or Terra) to carry out implementation and testing. This separation kept the planning model's context window free of implementation detail, so when issues came up during implementation or testing, we could return to the same planning thread, with its full design context intact, to discuss fixes.

Cheap prototyping was especially valuable because it let us test whether an idea was worth further investment before committing significant time to it. Two features we were unsure about were the laser pointer and live caption transcription.

For the laser pointer, we worried that the phone's inability to measure its distance from the screen would make pointing inaccurate. The prototype showed that a simpler approach works surprisingly well: on activation, we treat the phone's current orientation as the reference point and place the dot at the center of the screen, then move it based on changes in orientation from there.

For live captions, the prototype showed that our chosen transcription service had too much latency and frequently dropped words. Since this was late in the development period, we cut the feature rather than spend our remaining time searching for a workaround.

GenAI was least valuable for evaluating the user experience of the features it built. The tests it generated verified that features met our functional requirements, but unless we explicitly specified interaction requirements, the resulting UX often felt unintuitive. For example, the first draft of the laser pointer let users adjust the dot size by swiping up or down anywhere on the screen. Manual testing showed that restricting this gesture to the flashlight body felt far more natural, something only hands-on use revealed.

### 3. Teamwork

**Best Practices**: 
Throughout the project, we adopted several teamwork practices, including biweekly standups and sprint planning. During standups, team members shared their progress, discussed technical challenges, and identified blockers. Sprint planning helped us break down larger features into manageable tasks and distribute responsibilities among team members. We also used Git for version control and Discord for communication outside of meetings. These practices were generally effective because they helped us stay informed about each other's progress while allowing team members to work independently on their assigned features.

**Team Adaptation**: 
As the project progressed, our approach gradually shifted from independent feature development toward system integration and collaborative testing. In the earlier stages, team members mainly focused on developing their assigned features. However, as PresenterPal became more complex, we realized that many features depended on communication between the mobile application, backend, and Chrome extension. A change in one component could affect the functionality of another. As a result, coordination became increasingly important, especially when integrating new features, resolving bugs, and preparing for demonstrations.

**Future Improvements**: 
In future projects, we would introduce end-to-end integration testing earlier in the development process rather than waiting until individual features were completed. This would help us identify compatibility issues between different components sooner. We would also improve communication around changes to existing features and shared communication protocols so that all affected team members are aware of these changes. Additionally, establishing a clearer deployment process and ensuring that team members have the necessary access would reduce delays during testing. These improvements would help us maintain development efficiency while reducing integration issues and unnecessary rework.

### 4. Technical and Design Challenges

The two solutions we are most proud of are our Google Slides preview pipeline and our gyroscope-based laser pointer and pen.

Google Slides does not expose a clean public API for fetching slide images from an extension, and an early screenshot-based approach was slow and fragile. Instead, we built a custom SVG preview pipeline in the extension that reads each slide's vector SVG directly from the Slides filmstrip in the page's main JavaScript world, packages its styles, fonts, and images, encodes WebP previews up to 1600×1600, and streams them over WebSockets into a content-hashed cache on the phone with manifest verification and sync progress. This gives presenters crisp current/next previews and a tap-to-jump Slide Gallery without requiring OAuth or extra tabs.

For the laser pointer and pen, we initially worried pointing at a screen would be inaccurate without knowing how far the presenter was standing from it. Anchoring the phone's orientation on activation as the center of the slide and mapping relative rotation deltas felt natural right away. Adding a quick recalibrate button and a canvas/SVG overlay in the extension let us reuse the same motion pipeline for live pen drawing with colors, undo, and ink clearing.

Our most difficult technical challenge was keeping filmstrip preview extraction working across Google Slides' minified front-end updates. Early versions of our hook depended on specific minified property and method names to materialize offscreen thumbnails, so Google updates repeatedly broke previews by renaming fields or changing how buffered SVG fragments were committed. We solved this by switching to structural, native-event discovery: locating the filmstrip controller through the pane's scroll-listener ownership, triggering thumbnail rendering with native scroll events, waiting for explicit completion and drained buffers, and adding regression tests (`filmstrip-hook.test.js` and `filmstrip-native.test.js`) covering eight recorded Google Slides interface variations.

Coordinating three separate runtimes (the Kotlin Multiplatform app, Ktor WebSocket relay, and Chrome extension) also surfaced platform-specific bugs, such as Ktor's OkHttp engine failing on Android, iOS volume-button interception, and keeping SQLite settings writes ordered off the UI thread. Defining clear protocol contracts and adding unit tests for each layer helped us catch and fix these issues cleanly.

## Grading Instructions

See the [User Documentation](#user-documentation) above to install the Chrome extension and mobile app from the [v1.0.1 release page](https://git.uwaterloo.ca/h74yang/cs346project/-/releases/v1.0.1). No API keys or local backend setup are required, since the relay server is already running at `https://presenter-pal.duckdns.org`. To test end-to-end, open any Google Slides presentation in Chrome, click the Presenter Pal button in the Slides toolbar, and pair with the mobile app using the four-digit code and matching phrase. Physical laser and pen aiming require a real phone with a gyroscope; all other features can be tested on the iOS Simulator or Android Emulator.
