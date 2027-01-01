package orgami.app.session;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import orgami.app.theme.Faces;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
import orgami.engine.preferences.FontPreferences;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.PreferencesEdit;
import orgami.engine.preferences.PreferencesEditor;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.store.ApplicationFile;

/** The file {@code preferences.toml} of the application directory. For one thread. */
final class PreferencesFile {
  private static final PreferencePath ROOTS = PreferencePath.of("workspace", "roots");

  private static final PreferencePath SHORTCUT = PreferencePath.of("ui", "global_capture_shortcut");

  private static final PreferencePath STYLESHEET = PreferencePath.of("ui", "user_stylesheet");

  private static final PreferencePath PALETTE = PreferencePath.of("ui", "palette");

  private static final PreferencePath FONTS = PreferencePath.of("ui", "fonts");

  private static final PreferencePath CALENDARS = PreferencePath.of("calendar", "ics");

  private final ApplicationFile file;
  private final Function<String, Optional<Path>> places;
  private final boolean globalShortcut;
  private final UnaryOperator<Preferences> given;
  private final PreferencesReader reader = new PreferencesReader();
  private final PaletteFolder palettes;
  private final OwnStylesheet stylesheet;

  /** The content that was last read or written here, by which a change of others is known. */
  private Optional<byte[]> known = Optional.empty();

  /**
   * @param places gives the place of a file that the preferences name, such as the stylesheet
   * @param globalShortcut whether a shortcut can work in every application here
   * @param given puts what was given at the start in place of what the file says. It changes {@link
   *     Loaded} and no {@link #document}, which is that of the file.
   */
  PreferencesFile(
      Path dataDirectory,
      Function<String, Optional<Path>> places,
      boolean globalShortcut,
      UnaryOperator<Preferences> given) {
    file = new ApplicationFile(dataDirectory.resolve("preferences.toml"));
    this.palettes = new PaletteFolder(dataDirectory.resolve(PaletteFolder.NAME));
    this.stylesheet = new OwnStylesheet(places);
    this.places = places;
    this.globalShortcut = globalShortcut;
    this.given = given;
  }

  /**
   * What the file says, and what was given at the start.
   *
   * @param roots the folders that the file itself names. The default of the engine is no folder
   *     that the user has chosen, so it is never opened.
   */
  record Loaded(PreferencesResult result, Optional<List<String>> roots) {}

  /** What the files beside the preferences that make the appearance have at one moment. */
  record Looks(PaletteFolder.Seen palettes, OwnStylesheet.Seen stylesheet) {}

  /** Returns what those files have now, without taking note of it. */
  Looks look() {
    return new Looks(palettes.look(), stylesheet.look());
  }

  /** Whether those files were others when {@link #document} was asked for last. */
  boolean isOther(Looks now) {
    return palettes.isOther(now.palettes()) || !now.stylesheet().equals(stylesheet.known());
  }

  /** The palettes and the stylesheet of the user as they were then. */
  Palettes palettes() {
    return palettes.known().with(stylesheet.known().css());
  }

  /** What was last read or written here; empty if there is no file. */
  PreferencesDocument document() {
    PreferencesDocument document = PreferencesDocument.of(known.orElse(new byte[0]));
    InterfacePreferences ui = document.result().preferences().ui();
    if (!globalShortcut && ui.globalCaptureShortcut().isPresent()) {
      document = document.withNote(SHORTCUT, Phrase.of(Kind.NOT_ON_THIS_SYSTEM));
    }
    // With errors, the preferences that apply are the former ones.
    boolean former = document.result().hasErrors();
    stylesheet.read(former ? stylesheet.known().written() : ui.userStylesheet());
    if (stylesheet.isMissing()) {
      document = document.withWarning(STYLESHEET, Phrase.of(Kind.NO_STYLESHEET));
    }
    palettes.read(former ? palettes.wanted() : ui.palette());
    if (palettes.problem().isPresent()) {
      document = document.withWarning(PALETTE, palettes.problem().get());
    }
    document = withFaces(document, ui.fonts());
    List<String> calendars = document.result().preferences().calendar().ics();
    boolean lacking =
        calendars.stream()
            .anyMatch(written -> places.apply(written).filter(Files::exists).isEmpty());
    return lacking ? document.withWarning(CALENDARS, Phrase.of(Kind.NO_CALENDAR_FILE)) : document;
  }

  /** Says which families of fonts are not there: the built-in ones are in their place. */
  private static PreferencesDocument withFaces(
      PreferencesDocument document, FontPreferences fonts) {
    PreferencesDocument told = document;
    if (!Faces.hasForText(fonts.text())) {
      told = withoutFace(told, "interface", fonts.text());
    }
    if (!Faces.has(fonts.monospace())) {
      told = withoutFace(told, "monospace", fonts.monospace());
    }
    if (!Faces.has(fonts.editor())) {
      told = withoutFace(told, "editor", fonts.editor());
    }
    return told;
  }

  private static PreferencesDocument withoutFace(
      PreferencesDocument document, String key, String family) {
    return document.withWarning(FONTS.key(key), Phrase.of(Kind.NO_FONT, Phrase.quoted(family)));
  }

  /**
   * Makes changes to the file that was last read, which must still be the one on the disk.
   *
   * @return what the file says after them, or why nothing was written
   * @throws IOException if nothing was written; the message says why and holds no content
   */
  PreferencesEdit edit(List<PreferencesChange> changes) throws IOException {
    PreferencesEdit edit = document().apply(changes);
    if (edit instanceof PreferencesEdit.Done(String text, _)) {
      byte[] after = text.getBytes(StandardCharsets.UTF_8);
      if (!same(Optional.of(after), known)) {
        file.write(after, known);
        known = Optional.of(after);
      }
    }
    return edit;
  }

  /**
   * Replaces the file as a whole, if it is still the one that was last read here.
   *
   * @param text preferences without error
   * @param expected what the file must hold; empty for no file
   * @return false if it holds anything else, or if it was not read since it changed; then nothing
   *     was written
   * @throws IOException if the file was not written, or if that could not be confirmed
   * @throws IllegalArgumentException if the text has errors; nothing was written
   */
  boolean replace(String text, Optional<String> expected) throws IOException {
    byte[] after = text.getBytes(StandardCharsets.UTF_8);
    if (PreferencesDocument.of(after).result().hasErrors()) {
      throw new IllegalArgumentException("preferences with errors");
    }
    Optional<byte[]> before = file.read();
    if (!same(before, expected.map(one -> one.getBytes(StandardCharsets.UTF_8)))
        || !isKnown(before)) {
      return false;
    }
    if (!same(Optional.of(after), before)) {
      file.write(after, before);
      known = Optional.of(after);
    }
    return true;
  }

  /** Returns what the preferences just written say. */
  Loaded loaded(PreferencesEdit.Done written) {
    return loaded(document().result(), written.text());
  }

  /** Returns the content as it is now, without taking note of it. */
  Optional<byte[]> peek() throws IOException {
    return file.read();
  }

  /** Whether a content is the one that was last read or written here. */
  boolean isKnown(Optional<byte[]> content) {
    return same(content, known);
  }

  static boolean same(Optional<byte[]> a, Optional<byte[]> b) {
    return Arrays.equals(a.orElse(null), b.orElse(null));
  }

  Loaded read() throws IOException {
    Optional<byte[]> content = file.read();
    known = content;
    if (content.isEmpty()) {
      return new Loaded(
          new PreferencesResult(given.apply(Preferences.DEFAULTS), List.of()), Optional.empty());
    }
    return loaded(document().result(), text(content.get()));
  }

  private Loaded loaded(PreferencesResult result, String text) {
    return new Loaded(
        new PreferencesResult(given.apply(result.preferences()), result.problems()),
        !result.hasErrors() && reader.isSet(text, ROOTS)
            ? Optional.of(result.preferences().workspace().roots())
            : Optional.empty());
  }

  /**
   * Replaces the folders and nothing else in the file as it is now.
   *
   * @throws IOException if nothing was written; the message says why and holds no content
   */
  Loaded saveRoots(List<Path> roots) throws IOException {
    Optional<byte[]> before = file.read();
    if (before.isPresent() && reader.read(before.get()).hasErrors()) {
      throw new IOException(file.path() + " has errors");
    }
    List<String> written = roots.stream().map(Path::toString).toList();
    return switch (new PreferencesEditor().set(before.map(this::text).orElse(""), ROOTS, written)) {
      case PreferencesEdit.Done(String text, _) -> {
        byte[] after = text.getBytes(StandardCharsets.UTF_8);
        file.write(after, before);
        known = Optional.of(after);
        yield loaded(document().result(), text);
      }
      case PreferencesEdit.Refused(Phrase reason, _) -> throw new IOException(reason.english());
    };
  }

  private String text(byte[] content) {
    return new String(content, StandardCharsets.UTF_8);
  }
}
