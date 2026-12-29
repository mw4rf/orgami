# Fixtures

Test data shared by all modules. The root build script adds this directory to the test resources
of every module: `/demo/demo.org`, `/synthetic/<name>.org`.

## What is allowed here (DEC-017)

- `demo/`: byte-identical copies of `plan/examples/demo.org` (anonymised) and
  `plan/examples/preferences.toml`. Never edit them here: change the source, then copy it with
  `cp`. A test of `checks` fails when they differ.
- `second-sample/`: an invented lending library of tools, unrelated to the demo file:
  `preferences.toml` and the Org files of its `workspace/`. For the scenarios that must work under
  any configuration. The names chosen in it must not appear in production code, like those of
  `demo/` (DEC-026, `GeneralityTest` of `checks`): choose names that are no common words. Its dates
  are around 2024-02-14.
- `synthetic/`: small invented files, see [`synthetic/README.md`](synthetic/README.md).

Nothing else. A file from a real Org directory never enters the repository, whole or in part.
`./og check` fails when an Org file appears outside the allowed directories, but it cannot tell
real data from synthetic data inside them: that is checked in review.

After adding or changing an Org file here, run `./og oracle --update`: every fixture has a dump of
the headlines that Emacs sees in it (`oracle/README.md`), and `./og check` fails without it.

## Checking a real directory (owner)

Real files are tested where they are, never copied here:

```
./og corpus <dir>
```

The command is implemented at M1-T11; until then it fails with that task identifier.

- It opens the files read-only and writes nothing.
- It prints only paths, positions, counts and hashes, never file content.
- Paths can be confidential too. If yours are, do not paste the output into an issue, a commit or
  an agent session; describe the failure with its position and counts instead.
- To turn a failure into a test, write a new synthetic file that shows the same construct.
