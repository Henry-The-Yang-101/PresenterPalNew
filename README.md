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

<!-- TODO: replace with the real 1-2 minute YouTube link -->

> **TODO:** Add a link to the 1-2 minute YouTube introduction video: `https://www.youtube.com/watch?v=TODO`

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

> **TODO:** Step-by-step instructions for installing the Chrome extension and the phone app (iOS and/or Android), linking to the installers on the [Releases page](https://git.uwaterloo.ca/h74yang/cs346project/-/releases).

### Supported Platforms and Devices

> **TODO:** List supported platforms and devices.

Details known so far (confirm before submitting):

- **Chrome extension:** Chrome 116 or later, used with Google Slides.
- **iOS app:** deployment target iOS 18.2 (iPhone).
- **Android app:** minimum SDK 24 (Android 7.0). Device testing is still outstanding.

### Main Features

> **TODO:** Expand each feature with a short description of how it works, plus screenshots.

- Pairing the phone with Chrome using a four-digit code and a matching phrase approved on the desktop.
- Slide control with the phone's volume buttons and on-screen arrows.
- Laser pointer and pen widgets that follow the phone's motion.
- Current/next slide previews and a Slide Gallery with tap-to-jump.
- Customizable presenting layouts.
- First-use tutorials for the laser and pen, with a "Show tips again" menu option.

### Additional Setup and Usage Information

> **TODO:** Anything else needed to set up or use the product (e.g., network requirements, permissions, known limitations).

## Design Documents

- [Proposal presentation](https://docs.google.com/document/d/1LCihK2cyhvlZIT7-a1yBGttqRkT6o7gK0-_w2i7j6fk/edit?tab=t.0)
- [Class diagram](docs/CLASS_DIAGRAM.md)
- [ER diagram](docs/ER_DIAGRAM.md)

Further design notes: [slide navigation](docs/SLIDE_NAVIGATION.md), [preview protocol](docs/PREVIEW_PROTOCOL.md), [custom SVG renderer](docs/CUSTOM_SVG_RENDERER.md), [filmstrip compatibility](docs/FILMSTRIP_COMPATIBILITY.md), [pairing lifecycle](mobile/PresenterPal/PAIRING_LIFECYCLE.md).

## Software Releases

See the [Software Releases wiki](https://git.uwaterloo.ca/h74yang/cs346project/-/wikis/Software-Releases) and the [GitLab Releases page](https://git.uwaterloo.ca/h74yang/cs346project/-/releases) for release notes, implemented features, and downloads.

Each release page should include:

- Date and version number
- A list of issues addressed
- Attribution (libraries, external source code, and GenAI used in the release)
- A link to an installer (desktop or mobile)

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

> **TODO:** Compare the features in the [project proposal](https://git.uwaterloo.ca/h74yang/cs346project/-/wikis/Project-Proposal) with what shipped. What was added, changed, or dropped, and why?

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

**Team Adaption**: 
As the project progressed, our approach gradually shifted from independent feature development toward system integration and collaborative testing. In the earlier stages, team members mainly focused on developing their assigned features. However, as PresenterPal became more complex, we realized that many features depended on communication between the mobile application, backend, and Chrome extension. A change in one component could affect the functionality of another. As a result, coordination became increasingly important, especially when integrating new features, resolving bugs, and preparing for demonstrations.

**Future Improvements**: 
In future projects, we would introduce end-to-end integration testing earlier in the development process rather than waiting until individual features were completed. This would help us identify compatibility issues between different components sooner. We would also improve communication around changes to existing features and shared communication protocols so that all affected team members are aware of these changes. Additionally, establishing a clearer deployment process and ensuring that team members have the necessary access would reduce delays during testing. These improvements would help us maintain development efficiency while reducing integration issues and unnecessary rework.

### 4. Technical and Design Challenges

> **TODO:** The main technical and design challenges, and how the team addressed them.

## Grading Instructions

> **TODO:** Add any instructions the TA needs to grade the final submission (e.g., how to obtain an API key). If nothing extra is required, replace this with: "See user documentation above. No additional information required."
