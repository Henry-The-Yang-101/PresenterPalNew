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

> **TODO:** Link to the Team Reflections wiki document: `TODO`. Draft each section below (or in the wiki) and keep the two in sync.

### 1. Proposed vs. Final Features

> **TODO:** Compare the features in the [project proposal](https://git.uwaterloo.ca/h74yang/cs346project/-/wikis/Project-Proposal) with what shipped. What was added, changed, or dropped, and why?

### 2. Use of GenAI

> **TODO:** Describe which GenAI tools were used, for what tasks, what worked and what did not, and how output was reviewed.

### 3. Teamwork

> **TODO:** How the team divided work, communicated, made decisions, and handled problems.

### 4. Technical and Design Challenges

> **TODO:** The main technical and design challenges, and how the team addressed them.

## Grading Instructions

> **TODO:** Add any instructions the TA needs to grade the final submission (e.g., how to obtain an API key). If nothing extra is required, replace this with: "See user documentation above. No additional information required."
