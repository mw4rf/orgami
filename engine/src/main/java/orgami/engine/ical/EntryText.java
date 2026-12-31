package orgami.engine.ical;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.LogPreferences.ClockDrawer;
import orgami.engine.settings.Settings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Section;

/**
 * The text of an entry, without that of the entries below it, for someone who does not see the
 * file. What an export of Org leaves out is left out: the planning line and the properties, which
 * come before the text, then log and clock lines, comments, keywords, and blocks that are comments
 * or for one kind of export. A line {@code %%(…)} is a date and no text.
 *
 * <p>The rest is as it is written, with its links, its marks of emphasis and its timestamps, where
 * the export of Org goes through its exporter for plain text: it draws tables again, fills the
 * lines, and leaves out the address of a link.
 */
final class EntryText {
  /** Org leaves this drawer out by default, whatever the log is written in. */
  private static final String LOGBOOK = "LOGBOOK";

  private static final Pattern HIDDEN_BLOCK = Pattern.compile("(?i)comment|export");
  private static final Pattern DIARY_LINE = Pattern.compile("(?m)^%%\\(.*(?:\\R|\\z)");
  private static final Pattern BLANK_LINES = Pattern.compile("(?:[ \\t]*\\R){3,}");

  private EntryText() {}

  static String of(EntryInfo entry) {
    Optional<Section> section = entry.entry().section();
    if (section.isEmpty()) {
      return "";
    }
    SourceText source = entry.file().document().source();
    Settings settings = entry.file().settings();
    List<Span> hidden = new ArrayList<>();
    for (Node child : section.get().children()) {
      hide(child, source, settings, hidden);
    }
    StringBuilder text = new StringBuilder();
    int at = section.get().span().start();
    for (Span span : hidden) {
      text.append(source.text(new Span(at, span.start())));
      at = span.end();
    }
    text.append(source.text(new Span(at, section.get().span().end())));
    String shown = DIARY_LINE.matcher(text).replaceAll("");
    return BLANK_LINES.matcher(shown).replaceAll("\n\n").strip();
  }

  private static void hide(Node node, SourceText source, Settings settings, List<Span> hidden) {
    boolean hides =
        switch (node) {
          case Clock _, Comment _, KeywordLine _ -> true;
          case Drawer drawer -> isLog(name(drawer.name(), source), settings);
          case Block block -> HIDDEN_BLOCK.matcher(name(block.name(), source)).matches();
          default -> false;
        };
    if (hides) {
      hidden.add(node.span());
    } else if (node instanceof Container container) {
      container.children().forEach(child -> hide(child, source, settings, hidden));
    }
  }

  private static String name(Optional<Span> name, SourceText source) {
    return name.map(source::text).orElse("");
  }

  private static boolean isLog(String drawer, Settings settings) {
    Optional<String> ofClocks =
        settings.log().clockIntoDrawer() instanceof ClockDrawer.Named(String name)
            ? Optional.of(name)
            : Optional.empty();
    return drawer.equalsIgnoreCase(LOGBOOK)
        || settings.log().intoDrawer().filter(drawer::equalsIgnoreCase).isPresent()
        || ofClocks.filter(drawer::equalsIgnoreCase).isPresent();
  }
}
