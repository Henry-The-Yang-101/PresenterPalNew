# PresenterPal ER diagram

PresenterPal has one database: a local SQLite file on the phone (`SqliteSettingsStore`) with three tables, `app_settings`, `layout_slots` and `speaker_notes_scale`. Everything else is held in memory. The backend keeps each pairing session in `InMemorySessionStore`. The Chrome extension saves its desktop session in `chrome.storage.session`, and the phone saves its credential in the platform credential store.

The diagram shows all of these and how their keys link:

- **Phone database:** the three SQLite tables. `app_settings` is a key/value table, so the selected layout is the row whose key is `selected_layout_id`.
- **Phone catalogs:** `PRESENTATION_LAYOUT`, `LAYOUT_SLOT`, `WIDGET` and `WIDGET_SIZE` are fixed in code (`presentationLayouts`, `allWidgets`, `WidgetSize`). The tables refer to them by id.
- **Backend session store:** sessions, credentials, pairing requests and live connections, plus the latest presentation state, preview manifest and speaker notes from the desktop.
- **Saved pairing:** the extension's saved session and the phone's credential, which point back to a backend session.

```mermaid
erDiagram
    %% Phone: SQLite tables
    APP_SETTINGS {
        string key PK
        string value
    }
    LAYOUT_SLOTS {
        string layout_id PK, FK
        int slot_index PK, FK
        string widget_id FK
    }
    SPEAKER_NOTES_SCALE {
        string widget_size PK, FK
        float font_multiplier
    }

    %% Phone: catalogs defined in code
    PRESENTATION_LAYOUT {
        string id PK
        string name
    }
    LAYOUT_SLOT {
        string layout_id PK, FK
        int slot_index PK
        int quarters
        string widget_size FK
    }
    WIDGET {
        string id PK
        string display_name
    }
    WIDGET_SIZE {
        string name PK
        float height_fraction
    }

    %% Backend: in-memory session store
    SESSION {
        string id PK
        string desktop_hash FK
        string phone_hash FK
        string code UK
        long code_expires_at
        long expires_at
        long disconnect_deadline
    }
    CREDENTIAL {
        string token_hash PK
        string session_id FK
        string role
        string request_id FK
    }
    PAIRING_REQUEST {
        string id PK
        string session_id FK
        string credential_hash FK
        string label
        string phrase
        long expires_at
    }
    CLIENT_CONNECTION {
        string credential_hash PK, FK
        string session_id FK
        string role
    }
    PRESENTATION_STATE {
        string session_id PK, FK
        string instance_id
        long seq
        string mode
        string deck_id
        string slide_id FK
        int slide_number
        int slide_count
        boolean pen_supported
        boolean pen_color_supported
    }
    PREVIEW_MANIFEST {
        string session_id PK, FK
        string deck_id
        string sync_id
        string manifest_hash
    }
    PREVIEW_ENTRY {
        string sync_id PK, FK
        string slide_id PK
        string content_hash
        int width
        int height
        int byte_length
        boolean is_skipped
    }
    NOTES_UPDATE {
        string session_id PK, FK
        string deck_id
    }
    SLIDE_NOTES {
        string deck_id PK, FK
        string slide_id PK, FK
        string text
    }

    %% Saved pairing on each client
    DESKTOP_SAVED_SESSION {
        int tab_id PK
        string session_id FK
        string desktop_token
        string code
        long code_expires_at
        long session_expires_at
        boolean approved
    }
    PHONE_CREDENTIAL {
        string session_id FK
        string request_id FK
        string phone_token
        string matching_phrase
        long expires_at
        boolean approved
    }

    %% Phone relationships
    PRESENTATION_LAYOUT ||--|{ LAYOUT_SLOT : "divided into"
    WIDGET_SIZE ||--o{ LAYOUT_SLOT : "sizes"
    LAYOUT_SLOT ||--o| LAYOUT_SLOTS : "assigned in"
    WIDGET ||--o{ LAYOUT_SLOTS : "placed in"
    WIDGET }|--|{ WIDGET_SIZE : "supports"
    WIDGET_SIZE ||--o| SPEAKER_NOTES_SCALE : "scales notes at"
    PRESENTATION_LAYOUT ||--o| APP_SETTINGS : "selected in"

    %% Backend relationships
    SESSION ||--|{ CREDENTIAL : "issues"
    SESSION ||--o{ PAIRING_REQUEST : "receives"
    PAIRING_REQUEST ||--|| CREDENTIAL : "authenticated by"
    CREDENTIAL ||--o| CLIENT_CONNECTION : "opens"
    SESSION ||--o{ CLIENT_CONNECTION : "relays between"
    SESSION ||--o| PRESENTATION_STATE : "tracks"
    SESSION ||--o| PREVIEW_MANIFEST : "caches"
    PREVIEW_MANIFEST ||--|{ PREVIEW_ENTRY : "lists"
    SESSION ||--o| NOTES_UPDATE : "caches"
    NOTES_UPDATE ||--|{ SLIDE_NOTES : "contains"
    PREVIEW_ENTRY ||--o| SLIDE_NOTES : "annotated by"
    PREVIEW_ENTRY ||--o{ PRESENTATION_STATE : "shown as current"

    %% Client relationships
    SESSION ||--o{ DESKTOP_SAVED_SESSION : "restored by"
    SESSION ||--o| PHONE_CREDENTIAL : "rejoined by"
    PAIRING_REQUEST ||--o| PHONE_CREDENTIAL : "saved as"
```

## Notes on the keys

- **Composite keys:** `layout_slots` is keyed by `(layout_id, slot_index)`, so each slot of a layout holds at most one widget. Removing a widget deletes the row.
- **Validated references:** layout, widget and widget-size ids in the database aren't SQL foreign keys. They point at the code catalogs, and on load the app drops any row whose layout, slot index or widget no longer exists, or whose widget doesn't support the slot's size.
- **Credentials:** the backend stores only SHA-256 hashes of tokens. `desktop_hash` and `phone_hash` on `SESSION` are the token hashes of the desktop's credential and the approved phone's credential. Live connections are keyed by the same hash.
- **Slides:** slides are identified by Google's `slide_id` within a `deck_id`. Preview entries, speaker notes and the current presentation state join on that pair. Phone and desktop navigation sends the `slide_id`, not a slide number.
- **Lifetime:** backend rows exist only for the life of a session, and nothing about a presentation is persisted on the server.
