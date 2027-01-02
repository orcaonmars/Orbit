# Pagoda voice

Pagoda sounds clear, calm and professional, like a well-made product. Plain words, short sentences, no hype. It says what a thing does, in everyday terms.

## Rules

- **Say what it does.** "Pagoda sends your photos to the model you picked." Not "Pagoda facilitates multimodal ingestion."
- **Short.** One idea per sentence. Button labels are one or two words. Notices fit in two lines on a 320 dp phone.
- **Plain words.** "Key" not "credential". "Models" not "inference endpoints". "Reply length" not "completion token budget". If a term is needed, explain it once in the same line.
- **Calm, not hyped.** State the fact. Skip "powerful", "seamless", "effortless", "unlock", "empower", "elevate", "delve", "journey".
- **No slang or filler.** No "bro", "shit", "oops" or "hey there". No casual asides in product text.
- **No exclamation marks.** No "Oops!", no "Uh-oh", no "Great!".
- **No emoji** in strings, bullets or headings.
- **Be honest about limits.** "Answers can be wrong" is fine. Don't pad errors with apology.
- **Errors say what happened and what to do.** "Your server didn't accept the key. Check it in Models and providers."
- **Privacy in one clear line**, not a legal paragraph. "Stays on this phone."
- **Sentence case** for labels. No Title Case, no trailing periods on single-line labels or buttons.

## Words to use and avoid

| Use | Avoid |
| --- | --- |
| key, API key | credential, token (for the key) |
| model (what you chat with), provider (who hosts it), assistant (saved instructions) | service, connection, persona, endpoint, backend, route |
| reply, answer | completion, response (in UI) |
| reply length | completion token budget |
| stays on this phone | stored locally, persisted |
| couldn't save | failed to persist, unable to |
| chat, conversation | session, thread (in UI) |
| try again | retry (on buttons) |

## Examples

| Before | After |
| --- | --- |
| Welcome to Pagoda | Welcome to Pagoda |
| Send hundreds of photos in one message. | Send hundreds of photos in one message. |
| Choose a provider, enter its key if required, and select a model. Pagoda does not require its own account. | Pick a provider, paste its key, and choose a model. No Pagoda account needed. |
| Could not read saved prompts. Your existing file has not been overwritten. | Couldn't open your saved prompts. Nothing was changed. |
| Could not save changes. Your previous prompts are still shown. | Couldn't save that. Your last version is still here. |
| Local profile and preferences | Stays on this phone |
| Save a portable JSON backup without credentials | Save everything to a file. Keys aren't included. |
| Files are still being imported. | Still adding files… |
| Your unsaved name and instructions will be lost. | Your name and instructions won't be saved. |
| Saved locally, outside the project context budget | Saved on this phone, not sent to the model |
| Reasoning / response token budget | Reply length limit |
| Pick a service above to start | Choose a model to start |
| Ask anything | Message Gemini 2.5 Flash |

## Where the copy lives

- `app/src/main/res/values/strings.xml`: resource strings (menus, settings, projects, replies).
- Inline strings in `app/src/main/java/com/hydrogen/ai/ui/` (onboarding, sheets, notices) and `model/ErrorExplainer.kt`.
- Tests pin some copy. When you change a string, change its test in the same commit.
