# UI/UX mockups

Clickable HTML prototypes the user approved before the real screens were built. Each one is a plain web page
(HTML, CSS, and JavaScript, no framework) that only simulates the screens; the real app is native (Compose on
Android, `server/` for FluidMessages Web). Each is also published as a Claude Artifact, which gives the shareable link.

## Layout

```
mockups/<name>/
  index.html
  style.css
  app.js
  mockup.json
```

`mockup.json` records what the mockup was made against:

```json
{
  "title": "Encrypted backup form",
  "artifact": "https://claude.ai/…",
  "approved": "2026-12-05",
  "version": "0.59.0",
  "commit": "337687c",
  "mirrors": ["app/src/main/kotlin/org/fluidmessages/BackupForms.kt", "server/settings.js"]
}
```

- `approved`: the date the user approved it, or `null` while it's still a draft.
- `version` and `commit`: the app version and git commit when it was approved, or made if it's still a draft.
- `mirrors`: the real source files that build these screens.

## Is it still current?

```bash
./scripts/mockup-status
```

For each mockup, this lists how many commits have changed its `mirrors` files since its `commit`, and how many
releases have shipped since its `version`. It reports one of these:

- **current**: none of its files have changed since.
- **drifting**: its files have changed a little (1 to 4 commits). Check the changes against the mockup.
- **stale**: 5 or more commits changed its files, a file it lists is gone, or it's 3 or more minor releases behind. Use the real app as the reference, and update the mockup before the next UI change.

`./scripts/mockup-status --check` also exits with an error if a `mockup.json` is missing or malformed.
