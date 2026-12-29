package orgami.engine.operations;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Entry;

/** The files of a case when a step begins, for the translation of its command. */
final class CaseFiles {
  private final OperationCase one;
  private final Step step;
  private final Preferences preferences;
  private final Path home;
  private final Map<String, String> texts;
  private final int shift;

  /**
   * @param home the home directory, which Org writes {@code ~}
   * @param texts every file, by name
   * @param shift how many entries of {@code input.org} are not of the case
   */
  CaseFiles(
      OperationCase one,
      Step step,
      Preferences preferences,
      Path home,
      Map<String, String> texts,
      int shift) {
    this.one = one;
    this.step = step;
    this.preferences = preferences;
    this.home = home;
    this.texts = Map.copyOf(texts);
    this.shift = shift;
  }

  /** Returns the case, for its variables. */
  OperationCase one() {
    return one;
  }

  Preferences preferences() {
    return preferences;
  }

  Path home() {
    return home;
  }

  /** Returns the path of a file, there or not; {@code org-directory} is where they all are. */
  Path path(String name) {
    return directory(home).resolve(name);
  }

  static Path directory(Path home) {
    return home.resolve("oracle");
  }

  boolean exists(String name) {
    return texts.containsKey(name);
  }

  /** Returns the names of the files that exist, in alphabetical order. */
  List<String> names() {
    return texts.keySet().stream().sorted().toList();
  }

  /** Returns a file that exists. */
  OrgFile file(String name) {
    if (!exists(name)) {
      throw new AssertionError(one + ": no file " + name);
    }
    return fileOrEmpty(name);
  }

  OrgFile fileOrEmpty(String name) {
    return Harness.file(preferences, path(name), texts.getOrDefault(name, ""));
  }

  /** Returns the file in which the command is called. */
  OrgFile file() {
    return file(step.file());
  }

  /** Returns the place of the entry on which the command is called; -1 for none. */
  int entry() {
    return step.target().map(title -> Replay.locate(file(), title, shift(step.file()))).orElse(-1);
  }

  /** Returns the place of the entry under these titles, the first one of the first level. */
  int find(String name, List<String> titles) {
    OrgFile file = file(name);
    List<Entry> all = file.document().allEntries();
    List<Entry> children = file.document().entries();
    Entry found = null;
    for (String title : titles) {
      found =
          children.stream()
              .filter(entry -> all.indexOf(entry) >= shift(name))
              .filter(entry -> Replay.isTitled(file, entry, title))
              .findFirst()
              .orElseThrow(() -> new AssertionError(one + ": no entry with these titles"));
      children = found.entries();
    }
    return all.indexOf(found);
  }

  private int shift(String name) {
    return name.equals(OperationCase.INPUT) ? shift : 0;
  }
}
