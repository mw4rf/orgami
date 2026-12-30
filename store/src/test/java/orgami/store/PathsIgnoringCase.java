package orgami.store;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AccessMode;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.ProviderMismatchException;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.StreamSupport;

/**
 * The file system of this machine, with the paths of Windows in one respect: two that differ by
 * their letter case only are equal, and one starts with the other, while each keeps its letters.
 *
 * <p>{@code :store:testIgnoringCase} runs some tests of this module with it, as the file system of
 * the whole JVM ({@code java.nio.file.spi.DefaultFileSystemProvider}): {@code Path.of} gives such
 * paths, in the code under test too. What the drive itself does is not changed.
 */
public final class PathsIgnoringCase extends FileSystemProvider {
  private final FileSystemProvider provider;
  private final Files files;

  /** Called by the JDK. */
  public PathsIgnoringCase(FileSystemProvider provider) {
    this.provider = provider;
    this.files = new Files(provider.getFileSystem(URI.create("file:///")));
  }

  private Path wrap(Path path) {
    return path == null ? null : new Name(files, path);
  }

  private static Path unwrap(Path path) {
    if (path instanceof Name name) {
      return name.path;
    }
    throw new ProviderMismatchException();
  }

  private static String folded(Path path) {
    return path.toString().toUpperCase(Locale.ROOT);
  }

  /** The paths of one file system. */
  private final class Files extends FileSystem {
    private final FileSystem system;

    Files(FileSystem system) {
      this.system = system;
    }

    @Override
    public FileSystemProvider provider() {
      return PathsIgnoringCase.this;
    }

    @Override
    public void close() throws IOException {
      system.close();
    }

    @Override
    public boolean isOpen() {
      return system.isOpen();
    }

    @Override
    public boolean isReadOnly() {
      return system.isReadOnly();
    }

    @Override
    public String getSeparator() {
      return system.getSeparator();
    }

    @Override
    public Iterable<Path> getRootDirectories() {
      return wrapped(system.getRootDirectories());
    }

    @Override
    public Iterable<FileStore> getFileStores() {
      return system.getFileStores();
    }

    @Override
    public Set<String> supportedFileAttributeViews() {
      return system.supportedFileAttributeViews();
    }

    @Override
    public Path getPath(String first, String... more) {
      return wrap(system.getPath(first, more));
    }

    @Override
    public PathMatcher getPathMatcher(String pattern) {
      PathMatcher matcher = system.getPathMatcher(pattern);
      return path -> matcher.matches(unwrap(path));
    }

    @Override
    public UserPrincipalLookupService getUserPrincipalLookupService() {
      return system.getUserPrincipalLookupService();
    }

    @Override
    public WatchService newWatchService() throws IOException {
      return system.newWatchService();
    }
  }

  private Iterable<Path> wrapped(Iterable<Path> paths) {
    return () -> StreamSupport.stream(paths.spliterator(), false).map(this::wrap).iterator();
  }

  /** A path that is equal to those of the same name in other letters. */
  private final class Name implements Path {
    private final FileSystem system;
    private final Path path;

    Name(FileSystem system, Path path) {
      this.system = system;
      this.path = path;
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof Name name && folded(path).equals(folded(name.path));
    }

    @Override
    public int hashCode() {
      return folded(path).hashCode();
    }

    @Override
    public int compareTo(Path other) {
      return folded(path).compareTo(folded(unwrap(other)));
    }

    private Path foldedPath() {
      return path.getFileSystem().getPath(folded(path));
    }

    @Override
    public boolean startsWith(Path other) {
      return other instanceof Name name && foldedPath().startsWith(name.foldedPath());
    }

    @Override
    public boolean endsWith(Path other) {
      return other instanceof Name name && foldedPath().endsWith(name.foldedPath());
    }

    @Override
    public Path relativize(Path other) {
      Path there = unwrap(other);
      // The letters of what is left are those of the other path.
      return other.startsWith(this) && !path.toString().isEmpty()
          ? path.getNameCount() == there.getNameCount()
              ? wrap(path.getFileSystem().getPath(""))
              : wrap(there.subpath(path.getNameCount(), there.getNameCount()))
          : wrap(path.relativize(there));
    }

    @Override
    public String toString() {
      return path.toString();
    }

    @Override
    public FileSystem getFileSystem() {
      return system;
    }

    @Override
    public boolean isAbsolute() {
      return path.isAbsolute();
    }

    @Override
    public Path getRoot() {
      return wrap(path.getRoot());
    }

    @Override
    public Path getFileName() {
      return wrap(path.getFileName());
    }

    @Override
    public Path getParent() {
      return wrap(path.getParent());
    }

    @Override
    public int getNameCount() {
      return path.getNameCount();
    }

    @Override
    public Path getName(int index) {
      return wrap(path.getName(index));
    }

    @Override
    public Path subpath(int from, int to) {
      return wrap(path.subpath(from, to));
    }

    @Override
    public Path normalize() {
      return wrap(path.normalize());
    }

    @Override
    public Path resolve(Path other) {
      return wrap(path.resolve(unwrap(other)));
    }

    @Override
    public URI toUri() {
      return path.toUri();
    }

    @Override
    public Path toAbsolutePath() {
      return wrap(path.toAbsolutePath());
    }

    @Override
    public Path toRealPath(LinkOption... options) throws IOException {
      return wrap(path.toRealPath(options));
    }

    @Override
    public File toFile() {
      return path.toFile();
    }

    @Override
    public WatchKey register(
        WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers)
        throws IOException {
      return path.register(watcher, events, modifiers);
    }

    @Override
    public Iterator<Path> iterator() {
      return wrapped(path).iterator();
    }
  }

  // --- What is done with the files is what the system does. -------------------

  @Override
  public String getScheme() {
    return provider.getScheme();
  }

  @Override
  public FileSystem newFileSystem(URI uri, Map<String, ?> environment) throws IOException {
    return provider.newFileSystem(uri, environment);
  }

  @Override
  public FileSystem getFileSystem(URI uri) {
    provider.getFileSystem(uri);
    return files;
  }

  @Override
  public Path getPath(URI uri) {
    return wrap(provider.getPath(uri));
  }

  @Override
  public InputStream newInputStream(Path path, OpenOption... options) throws IOException {
    return provider.newInputStream(unwrap(path), options);
  }

  @Override
  public OutputStream newOutputStream(Path path, OpenOption... options) throws IOException {
    return provider.newOutputStream(unwrap(path), options);
  }

  @Override
  public FileChannel newFileChannel(
      Path path, Set<? extends OpenOption> options, FileAttribute<?>... attributes)
      throws IOException {
    return provider.newFileChannel(unwrap(path), options, attributes);
  }

  @Override
  public SeekableByteChannel newByteChannel(
      Path path, Set<? extends OpenOption> options, FileAttribute<?>... attributes)
      throws IOException {
    return provider.newByteChannel(unwrap(path), options, attributes);
  }

  @Override
  public DirectoryStream<Path> newDirectoryStream(
      Path directory, DirectoryStream.Filter<? super Path> filter) throws IOException {
    DirectoryStream<Path> stream =
        provider.newDirectoryStream(unwrap(directory), path -> filter.accept(wrap(path)));
    return new DirectoryStream<>() {
      @Override
      public Iterator<Path> iterator() {
        return wrapped(stream).iterator();
      }

      @Override
      public void close() throws IOException {
        stream.close();
      }
    };
  }

  @Override
  public void createDirectory(Path directory, FileAttribute<?>... attributes) throws IOException {
    provider.createDirectory(unwrap(directory), attributes);
  }

  @Override
  public void createSymbolicLink(Path link, Path target, FileAttribute<?>... attributes)
      throws IOException {
    provider.createSymbolicLink(unwrap(link), unwrap(target), attributes);
  }

  @Override
  public void createLink(Path link, Path existing) throws IOException {
    provider.createLink(unwrap(link), unwrap(existing));
  }

  @Override
  public Path readSymbolicLink(Path link) throws IOException {
    return wrap(provider.readSymbolicLink(unwrap(link)));
  }

  @Override
  public void delete(Path path) throws IOException {
    provider.delete(unwrap(path));
  }

  @Override
  public void copy(Path source, Path target, CopyOption... options) throws IOException {
    provider.copy(unwrap(source), unwrap(target), options);
  }

  @Override
  public void move(Path source, Path target, CopyOption... options) throws IOException {
    provider.move(unwrap(source), unwrap(target), options);
  }

  @Override
  public boolean isSameFile(Path one, Path other) throws IOException {
    return provider.isSameFile(unwrap(one), unwrap(other));
  }

  @Override
  public boolean isHidden(Path path) throws IOException {
    return provider.isHidden(unwrap(path));
  }

  @Override
  public FileStore getFileStore(Path path) throws IOException {
    return provider.getFileStore(unwrap(path));
  }

  @Override
  public void checkAccess(Path path, AccessMode... modes) throws IOException {
    provider.checkAccess(unwrap(path), modes);
  }

  @Override
  public <V extends FileAttributeView> V getFileAttributeView(
      Path path, Class<V> type, LinkOption... options) {
    return provider.getFileAttributeView(unwrap(path), type, options);
  }

  @Override
  public <A extends BasicFileAttributes> A readAttributes(
      Path path, Class<A> type, LinkOption... options) throws IOException {
    return provider.readAttributes(unwrap(path), type, options);
  }

  @Override
  public Map<String, Object> readAttributes(Path path, String attributes, LinkOption... options)
      throws IOException {
    return provider.readAttributes(unwrap(path), attributes, options);
  }

  @Override
  public void setAttribute(Path path, String attribute, Object value, LinkOption... options)
      throws IOException {
    provider.setAttribute(unwrap(path), attribute, value, options);
  }
}
