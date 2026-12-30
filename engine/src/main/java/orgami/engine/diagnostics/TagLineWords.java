package orgami.engine.diagnostics;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.FileKeyword;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Trees;

/** Finds words of the {@code #+TAGS:} lines of a file, which Org joins. */
final class TagLineWords {
  private final SourceText source;
  private final List<Span> words = new ArrayList<>();

  TagLineWords(OrgFile file) {
    source = file.document().source();
    for (KeywordLine line : Trees.all(file.document(), KeywordLine.class)) {
      if (line.fileKeyword(source).filter(FileKeyword.TAGS::equals).isPresent()) {
        line.value().ifPresent(this::split);
      }
    }
  }

  private void split(Span value) {
    int start = value.start();
    for (int at = start; at <= value.end(); at++) {
      if (at == value.end() || " \t\r".indexOf(source.charAt(at)) >= 0) {
        if (start < at) {
          words.add(new Span(start, at));
        }
        start = at + 1;
      }
    }
  }

  /** Returns the regular expressions, as in {@code [ group : {p_.+} ]}. */
  List<Span> expressions() {
    return words.stream()
        .filter(word -> word.length() > 1 && source.charAt(word.start()) == '{')
        .toList();
  }

  /** Returns where some tags are the parent of a group: right before a colon. */
  List<Span> parents(Set<String> tags) {
    List<Span> found = new ArrayList<>();
    for (int i = 1; i < words.size(); i++) {
      Span word = words.get(i - 1);
      if (source.text(words.get(i)).equals(":") && tags.contains(tag(source.text(word)))) {
        found.add(word);
      }
    }
    return found;
  }

  /** Returns a word without its key in parentheses. */
  private static String tag(String word) {
    int key = word.indexOf('(');
    return key < 0 ? word : word.substring(0, key);
  }
}
