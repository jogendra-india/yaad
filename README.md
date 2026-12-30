# Yaad

**Yaad** is a simple, offline Android app for spaced-repetition revision. Save what you study (photos, handwriting, voice notes, videos, keywords) and Yaad reminds you to revise it at growing intervals: 1, 2, 4, 7, 15, 30, 60 days by default.

**[Download the latest APK](https://github.com/jogendra-india/yaad/releases/latest)**

## Features

- **Rich notes**: title, deck (subject), keywords, formatted text, plus camera/gallery photos, a handwriting pad, voice recordings, videos and documents (PDF, Markdown, text and HTML open in Yaad's own viewer, with pinch zoom for PDFs; Word, PowerPoint and the rest open in the app that handles them). Any attachment can be saved back to the phone.
- **Annotate and edit**: draw on photos and PDF pages (pen, bold, highlighter, eraser, undo; two fingers zoom). A stylus works too, with palm rejection: once a stylus is used, fingers only move the page, and the stylus eraser end erases. Drawings on photos are saved into the image; PDF annotations are kept beside the PDF (so pages stay sharp) and drawn into the copy when you save or share it. Markdown, text and HTML files can be edited in place.
- **Guided walkthrough (Seekho)**: notes sent with a reading order wait in their deck's walkthrough and are shown one by one, in order; each starts its revision schedule once read.
- **Say your answer**: record a spoken answer on any card, play it back against the note, and keep it on the note if you like.
- **Mock interview**: a deck in random order with a two-minute timer per question; the answer is revealed when time is up. The schedule is untouched.
- **Smart schedule (optional)**: Settings → Revision schedule → FSRS, the algorithm Anki uses, sets each note's gap from how well you remember it.
- **Related notes**: notes can link to each other; tap a link to open that note.
- **Share a deck's note list**: Library → deck → menu → *Share deck list* posts the titles, keys and a short summary of each note (never files) to your server and returns a read-only link. Give it to an LLM before asking for new notes so it doesn't repeat what you already have. Sharing again retires the previous link.
- **Spaced repetition**: each review is rated *Bhool gaya* (forgot), *Thoda* (partly) or *Yaad tha* (remembered). Forgot restarts the schedule, partly repeats the current gap, remembered moves to the next one. Each rating button shows when the note will come back.
- **Active recall**: only the title is shown first; tap to reveal keywords, notes and attachments. The pencil in the review bar edits the current card and brings you back to it.
- **Read aloud (Suno)**: a speaker button reads a note (on its page, in review once the answer shows, and in the walkthrough) and Markdown, text and HTML files in the viewer, with the phone's text-to-speech: Google's engine and the best installed Indian English voice by default, chosen voice and speed in Settings → Read aloud (with a sample). Symbols, emoji, links and code are tidied for the ear and paragraphs get a short pause. Tap again to stop.
- **Copy a text file**: Markdown and text attachments have a copy button that copies the whole file.
- **Copy anything**: long-press to select and copy text on every screen except review and practice (and in the Markdown/HTML viewers).
- **Daily digests**: any number of reminder times per day, each with its own toggle, plus a master switch. Notifications have *Revise* and *Snooze 1h* actions and survive reboots.
- **Decks and stars**: browse notes by deck (each note shows when it was added), star important ones, search across titles, keywords and notes, and run a practice session over any deck without touching its schedule.
- **Custom schedules**: set a default interval list and override it per note.
- **Backup**: export or import everything (notes, media, history, settings) as a single `.zip`.
- **Reading font**: [Atkinson Hyperlegible Next](https://www.brailleinstitute.org/freefont/) by default (Braille Institute, built for legibility: I/l/1 and 0/O look clearly different), bundled so it works offline. Settings → Reading font switches back to the system font.
- **Day / Night / System theme**, optional Material You colours, and animated transitions.
- **Inbox sync (optional)**: send notes, screenshots, drawings, voice, video and documents from Chrome with the [browser extension](extension/), then pull down on Home (or tap **Sync**) to bring them in. Needs your own server (see [Sync](#sync)).
- **Offline first**: no account. The app only goes online when you tap *Check for update* or *Sync*.

## Sync

Sync is one way and manual: the browser extension adds notes to an inbox on your server, and the app pulls them in only when you pull down on Home or tap **Sync** (Home top bar, or Settings → Sync). A note is deleted from the server only after the phone has saved it, files included, so an interrupted sync never loses anything; the next tap picks up where it stopped.

Set the same two values in the app (Settings → Sync) and in the extension (its Settings page):

- **Server URL**: the inbox API base, e.g. `https://your-server.example/api/yaad`
- **Key**: the inbox key issued by your server

The server API is a handful of endpoints, all authenticated with the `X-Yaad-Key` header except the read-only deck share link:

| Method | Path | Used by |
|---|---|---|
| `GET` | `/ping/` | both, to test the URL and key |
| `POST` | `/entries/` | extension: multipart `title`, `body`, `subject`, `keywords[]`, `source_url`, `files[]`, `kinds[]` (`photo`, `handwriting`, `audio`, `video`, `document`) |
| `GET` | `/entries/?limit=&offset=` | app: waiting entries, oldest first |
| `GET` | `/attachments/<id>/` | app: one file |
| `POST` | `/entries/ack/` | app: `{"ids": [...]}` once saved; the server deletes them |
| `POST` | `/decks/` | app: `{"deck", "notes": [{"title", "key", "position", "keywords", "summary", "mastered"}]}`; returns a `share_url` |
| `GET` | `/decks/`, `/decks/<id>/` | CLI / LLM tooling: shared deck lists (JSON + Markdown) |
| `GET` | `/shared/<token>/` | anyone with the link: the deck list as Markdown, read-only, no key |

An entry may also carry `key` (a stable id: re-sending the same key updates the note on the phone and keeps its schedule), `position` (reading order for the walkthrough) and `related` (keys of other notes).

An entry with `expires_at` (ISO 8601 with an offset) is temporary: at that time the note deletes itself from the phone too, files included, with no internet needed. If the phone is off or the alarm is missed, it goes the next time the app starts. Every other note stays until you delete it.

## Tech

Kotlin, Jetpack Compose (Material 3), Navigation Compose, Room, AlarmManager (inexact, doze-friendly), Coil (images and video frames), PdfRenderer (PDF pages), [marked](https://github.com/markedjs/marked) (MIT, bundled in `app/src/main/assets/viewer/`) for Markdown in an offline WebView. Atkinson Hyperlegible Next fonts are under the SIL Open Font License (`app/src/main/assets/viewer/OFL-AtkinsonHyperlegibleNext.txt`). Min SDK 26, target SDK 35.

## Build

```sh
./gradlew :app:assembleDebug        # APK at app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest    # scheduler unit tests
```

Open the project in Android Studio (JDK 17+; the bundled JBR works) to run it on a device or emulator.
