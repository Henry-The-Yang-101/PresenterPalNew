# PresenterPal class diagrams

The system has three parts: the **Chrome extension** on the presenter's laptop, the **Ktor backend** that pairs and relays, and the **Kotlin Multiplatform phone app**. The first diagram shows how they link; the rest zoom into each part.

Notation: `+` public, `-` private, `~` internal. `<|--` is inheritance or interface implementation, `*--` is ownership, `-->` is a reference, `..>` is a dependency (creates, returns or sends).

## 1. System overview

```mermaid
classDiagram
    direction LR

    class PresenterConnection {
        +Object session
        +WebSocket socket
        +start()
        +sendPresentation(state)
        +decide(requestId, approved)
        +end()
    }
    class SessionStore {
        <<interface>>
        +create() CreateSessionResponse
        +requestPairing(PairingRequest request) PairingResponse
        +connect(String token) ClientConnection
        +relaySlide(ClientConnection c, SlideCommand cmd)
        +publishPresentation(ClientConnection c, PresentationState s)
    }
    class ClientConnection {
        +String sessionId
        +String role
        +Channel~ConnectionEvent~ events
    }
    class PhoneBackend {
        <<interface>>
        +requestPairing(String code, String deviceLabel) PhoneCredential
        +connect(PhoneCredential credential) PhoneSocket
    }
    class PairingController {
        +StateFlow~PairingState~ state
        +pair(String code, String deviceLabel)
        +navigate(PhoneSlideCommand command)
        +pointer(PointerUpdate update)
    }
    class PresenterWidget {
        <<interface>>
        +String id
        +String displayName
        +Content(WidgetSize size, Modifier modifier)
    }

    PresenterConnection ..> SessionStore : REST + WebSocket (desktop role)
    PhoneBackend ..> SessionStore : REST + WebSocket (phone role)
    SessionStore ..> ClientConnection : one per socket
    PairingController --> PhoneBackend
    PairingController ..> PresenterWidget : feeds controls to
```

## 2. Backend (`backend/src/main/kotlin/connection`)

```mermaid
classDiagram
    class SessionStore {
        <<interface>>
        +create() CreateSessionResponse
        +requestPairing(PairingRequest request) PairingResponse
        +decide(String token, String sessionId, String requestId, Boolean approved)
        +end(String token, String sessionId)
        +connect(String token) ClientConnection
        +disconnect(ClientConnection connection)
        +relaySlide(ClientConnection c, SlideCommand command, SlideTarget target)
        +relayPointer(ClientConnection c, PointerUpdate update)
        +relayPen(ClientConnection c, PenCommand command, PenInput input)
        +publishPresentation(ClientConnection c, PresentationState state)
        +publishNotes(ClientConnection c, NotesUpdate notes)
        +syncPreviews(ClientConnection c, ClientCommand command)
        +sweep()
        +close()
    }
    class InMemorySessionStore {
        -SessionPolicy policy
        -Function now
    }
    class ClientConnection {
        ~String credentialHash
        +String sessionId
        +String role
        +Channel~ConnectionEvent~ events
        ~Channel~ConnectionEvent~ pointer
        ~emit(String type, EventPayload payload) Boolean
        ~emitDroppable(String type, EventPayload payload) Boolean
        ~emitPointer(String type, EventPayload payload)
        ~emitPreview(ByteArray bytes) Boolean
        ~finish(String type, EventPayload payload)
    }
    class ConnectionConfig {
        +SessionPolicy session
        +RateLimitPolicy rateLimits
        +Long authenticationTimeoutMillis
        +Long pingIntervalMillis
        +Long pongTimeoutMillis
        +Long maxFrameBytes
        +Long httpMaxBodyBytes
        +Long cleanupIntervalMillis
    }
    class SessionPolicy {
        +Long codeLifetimeMillis
        +Long requestLifetimeMillis
        +Long reconnectGraceMillis
        +Long sessionLifetimeMillis
        +Int maxSessions
        +Int maxPendingRequests
        +Int outboundQueueCapacity
    }
    class RateLimitPolicy {
        +Long windowMillis
        +Int sessionCreationsPerIp
        +Int pairingAttemptsPerIp
        +Int pairingAttemptsPerCode
        +Int websocketConnectionsPerIp
        +Long retryAfterSeconds
    }
    class ConnectionRateLimiter {
        +allow(String key, Int maximum) Boolean
        +sweep()
    }
    class ConnectionEvent {
        +String type
        +EventPayload payload
        +Int v
        +ByteArray binary
    }
    class EventPayload {
        +String sessionId
        +String role
        +String state
        +String deckId
        +String slideId
        +Double x
        +Double y
        +String color
    }
    class ConnectionFailure {
        +Int status
        +String error
        +String message
    }
    class RuntimeException

    class ClientCommand {
        <<sealed interface>>
    }
    class Authenticate
    Authenticate : +String token
    class Heartbeat
    <<object>> Heartbeat
    class Navigate {
        +SlideCommand command
        +SlideTarget target
    }
    class Present
    Present : +PresentationState state
    class Notes
    Notes : +NotesUpdate value
    class Pointer
    Pointer : +PointerUpdate value
    class Pen {
        +PenCommand command
        +PenInput value
    }
    class Manifest
    Manifest : +PreviewManifest value
    class RequestPreviews
    RequestPreviews : +PreviewRequest value
    class ReceivedPreview
    ReceivedPreview : +PreviewReceived value
    class PreviewsReady
    PreviewsReady : +PreviewReady value
    class Preview
    Preview : +PreviewPacket value

    class SlideCommand {
        <<enumeration>>
        NEXT
        PREV
        GOTO
    }
    class SlideTarget {
        +String deckId
        +String slideId
    }
    class PresentationState {
        +String instanceId
        +Long seq
        +String mode
        +String deckId
        +String slideId
        +Int slideNumber
        +Int slideCount
        +Boolean penSupported
        +validate() PresentationState
        +event(String sessionId) EventPayload
    }
    class NotesUpdate {
        +String deckId
        +List~SlideNotes~ notes
    }
    class SlideNotes {
        +String slideId
        +String text
    }
    class PointerUpdate {
        +Double x
        +Double y
        +String color
        +Int size
    }
    class PenCommand {
        <<enumeration>>
        UPDATE
        STOP
        ERASE
        UNDO
    }
    class PenInput {
        +String instanceId
        +String slideId
        +Double x
        +Double y
        +String strokeId
        +String color
        +validate(PenCommand command) PenInput
    }
    class PreviewManifest {
        +String deckId
        +String syncId
        +String manifestHash
        +List~PreviewEntry~ slides
        +canonical() String
        +validate() PreviewManifest
    }
    class PreviewEntry {
        +String slideId
        +String contentHash
        +Int width
        +Int height
        +Int byteLength
    }
    class PreviewRequest {
        +String syncId
        +String manifestHash
        +List~String~ hashes
    }
    class PreviewReceived {
        +String syncId
        +String contentHash
    }
    class PreviewReady {
        +String syncId
        +String manifestHash
    }
    class PreviewPacket {
        +PreviewHeader header
        +ByteArray bytes
        +Int width
        +Int height
    }
    class PreviewHeader {
        +String deckId
        +String syncId
        +String contentHash
    }

    class CreateSessionResponse {
        +String sessionId
        +String desktopToken
        +String code
        +Long codeExpiresAt
        +Long sessionExpiresAt
    }
    class PairingRequest {
        +String code
        +String deviceLabel
    }
    class PairingResponse {
        +String sessionId
        +String requestId
        +String phoneToken
        +String matchingPhrase
        +Long expiresAt
    }
    class PairingDecision
    PairingDecision : +Boolean approved

    SessionStore <|.. InMemorySessionStore
    InMemorySessionStore --> SessionPolicy
    InMemorySessionStore *-- ClientConnection : tracks
    ClientConnection *-- ConnectionEvent : queues
    ConnectionEvent *-- EventPayload
    ConnectionConfig *-- SessionPolicy
    ConnectionConfig *-- RateLimitPolicy
    ConnectionRateLimiter ..> RateLimitPolicy : limits from
    RuntimeException <|-- ConnectionFailure

    ClientCommand <|-- Authenticate
    ClientCommand <|-- Heartbeat
    ClientCommand <|-- Navigate
    ClientCommand <|-- Present
    ClientCommand <|-- Notes
    ClientCommand <|-- Pointer
    ClientCommand <|-- Pen
    ClientCommand <|-- Manifest
    ClientCommand <|-- RequestPreviews
    ClientCommand <|-- ReceivedPreview
    ClientCommand <|-- PreviewsReady
    ClientCommand <|-- Preview

    Navigate --> SlideCommand
    Navigate --> SlideTarget
    Present --> PresentationState
    Notes --> NotesUpdate
    NotesUpdate *-- SlideNotes
    Pointer --> PointerUpdate
    Pen --> PenCommand
    Pen --> PenInput
    Manifest --> PreviewManifest
    PreviewManifest *-- PreviewEntry
    RequestPreviews --> PreviewRequest
    ReceivedPreview --> PreviewReceived
    PreviewsReady --> PreviewReady
    Preview --> PreviewPacket
    PreviewPacket *-- PreviewHeader

    SessionStore ..> CreateSessionResponse
    SessionStore ..> PairingRequest
    SessionStore ..> PairingResponse
    SessionStore ..> ClientCommand : handles
    PairingDecision ..> SessionStore : decide()
```

## 3. Phone app: pairing, settings and platform (`mobile/PresenterPal`)

```mermaid
classDiagram
    class ViewModel
    class Exception
    class ComponentActivity

    class PairingViewModel

    PairingViewModel : +PairingController controller
    class SettingsViewModel
    SettingsViewModel : +SettingsController controller

    class PairingController {
        -CoroutineScope scope
        -PhoneBackend backend
        -CredentialStore store
        -PhoneCredential credential
        -PhoneSocket activeSocket
        +StateFlow~PairingState~ state
        +StateFlow~SlidePreviewDeck~ slidePreviews
        +StateFlow~DeckNotes~ speakerNotes
        +pair(String code, String deviceLabel)
        +reconnect()
        +navigate(PhoneSlideCommand command)
        +jump(String deckId, String slideId)
        +pointer(PointerUpdate update)
        +movePen(PenTarget target, Double x, Double y, String strokeId, String color)
        +stopPen(PenTarget target)
        +erasePen(PenTarget target)
        +undoPen(PenTarget target)
        +resetStopwatch()
        +setForeground(Boolean active)
        +leave()
        +forgetLocally()
        +dispose()
    }
    class PairingState {
        +PairingPhase phase
        +String matchingPhrase
        +Boolean presentationOpen
        +Boolean desktopConnected
        +Boolean presentationStarted
        +PresentationStopwatch stopwatch
        +ObservedSlide observedSlide
        +String pendingSlideId
        +PenTarget penTarget
        +Boolean connectionInterrupted
    }
    class PairingPhase {
        <<enumeration>>
        ENTER_CODE
        REQUESTING
        CONNECTING
        WAITING_APPROVAL
        PRESENTING
        RECONNECTING
        BACKGROUNDED
    }
    class PhoneBackend {
        <<interface>>
        +StateFlow~SlidePreviewDeck~ slidePreviews
        +clearSlidePreviews()
        +requestPairing(String code, String deviceLabel) PhoneCredential
        +connect(PhoneCredential credential) PhoneSocket
        +end(PhoneCredential credential)
        +close()
    }
    class KtorPhoneBackend {
        -String baseUrl
        -PhonePreviewCache previews
    }
    class PhoneSocket {
        <<interface>>
        +receive() PhoneEvent
        +heartbeat()
        +navigate(PhoneSlideCommand command)
        +jump(SlideTarget target)
        +pointer(PointerUpdate update)
        +pen(PenCommand command, PenInput input)
        +close()
    }
    class PhonePreviewCache {
        +StateFlow~SlidePreviewDeck~ state
        +disconnected()
        +clear()
    }
    class CredentialStore {
        <<interface>>
        +read() String
        +write(String value) Boolean
        +clear() Boolean
    }
    class AndroidCredentialStore
    class FileCredentialStore {
        <<Swift>>
    }
    class PhoneCredential {
        +String sessionId
        +String requestId
        +String phoneToken
        +String matchingPhrase
        +Long expiresAt
        +Boolean approved
    }
    class PhoneEvent {
        +String type
        +PhoneEventPayload payload
        +Int v
    }
    class PhoneEventPayload {
        +String sessionId
        +String state
        +String deckId
        +String slideId
        +String nextSlideId
        +List~SlideNotes~ notes
    }
    class PairingFailure {
        +String displayMessage
        +Boolean terminal
    }
    class PenTarget {
        +String instanceId
        +String slideId
        +Boolean colorSupported
    }
    class PhoneSlideCommand {
        <<enumeration>>
        NEXT
        PREVIOUS
    }

    class SettingsController {
        -SettingsStore store
        +Boolean loaded
        +AppSettings current
        +String storageWarning
        +hideVolumeNavigationTip()
        +markTutorialSeen(Tutorial tutorial)
        +resetTips()
        +selectLayout(String layoutId)
        +assignSlot(String layoutId, Int slotIndex, String widgetId)
        +clearLayout(String layoutId)
        +setLaserColor(FlashlightColor color)
        +setPenColor(FlashlightColor color)
        +setLaserDotLevel(Float level)
        +setSpeakerNotesScale(WidgetSize size, Float multiplier)
        +close()
    }
    class SettingsStore {
        <<interface>>
        +load() AppSettings
        +saveHideVolumeNavigationTip(Boolean hidden)
        +saveTutorialSeen(Tutorial tutorial, Boolean seen)
        +saveSelectedLayout(String layoutId)
        +saveSlotAssignment(String layoutId, Int slotIndex, String widgetId)
        +clearLayoutSlots(String layoutId)
        +saveLaserSettings(LaserSettings laser)
        +saveSpeakerNotesScale(WidgetSize size, Float multiplier)
        +close()
    }
    class SqliteSettingsStore {
        -String path
        -SQLiteDriver driver
    }
    class MemorySettingsStore {
        -AppSettings data
    }
    class AppSettings {
        +SavedLayoutSettings layout
        +LaserSettings laser
        +Map~WidgetSize, Float~ speakerNotesScale
        +Boolean hideVolumeNavigationTip
        +Set~Tutorial~ seenTutorials
    }
    class SavedLayoutSettings {
        +String selectedLayoutId
        +Map~String, List~ assignments
    }
    class LaserSettings {
        +FlashlightColor color
        +Float dotLevel
        +FlashlightColor penColor
        +Boolean penSelected
    }
    class Tutorial {
        <<enumeration>>
        LASER
        PEN
    }

    class VolumeButtonSource {
        <<interface>>
        +start(Function onUp, Function onDown)
        +stop()
    }
    class HardwareVolumeButtonSource {
        +press(VolumeEvent event) Boolean
    }
    class VolumeEvent {
        <<enumeration>>
        UP
        DOWN
    }
    class Platform {
        <<interface>>
        +String name
    }
    class AndroidPlatform
    class IOSPlatform
    class MainActivity

    ViewModel <|-- PairingViewModel
    ViewModel <|-- SettingsViewModel
    PairingViewModel *-- PairingController
    SettingsViewModel *-- SettingsController
    PairingController --> PhoneBackend
    PairingController --> CredentialStore
    PairingController --> PhoneSocket : activeSocket
    PairingController *-- PairingState
    PairingState --> PairingPhase
    PairingState --> PenTarget
    PhoneBackend <|.. KtorPhoneBackend
    KtorPhoneBackend *-- PhonePreviewCache
    PhoneBackend ..> PhoneSocket : connect()
    PhoneBackend ..> PhoneCredential : requestPairing()
    PhoneSocket ..> PhoneEvent : receive()
    PhoneSocket ..> PhoneSlideCommand
    PhoneEvent *-- PhoneEventPayload
    CredentialStore <|.. AndroidCredentialStore
    CredentialStore <|.. FileCredentialStore
    Exception <|-- PairingFailure
    KtorPhoneBackend ..> PairingFailure : throws

    SettingsController --> SettingsStore
    SettingsController *-- AppSettings
    SettingsStore <|.. SqliteSettingsStore
    SettingsStore <|.. MemorySettingsStore
    AppSettings *-- SavedLayoutSettings
    AppSettings *-- LaserSettings
    AppSettings --> Tutorial

    VolumeButtonSource <|.. HardwareVolumeButtonSource
    HardwareVolumeButtonSource ..> VolumeEvent
    Platform <|.. AndroidPlatform
    Platform <|.. IOSPlatform
    ComponentActivity <|-- MainActivity
    MainActivity ..> AndroidCredentialStore : creates
```

## 4. Phone app: layouts, widgets and slide data

```mermaid
classDiagram
    class PresenterWidget {
        <<interface>>
        +String id
        +String displayName
        +ImageVector icon
        +Color accent
        +Set~WidgetSize~ supportedSizes
        +Content(WidgetSize size, Modifier modifier)
    }
    class LaserPointerWidget
    <<object>> LaserPointerWidget
    class SpeakerNotesWidget
    <<object>> SpeakerNotesWidget
    class NextSlideWidget
    <<object>> NextSlideWidget
    class CurrentSlideWidget
    <<object>> CurrentSlideWidget
    class PacingTimerWidget
    <<object>> PacingTimerWidget
    class SlideGalleryWidget
    <<object>> SlideGalleryWidget
    class WidgetSize {
        <<enumeration>>
        FULL
        HALF
        QUARTER
        +Float heightFraction
        +next() WidgetSize
    }

    class PresentationLayoutState {
        +String selectedId
        +Boolean choosingLayout
        +PresentationLayout selectedLayout
        +widgetsFor(PresentationLayout layout) List~String~
        +select(PresentationLayout layout)
        +assign(Int slot, PresenterWidget widget)
        +clearCurrent()
        +availableWidgets(Int slot) List~PresenterWidget~
        +showPicker()
        +closePicker()
    }
    class PresentationLayout {
        +String id
        +String name
        +List~LayoutSlot~ slots
    }
    class LayoutSlot {
        +Int quarters
        +WidgetSize widgetSize
    }

    class SlideControls {
        +Boolean enabled
        +Function next
        +Function previous
        +Function jump
        +String pendingSlideId
    }
    class PointerControls {
        +Boolean enabled
        +String unavailableReason
        +Function send
    }
    class PenControls {
        +PenTarget target
        +Function move
        +Function erase
        +Function undo
        +Function stop
    }
    class StopwatchControls {
        +PresentationStopwatch stopwatch
        +Function reset
    }
    class PresentationStopwatch {
        -Duration accumulated
        -TimeMark startedAt
        +Boolean hasStarted
        +Boolean isRunning
        +elapsed() Duration
        +followSlideshow(Boolean presenting) PresentationStopwatch
        +reset() PresentationStopwatch
    }

    class SlidePreviews {
        +SlidePreviewDeck deck
        +Boolean presenting
        +ObservedSlide observed
        +Boolean interrupted
        +String currentSlideId
        +SlidePreview current
    }
    class SlidePreviewDeck {
        +String deckId
        +List~SlidePreview~ slides
        +Int readyCount
    }
    class SlidePreview {
        +String slideId
        +Int width
        +Int height
        +SlidePreviewImage image
        +Boolean isSkipped
        +Float aspectRatio
    }
    class SlidePreviewImage {
        +String contentHash
        ~ByteArray bytes
    }
    class ObservedSlide {
        +String deckId
        +String slideId
        +String nextSlideId
    }
    class SlideFollowing {
        +Boolean following
        +browse()
        +resume()
    }
    class SpeakerNotes {
        +DeckNotes deck
        +Boolean presenting
        +ObservedSlide observed
        +Int browsed
        +SlideNotes current
        +Int slideNumber
        +browse(Int step) Int
    }
    class DeckNotes {
        +String deckId
        +List~SlideNotes~ notes
    }
    class SlideNotes {
        +String slideId
        +String text
    }

    class FlashlightState {
        +Boolean isOn
        +FlashlightColor color
        +Float level
        +Int dotSize
        +updateLevel(Float value)
        +applySettings(FlashlightColor color, Float level)
        +toggle()
    }
    class FlashlightColor {
        <<enumeration>>
        RED
        YELLOW
        GREEN
        BLUE
        +String label
        +Color color
    }
    class PointerSession {
        +Any laserOwner
        +Any penOwner
        +laser(Any owner, Boolean enabled)
        +pen(Any owner, Boolean enabled)
        +release(Any owner)
    }
    class PointerTracker {
        -AngularSpan span
        -Orientation anchor
        +recenter(Orientation current)
        +position(Orientation current) PointerPosition
    }
    class PointerThrottle {
        -PointerPosition last
        +shouldSend(PointerPosition position, Long nowMillis) Boolean
        +reset()
    }
    class PointerPosition {
        +Float x
        +Float y
    }
    class Orientation {
        +Double yaw
        +Double pitch
    }
    class AngularSpan {
        +Double yaw
        +Double pitch
    }

    class PresenterFeedback {
        +PresenterToast toast
        +Boolean toastVisible
        +haptic(HapticCue cue)
        +show(String text, ToastKind kind, HapticCue cue)
        +dismiss(Long id)
        +clear()
    }
    class PresenterToast {
        +Long id
        +String text
        +ToastKind kind
    }
    class ToastKind {
        <<enumeration>>
        Next
        Previous
        Success
        Info
        Warning
    }
    class HapticCue {
        <<enumeration>>
        Light
        Selection
        Success
        Warning
    }

    PresenterWidget <|.. LaserPointerWidget
    PresenterWidget <|.. SpeakerNotesWidget
    PresenterWidget <|.. NextSlideWidget
    PresenterWidget <|.. CurrentSlideWidget
    PresenterWidget <|.. PacingTimerWidget
    PresenterWidget <|.. SlideGalleryWidget
    PresenterWidget ..> WidgetSize

    PresentationLayoutState --> PresentationLayout : selectedLayout
    PresentationLayoutState ..> PresenterWidget : assigns to slots
    PresentationLayout *-- LayoutSlot
    LayoutSlot --> WidgetSize

    LaserPointerWidget ..> PointerControls
    LaserPointerWidget ..> PenControls
    LaserPointerWidget ..> FlashlightState
    LaserPointerWidget ..> PointerSession
    LaserPointerWidget ..> PointerTracker
    LaserPointerWidget ..> PointerThrottle
    PointerTracker ..> Orientation
    PointerTracker --> AngularSpan
    PointerTracker ..> PointerPosition
    PointerThrottle --> PointerPosition
    FlashlightState --> FlashlightColor

    SpeakerNotesWidget ..> SpeakerNotes
    SpeakerNotes *-- DeckNotes
    DeckNotes *-- SlideNotes
    SpeakerNotes --> ObservedSlide

    NextSlideWidget ..> SlidePreviews
    CurrentSlideWidget ..> SlidePreviews
    SlideGalleryWidget ..> SlidePreviews
    SlideGalleryWidget ..> SlideFollowing
    SlideGalleryWidget ..> SlideControls
    SlidePreviews *-- SlidePreviewDeck
    SlidePreviews --> ObservedSlide
    SlidePreviewDeck *-- SlidePreview
    SlidePreview *-- SlidePreviewImage

    PacingTimerWidget ..> StopwatchControls
    StopwatchControls --> PresentationStopwatch

    PresenterFeedback --> PresenterToast
    PresenterFeedback ..> HapticCue
    PresenterToast --> ToastKind
```

## 5. Chrome extension (`chrome-extension/scripts`)

`background.js` builds one `PresenterConnection`, `DeckSync` and `PresentationCoordinator` per Slides tab, and shares a single `GoogleExports` and `SvgAssets`.

```mermaid
classDiagram
    class PresenterConnection {
        +Object state
        +Object session
        +WebSocket socket
        +Array capabilities
        +snapshot() Object
        +start()
        +connect()
        +canPresent() Boolean
        +sendPresentation(state)
        +sendNotes(payload)
        +sendPreviewMessage(type, payload)
        +sendPreviewBytes(bytes)
        +decide(requestId, approved)
        +end()
        -finish(error)
    }
    class DeckSync {
        +Map entries
        +Object manifest
        +Number generation
        +String error
        +snapshot(value)
        +setNotes(value)
        +sendNotes()
        +refreshNotes()
        +begin(requestId)
        +reconnect()
        +cancel()
        +fail(message)
    }
    class PresentationCoordinator {
        +String instanceId
        +Number seq
        +Port active
        +observe(port, state)
        +emit(state)
        +disconnect(port)
        +sync()
        +navigate(command, target)
        +pointer(update)
        +pen(type, input)
    }
    class GoogleExports {
        +Map pending
        +Number cooldownUntil
        +text(url, options) Promise
        +limited(attempted) Boolean
    }
    class SvgAssets {
        +Map cache
        +Number bytes
        +read(value, signal) Promise
        +clear()
    }

    class background {
        <<module>>
        +Map connections
        +Map decks
        +Map presentations
        +getDeck(tabId, deckId) DeckSync
        +getPresentation(tabId) PresentationCoordinator
    }

    background *-- PresenterConnection : one per tab
    background *-- DeckSync : one per tab
    background *-- PresentationCoordinator : one per tab
    background *-- GoogleExports : shared
    background *-- SvgAssets : shared
    DeckSync --> PresenterConnection : sends previews and notes
    PresentationCoordinator ..> PresenterConnection : publish()
    DeckSync ..> GoogleExports : catalog via background
```
