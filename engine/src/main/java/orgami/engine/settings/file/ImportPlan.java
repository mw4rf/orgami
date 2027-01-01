package orgami.engine.settings.file;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Predicate;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.PreferencesEdit;
import orgami.engine.preferences.StateDocument;
import orgami.engine.settings.file.ImportOutcome.Step;
import orgami.engine.settings.file.SettingsFile.Head;
import orgami.engine.settings.file.SettingsFile.Palette;
import orgami.engine.settings.file.SettingsFile.Stylesheet;

/**
 * What an import of settings would change and write on this computer (plan/CONFIG.md §20).
 * Immutable and pure: making one reads and writes no file, and asks of the computer only whether a
 * path exists, through a predicate. {@link SettingsFolder#apply} carries it out.
 *
 * <p>The preferences that it gives have no error, unless {@link #mustChoose} names a folder; it is
 * then not carried out. They are those of the file character for character, but for the paths that
 * {@link #places} tells to be other ones.
 */
public final class ImportPlan {
  private static final PreferencePath LANGUAGE = PreferencePath.of("ui", "language");

  private static final String SHORTCUTS = "shortcuts";

  /** What is made of a file, of the settings in force and of what the user has answered. */
  public sealed interface Result {}

  public record Planned(ImportPlan plan) implements Result {
    public Planned {
      Objects.requireNonNull(plan);
    }
  }

  /**
   * No plan can be made.
   *
   * @param problems the errors of the preferences concerned, with their lines in the text of these
   *     preferences; they may quote it. Else empty.
   */
  public record Refused(Reason reason, List<PreferenceProblem> problems) implements Result {
    public Refused {
      Objects.requireNonNull(reason);
      problems = List.copyOf(problems);
    }

    /** Returns the reason in words, which quote nothing. */
    public Phrase phrase() {
      return Phrase.of(reason.kind);
    }

    /** Leaves out what the problems say. */
    @Override
    public String toString() {
      return "Refused[" + reason + ", problems=" + problems.size() + "]";
    }
  }

  /** Why there is no plan. */
  public enum Reason {
    PREFERENCES_OF_FILE_HAVE_ERRORS(Kind.SETTINGS_PREFERENCES_HAVE_ERRORS),
    PREFERENCES_HERE_HAVE_ERRORS(Kind.SETTINGS_HERE_HAVE_ERRORS),
    /** An answer is about no folder of the workspace, or its new place is no whole path. */
    NO_SUCH_FOLDER(Kind.SETTINGS_NO_SUCH_FOLDER),
    /** The paths cannot be changed and nothing else. */
    NOT_REBASED(Kind.SETTINGS_NOT_REBASED);

    private final Kind kind;

    Reason(Kind kind) {
      this.kind = kind;
    }
  }

  /**
   * The preferences to write.
   *
   * @param text the whole new content
   * @param expected what {@code preferences.toml} must still hold when it is replaced; empty for no
   *     such file
   */
  public record NewPreferences(String text, Optional<String> expected) {
    /** Describes the sizes only. */
    @Override
    public String toString() {
      return "NewPreferences[" + text.length() + ", " + expected.map(String::length) + "]";
    }
  }

  /**
   * A path that the new settings name.
   *
   * @param key the key of the preferences; empty for a pinned file
   * @param written as the file has it
   * @param now as it will be written here
   * @param here whether something is at that path on this computer, or will be after the import
   */
  public record Place(Optional<PreferencePath> key, String written, String now, boolean here) {
    public Place {
      Objects.requireNonNull(key);
      Objects.requireNonNull(written);
      Objects.requireNonNull(now);
    }

    @Override
    public String toString() {
      return "Place[" + key + ", " + here + "]";
    }
  }

  /** What becomes of a palette or of a stylesheet of the file. */
  public enum Effect {
    NEW,
    /** The same is there already. */
    SAME,
    /** It takes the place of another one of this computer. */
    REPLACES
  }

  /** A palette to write. */
  public record NewPalette(Palette palette, Effect effect) {
    public NewPalette {
      Objects.requireNonNull(palette);
      Objects.requireNonNull(effect);
    }
  }

  /** What is made of the stylesheet of the file. */
  public enum SheetFate {
    /** The file has none, or it was not chosen. */
    NONE,
    /** It is written at the name that the preferences give it. */
    WRITTEN,
    /** Nothing is where the preferences look for it: it is written beside them, and named there. */
    WRITTEN_BESIDE,
    /** A file is where the preferences look for it. Nothing is written. */
    HERE,
    /** The preferences of the file look for it elsewhere, and were not chosen. */
    NOT_WITHOUT_PREFERENCES
  }

  /**
   * A step of the import.
   *
   * @param count the palettes, the pinned files or the values of the arrangement; else 1
   * @param bytes the size of what is written; empty where only values of a file change, and for the
   *     copy of the former settings, which is made later
   */
  public record Write(Step step, int count, OptionalLong bytes) {
    public Write {
      Objects.requireNonNull(step);
      Objects.requireNonNull(bytes);
    }
  }

  /** What applies only when orgami is opened again. */
  public enum AtNextStart {
    PINNED,
    ARRANGEMENT,
    LANGUAGE,
    SHORTCUTS
  }

  private record Edit(PreferencePath at, String value) {}

  /** Ends the making of a plan. It never leaves this class. */
  private static final class Refusal extends Exception {
    private static final long serialVersionUID = 1L;

    private final transient Refused refused;

    Refusal(Reason reason, List<PreferenceProblem> problems) {
      super(reason.name(), null, false, false);
      this.refused = new Refused(reason, problems);
    }
  }

  // --- The plan ------------------------------------------------------------------

  private final Head head;
  private int unknown;
  private final Set<SettingsPart> parts;
  private final Set<SettingsPart> chosen;
  private final List<String> mustChoose = new ArrayList<>();
  private final List<Place> places = new ArrayList<>();
  private final List<NewPalette> palettes = new ArrayList<>();
  private List<SettingsChange> changes = List.of();
  private Optional<NewPreferences> preferences = Optional.empty();
  private SheetFate sheetFate = SheetFate.NONE;
  private Optional<Stylesheet> stylesheet = Optional.empty();
  private Effect sheetEffect = Effect.NEW;
  private Optional<List<String>> pinned = Optional.empty();
  private Optional<Map<PreferencePath, Object>> arrangement = Optional.empty();

  /**
   * Makes the plan of an import.
   *
   * @param current the settings in force, as {@link SettingsFolder#collect} gives them
   * @param read the file, read with {@link Arrangement#PATHS}
   * @param choice the parts that are wanted; those that the file does not have are left out
   * @param roots the new place of folders of {@code workspace.roots}, by their path as the file has
   *     it. It is a whole path, or starts with {@code ~/}.
   * @param home the home directory of this computer
   * @param exists whether something is at a path of this computer, given as it is written: with
   *     {@code ~/} for the home, or from the folder of the preferences
   */
  public static Result of(
      SettingsFile current,
      SettingsReader.Read read,
      Set<SettingsPart> choice,
      Map<String, String> roots,
      String home,
      Predicate<String> exists) {
    return make(current, read, SettingsPart.in(read.file()), choice, roots, home, exists);
  }

  /**
   * Makes the plan that puts back former settings. Every part is taken, and what the former
   * settings did not have is as if it had never been set: the preferences become an empty text, no
   * file is pinned, the arrangement returns to its default. Files are not removed: a palette or a
   * stylesheet that came since stays.
   *
   * @param former a copy that {@link SettingsFolder#former} gives
   */
  public static Result restoring(
      SettingsFile current, SettingsReader.Read former, String home, Predicate<String> exists) {
    SettingsFile file = former.file();
    Set<SettingsPart> parts = EnumSet.noneOf(SettingsPart.class);
    parts.addAll(SettingsPart.in(file));
    for (SettingsPart part :
        List.of(SettingsPart.PREFERENCES, SettingsPart.PINNED, SettingsPart.ARRANGEMENT)) {
      if (SettingsPart.in(current).contains(part)) {
        parts.add(part);
      }
    }
    return make(current, former, parts, SettingsPart.ALL, Map.of(), home, exists);
  }

  private static Result make(
      SettingsFile current,
      SettingsReader.Read read,
      Set<SettingsPart> parts,
      Set<SettingsPart> choice,
      Map<String, String> roots,
      String home,
      Predicate<String> exists) {
    try {
      ImportPlan plan = new ImportPlan(read, parts, choice);
      // An address is no path: nobody looks whether it is there.
      plan.fill(
          current,
          read.file(),
          roots,
          home,
          path -> !SettingsPaths.isAddress(path) && exists.test(path));
      return new Planned(plan);
    } catch (Refusal e) {
      return e.refused;
    }
  }

  private ImportPlan(SettingsReader.Read read, Set<SettingsPart> parts, Set<SettingsPart> choice) {
    this.head = read.file().head();
    this.unknown = read.unknown();
    this.parts = Collections.unmodifiableSet(parts);
    Set<SettingsPart> both = EnumSet.noneOf(SettingsPart.class);
    both.addAll(parts);
    both.retainAll(choice);
    this.chosen = Collections.unmodifiableSet(both);
  }

  private void fill(
      SettingsFile current,
      SettingsFile file,
      Map<String, String> roots,
      String home,
      Predicate<String> exists)
      throws Refusal {
    PreferencesDocument here = document(current.preferences().orElse(""));
    if (here.result().hasErrors()) {
      throw new Refusal(Reason.PREFERENCES_HERE_HAVE_ERRORS, here.result().errors());
    }
    PreferencesDocument given = document(file.preferences().orElse(""));
    List<Integer> foreign = foreignRoots(given);
    if (given.result().errors().size() > foreign.size()) {
      throw new Refusal(Reason.PREFERENCES_OF_FILE_HAVE_ERRORS, given.result().errors());
    }
    requireRoots(given, roots);
    Rebasing rebasing = new Rebasing(roots, home);

    List<Edit> edits = rebased(given, roots, home);
    Optional<String> sheetName = sheetName(given, edits);
    planStylesheet(current, file, sheetName, edits, exists);
    if (chosen.contains(SettingsPart.PREFERENCES)) {
      planPreferences(current, here, given, edits, exists);
    }
    if (chosen.contains(SettingsPart.PALETTES)) {
      for (Palette palette : file.palettes()) {
        palettes.add(new NewPalette(palette, effect(current, palette)));
      }
    }
    if (chosen.contains(SettingsPart.PINNED)) {
      List<String> moved = new ArrayList<>();
      for (String place : file.pinned().orElse(List.of())) {
        moved.add(pinned(place, rebasing, exists));
      }
      pinned = Optional.of(List.copyOf(moved));
    }
    planArrangement(file, rebasing);
  }

  private static PreferencesDocument document(String text) {
    return PreferencesDocument.of(text.getBytes(StandardCharsets.UTF_8));
  }

  // --- Preferences -----------------------------------------------------------------

  /**
   * Returns which folders of the workspace are whole paths of another system. They are an error of
   * the preferences here, and the only one that an answer of the user mends.
   */
  private static List<Integer> foreignRoots(PreferencesDocument document) {
    List<String> roots = roots(document);
    List<String> wrong =
        document.result().errors().stream().map(PreferenceProblem::path).distinct().toList();
    List<Integer> foreign = new ArrayList<>();
    for (int i = 0; i < roots.size(); i++) {
      if (SettingsPaths.isWhole(roots.get(i))
          && wrong.contains(SettingsPaths.ROOTS.item(i).toString())) {
        foreign.add(i);
      }
    }
    return foreign;
  }

  /** Returns the folders of the workspace; a value that is none has an error of its own. */
  private static List<String> roots(PreferencesDocument document) {
    return document.value(SettingsPaths.ROOTS).filter(List.class::isInstance).stream()
        .flatMap(value -> ((List<?>) value).stream())
        .map(item -> item instanceof String text ? text : "")
        .toList();
  }

  private static void requireRoots(PreferencesDocument given, Map<String, String> answers)
      throws Refusal {
    for (Map.Entry<String, String> answer : answers.entrySet()) {
      if (answer.getKey().isBlank()
          || roots(given).stream().noneMatch(root -> Rebasing.isSame(root, answer.getKey()))
          || !SettingsPaths.isWhole(answer.getValue())) {
        throw new Refusal(Reason.NO_SUCH_FOLDER, List.of());
      }
    }
  }

  /** Returns the values of the preferences that are under a folder with a new place. */
  private static List<Edit> rebased(
      PreferencesDocument given, Map<String, String> roots, String home) throws Refusal {
    Rebasing rebasing = new Rebasing(roots, home);
    // The location of an archive is a format: a per cent sign of a name is doubled in it.
    Map<String, String> doubled = new LinkedHashMap<>();
    roots.forEach((from, to) -> doubled.put(from.replace("%", "%%"), to.replace("%", "%%")));
    Rebasing ofArchives = new Rebasing(doubled, home.replace("%", "%%"));
    List<Edit> edits = new ArrayList<>();
    for (SettingsPaths.Value value : SettingsPaths.in(given)) {
      boolean archive = value.key().equals(SettingsPaths.ARCHIVE);
      Optional<String> now = (archive ? ofArchives : rebasing).follow(value.path());
      if (archive && now.filter(path -> path.contains("::")).isPresent()) {
        throw new Refusal(Reason.NOT_REBASED, List.of());
      }
      now.filter(path -> !path.equals(value.path()))
          .ifPresent(path -> edits.add(new Edit(value.at(), path + value.rest())));
    }
    return edits;
  }

  private void planPreferences(
      SettingsFile current,
      PreferencesDocument here,
      PreferencesDocument given,
      List<Edit> edits,
      Predicate<String> exists)
      throws Refusal {
    String text = edited(given, edits);
    PreferencesDocument now = document(text);
    List<Integer> foreign = foreignRoots(now);
    if (now.result().errors().size() > foreign.size() || !saysTheSame(given, now, edits)) {
      throw new Refusal(Reason.NOT_REBASED, now.result().errors());
    }
    List<String> written = roots(given);
    foreign.forEach(index -> mustChoose.add(written.get(index)));
    preferences = Optional.of(new NewPreferences(text, current.preferences()));
    changes = SettingsChange.between(here, now);
    for (SettingsPaths.Value value : SettingsPaths.in(given)) {
      if (value.key().equals(SettingsPaths.ARCHIVE)) {
        // Its name is a pattern, and the file is made when it is needed: nothing is missing.
        continue;
      }
      String path = now.value(value.at()).map(String.class::cast).orElseThrow();
      boolean brought = value.key().equals(SettingsPaths.STYLESHEET) && stylesheet.isPresent();
      places.add(
          new Place(Optional.of(value.key()), value.path(), path, brought || exists.test(path)));
    }
  }

  /** Changes values of the text and nothing else. */
  private static String edited(PreferencesDocument given, List<Edit> edits) throws Refusal {
    if (edits.isEmpty()) {
      return given.text();
    }
    if (given.result().hasErrors()) {
      // The editor takes no text with an error, which a folder of another system is here. This
      // one knows no preferences, and makes sure in the same way that nothing else changes.
      return editedAsToml(given.text(), edits);
    }
    List<PreferencesChange> sets =
        edits.stream()
            .<PreferencesChange>map(edit -> new PreferencesChange.Set(edit.at(), edit.value()))
            .toList();
    return switch (given.apply(sets)) {
      case PreferencesEdit.Done(String text, _) -> text;
      case PreferencesEdit.Refused(_, List<PreferenceProblem> problems) ->
          throw new Refusal(Reason.NOT_REBASED, problems);
    };
  }

  private static String editedAsToml(String text, List<Edit> edits) throws Refusal {
    String mark = text.startsWith("\ufeff") ? "\ufeff" : "";
    try {
      StateDocument document = StateDocument.parse(text.substring(mark.length())).orElseThrow();
      for (Edit edit : edits) {
        document = document.with(edit.at(), edit.value());
      }
      return mark + document.text();
    } catch (IllegalArgumentException e) {
      throw new Refusal(Reason.NOT_REBASED, List.of());
    }
  }

  private static boolean saysTheSame(
      PreferencesDocument before, PreferencesDocument after, List<Edit> edits) {
    PreferencePath root = new PreferencePath(List.of());
    Object expected = before.value(root).orElseThrow();
    for (Edit edit : edits) {
      expected = with(expected, edit.at().steps(), edit.value());
    }
    return expected.equals(after.value(root).orElseThrow());
  }

  private static Object with(Object container, List<Object> steps, String value) {
    if (steps.isEmpty()) {
      return value;
    }
    List<Object> rest = steps.subList(1, steps.size());
    if (container instanceof List<?> list) {
      List<Object> copy = new ArrayList<>(list);
      int index = (Integer) steps.getFirst();
      copy.set(index, with(copy.get(index), rest, value));
      return copy;
    }
    Map<Object, Object> copy = new LinkedHashMap<>((Map<?, ?>) container);
    copy.compute(steps.getFirst(), (_, former) -> with(former, rest, value));
    return copy;
  }

  // --- The other parts ---------------------------------------------------------------

  /** Returns how the preferences of the file will name the stylesheet, if they name one. */
  private static Optional<String> sheetName(PreferencesDocument given, List<Edit> edits) {
    return edits.stream()
        .filter(edit -> edit.at().equals(SettingsPaths.STYLESHEET))
        .map(Edit::value)
        .findFirst()
        .or(() ->
            given
                .value(SettingsPaths.STYLESHEET)
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(text -> !text.isBlank()));
  }

  private void planStylesheet(
      SettingsFile current,
      SettingsFile file,
      Optional<String> named,
      List<Edit> edits,
      Predicate<String> exists) {
    if (!chosen.contains(SettingsPart.STYLESHEET)) {
      return;
    }
    Stylesheet sheet = file.stylesheet().orElseThrow();
    // Of a name inside the directory, or of none, nothing is to be asked or changed.
    String name = named.orElse(sheet.name());
    if (SettingsNames.isStylesheet(name)) {
      sheetFate = SheetFate.WRITTEN;
      stylesheet = Optional.of(new Stylesheet(name, sheet.text()));
    } else if (!chosen.contains(SettingsPart.PREFERENCES)) {
      sheetFate = SheetFate.NOT_WITHOUT_PREFERENCES;
      return;
    } else if (exists.test(name)) {
      sheetFate = SheetFate.HERE;
      return;
    } else {
      sheetFate = SheetFate.WRITTEN_BESIDE;
      stylesheet = Optional.of(sheet);
      edits.removeIf(edit -> edit.at().equals(SettingsPaths.STYLESHEET));
      edits.add(new Edit(SettingsPaths.STYLESHEET, sheet.name()));
    }
    Stylesheet wanted = stylesheet.get();
    Optional<Stylesheet> known =
        current.stylesheet().filter(mine -> SettingsNames.alike(mine.name(), wanted.name()));
    sheetEffect =
        known.isPresent()
            ? known.get().text().equals(wanted.text()) ? Effect.SAME : Effect.REPLACES
            : exists.test(wanted.name()) ? Effect.REPLACES : Effect.NEW;
  }

  private static Effect effect(SettingsFile current, Palette palette) {
    return current.palettes().stream()
        .filter(mine -> SettingsNames.alike(mine.name(), palette.name()))
        .findFirst()
        .map(mine -> mine.text().equals(palette.text()) ? Effect.SAME : Effect.REPLACES)
        .orElse(Effect.NEW);
  }

  /** A pinned file is one text: how it is opened, a space and the path. */
  private String pinned(String place, Rebasing rebasing, Predicate<String> exists) {
    int start = place.indexOf(' ') + 1;
    String path = place.substring(start);
    if (start == 0 || path.isBlank()) {
      return place;
    }
    String now = rebasing.follow(path).orElse(path);
    places.add(new Place(Optional.empty(), path, now, exists.test(now)));
    return place.substring(0, start) + now;
  }

  /**
   * A value of the wrong kind is left out as a key that is not known is. The places in it follow
   * the folders, but are none of {@link #places}: a group of a folder that is not here is nothing.
   */
  private void planArrangement(SettingsFile file, Rebasing rebasing) {
    Map<PreferencePath, Object> values = new LinkedHashMap<>();
    for (Arrangement.Key key : Arrangement.KEYS) {
      Object value = file.arrangement().get(key.path());
      if (value != null && key.kind().fits(value)) {
        values.put(
            key.path(),
            Arrangement.withPaths(key, value, path -> rebasing.follow(path).orElse(path)));
      }
    }
    unknown += file.arrangement().size() - values.size();
    if (chosen.contains(SettingsPart.ARRANGEMENT)) {
      arrangement = Optional.of(Collections.unmodifiableMap(values));
    }
  }

  // --- What it says -------------------------------------------------------------------

  /** Returns where the file comes from. */
  public Head head() {
    return head;
  }

  /** Returns how many keys and values of the file this orgami does not know, and leaves out. */
  public int unknown() {
    return unknown;
  }

  /** Returns the parts that can be chosen. */
  public Set<SettingsPart> parts() {
    return parts;
  }

  /** Returns the parts that are imported. */
  public Set<SettingsPart> chosen() {
    return chosen;
  }

  /**
   * Returns the keys of the preferences that change, as {@link SettingsChange} orders them; none if
   * the preferences are not chosen. With none the text may still be another one: its comments and
   * its order do not count.
   */
  public List<SettingsChange> changes() {
    return changes;
  }

  /**
   * Returns the paths that the chosen parts name: those of the preferences in the order of {@link
   * SettingsPaths#KEYS}, without that of the archive, then the pinned files.
   */
  public List<Place> places() {
    return Collections.unmodifiableList(places);
  }

  /** Returns the folders of the workspace that are not on this computer, after the answers. */
  public List<Place> missingRoots() {
    return places.stream()
        .filter(place -> place.key().equals(Optional.of(SettingsPaths.ROOTS)) && !place.here())
        .toList();
  }

  /**
   * Returns the folders of the workspace, as the file has them, that are paths of another system:
   * without a new place for each, the preferences would be wrong here, and the import is not
   * carried out.
   */
  public List<String> mustChoose() {
    return Collections.unmodifiableList(mustChoose);
  }

  /** Tells whether the plan can be carried out. */
  public boolean isReady() {
    return mustChoose.isEmpty();
  }

  public Optional<NewPreferences> preferences() {
    return preferences;
  }

  public List<NewPalette> palettes() {
    return Collections.unmodifiableList(palettes);
  }

  public SheetFate sheetFate() {
    return sheetFate;
  }

  /** Returns the stylesheet to write, under its name in the directory of the application. */
  public Optional<Stylesheet> stylesheet() {
    return stylesheet;
  }

  /** Returns whether that stylesheet takes the place of a file; of no meaning without one. */
  public Effect sheetEffect() {
    return sheetEffect;
  }

  /** Returns all files to pin, with {@code ~/} for the home; empty if this part is not chosen. */
  public Optional<List<String>> pinned() {
    return pinned;
  }

  /**
   * Returns the whole new arrangement: a key of {@link Arrangement} that is not in it returns to
   * its default. Its places have {@code ~/} for the home. Empty if this part is not chosen.
   */
  public Optional<Map<PreferencePath, Object>> arrangement() {
    return arrangement;
  }

  /** Returns what would be written, in the order in which it is. */
  public List<Write> writes() {
    List<Write> writes = new ArrayList<>();
    writes.add(new Write(Step.FORMER, 1, OptionalLong.empty()));
    if (!palettes.isEmpty()) {
      long bytes = palettes.stream().mapToLong(one -> size(one.palette().text())).sum();
      writes.add(new Write(Step.PALETTES, palettes.size(), OptionalLong.of(bytes)));
    }
    stylesheet.ifPresent(
        sheet -> writes.add(new Write(Step.STYLESHEET, 1, OptionalLong.of(size(sheet.text())))));
    preferences.ifPresent(
        one -> writes.add(new Write(Step.PREFERENCES, 1, OptionalLong.of(size(one.text())))));
    pinned.ifPresent(all -> writes.add(new Write(Step.PINNED, all.size(), OptionalLong.empty())));
    arrangement.ifPresent(
        all -> writes.add(new Write(Step.ARRANGEMENT, all.size(), OptionalLong.empty())));
    return List.copyOf(writes);
  }

  private static long size(String text) {
    return text.getBytes(StandardCharsets.UTF_8).length;
  }

  /** Returns what of the import applies only when orgami is opened again; all else does at once. */
  public Set<AtNextStart> atNextStart() {
    Set<AtNextStart> later = EnumSet.noneOf(AtNextStart.class);
    if (pinned.isPresent()) {
      later.add(AtNextStart.PINNED);
    }
    if (arrangement.isPresent()) {
      later.add(AtNextStart.ARRANGEMENT);
    }
    for (SettingsChange change : changes) {
      if (change.key().equals(LANGUAGE)) {
        later.add(AtNextStart.LANGUAGE);
      } else if (change.key().steps().getFirst().equals(SHORTCUTS)) {
        later.add(AtNextStart.SHORTCUTS);
      }
    }
    return Collections.unmodifiableSet(later);
  }

  /** Describes counts only: the settings are the user's. */
  @Override
  public String toString() {
    return "ImportPlan[chosen="
        + chosen
        + ", changes="
        + changes.size()
        + ", places="
        + places.size()
        + ", mustChoose="
        + mustChoose.size()
        + ", palettes="
        + palettes.size()
        + ", stylesheet="
        + sheetFate
        + "]";
  }
}
