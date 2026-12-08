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

Bi-weekly meeting minutes.

> **TODO:** Link or list the minutes for each meeting.

| Date | Minutes |
| --- | --- |
| TODO | TODO |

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

- [Proposal presentation](TODO) — **TODO:** add link or file.
- [Class diagram](docs/CLASS_DIAGRAM.md)
- ER diagram — **TODO:** add link or file (or note that the product has no database if that is the case).

Further design notes: [slide navigation](docs/SLIDE_NAVIGATION.md), [preview protocol](docs/PREVIEW_PROTOCOL.md), [custom SVG renderer](docs/CUSTOM_SVG_RENDERER.md), [filmstrip compatibility](docs/FILMSTRIP_COMPATIBILITY.md), [pairing lifecycle](mobile/PresenterPal/PAIRING_LIFECYCLE.md).

## Software Releases

See the [Software Releases wiki](https://git.uwaterloo.ca/h74yang/cs346project/-/wikis/Software-Releases) and the [GitLab Releases page](https://git.uwaterloo.ca/h74yang/cs346project/-/releases) for release notes, implemented features, and downloads.

Each release page should include:

- Date and version number
- A list of issues addressed
- Attribution (libraries, external source code, and GenAI used in the release)
- A link to an installer (desktop or mobile)

> **TODO:** Add one page per release and link each here.

| Version | Date | Page |
| --- | --- | --- |
| TODO | TODO | TODO |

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

> **TODO:** How the team divided work, communicated, made decisions, and handled problems.

### 4. Technical and Design Challenges

> **TODO:** The main technical and design challenges, and how the team addressed them.

## Grading Instructions

> **TODO:** Add any instructions the TA needs to grade the final submission (e.g., how to obtain an API key). If nothing extra is required, replace this with: "See user documentation above. No additional information required."
