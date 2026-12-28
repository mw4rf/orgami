# orgami

orgami is a general-purpose desktop Org system: calendar, tasks and notes on top of a
directory of Emacs Org-mode files. The files stay plain `.org` files, edited by Emacs and by
orgami side by side.

The project is at its first milestone; there is no usable application yet.

## Prerequisites

JDK 25, installed where Gradle can find it (`JAVA_HOME`, `PATH`, or a standard location of the
system). The build never downloads a JDK. Gradle itself comes with the wrapper.

## Commands

| Command | Effect |
|---|---|
| `./og check` | format check, compile all modules with `-Werror`, unit tests |
| `./og test [:module]` | tests of all modules or one, for example `./og test :store` |
| `./og format` | apply the formatter to all Java sources |
| `./og hooks install` | install the pre-push hook |

`oracle`, `fuzz`, `bench`, `run`, `package` and `corpus` are reserved: they fail with the
identifier of the task that will implement them.

## Pre-push hook

There is no hosted CI: `./og check` is the gate. Run `./og hooks install` once per clone. Git
then runs `.githooks/pre-push` before each push and blocks the push when the check fails. The
hook checks the working tree, not the commits being pushed.

## Fixtures

Test data lives in [`fixtures/`](fixtures/README.md) and is on the test class path of every
module. Only the anonymised demo file and synthetic files are allowed. `./og check` fails when an
Org file, or an Emacs backup of one, appears anywhere else than `fixtures/`, `plan/examples/` or
`oracle/cases/`, even if git ignores it.

## Changing a dependency

Versions are pinned in `gradle/libs.versions.toml`, locked in the `*.lockfile` files and
verified by checksum. After an approved change (`plan/DEPENDENCIES.md`), regenerate both, with
an empty Gradle home so that no artifact is missed. The `dependencies` tasks resolve the
configurations that `check` does not; without them their lock state is lost:

```
GRADLE_USER_HOME=$(mktemp -d) ./gradlew check :dependencies :org-core:dependencies \
  :store:dependencies :engine:dependencies :app:dependencies :cli:dependencies \
  :oracle:dependencies :checks:dependencies \
  --rerun-tasks --write-locks --write-verification-metadata sha256
```

Review the diff of `gradle/verification-metadata.xml`.

## Working on the project

Read [`AGENTS.md`](AGENTS.md), then [`plan/PLAN.md`](plan/PLAN.md).
