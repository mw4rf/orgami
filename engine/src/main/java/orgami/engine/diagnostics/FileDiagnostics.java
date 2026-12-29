package orgami.engine.diagnostics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.settings.OrgFile;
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
          found.add(
              new Diagnostic(
                  Kind.INVALID_PROPERTY, file.path(), entry.propertyPlace(key).orElseThrow()));
        }
      }
    }
    found.addAll(unknownTags(outline));
    return Collections.unmodifiableList(found);
  }

  /** An empty value is not yet a value, so there is nothing to say about it. */
  private static boolean isValid(EntryInfo entry, String key) {
    Optional<String> value =
        entry.ownProperty(key).map(PropertyValue::text).filter(text -> !text.isEmpty());
    return value.isEmpty() || PropertyDefinition.of(entry, key).parse(value.get()).isPresent();
  }

  /**
   * Finds the tags of headlines that neither the preferences nor the file offer. Without any list
   * there is nothing to compare with. The tag that archives a subtree belongs to Org itself.
   */
  private static List<Diagnostic> unknownTags(FileOutline outline) {
    OrgFile file = outline.file();
    Set<String> known = new HashSet<>();
    file.settings().tags().offered().forEach(offered -> known.add(offered.tag()));
    if (known.isEmpty()) {
      return List.of();
    }
    known.add(EntryInfo.ARCHIVE_TAG);
    SourceText source = file.document().source();
    return outline.entries().stream()
        .flatMap(entry -> entry.entry().headline().tagSpans(source).stream())
        .filter(tag -> !tag.isEmpty() && !known.contains(source.text(tag)))
        .map(tag -> new Diagnostic(Kind.UNKNOWN_TAG, file.path(), tag))
        .toList();
  }
}
