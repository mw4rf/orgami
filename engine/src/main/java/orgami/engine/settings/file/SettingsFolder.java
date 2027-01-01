package orgami.engine.settings.file;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.WrittenPath;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.StateDocument;
import orgami.engine.settings.file.ImportOutcome.Reason;
import orgami.engine.settings.file.ImportOutcome.Step;
import orgami.engine.settings.file.ImportOutcome.Stop;
import orgami.engine.settings.file.ImportOutcome.Written;
import orgami.engine.settings.file.ImportPlan.NewPalette;
import orgami.engine.settings.file.ImportPlan.NewPreferences;
import orgami.engine.settings.file.SettingsFile.Head;
import orgami.engine.settings.file.SettingsFile.Palette;
import orgami.engine.settings.file.SettingsFile.Stylesheet;
import orgami.store.ApplicationFile;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The settings in the directory of the application: collected for an export, and replaced by an
 * import (plan/SAFETY.md §10, "The settings file"). It writes in that directory only, through
 * {@link ApplicationFile}, and never an Org file. For one thread at a time.
 */
public final class SettingsFolder {
  /** How many copies of former settings are kept. */
  public static final int KEPT = 5;

  private static final Log LOG = Log.of(SettingsFolder.class);

  private static final String PREFERENCES = "preferences.toml";
  private static final String PLACES = "places.toml";
  private static final String STATE = "state.toml";
  private static final String PALETTES = "themes";
  private static final String FORMER = "imports";

  private static final PreferencePath PINNED = PreferencePath.of("sidebar", "pinned");

  private static final String HOME = "~/";

  private static final DateTimeFormatter STAMP =
      DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'", Locale.ROOT);

  /** The instant and, for all but the first copy of it, a number from 2 on. */
  private static final Pattern FORMER_NAME =
      Pattern.compile("([0-9]{8}T[0-9]{6}Z)(?:-([0-9]{1,9}))?\\.toml");

  private final Path directory;
  private final Path home;

  /**
   * Describes the settings of a directory. Nothing is read or written yet.
   *
   * @param dataDirectory the directory of the application, absolute; it need not exist
   * @param home what {@code ~} stands for, absolute
   */
  public SettingsFolder(Path dataDirectory, Path home) {
    if (!dataDirectory.isAbsolute() || !home.isAbsolute()) {
      throw new IllegalArgumentException("not an absolute path");
    }
    this.directory = dataDirectory;
    this.home = home;
  }

  // --- What an export has --------------------------------------------------------------

  /** What is made of the settings in force. */
  public sealed interface Collected {}

  /**
   * The settings in force, which an import takes.
   *
   * @param palettes how many palettes are left out: for their name, their size, because they are
   *     not UTF-8 or cannot be read, or because there are too many
   * @param stylesheet why the stylesheet that the preferences name is left out, if it is
   */
  public record Found(SettingsFile file, int palettes, Optional<LeftOut> stylesheet)
      implements Collected {
    public Found {
      Objects.requireNonNull(file);
      Objects.requireNonNull(stylesheet);
    }
  }

  /**
   * The settings in force cannot be in a settings file.
   *
   * @param problems the errors of the preferences, if they are the reason. They may quote them.
   */
  public record NotCollected(Missing reason, List<PreferenceProblem> problems)
      implements Collected {
    public NotCollected {
      Objects.requireNonNull(reason);
      problems = List.copyOf(problems);
    }

    /** Returns the reason in words, which quote nothing. */
    public Phrase phrase() {
      return reason.stop.phrase();
    }

    /** Leaves out what the problems say. */
    @Override
    public String toString() {
      return "NotCollected[" + reason + ", problems=" + problems.size() + "]";
    }
  }

  /** Why the settings in force cannot be collected. */
  public enum Missing {
    PREFERENCES_HAVE_ERRORS(Reason.PREFERENCES_HERE_HAVE_ERRORS),
    UNREADABLE(Reason.UNREADABLE_HERE),
    /** Together they are larger than {@link SettingsReader#LARGEST}. */
    TOO_LARGE(Reason.TOO_LARGE_HERE);

    private final Reason stop;

    Missing(Reason stop) {
      this.stop = stop;
    }
  }

  /** Why a stylesheet is left out. */
  public enum LeftOut {
    MISSING,
    /** It is no file, is not UTF-8 or cannot be read. */
    UNREADABLE,
    TOO_LARGE,
    /** Its name is none that every system takes, or has another ending. */
    NAME
  }

  /**
   * Collects the settings in force. What is not there makes no part. The paths of the preferences
   * stay as they are written. A pinned file or a place of the arrangement that is in a folder of
   * {@code workspace.roots} begins as that folder is written there, so that it follows when an
   * import gives the folder a new place; any other under the home begins with {@code ~/}.
   */
  public Collected collect(Head head) {
    try {
      Optional<byte[]> content = file(PREFERENCES).read();
      PreferencesDocument preferences = PreferencesDocument.of(content.orElse(new byte[0]));
      if (preferences.result().hasErrors()) {
        return new NotCollected(Missing.PREFERENCES_HAVE_ERRORS, preferences.result().errors());
      }
      List<Palette> palettes = new ArrayList<>();
      int leftOut = collectPalettes(palettes);
      Sheet sheet = stylesheet(preferences);
      UnaryOperator<String> carried = carried(preferences);
      SettingsFile file =
          new SettingsFile(
              head,
              content.map(_ -> preferences.text()),
              palettes,
              sheet.found(),
              pinned(carried),
              arrangement(carried));
      return isTooLarge(file)
          ? new NotCollected(Missing.TOO_LARGE, List.of())
          : new Found(file, leftOut, sheet.leftOut());
    } catch (IOException | UncheckedIOException e) {
      LOG.warning("The settings were not read: {0}", LogValue.type(e));
      return new NotCollected(Missing.UNREADABLE, List.of());
    }
  }

  private static boolean isTooLarge(SettingsFile file) {
    return bytes(SettingsWriter.write(file)).length > SettingsReader.LARGEST;
  }

  /** Returns how many are left out. */
  private int collectPalettes(List<Palette> palettes) throws IOException {
    int leftOut = 0;
    for (String fileName : names(directory.resolve(PALETTES))) {
      // What starts with a dot is a file of the system, and no palette for the application.
      if (!fileName.endsWith(SettingsNames.ENDING) || fileName.startsWith(".")) {
        continue;
      }
      String name = fileName.substring(0, fileName.length() - SettingsNames.ENDING.length());
      Optional<String> text =
          SettingsNames.isPalette(name)
                  && palettes.size() < SettingsFile.MOST_PALETTES
                  && palettes.stream().noneMatch(one -> SettingsNames.alike(one.name(), name))
              ? sheet(ApplicationFile.palette(directory, name).path()).text()
              : Optional.empty();
      text.ifPresent(css -> palettes.add(new Palette(name, css)));
      leftOut += text.isPresent() ? 0 : 1;
    }
    return leftOut;
  }

  /** Returns the names in a directory, sorted; none if there is no directory. */
  private static List<String> names(Path folder) throws IOException {
    if (!Files.isDirectory(folder)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(folder)) {
      return files.map(file -> file.getFileName().toString()).sorted().toList();
    }
  }

  /** A stylesheet, or why there is none although one is named. */
  private record Sheet(Optional<Stylesheet> found, Optional<LeftOut> leftOut) {}

  private Sheet stylesheet(PreferencesDocument preferences) {
    Optional<String> written = preferences.result().preferences().ui().userStylesheet();
    if (written.isEmpty()) {
      return new Sheet(Optional.empty(), Optional.empty());
    }
    Optional<Path> path = path(written.get());
    if (path.isEmpty() || path.get().getFileName() == null) {
      return new Sheet(Optional.empty(), Optional.of(LeftOut.MISSING));
    }
    String name = path.get().getFileName().toString();
    if (!SettingsNames.isStylesheet(name)) {
      return new Sheet(
          Optional.empty(), Optional.of(Files.exists(path.get()) ? LeftOut.NAME : LeftOut.MISSING));
    }
    Css css = sheet(path.get());
    return new Sheet(css.text().map(text -> new Stylesheet(name, text)), css.leftOut());
  }

  /** The text of a {@code .css}, or why it cannot be carried. */
  private record Css(Optional<String> text, Optional<LeftOut> leftOut) {
    static Css without(LeftOut reason) {
      return new Css(Optional.empty(), Optional.of(reason));
    }

    @Override
    public String toString() {
      return "Css[" + leftOut + "]";
    }
  }

  private static Css sheet(Path file) {
    if (!Files.exists(file)) {
      return Css.without(LeftOut.MISSING);
    }
    if (!Files.isRegularFile(file)) {
      return Css.without(LeftOut.UNREADABLE);
    }
    try (InputStream in = Files.newInputStream(file)) {
      byte[] content = in.readNBytes(SettingsFile.LARGEST_SHEET + 1);
      if (content.length > SettingsFile.LARGEST_SHEET) {
        return Css.without(LeftOut.TOO_LARGE);
      }
      // Strictly: what is carried must be the file again, byte for byte.
      String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
      return new Css(Optional.of(text), Optional.empty());
    } catch (CharacterCodingException e) {
      return Css.without(LeftOut.UNREADABLE);
    } catch (IOException e) {
      LOG.warning("A palette or a stylesheet was not read: {0}", LogValue.type(e));
      return Css.without(LeftOut.UNREADABLE);
    }
  }

  private Optional<List<String>> pinned(UnaryOperator<String> carried) throws IOException {
    return document(file(PLACES).read())
        .value(PINNED)
        .filter(List.class::isInstance)
        .map(places ->
            ((List<?>) places)
                .stream()
                    .filter(SettingsFile::isValue)
                    .filter(String.class::isInstance)
                    .map(place -> pathOf((String) place, carried))
                    .toList());
  }

  private Map<PreferencePath, Object> arrangement(UnaryOperator<String> carried)
      throws IOException {
    StateDocument document = document(file(STATE).read());
    Map<PreferencePath, Object> values = new LinkedHashMap<>();
    for (Arrangement.Key key : Arrangement.KEYS) {
      document
          .value(key.path())
          .filter(key.kind()::fits)
          .filter(SettingsFile::isValue)
          .ifPresent(value -> values.put(key.path(), Arrangement.withPaths(key, value, carried)));
    }
    return values;
  }

  // --- Paths ------------------------------------------------------------------------

  /** Changes the path of a place, which is one text: how it is opened, a space and the path. */
  private static String pathOf(String place, Function<String, String> change) {
    int start = place.indexOf(' ') + 1;
    return start == 0 ? place : place.substring(0, start) + change.apply(place.substring(start));
  }

  /** A folder of the workspace: as the preferences write it, and where it is. */
  private record Root(String written, Path path) {
    /** Writes what is in this folder, with slashes behind the folder. */
    String with(Path place) {
      String rest = WrittenPath.of(path.relativize(place));
      if (rest.isEmpty()) {
        return written;
      }
      return written.endsWith("/") ? written + rest : written + "/" + rest;
    }

    @Override
    public String toString() {
      return "Root[]";
    }
  }

  /** Returns how the path of a place of this computer is written in a settings file. */
  private UnaryOperator<String> carried(PreferencesDocument preferences) {
    List<Root> roots =
        ImportPlan.roots(preferences).stream()
            .flatMap(written -> path(written).map(path -> new Root(written, path)).stream())
            .toList();
    return written -> {
      try {
        Path place = Path.of(written);
        return roots.stream()
            .filter(root -> place.startsWith(root.path()))
            .max(Comparator.comparingInt(root -> root.path().getNameCount()))
            .map(root -> root.with(place))
            .orElseGet(() -> contracted(written, place));
      } catch (InvalidPathException e) {
        return written;
      }
    };
  }

  /** Writes a path under the home with {@code ~/} and slashes, as every system reads it. */
  private String contracted(String written, Path path) {
    if (path.equals(home)) {
      return "~";
    }
    return path.startsWith(home) ? HOME + WrittenPath.of(home.relativize(path)) : written;
  }

  /**
   * Returns a path as the application has it: with the home for {@code ~}, and a whole path as this
   * system writes it, without {@code .} and {@code ..}, which a folder of the preferences may have.
   */
  private String expanded(String written) {
    if (written.equals("~")) {
      return home.toString();
    }
    try {
      Path path =
          written.startsWith(HOME)
              ? home.resolve(written.substring(HOME.length()))
              : Path.of(written);
      return path.isAbsolute() ? path.normalize().toString() : written;
    } catch (InvalidPathException e) {
      return written;
    }
  }

  /** Returns what a path of the preferences means; one that is relative starts beside them. */
  private Optional<Path> path(String written) {
    try {
      return Optional.of(directory.resolve(expanded(written)).normalize());
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  /** Returns the home directory as {@link ImportPlan} takes it. */
  public String home() {
    return home.toString();
  }

  /**
   * Returns whether something is at a path, as it is written: with {@code ~/} for the home, or from
   * the directory of the application. It looks at the disk each time.
   */
  public Predicate<String> exists() {
    return written -> path(written).filter(Files::exists).isPresent();
  }

  // --- What an import does -------------------------------------------------------------

  /**
   * Where an import puts what a running application also has in memory. Each call is made at most
   * once, in the order of these methods.
   */
  public interface Sink {
    /**
     * Replaces the preferences as a whole, if they are still the ones that were looked at.
     *
     * @param expected the text that the file must still hold; empty for no file
     * @return false if the file holds anything else; then nothing was written
     * @throws IOException if the file was not written, or if that could not be confirmed
     */
    boolean preferences(String text, Optional<String> expected) throws IOException;

    /**
     * Replaces the pinned files and nothing else.
     *
     * @param places each how it is opened, a space and a path of this computer, without {@code ~/}
     */
    void pinned(List<String> places) throws IOException;

    /**
     * Gives these values to the keys of {@link Arrangement}, and takes its other keys out. No other
     * key changes.
     *
     * @param values their places are paths of this computer, without {@code ~/}
     */
    void arrangement(Map<PreferencePath, Object> values) throws IOException;
  }

  /**
   * Returns the sink that writes the files themselves. It is for when no application runs on this
   * directory: one that runs would write over them.
   */
  public Sink files() {
    return new Sink() {
      @Override
      public boolean preferences(String text, Optional<String> expected) throws IOException {
        ApplicationFile file = file(PREFERENCES);
        Optional<byte[]> before = expected.map(SettingsFolder::bytes);
        if (!isSame(file.read(), before)) {
          return false;
        }
        writeIfOther(file, bytes(text), before);
        return true;
      }

      @Override
      public void pinned(List<String> places) throws IOException {
        change(file(PLACES), document -> set(document, PINNED, places));
      }

      @Override
      public void arrangement(Map<PreferencePath, Object> values) throws IOException {
        change(
            file(STATE),
            document -> {
              StateDocument changed = document;
              for (PreferencePath path : Arrangement.PATHS) {
                changed =
                    values.containsKey(path)
                        ? set(changed, path, values.get(path))
                        : changed.without(path);
              }
              return changed;
            });
      }
    };
  }

  private static StateDocument set(StateDocument document, PreferencePath path, Object value) {
    return document.value(path).filter(value::equals).isPresent()
        ? document
        : document.with(path, value);
  }

  private interface Change {
    StateDocument of(StateDocument document);
  }

  private static void change(ApplicationFile file, Change change) throws IOException {
    Optional<byte[]> before = file.read();
    StateDocument document = document(before);
    String after;
    try {
      after = change.of(document).text();
    } catch (IllegalArgumentException e) {
      // A key has the place of a table: the application starts such a file anew, too.
      after = change.of(StateDocument.EMPTY).text();
    }
    if (before.isPresent() || !after.isEmpty()) {
      writeIfOther(file, bytes(after), before);
    }
  }

  /** A file that is no TOML is damaged, and is as good as none for the application. */
  private static StateDocument document(Optional<byte[]> content) {
    return content
        .flatMap(bytes -> StateDocument.parse(new String(bytes, StandardCharsets.UTF_8)))
        .orElse(StateDocument.EMPTY);
  }

  private static void writeIfOther(ApplicationFile file, byte[] content, Optional<byte[]> before)
      throws IOException {
    if (!isSame(before, Optional.of(content))) {
      file.write(content, before);
    }
  }

  /** A file to write, and what is there before. */
  private record Target(ApplicationFile file, byte[] content, Optional<byte[]> before) {
    static Target of(ApplicationFile file, String text) throws IOException {
      return new Target(file, bytes(text), file.read());
    }

    boolean replaces() {
      return before.isPresent() && !Arrays.equals(before.get(), content);
    }

    @Override
    public String toString() {
      return "Target[" + content.length + "]";
    }
  }

  /** Ends an import. It never leaves this class. */
  private static final class Stopped extends Exception {
    private static final long serialVersionUID = 1L;

    private final transient Stop stop;

    Stopped(Step at, Reason reason) {
      super(reason.name(), null, false, false);
      this.stop = new Stop(at, reason);
    }
  }

  /**
   * Carries out a plan. The settings in force are kept first, and nothing is changed if they cannot
   * be: then the palettes, the stylesheet, the preferences, the pinned files and the arrangement
   * are written, in this order, and the oldest copies of former settings are removed. It stops at
   * the first thing that fails. Before anything is written it makes sure that the preferences are
   * still those that the plan was made for, and that no palette or stylesheet is replaced that the
   * copy does not hold.
   *
   * @param head that of the copy of the settings in force; it has the instant
   * @throws IllegalArgumentException if the head has no instant
   */
  public ImportOutcome apply(ImportPlan plan, Sink sink, Head head) {
    List<Written> written = new ArrayList<>();
    try {
      carryOut(plan, sink, head, written);
    } catch (Stopped e) {
      return stopped(written, e.stop);
    }
    LOG.info("Settings were imported: {0} steps", LogValue.number(written.size()));
    return new ImportOutcome(written, Optional.empty());
  }

  private static ImportOutcome stopped(List<Written> written, Stop stop) {
    LOG.warning(
        "An import of settings stopped at {0} after {1} steps: {2}",
        LogValue.code(stop.at()), LogValue.number(written.size()), LogValue.code(stop.reason()));
    return new ImportOutcome(written, Optional.of(stop));
  }

  private void carryOut(ImportPlan plan, Sink sink, Head head, List<Written> written)
      throws Stopped {
    if (!plan.isReady()) {
      throw new Stopped(Step.PREFERENCES, Reason.FOLDER_TO_CHOOSE);
    }
    SettingsFile current = inForce(head);
    if (plan.preferences().isPresent()
        && !plan.preferences().get().expected().equals(current.preferences())) {
      throw new Stopped(Step.PREFERENCES, Reason.CHANGED_BY_ANOTHER);
    }
    List<Target> palettes = new ArrayList<>();
    Optional<Target> stylesheet = Optional.empty();
    Step at = Step.PALETTES;
    try {
      for (NewPalette one : plan.palettes()) {
        Palette palette = one.palette();
        Target target =
            Target.of(ApplicationFile.palette(directory, palette.name()), palette.text());
        palettes.add(target);
        requireKept(target, current.palettes().stream().map(Palette::text), at);
      }
      at = Step.STYLESHEET;
      if (plan.stylesheet().isPresent()) {
        Stylesheet sheet = plan.stylesheet().get();
        Target target =
            Target.of(ApplicationFile.stylesheet(directory, sheet.name()), sheet.text());
        stylesheet = Optional.of(target);
        current = withReplaced(current, sheet.name(), target);
        requireKept(target, current.stylesheet().stream().map(Stylesheet::text), at);
      }
    } catch (IOException e) {
      throw notDone(at, Reason.UNREADABLE_HERE, e);
    }

    Path former = keep(current);
    written.add(new Written(Step.FORMER, 1));
    writeSheets(palettes, Step.PALETTES, written);
    writeSheets(stylesheet.stream().toList(), Step.STYLESHEET, written);
    writeOthers(plan, sink, written);
    prune(former);
  }

  private SettingsFile inForce(Head head) throws Stopped {
    return switch (collect(head)) {
      case Found found -> found.file();
      case NotCollected(Missing reason, _) -> throw new Stopped(Step.FORMER, reason.stop);
    };
  }

  /**
   * Has the copy hold a stylesheet that lies in the directory although the preferences do not name
   * it, if one is to take its place and the copy has room for it.
   */
  private static SettingsFile withReplaced(SettingsFile current, String name, Target target) {
    if (!target.replaces() || current.stylesheet().isPresent()) {
      return current;
    }
    Css css = sheet(target.file().path());
    return new SettingsFile(
        current.head(),
        current.preferences(),
        current.palettes(),
        css.text().map(text -> new Stylesheet(name, text)),
        current.pinned(),
        current.arrangement());
  }

  /** What is replaced must be in the copy: nothing else would bring it back. */
  private static void requireKept(Target target, Stream<String> kept, Step at) throws Stopped {
    if (target.replaces()
        && kept.noneMatch(text -> Arrays.equals(bytes(text), target.before().get()))) {
      throw new Stopped(at, Reason.WOULD_BE_LOST);
    }
  }

  private static void writeSheets(List<Target> targets, Step step, List<Written> written)
      throws Stopped {
    int count = 0;
    try {
      for (Target target : targets) {
        writeIfOther(target.file(), target.content(), target.before());
        count++;
      }
    } catch (IOException e) {
      throw notDone(step, Reason.NOT_WRITTEN, e);
    } finally {
      if (count > 0) {
        written.add(new Written(step, count));
      }
    }
  }

  private void writeOthers(ImportPlan plan, Sink sink, List<Written> written) throws Stopped {
    Step at = Step.PREFERENCES;
    try {
      if (plan.preferences().isPresent()) {
        NewPreferences preferences = plan.preferences().get();
        if (!sink.preferences(preferences.text(), preferences.expected())) {
          throw new Stopped(at, Reason.CHANGED_BY_ANOTHER);
        }
        written.add(new Written(at, 1));
      }
      at = Step.PINNED;
      if (plan.pinned().isPresent()) {
        List<String> places =
            plan.pinned().get().stream().map(place -> pathOf(place, this::expanded)).toList();
        sink.pinned(places);
        written.add(new Written(at, places.size()));
      }
      at = Step.ARRANGEMENT;
      if (plan.arrangement().isPresent()) {
        Map<PreferencePath, Object> values = expanded(plan.arrangement().get());
        sink.arrangement(values);
        written.add(new Written(at, values.size()));
      }
    } catch (IOException e) {
      throw notDone(at, Reason.NOT_WRITTEN, e);
    }
  }

  private Map<PreferencePath, Object> expanded(Map<PreferencePath, Object> arrangement) {
    Map<PreferencePath, Object> values = new LinkedHashMap<>();
    for (Arrangement.Key key : Arrangement.KEYS) {
      if (arrangement.containsKey(key.path())) {
        Object value = arrangement.get(key.path());
        values.put(key.path(), Arrangement.withPaths(key, value, this::expanded));
      }
    }
    return values;
  }

  /** The message of an exception may have a path: only its class is told. */
  private static Stopped notDone(Step at, Reason reason, Exception e) {
    LOG.warning(
        "A step of an import of settings failed, {0}: {1}", LogValue.code(at), LogValue.type(e));
    return new Stopped(at, reason);
  }

  // --- Former settings -----------------------------------------------------------------

  /**
   * A copy of former settings.
   *
   * @param instant when it was made
   * @param content the settings, for {@link ImportPlan#restoring}; or why they cannot be read
   */
  public record Former(Instant instant, SettingsReader.Result content) {
    public Former {
      Objects.requireNonNull(instant);
      Objects.requireNonNull(content);
    }
  }

  /** The name of a copy. The order is that in which copies were made. */
  private record FormerName(String stamp, int number) implements Comparable<FormerName> {
    static Optional<FormerName> of(String fileName) {
      Matcher matcher = FORMER_NAME.matcher(fileName);
      return matcher.matches()
          ? Optional.of(
              new FormerName(
                  matcher.group(1),
                  matcher.group(2) == null ? 1 : Integer.parseInt(matcher.group(2))))
          : Optional.empty();
    }

    String fileName() {
      return stamp + (number == 1 ? "" : "-" + number) + ".toml";
    }

    Instant instant() {
      try {
        return LocalDateTime.parse(stamp, STAMP).toInstant(ZoneOffset.UTC);
      } catch (DateTimeParseException e) {
        return Instant.EPOCH;
      }
    }

    @Override
    public int compareTo(FormerName other) {
      return Comparator.comparing(FormerName::stamp)
          .thenComparing(FormerName::number)
          .compare(this, other);
    }
  }

  /**
   * Keeps the settings in force as {@code imports/<instant>.toml}, a settings file, and removes all
   * but the newest {@link #KEPT} copies.
   *
   * @param head that of the copy; it has the instant
   * @throws IllegalArgumentException if the head has no instant
   */
  public ImportOutcome keepFormer(Head head) {
    try {
      prune(keep(inForce(head)));
      return new ImportOutcome(List.of(new Written(Step.FORMER, 1)), Optional.empty());
    } catch (Stopped e) {
      return stopped(List.of(), e.stop);
    }
  }

  private Path keep(SettingsFile current) throws Stopped {
    Instant now =
        current
            .head()
            .exported()
            .orElseThrow(() -> new IllegalArgumentException("a head without an instant"));
    if (isTooLarge(current)) {
      throw new Stopped(Step.FORMER, Reason.TOO_LARGE_HERE);
    }
    try {
      ApplicationFile file = new ApplicationFile(imports().resolve(nextName(now).fileName()));
      // As no file is expected, one that is there is never written over.
      file.write(bytes(SettingsWriter.write(current)), Optional.empty());
      return file.path();
    } catch (IOException | UncheckedIOException e) {
      throw notDone(Step.FORMER, Reason.NOT_WRITTEN, e);
    }
  }

  /** Returns a name behind all others, be it that the clock was put back. */
  private FormerName nextName(Instant now) throws IOException {
    FormerName name = new FormerName(STAMP.format(now.atOffset(ZoneOffset.UTC)), 1);
    return formerNames().stream()
        .max(Comparator.naturalOrder())
        .filter(newest -> newest.compareTo(name) >= 0)
        .map(newest -> new FormerName(newest.stamp(), newest.number() + 1))
        .orElse(name);
  }

  private Path imports() {
    return directory.resolve(FORMER);
  }

  /** Files of another name are not ours, and are neither read nor removed. */
  private List<FormerName> formerNames() throws IOException {
    return names(imports()).stream().flatMap(name -> FormerName.of(name).stream()).toList();
  }

  /** What stays is removed the next time. */
  private void prune(Path justMade) {
    try {
      List<FormerName> newestFirst =
          formerNames().stream().sorted(Comparator.reverseOrder()).toList();
      for (FormerName old : newestFirst.stream().skip(KEPT).toList()) {
        ApplicationFile file = new ApplicationFile(imports().resolve(old.fileName()));
        if (!file.path().equals(justMade)) {
          file.remove();
        }
      }
    } catch (IOException | UncheckedIOException e) {
      LOG.warning("Old copies of settings were not removed: {0}", LogValue.type(e));
    }
  }

  /** Tells whether there is a copy of former settings, without reading it. */
  public boolean hasFormer() {
    try {
      return !formerNames().isEmpty();
    } catch (IOException | UncheckedIOException e) {
      return false;
    }
  }

  /** Reads the copies of former settings, the newest first. One that cannot be read is left out. */
  public List<Former> former() {
    List<Former> copies = new ArrayList<>();
    try {
      for (FormerName name : formerNames().stream().sorted(Comparator.reverseOrder()).toList()) {
        former(name).ifPresent(copies::add);
      }
    } catch (IOException | UncheckedIOException e) {
      LOG.warning("The copies of former settings were not listed: {0}", LogValue.type(e));
    }
    return List.copyOf(copies);
  }

  private Optional<Former> former(FormerName name) {
    try (InputStream in = Files.newInputStream(imports().resolve(name.fileName()))) {
      SettingsReader.Result content =
          SettingsReader.read(in.readNBytes(SettingsReader.LARGEST + 1), Arrangement.PATHS);
      Instant instant =
          content instanceof SettingsReader.Read(SettingsFile file, _)
              ? file.head().exported().orElseGet(name::instant)
              : name.instant();
      return Optional.of(new Former(instant, content));
    } catch (IOException e) {
      LOG.warning("A copy of former settings was not read: {0}", LogValue.type(e));
      return Optional.empty();
    }
  }

  // --- Files ----------------------------------------------------------------------------

  private ApplicationFile file(String name) {
    return new ApplicationFile(directory.resolve(name));
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static boolean isSame(Optional<byte[]> one, Optional<byte[]> other) {
    return Arrays.equals(one.orElse(null), other.orElse(null));
  }

  /** Names no directory (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "SettingsFolder[]";
  }
}
