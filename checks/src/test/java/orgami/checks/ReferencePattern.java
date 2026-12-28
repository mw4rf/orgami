package orgami.checks;

/**
 * One line of a rule table. Written as text so that the tables read like the plan:
 *
 * <table>
 *   <caption>Syntax</caption>
 *   <tr><td>{@code java.util.ServiceLoader}</td><td>the type, its nested types and their members</td></tr>
 *   <tr><td>{@code java.net.*}</td><td>the same for every type whose name starts so</td></tr>
 *   <tr><td>{@code java.nio.file.Files#write}</td><td>the field or methods of that name</td></tr>
 *   <tr><td>{@code java.lang.Class#getDeclared*}</td><td>every member whose name starts so</td></tr>
 *   <tr><td>{@code java.util.Date#<init>()}</td><td>overloads whose descriptor starts so</td></tr>
 *   <tr><td>{@code extends java.io.File}</td><td>a direct subtype</td></tr>
 *   <tr><td>{@code "os.name"}</td><td>exactly that string constant</td></tr>
 * </table>
 */
sealed interface ReferencePattern {
  boolean matches(Reference reference);

  static ReferencePattern of(String text) {
    if (text.startsWith("\"")) {
      return new TextPattern(text.substring(1, text.length() - 1));
    }
    if (text.startsWith("extends ")) {
      return new SupertypePattern(text.substring("extends ".length()));
    }
    int hash = text.indexOf('#');
    if (hash < 0) {
      return new TypePattern(text);
    }
    int descriptor = text.indexOf('(', hash);
    int end = descriptor < 0 ? text.length() : descriptor;
    return new MemberPattern(
        text.substring(0, hash), text.substring(hash + 1, end), text.substring(end));
  }

  /** Tells whether a type name is the given one, nested in it, or starts with it before a star. */
  static boolean matchesType(String pattern, String name) {
    return pattern.endsWith("*")
        ? matchesName(pattern, name)
        : name.equals(pattern) || name.startsWith(pattern + "$");
  }

  private static boolean matchesName(String pattern, String name) {
    return pattern.endsWith("*")
        ? name.startsWith(pattern.substring(0, pattern.length() - 1))
        : name.equals(pattern);
  }

  record TypePattern(String type) implements ReferencePattern {
    @Override
    public boolean matches(Reference reference) {
      return switch (reference) {
        case Reference.Type(String name) -> matchesType(type, name);
        case Reference.Member(String owner, _, _) -> matchesType(type, owner);
        default -> false;
      };
    }
  }

  record SupertypePattern(String type) implements ReferencePattern {
    @Override
    public boolean matches(Reference reference) {
      return reference instanceof Reference.Supertype(String name) && matchesType(type, name);
    }
  }

  record MemberPattern(String owner, String member, String descriptorStart)
      implements ReferencePattern {
    @Override
    public boolean matches(Reference reference) {
      return reference instanceof Reference.Member(String type, String name, String descriptor)
          && matchesType(owner, type)
          && matchesName(member, name)
          && descriptor.startsWith(descriptorStart);
    }
  }

  record TextPattern(String text) implements ReferencePattern {
    @Override
    public boolean matches(Reference reference) {
      return reference instanceof Reference.Text(String value) && value.equals(text);
    }
  }
}
