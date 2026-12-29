package orgami.engine.diagnostics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.Settings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/** The diagnostics that need one file only. */
public final class FileDiagnostics {
  private FileDiagnostics() {}

  /** Returns what there is to say about a file, kind by kind, each in text order. */
  public static List<Diagnostic> of(FileOutline outline) {
    OrgFile file = outline.file();
    List<Diagnostic> found = new ArrayList<>();
    for (Span value : file.settings().setupFiles()) {
      found.add(new Diagnostic(Kind.SETUP_FILE_IGNORED, file.path(), value));
    }
    for (EntryInfo entry : outline.entries()) {
      for (String key : entry.propertyKeys()) {
        if (!isValid(entry, key)) {
          found.add(new Diagnostic(Kind.INVALID_PROPERTY, file.path(), place(entry, key)));
        }
      }
    }
    return Collections.unmodifiableList(found);
  }

  /** An empty value is not yet a value, so there is nothing to say about it. */
  private static boolean isValid(EntryInfo entry, String key) {
    Optional<String> value =
        entry.ownProperty(key).map(PropertyValue::text).filter(text -> !text.isEmpty());
    return value.isEmpty() || PropertyDefinition.of(entry, key).parse(value.get()).isPresent();
  }

  /** Returns where the value of a property is; the first line of several. */
  private static Span place(EntryInfo entry, String key) {
    SourceText source = entry.file().document().source();
    return entry.entry().propertyDrawer().orElseThrow().properties().stream()
        .filter(line ->
            line.name(source).map(source::text).map(Settings::propertyKey).equals(Optional.of(key)))
        .findFirst()
        .map(line -> line.value().orElse(line.span()))
        .orElseThrow();
  }
}
