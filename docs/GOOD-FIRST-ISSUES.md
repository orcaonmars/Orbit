# Good first issues

Small, self-contained tasks for a first contribution. Each one has a clear end point and a test or screen check to prove it.

## 1. Translate the first-run and settings text into one more language

- **Where:** `app/src/main/res/values/strings.xml`. Add a `values-<language>/strings.xml` folder with the same keys.
- **Start with:** the first-run lines (`Welcome to Orbit`, `Send hundreds of photos in one message.`) and the Settings rows.
- **Done when:** the app runs in that language on an emulator at 320 dp with no clipped text. Keep the voice in [docs/VOICE.md](VOICE.md): short and plain.

## 2. Audit the icon-only buttons for screen readers

- **Where:** `app/src/main/java/com/hydrogen/ai/ui/ChatScreen.kt`. Look for `contentDescription = null` on buttons that only have an icon.
- **Done when:** each button says what it does (for example "Add photos and files"), and a test or a TalkBack check confirms it.

## 3. Add an empty-state test for Memory search

- **Where:** the Memory sheet and its search (`memory_no_matches` in `strings.xml`).
- **Done when:** a JVM test shows the "No notes match that." line when the search has no hits, and the list comes back when the search is cleared.

## 4. Fix the Windows build note about `jlink`

- **Where:** [docs/BUILDING.md](BUILDING.md), the toolchain section.
- **Problem:** a JDK without `jlink` (for example the JetBrains runtime that ships with PyCharm) fails with `jlink executable ... does not exist` during `:app:compileDebugJavaWithJavac`. A full JDK 21 works.
- **Done when:** the note says which JDK to use on Windows and how to check it has `jlink.exe`.

## 5. Write a short "How replies are sent" page

- **Where:** a new `docs/HOW-IT-WORKS.md`, linked from the README.
- **Cover:** what gets sent to the model with each message (your text, the last messages that fit, photos, and memory notes), and what stays on the phone.
- **Done when:** a reader can answer "what does the model see?" without reading code. Check each claim against the code and link to the file.
