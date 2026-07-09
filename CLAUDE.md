# Glissanki — Conventions

Project-specific conventions that aren't obvious from the code alone. See
`docs/Glissanki_Fix_and_Improvement_Plan_v1.md` for the full milestone-by-milestone fix plan and
`docs/Glissanki_Code_Review_and_Improvement_Report_v1.md` for the underlying issue writeups these
conventions close out.

## State preservation (report §4.1, milestone M27)

User input and dialog visibility/content must never live in plain `remember { mutableStateOf(...) }`
— that state is lost on rotation and is **always** lost on process death (Android may kill a
backgrounded process at any time; "Don't keep activities" in Developer options simulates this on
every backgrounding, and is the way to test it).

- **User input** (form fields, wizard drafts) belongs in the owning `ViewModel`, backed by
  `SavedStateHandle` (`savedStateHandle.getStateFlow(key, default)` + a setter that assigns
  `savedStateHandle[key] = value`) — see `SongEditViewModel` and `OnboardingViewModel`.
- **Dialog visibility / transient dialog content** that isn't otherwise persisted belongs in
  `rememberSaveable` at minimum (composition-local, but survives rotation + process death), or in a
  VM-owned `SavedStateHandle` state if the dialog holds meaningful draft input of its own.
- **Transient, disposable UI state** (dropdown/menu expanded flags, text-field focus flags) is fine
  as plain `remember` — losing it on rotation is expected and not user-visible data loss.
- **Guard any Room-seeded re-hydration behind a persisted flag.** If a form seeds its fields from a
  database row (e.g. editing an existing entity), gate that seed with a flag stored in the same
  `SavedStateHandle` so a VM recreated after process death restores the user's *uncommitted* edits
  instead of overwriting them with the (possibly stale) database value on every re-emission.

## Subagent roster (`.claude/agents/`)

Custom subagents are defined for this project. Delegate to them instead of doing the work inline when
the task matches; each agent's file has the full prompt.

**General pipeline** — the default loop is explorer → implementer → test-runner → code-reviewer:

- **`explorer`** (haiku, read-only) — scouts the codebase to answer "where/how/what" questions across
  many files. Use to gather context before implementing or reviewing. Locates code; doesn't change it.
- **`implementer`** (sonnet) — writes/edits code for a well-specified task, following conventions.
- **`test-runner`** (haiku) — runs Gradle tests/builds and reports PASS/FAIL + failure cause. Doesn't fix.
- **`code-reviewer`** (sonnet, read-only) — reviews a change/diff for correctness and quality, ranked
  by severity. Pulls the diff itself via `git diff`; reports findings, doesn't edit.

**Domain specialists** — prefer these over the general agents for their high-risk areas:

- **`state-preservation-reviewer`** (read-only) — audits screens/VMs against the state-preservation
  rules above (§4.1 / M27). Deeper than `code-reviewer` on this one concern.
- **`room-migration-guide`** — runs the full Room schema-change ritual: version bump + `Migration` +
  schema export (`app/schemas/`) + migration test. Use for any DB schema change.
- **`scheduler-expert`** — changes/bugs in the spaced-repetition algorithm (`domain/scheduler`);
  grounds itself in the algorithm docs + test suite first.
- **`kotlin-test-author`** — writes JVM unit tests in the house style (JUnit4 + coroutines-test, no
  mockk/Turbine).
- **`security-auditor`** (opus, read-only) — pre-merge security review. Run it **only** when a change
  touches auth/credentials, payments, or untrusted-input handling (backup import, form input,
  reference-link URLs, raw SQL, exported components, signing/secrets) — **not** on every commit.
