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
