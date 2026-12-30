package orgami.app.model;

import java.io.File;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** What the window calls a file, so that no two files of the workspace have one name. */
public final class FileNames {
  /** What the system puts between the parts of a path. */
  public static final String SEPARATOR = File.separator;

  private FileNames() {}

  /**
   * Returns the path of a file in its folder, after the name of the folder if there are several;
   * the whole path if another folder has the same name, or if the file is in none.
   */
  public static String of(List<Path> roots, Path file) {
    return roots.stream()
        .filter(file::startsWith)
        .max(Comparator.comparingInt(Path::getNameCount))
        .map(root -> {
          Path path = root.relativize(file);
          Path name = root.getFileName();
          if (roots.size() == 1 || name == null) {
            return path.toString();
          }
          return roots.stream().filter(one -> Objects.equals(name, one.getFileName())).count() > 1
              ? file.toString()
              : name.resolve(path).toString();
        })
        .orElseGet(file::toString);
  }

  /**
   * Returns a name, or what is typed to find one, with slashes: on Windows a user writes either
   * separator, whichever the window shows. Elsewhere a backslash is a character like any other.
   *
   * @param separator that of the system, {@link #SEPARATOR}
   */
  public static String toFind(String text, String separator) {
    return text.replace(separator, "/");
  }
}
