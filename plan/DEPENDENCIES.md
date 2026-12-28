# DEPENDENCIES — Policy and candidates

## 1. Policy

| Layer | Rule | Approver |
|---|---|---|
| `org-core` | No dependency. Ever. | — |
| `store` | JDK only. | — |
| `engine` | JDK first. A library only for a problem that is costly and risky to solve in-house (TOML reading). | Owner |
| `app` (interface) | Third-party JavaFX libraries are welcome when they improve the interface (DEC-013). | Lead, after evaluation |
| Build and test | Gradle plugins and test libraries. | Lead |

Every dependency, including Gradle plugins and test libraries, has a record `DEP-NNN` in this
file before it is used.

Evaluation criteria:

1. **Fit**: what it replaces, and the cost of writing that part ourselves.
2. **Health**: last release, open issues, maintainers, licence compatible with any future
   choice (DEC-022).
3. **Weight**: transitive dependencies, size added to the bundle.
4. **Closed-world friendliness** (DEC-002): no mandatory reflection, FXML or dynamic loading
   in the parts we use; explicit module or usable on the class path.
5. **Exit**: how hard it is to remove. UI libraries are wrapped behind our own controls or
   stylesheets so that removal touches one package.
6. **Safety**: a dependency never sits on the write path of Org files.

Versions are pinned in the version catalog, locked, and verified by checksum. Upgrades are
their own tasks.

## 2. Record format

```
### DEP-007 — <name>
Status: Proposed | Approved | Rejected | Removed
Coordinates and version:
Used by (module, package):
Purpose:
Alternatives considered (including in-house):
Licence:
Transitive dependencies:
Closed-world notes:
Exit plan:
Decision by / date:
```

## 3. Candidates to evaluate at M0

Versions seen on 2026-12-28 are indications; the evaluation pins the actual ones.
"Unverified" means the item was not checked for this plan and the evaluation must check it.

### Interface

| Candidate | Purpose | Notes |
|---|---|---|
| AtlantaFX (`io.github.mkpaz:atlantafx-base`, 2.1.0 seen) | Base CSS theme with light and dark variants, including a macOS-like one | CSS-first; requires JavaFX 17 or later. Evaluate as the base under our own stylesheet. |
| Ikonli (icon packs for JavaFX) | Icon fonts as nodes | Unverified: current version, module descriptors. Alternative: a small set of SVG paths bundled in-house. |
| RichTextFX (`org.fxmisc.richtext`, 0.11.x seen) | Note editor area | Candidate for DEC-023. Unverified: maintenance pace, behaviour on the pinned JavaFX. Brings transitive libraries. |
| JavaFX incubator `jfx.incubator.richtext` | Note editor area (`RichTextArea`, `CodeArea`) | Part of JavaFX since 24 as an incubating module: the API may change or be removed. Candidate for DEC-023. |
| ControlsFX | Extra controls (popovers, notifications) | Unverified. Likely unnecessary given the custom controls of `UI.md` §7. |

| A syntax-highlighting component for source blocks | Colouring code inside `#+begin_src` (DEC-034) | Unverified which JavaFX-compatible options exist. Alternative: small in-house tokenisers for a short list of languages. Decided with the editor component. |
| JDK desktop tray API (`java.desktop`), or native calls through the Foreign Function & Memory API | Menu-bar item, notifications, global shortcut (DEC-033) | Spike M0-T12. The JDK API adds a module to the runtime image; native calls add none. |

Animation, charting and docking libraries are out of scope for v1.

### Engine

| Candidate | Purpose | Notes |
|---|---|---|
| A TOML reader | Preferences (DEC-018) | Options to present to the owner: an established TOML library for the JVM (several exist; unverified which is best maintained), or an in-house reader for the subset in `CONFIG.md`. Round-tripping comments on rewrite is a requirement. |
| FSEvents through the Foreign Function & Memory API | File watching on macOS (DEC-024) | In-house binding; no library. Advisory only. |
| `io.methvin:directory-watcher` (0.19.0 seen) | File watching | Uses JNA for macOS. Alternative to the in-house binding. |

No Git library (DEC-019), no iCalendar library in v1 (the export writes a small subset of
RFC 5545 in-house), no database, no logging framework (`System.Logger`), no dependency
injection framework, no JSON library unless a need appears.

### Build and test

| Candidate | Purpose | Notes |
|---|---|---|
| JUnit | Unit tests | Current major version to pin. |
| A property-based testing library for the JVM (for instance jqwik) | Generated documents, shrinking | Unverified. Alternative: in-house generators with a seeded random source. |
| TestFX, or the JavaFX headless platform | UI tests without a display | JavaFX 26 lists a proof-of-concept headless platform; spike M0-T06 decides. |
| Formatter plugin for Google Java Style | `./og check` | Unverified which plugin; pin one. |
| Error Prone or similar | Static analysis | Optional; evaluate cost. |
| Mutation testing tool (for instance PIT) | Gate tests | Run on `store` and `org-core` only. |

## 4. Records

None yet. M0-T04 creates DEP-001 onward.
