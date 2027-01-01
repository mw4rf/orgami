package orgami.checks;

import static orgami.checks.ProductionModule.APP;
import static orgami.checks.ProductionModule.CLI;
import static orgami.checks.ProductionModule.ENGINE;
import static orgami.checks.ProductionModule.ORG_CORE;
import static orgami.checks.ProductionModule.STORE;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The architecture rules (plan/TESTING.md §7). A later task changes these tables, not the engine.
 *
 * <p>Not automated: "no logging call whose arguments are document text" is a convention, checked in
 * review. Document text types do not implement {@code toString} with content.
 */
final class ArchitectureRules {
  private static final Set<ProductionModule> ALL = EnumSet.allOf(ProductionModule.class);

  /**
   * The only classes that may use a file-writing API, in the syntax of {@link ClassRule#exempt}.
   * The {@code FileOps} implementations of {@code orgami.store}, one by one and by exact name,
   * never with a star.
   */
  static final Set<String> FILE_WRITERS = Set.of("orgami.store/orgami.store.RealFileOps");

  /**
   * A1: dependencies between modules point downwards only, a library enters the table with its
   * {@code DEP-NNN} record, nothing is wired by services or opened to reflection, and FXML is out
   * of reach.
   */
  static final ModuleRule A1_MODULES =
      new ModuleRule(
          "A1",
          "module direction, ARCHITECTURE.md §1, DEC-002",
          Map.of(
              ORG_CORE,
              Set.of("java.base"),
              STORE,
              Set.of("java.base", "orgami.orgcore"),
              ENGINE,
              Set.of(
                  "java.base",
                  "orgami.orgcore",
                  "orgami.store",
                  // DEP-012
                  "org.tomlj",
                  // Calendars by address, DEC-052; rule A10 says where.
                  "java.net.http"),
              CLI,
              Set.of("java.base", "orgami.orgcore", "orgami.store", "orgami.engine"),
              APP,
              Set.of(
                  "java.base",
                  "orgami.orgcore",
                  "orgami.store",
                  "orgami.engine",
                  // The tray of the system, DEC-041; rule A9 says where.
                  "java.desktop",
                  "javafx.*",
                  "jfx.*")),
          Set.of("javafx.fxml"));

  /** A2: no class outside {@code app} names a JavaFX type. */
  static final ClassRule A2_JAVAFX =
      new ClassRule(
          "A2",
          "no JavaFX outside app, ARCHITECTURE.md §1",
          EnumSet.complementOf(EnumSet.of(APP)),
          Set.of(),
          List.of("javafx.*", "jfx.*", "com.sun.javafx.*", "com.sun.glass.*"),
          List.of());

  /**
   * A3: no production class uses reflection, loads a class dynamically, looks up a service, loads
   * FXML or binds a JavaFX property by name. The machinery that the compiler generates for lambdas,
   * records, enums, switches and string concatenation does not match, nor does reading a resource
   * by explicit path.
   */
  static final ClassRule A3_REFLECTION =
      new ClassRule(
          "A3",
          "no reflection or dynamic loading, DEC-002",
          ALL,
          Set.of(),
          List.of(
              "java.lang.reflect.*",
              "java.lang.Class#forName",
              "java.lang.Class#newInstance",
              "java.lang.Class#getMethod",
              "java.lang.Class#getMethods",
              "java.lang.Class#getDeclared*",
              "java.lang.Class#getConstructor",
              "java.lang.Class#getConstructors",
              "java.lang.Class#getField",
              "java.lang.Class#getFields",
              "java.lang.Class#getRecordComponents",
              "java.lang.ClassLoader#loadClass",
              "java.lang.ClassLoader#defineClass",
              // An inherited defineClass is called on the subclass, so the subclass is the offence.
              "extends java.lang.ClassLoader",
              "extends java.security.SecureClassLoader",
              "java.net.URLClassLoader",
              "java.lang.ModuleLayer#defineModules*",
              "java.util.ServiceLoader",
              "javafx.fxml.*",
              // Bindings that find the property by reflection (ARCHITECTURE.md §5).
              "javafx.scene.control.cell.PropertyValueFactory",
              "javafx.scene.control.cell.TreeItemPropertyValueFactory",
              "javafx.beans.property.adapter.*",
              // Members only: every class with a lambda names the Lookup type.
              "java.lang.invoke.MethodHandles$Lookup#find*",
              "java.lang.invoke.MethodHandles$Lookup#bind",
              "java.lang.invoke.MethodHandles$Lookup#unreflect*",
              "java.lang.invoke.MethodHandles$Lookup#defineClass",
              "java.lang.invoke.MethodHandles$Lookup#defineHiddenClass*",
              // What else finds a class or a member by its name. Members only: a pattern switch
              // with an enum constant names ConstantBootstraps.invoke, EnumDesc.of and
              // ClassDesc.of.
              "java.lang.invoke.MethodType#fromMethodDescriptorString",
              "java.lang.invoke.ConstantBootstraps#getStaticFinal",
              "java.lang.invoke.ConstantBootstraps#enumConstant",
              "java.lang.invoke.ConstantBootstraps#fieldVarHandle",
              "java.lang.invoke.ConstantBootstraps#staticFieldVarHandle",
              // A star for the owner: each kind of description has its own.
              "*#resolveConstantDesc",
              "*#resolveCallSiteDesc",
              // Implements an interface with a class generated at run time.
              "java.lang.invoke.MethodHandleProxies",
              // Object binding of tomlj, by reflection (DEP-012). Tables inherit as, from and
              // update.
              "org.tomlj.*#as",
              "org.tomlj.*#from",
              "org.tomlj.*#update",
              "org.tomlj.Toml#parseAs",
              "org.tomlj.Toml#toToml",
              "org.tomlj.TomlBind*",
              "org.tomlj.GenericType"),
          List.of());

  /**
   * A4: only the classes of {@link #FILE_WRITERS} name an API that creates, changes, moves or
   * deletes a file. An API that can both read and write is forbidden. Reading is allowed.
   */
  static final ClassRule A4_FILE_WRITING = fileWriting(FILE_WRITERS);

  /**
   * A5: {@code org-core} is a pure function of its arguments: no I/O, no thread, no clock, no
   * environment, no unseeded randomness. In particular its result does not vary with the default
   * locale: the overloads that take a {@code Locale} are allowed, the ones that do not are listed.
   */
  static final ClassRule A5_PURITY =
      new ClassRule(
          "A5",
          "org-core is pure, ARCHITECTURE.md §1",
          EnumSet.of(ORG_CORE),
          Set.of(),
          List.of(
              // Input and output.
              "java.io.*",
              "java.nio.file.*",
              "java.nio.channels.*",
              "java.net.*",
              "java.util.zip.ZipFile",
              "java.util.jar.*",
              "java.lang.IO",
              "*#printStackTrace()",
              // Threads and processes.
              "java.lang.Thread*",
              "java.lang.InheritableThreadLocal",
              "java.lang.Process*",
              "java.lang.Runtime",
              "java.util.concurrent.*",
              "java.util.Timer",
              "java.util.TimerTask",
              "*#parallelStream()",
              "java.util.stream.*#parallel()",
              "java.util.Arrays#parallel*",
              // Clock.
              "java.time.Clock",
              "java.time.InstantSource",
              "java.time.*#now",
              "java.time.*#dateNow",
              "java.util.Date#<init>()",
              "java.util.Calendar#getInstance",
              "java.util.GregorianCalendar#<init>()",
              "java.util.GregorianCalendar#<init>(Ljava/util/",
              // Environment, and also the clock and the standard streams.
              "java.lang.System#*",
              "java.lang.System$Logger",
              "java.lang.Boolean#getBoolean",
              "java.lang.Integer#getInteger",
              "java.lang.Long#getLong",
              "java.time.ZoneId#systemDefault",
              "java.util.TimeZone#getDefault",
              "java.util.Locale#getDefault",
              "java.util.Locale#setDefault",
              "java.util.TimeZone#setDefault",
              // They read the default time zone, even with a locale.
              "java.text.*#getDateInstance",
              "java.text.*#getTimeInstance",
              "java.text.*#getDateTimeInstance",
              "java.text.SimpleDateFormat#<init>",
              "java.nio.charset.Charset#defaultCharset",
              // Default locale, used without being named.
              "java.lang.String#toLowerCase()",
              "java.lang.String#toUpperCase()",
              "java.lang.String#format(Ljava/lang/String;",
              "java.lang.String#formatted",
              "java.util.Formatter#<init>()",
              "java.util.Formatter#<init>(Ljava/lang/Appendable;)",
              "java.time.format.DateTimeFormatter#ofPattern(Ljava/lang/String;)",
              "java.time.format.DateTimeFormatter#ofLocalized*",
              "java.time.format.DateTimeFormatterBuilder#toFormatter()",
              "java.time.format.DecimalStyle#ofDefaultLocale",
              // A star for the owner: DecimalFormat.getInstance() names DecimalFormat.
              "java.text.*#getInstance()",
              "java.text.*#getNumberInstance()",
              "java.text.*#getIntegerInstance()",
              "java.text.*#getCurrencyInstance()",
              "java.text.*#getPercentInstance()",
              "java.text.*#getCompactNumberInstance()",
              "java.text.*#getCharacterInstance()",
              "java.text.*#getWordInstance()",
              "java.text.*#getLineInstance()",
              "java.text.*#getSentenceInstance()",
              "java.text.DecimalFormat#<init>()",
              "java.text.DecimalFormat#<init>(Ljava/lang/String;)",
              "java.text.DecimalFormatSymbols#<init>()",
              "java.text.DateFormatSymbols#<init>()",
              "java.text.MessageFormat#<init>(Ljava/lang/String;)",
              "java.text.MessageFormat#format(Ljava/lang/String;",
              "java.util.Locale#getDisplay*()",
              "java.util.Currency#getSymbol()",
              "java.util.Currency#getDisplayName()",
              "java.util.TimeZone#getDisplayName()",
              "java.util.TimeZone#getDisplayName(ZI)",
              "java.util.Date#toLocaleString",
              "java.util.GregorianCalendar#<init>(III",
              "java.nio.charset.Charset#displayName()",
              // The default applies unless a setter is called, which the rule cannot see.
              "java.util.Scanner#<init>",
              "java.util.Calendar$Builder#build",
              // Falls back to the default locale even when it is given one.
              "java.util.ResourceBundle#getBundle",
              // Randomness without a seed.
              "java.util.Random#<init>()",
              "java.util.SplittableRandom#<init>()",
              "java.util.random.RandomGenerator#getDefault",
              "java.util.random.RandomGenerator#of",
              "java.util.random.RandomGeneratorFactory",
              "java.security.SecureRandom",
              "java.lang.Math#random",
              "java.lang.StrictMath#random",
              "java.util.UUID#randomUUID",
              "java.util.Collections#shuffle(Ljava/util/List;)"),
          List.of(
              // The compiler names it for an expression such as `flag ? "a" : 1`.
              "java.io.Serializable",
              "java.lang.System#arraycopy",
              "java.lang.System#identityHashCode",
              // Data structures, which start no thread and wait for none.
              "java.util.concurrent.atomic.*",
              "java.util.concurrent.ConcurrentMap",
              "java.util.concurrent.ConcurrentNavigableMap",
              "java.util.concurrent.ConcurrentHashMap",
              "java.util.concurrent.ConcurrentLinkedDeque",
              "java.util.concurrent.ConcurrentLinkedQueue",
              "java.util.concurrent.ConcurrentSkipListMap",
              "java.util.concurrent.ConcurrentSkipListSet",
              "java.util.concurrent.CopyOnWriteArrayList",
              "java.util.concurrent.CopyOnWriteArraySet"));

  /**
   * A6: only the {@code platform} package of {@code app} asks which operating system it runs on.
   */
  static final ClassRule A6_OPERATING_SYSTEM =
      new ClassRule(
          "A6",
          "operating-system tests only in orgami.app.platform, DEC-003",
          ALL,
          Set.of("orgami.app/orgami.app.platform.*"),
          List.of("\"os.name\"", "\"os.arch\"", "\"os.version\""),
          List.of());

  /** The only package that may name a type of tomlj. */
  static final String TOMLJ_PACKAGE = "orgami.engine/orgami.engine.toml.tomlj.*";

  /** A7: tomlj stays in one package of {@code engine}, so that it can be replaced (DEP-012). */
  static final ClassRule A7_TOMLJ =
      new ClassRule(
          "A7",
          "tomlj only in its package of engine, DEP-012",
          ALL,
          Set.of(TOMLJ_PACKAGE),
          List.of("org.tomlj.*"),
          List.of());

  /** A8: only the {@code platform} package of {@code app} calls native code. */
  static final ClassRule A8_NATIVE_CODE =
      new ClassRule(
          "A8",
          "native code only in orgami.app.platform, DEC-033",
          ALL,
          Set.of("orgami.app/orgami.app.platform.*"),
          List.of("java.lang.foreign.*", "java.lang.System#load", "java.lang.System#loadLibrary"),
          List.of());

  /** A9: only the {@code platform} package of {@code app} uses the other toolkit. */
  static final ClassRule A9_AWT =
      new ClassRule(
          "A9",
          "AWT and Swing only in orgami.app.platform, DEC-041",
          ALL,
          Set.of("orgami.app/orgami.app.platform.*"),
          List.of("java.awt.*", "javax.swing.*"),
          List.of());

  /**
   * A10: only the {@code calendars} package of {@code engine} reaches the network. An address as a
   * value ({@code URI}, {@code URL}) is allowed, and so are the channels of {@code
   * java.nio.channels}, which orgami uses for sockets of the Unix kind.
   */
  static final ClassRule A10_NETWORK =
      new ClassRule(
          "A10",
          "network only in orgami.engine.calendars, DEC-052",
          ALL,
          Set.of("orgami.engine/orgami.engine.calendars.*"),
          List.of(
              "java.net.http.*",
              "java.net.Socket",
              "java.net.ServerSocket",
              "java.net.URLConnection",
              "java.net.HttpURLConnection",
              "java.net.JarURLConnection",
              "javax.net.ssl.HttpsURLConnection",
              "java.net.URL#openConnection",
              "java.net.URL#openStream",
              // Opens a connection too.
              "java.net.URL#getContent"),
          List.of());

  /** The package that reads, writes and imports the settings file. */
  static final String SETTINGS_FILE_PACKAGE = "orgami.engine/orgami.engine.settings.file.*";

  /**
   * A11: only the package of the settings file names the two ways to write a style sheet. The one
   * class of {@code store} that declares them is exempt, and no other.
   */
  static final ClassRule A11_STYLE_SHEETS =
      new ClassRule(
          "A11",
          "palettes and stylesheets written only by orgami.engine.settings.file, DEC-054",
          ALL,
          Set.of(SETTINGS_FILE_PACKAGE, "orgami.store/orgami.store.ApplicationFile"),
          List.of(
              "orgami.store.ApplicationFile#palette", "orgami.store.ApplicationFile#stylesheet"),
          List.of());

  /** The classes that decide what an import does and what a settings file is. */
  static final Set<String> SETTINGS_FILE_PURE =
      Set.of(
          "orgami.engine/orgami.engine.settings.file.ImportPlan",
          "orgami.engine/orgami.engine.settings.file.Rebasing",
          "orgami.engine/orgami.engine.settings.file.SettingsChange",
          "orgami.engine/orgami.engine.settings.file.SettingsFile",
          "orgami.engine/orgami.engine.settings.file.SettingsNames",
          "orgami.engine/orgami.engine.settings.file.SettingsReader",
          "orgami.engine/orgami.engine.settings.file.SettingsWriter");

  /** A11: these classes touch no file and no network: they get bytes, texts and answers. */
  static final ClassRule A11_PURITY =
      new ClassRule(
          "A11",
          "the settings file is read, written and planned without I/O, DEC-054",
          EnumSet.of(ENGINE),
          Set.of(),
          SETTINGS_FILE_PURE,
          List.of("java.io.*", "java.net.*", "java.nio.file.*", "java.nio.channels.*"),
          List.of());

  static final List<ClassRule> CLASS_RULES =
      List.of(
          A2_JAVAFX,
          A3_REFLECTION,
          A4_FILE_WRITING,
          A5_PURITY,
          A6_OPERATING_SYSTEM,
          A7_TOMLJ,
          A8_NATIVE_CODE,
          A9_AWT,
          A10_NETWORK,
          A11_STYLE_SHEETS,
          A11_PURITY);

  private ArchitectureRules() {}

  /** Builds A4 for a given allow-list, so that the effect of the list can be tested. */
  static ClassRule fileWriting(Set<String> allowedClasses) {
    return new ClassRule(
        "A4",
        "file-writing API only in the FileOps implementations of store, SAFETY.md §10",
        ALL,
        allowedClasses,
        List.of(
            "java.io.FileOutputStream",
            "java.io.FileWriter",
            "java.io.RandomAccessFile",
            "java.io.PrintStream#<init>(Ljava/io/File;",
            "java.io.PrintStream#<init>(Ljava/lang/String;",
            "java.io.PrintWriter#<init>(Ljava/io/File;",
            "java.io.PrintWriter#<init>(Ljava/lang/String;",
            "java.util.Formatter#<init>(Ljava/io/File;",
            "java.util.Formatter#<init>(Ljava/lang/String;",
            // The inherited mutators are called on the subclass, so the subclass is the offence.
            "extends java.io.File",
            "java.io.File#delete",
            "java.io.File#deleteOnExit",
            "java.io.File#renameTo",
            "java.io.File#createNewFile",
            "java.io.File#createTempFile",
            "java.io.File#mkdir",
            "java.io.File#mkdirs",
            "java.io.File#set*",
            "java.nio.file.Files#write",
            "java.nio.file.Files#writeString",
            "java.nio.file.Files#newOutputStream",
            "java.nio.file.Files#newBufferedWriter",
            "java.nio.file.Files#newByteChannel",
            "java.nio.file.Files#copy",
            "java.nio.file.Files#move",
            "java.nio.file.Files#delete",
            "java.nio.file.Files#deleteIfExists",
            "java.nio.file.Files#create*",
            "java.nio.file.Files#set*",
            "java.nio.channels.FileChannel#open",
            "java.nio.channels.AsynchronousFileChannel#open",
            "java.nio.file.SecureDirectoryStream",
            "java.nio.file.attribute.*#set*",
            "java.nio.file.attribute.UserDefinedFileAttributeView#write",
            "java.nio.file.attribute.UserDefinedFileAttributeView#delete",
            "java.nio.file.spi.FileSystemProvider#newByteChannel",
            "java.nio.file.spi.FileSystemProvider#newFileChannel",
            "java.nio.file.spi.FileSystemProvider#newAsynchronousFileChannel",
            "java.nio.file.spi.FileSystemProvider#newOutputStream",
            "java.nio.file.spi.FileSystemProvider#copy",
            "java.nio.file.spi.FileSystemProvider#move",
            "java.nio.file.spi.FileSystemProvider#delete*",
            "java.nio.file.spi.FileSystemProvider#create*",
            "java.nio.file.spi.FileSystemProvider#setAttribute",
            // A child process whose output goes to a file.
            "java.lang.ProcessBuilder#redirectOutput(Ljava/io/File;)",
            "java.lang.ProcessBuilder#redirectError(Ljava/io/File;)",
            "java.lang.ProcessBuilder$Redirect#to",
            "java.lang.ProcessBuilder$Redirect#appendTo"),
        List.of());
  }
}
