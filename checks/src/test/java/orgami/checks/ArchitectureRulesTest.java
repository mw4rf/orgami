package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.module.ModuleDescriptor;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.EnumSource.Mode;
import org.junit.jupiter.params.provider.ValueSource;

/** Tests of the rules themselves, on sample classes and on synthetic classes and descriptors. */
class ArchitectureRulesTest {
  private static final String SAMPLES = "orgami.checks.samples.";

  // A1

  @ParameterizedTest
  @EnumSource
  void acceptsAllowedRequires(ProductionModule module) {
    ModuleDescriptor.Builder builder = ModuleDescriptor.newModule(module.moduleName);
    ArchitectureRules.A1_MODULES.allowedRequires().get(module).stream()
        .map(name -> name.replace("*", "controls"))
        .forEach(builder::requires);

    assertEquals(List.of(), moduleOffences(module, builder.build()));
  }

  @ParameterizedTest
  @CsvSource({
    "ORG_CORE, java.logging",
    "ORG_CORE, orgami.store",
    "STORE, java.desktop",
    "STORE, java.net.http",
    "STORE, orgami.engine",
    "ENGINE, javafx.base",
    "ENGINE, orgami.app",
    "CLI, javafx.controls",
    "CLI, orgami.app",
    "APP, java.logging",
    "APP, java.net.http",
    "APP, javafx.fxml",
    "APP, orgami.cli",
    "APP, javafxlike",
  })
  void reportsForbiddenRequires(ProductionModule module, String required) {
    ModuleDescriptor descriptor =
        ModuleDescriptor.newModule(module.moduleName).requires(required).build();

    assertEquals(List.of("requires " + required), moduleOffences(module, descriptor));
  }

  @Test
  void reportsServicesOpensAndName() {
    ModuleDescriptor descriptor =
        ModuleDescriptor.newModule("orgami.other")
            .uses("orgami.engine.Service")
            .provides("orgami.engine.Service", List.of("orgami.engine.Implementation"))
            .opens("orgami.engine")
            .build();

    assertEquals(
        List.of(
            "module name orgami.other",
            "opens orgami.engine",
            "uses orgami.engine.Service",
            "provides orgami.engine.Service"),
        moduleOffences(ProductionModule.ENGINE, descriptor));
  }

  @Test
  void reportsOpenModule() {
    ModuleDescriptor descriptor = ModuleDescriptor.newOpenModule("orgami.app").build();

    assertEquals(List.of("open module"), moduleOffences(ProductionModule.APP, descriptor));
  }

  // A2, on synthetic classes: JavaFX is not on the class path.

  @ParameterizedTest
  @ValueSource(
      strings = {
        "javafx.scene.Node",
        "jfx.incubator.scene.control.richtext.RichTextArea",
        "com.sun.javafx.PlatformUtil",
        "com.sun.glass.ui.Window",
      })
  void reportsJavafxOutsideApp(String javafxType) {
    ClassReferences type = classCalling(javafxType, "create");

    for (ProductionModule module : ProductionModule.values()) {
      assertEquals(
          module == ProductionModule.APP ? Set.of() : Set.of("A2"), rulesBroken(module, type));
    }
  }

  // A3

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          ImportsReflectionType         | java.lang.reflect.Modifier.isFinal(int)boolean
          CallsForName                  | java.lang.Class.forName(String)Class
          ForNameAsMethodReference      | java.lang.Class.forName(String)Class
          CallsNewInstance              | java.lang.Class.newInstance()Object
          UsesServiceLoader             | java.util.ServiceLoader.load(Class)ServiceLoader
          DeclaresServiceLoader         | java.util.ServiceLoader
          ServiceLoaderAsTypeArgument   | java.util.ServiceLoader
          ExtendsClassLoader            | extends java.lang.ClassLoader
          CallsLoadClass                | java.lang.ClassLoader.loadClass(String)Class
          UsesLookup                    | java.lang.invoke.MethodHandles$Lookup.findVirtual(Class,String,MethodType)MethodHandle
          BindsMethod                   | java.lang.invoke.MethodHandles$Lookup.bind(Object,String,MethodType)MethodHandle
          BindAsMethodReference         | java.lang.invoke.MethodHandles$Lookup.bind(Object,String,MethodType)MethodHandle
          UnreflectsMethod              | java.lang.invoke.MethodHandles$Lookup.unreflect(Method)MethodHandle
          DefinesClassWithLookup        | java.lang.invoke.MethodHandles$Lookup.defineClass(byte[])Class
          DefinesHiddenClass            | java.lang.invoke.MethodHandles$Lookup.defineHiddenClass(byte[],boolean,MethodHandles$Lookup$ClassOption[])MethodHandles$Lookup
          LoadsTypesOfDescriptor        | java.lang.invoke.MethodType.fromMethodDescriptorString(String,ClassLoader)MethodType
          ResolvesClassDescription      | java.lang.constant.ClassDesc.resolveConstantDesc(MethodHandles$Lookup)Class
          ResolvesAnyDescription        | java.lang.constant.ConstantDesc.resolveConstantDesc(MethodHandles$Lookup)Object
          ResolvesCallSite              | java.lang.constant.DynamicCallSiteDesc.resolveCallSiteDesc(MethodHandles$Lookup)CallSite
          GetsStaticFinal               | java.lang.invoke.ConstantBootstraps.getStaticFinal(MethodHandles$Lookup,String,Class)Object
          GetsEnumConstant              | java.lang.invoke.ConstantBootstraps.enumConstant(MethodHandles$Lookup,String,Class)Enum
          FindsField                    | java.lang.invoke.ConstantBootstraps.fieldVarHandle(MethodHandles$Lookup,String,Class,Class,Class)VarHandle
          FindsStaticField              | java.lang.invoke.ConstantBootstraps.staticFieldVarHandle(MethodHandles$Lookup,String,Class,Class,Class)VarHandle
          ReflectsHandle                | java.lang.reflect.Member
          ImplementsInterfaceWithHandle | java.lang.invoke.MethodHandleProxies.asInterfaceInstance(Class,MethodHandle)Object
          HiddenInLambda                | java.lang.Class.getDeclaredMethods()Method[]
          """)
  void reportsReflection(String sample, String offence) {
    assertReportedInEveryModule("A3", "ReflectionSamples$" + sample, offence);
  }

  /** An annotation leaves a trace in the class file but no instruction. */
  @ParameterizedTest
  @EnumSource
  void reportsFxmlAnnotationInEveryModule(ProductionModule module) {
    byte[] bytes =
        ClassFile.of()
            .build(
                ClassDesc.of("orgami.sample.Synthetic"),
                type ->
                    type.withField(
                        "node",
                        ConstantDescs.CD_Object,
                        field ->
                            field.with(
                                RuntimeVisibleAnnotationsAttribute.of(
                                    Annotation.of(ClassDesc.of("javafx.fxml.FXML"))))));

    assertTrue(rulesBroken(module, ClassReferences.parse(bytes)).contains("A3"));
  }

  @ParameterizedTest
  @CsvSource({
    "javafx.scene.control.cell.PropertyValueFactory, true",
    "javafx.scene.control.cell.TreeItemPropertyValueFactory, true",
    "javafx.beans.property.adapter.JavaBeanStringPropertyBuilder, true",
    "javafx.scene.control.cell.MapValueFactory, false",
    "javafx.beans.property.SimpleStringProperty, false",
  })
  void reportsReflectiveJavafxBindingInApp(String javafxType, boolean reported) {
    ClassReferences type = classCalling(javafxType, "create");

    assertEquals(reported ? Set.of("A3") : Set.of(), rulesBroken(ProductionModule.APP, type));
  }

  // A4

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          CallsWriteString            | java.nio.file.Files.writeString(Path,CharSequence,OpenOption[])Path
          UsesFileOutputStream        | java.io.FileOutputStream.<init>(File)void
          FullyQualifiedWithoutImport | java.nio.file.Files.move(Path,Path,CopyOption[])Path
          PrintWriterOnFileName       | java.io.PrintWriter.<init>(String)void
          DeletesFile                 | java.io.File.delete()boolean
          ExtendsFile                 | extends java.io.File
          OpensChannel                | java.nio.channels.FileChannel.open(Path,OpenOption[])FileChannel
          RedirectsProcessOutput      | java.lang.ProcessBuilder.redirectOutput(File)ProcessBuilder
          HiddenInLambda              | java.nio.file.Files.delete(Path)void
          DeleteAsMethodReference     | java.nio.file.Files.delete(Path)void
          HiddenInNestedClass$Inner   | java.nio.file.Files.createFile(Path,FileAttribute[])Path
          """)
  void reportsFileWriting(String sample, String offence) {
    assertReportedInEveryModule("A4", "FileWritingSamples$" + sample, offence);
  }

  @Test
  void fileWritersAreNamedClassesOfStore() {
    for (String writer : ArchitectureRules.FILE_WRITERS) {
      assertTrue(writer.startsWith("orgami.store/orgami.store.") && !writer.contains("*"), writer);
    }
  }

  @Test
  void allowListCoversTheNamedClassInItsModuleOnly() {
    ClassReferences type = sample("FileWritingSamples$HiddenInNestedClass$Inner");
    String outer = "FileWritingSamples$HiddenInNestedClass";

    ClassRule exact = fileWritingAllowedFor("orgami.store/" + SAMPLES + outer + "$Inner");
    ClassRule nested = fileWritingAllowedFor("orgami.store/" + SAMPLES + outer);
    ClassRule other = fileWritingAllowedFor("orgami.store/" + SAMPLES + "FileWriting");

    assertEquals(List.of(), exact.check(ProductionModule.STORE, type));
    assertEquals(List.of(), nested.check(ProductionModule.STORE, type));
    assertFalse(exact.check(ProductionModule.ENGINE, type).isEmpty());
    assertFalse(other.check(ProductionModule.STORE, type).isEmpty());
  }

  // A5

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          ReadsInstant               | java.time.Instant.now()Instant
          ReadsDateAsMethodReference | java.time.LocalDate.now()LocalDate
          ReadsMillis                | java.lang.System.currentTimeMillis()long
          PrintsToStandardOutput     | java.lang.System.out
          PrintsStackTrace           | java.lang.IllegalStateException.printStackTrace()void
          NamesPath                  | java.nio.file.Path
          ReadsStream                | java.io.InputStream
          ExtendsThread              | java.lang.Thread
          UsesExecutor               | java.util.concurrent.Executor
          UsesParallelStream         | java.util.List.parallelStream()Stream
          ReadsProperty              | java.lang.System.getProperty(String)String
          RandomWithoutSeed          | java.util.Random.<init>()void
          DefaultZone                | java.time.ZoneId.systemDefault()ZoneId
          DefaultTimeZone            | java.util.TimeZone.getDefault()TimeZone
          DefaultLocale              | java.util.Locale.getDefault()Locale
          DefaultLocaleOfCategory    | java.util.Locale.getDefault(Locale$Category)Locale
          SetsLocale                 | java.util.Locale.setDefault(Locale)void
          SetsTimeZone               | java.util.TimeZone.setDefault(TimeZone)void
          DateOfLocale               | java.text.DateFormat.getDateInstance(int,Locale)DateFormat
          TimeOfLocale               | java.text.DateFormat.getTimeInstance(int,Locale)DateFormat
          DateTimeOfLocale           | java.text.DateFormat.getDateTimeInstance(int,int,Locale)DateFormat
          DatePatternOfLocale        | java.text.SimpleDateFormat.<init>(String,Locale)void
          DefaultCharset             | java.nio.charset.Charset.defaultCharset()Charset
          """)
  void reportsImpurityInOrgCoreOnly(String sample, String offence) {
    ClassReferences type = sample("ImpureSamples$" + sample);

    assertTrue(offences("A5", ProductionModule.ORG_CORE, type).contains(offence));
    assertEquals(Set.of("A5"), rulesBroken(ProductionModule.ORG_CORE, type));
    assertEquals(Set.of(), rulesBroken(ProductionModule.STORE, type));
  }

  /** Offences against A5 too, one row or more per pattern, each named with its overload. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          LowerCase                    | java.lang.String.toLowerCase()String
          UpperCase                    | java.lang.String.toUpperCase()String
          LowerCaseAsMethodReference   | java.lang.String.toLowerCase()String
          StringFormat                 | java.lang.String.format(String,Object[])String
          StringFormatted              | java.lang.String.formatted(Object[])String
          NewFormatter                 | java.util.Formatter.<init>()void
          NewFormatterOnBuilder        | java.util.Formatter.<init>(Appendable)void
          DatePattern                  | java.time.format.DateTimeFormatter.ofPattern(String)DateTimeFormatter
          LocalizedDate                | java.time.format.DateTimeFormatter.ofLocalizedDate(FormatStyle)DateTimeFormatter
          BuiltDateFormatter           | java.time.format.DateTimeFormatterBuilder.toFormatter()DateTimeFormatter
          DefaultDecimalStyle          | java.time.format.DecimalStyle.ofDefaultLocale()DecimalStyle
          AnyNumberFormat              | java.text.NumberFormat.getInstance()NumberFormat
          NumberFormatThroughSubclass  | java.text.DecimalFormat.getInstance()NumberFormat
          DefaultCollator              | java.text.Collator.getInstance()Collator
          NumberInstance               | java.text.NumberFormat.getNumberInstance()NumberFormat
          IntegerInstance              | java.text.NumberFormat.getIntegerInstance()NumberFormat
          CurrencyInstance             | java.text.NumberFormat.getCurrencyInstance()NumberFormat
          PercentInstance              | java.text.NumberFormat.getPercentInstance()NumberFormat
          CompactNumberInstance        | java.text.NumberFormat.getCompactNumberInstance()NumberFormat
          DateInstance                 | java.text.DateFormat.getDateInstance()DateFormat
          DateInstanceOfStyle          | java.text.DateFormat.getDateInstance(int)DateFormat
          TimeInstance                 | java.text.DateFormat.getTimeInstance()DateFormat
          TimeInstanceOfStyle          | java.text.DateFormat.getTimeInstance(int)DateFormat
          DateTimeInstance             | java.text.DateFormat.getDateTimeInstance()DateFormat
          DateTimeInstanceOfStyle      | java.text.DateFormat.getDateTimeInstance(int,int)DateFormat
          CharacterInstance            | java.text.BreakIterator.getCharacterInstance()BreakIterator
          WordInstance                 | java.text.BreakIterator.getWordInstance()BreakIterator
          LineInstance                 | java.text.BreakIterator.getLineInstance()BreakIterator
          SentenceInstance             | java.text.BreakIterator.getSentenceInstance()BreakIterator
          NewDecimalFormat             | java.text.DecimalFormat.<init>()void
          NewDecimalFormatOfPattern    | java.text.DecimalFormat.<init>(String)void
          NewDecimalSymbols            | java.text.DecimalFormatSymbols.<init>()void
          NewSimpleDateFormat          | java.text.SimpleDateFormat.<init>()void
          NewSimpleDateFormatOfPattern | java.text.SimpleDateFormat.<init>(String)void
          NewSimpleDateFormatOfSymbols | java.text.SimpleDateFormat.<init>(String,DateFormatSymbols)void
          NewDateSymbols               | java.text.DateFormatSymbols.<init>()void
          NewMessageFormat             | java.text.MessageFormat.<init>(String)void
          FormatsMessage               | java.text.MessageFormat.format(String,Object[])String
          LocaleName                   | java.util.Locale.getDisplayName()String
          LanguageName                 | java.util.Locale.getDisplayLanguage()String
          CurrencySymbol               | java.util.Currency.getSymbol()String
          CurrencyName                 | java.util.Currency.getDisplayName()String
          TimeZoneName                 | java.util.TimeZone.getDisplayName()String
          TimeZoneNameOfStyle          | java.util.TimeZone.getDisplayName(boolean,int)String
          DateToLocaleString           | java.util.Date.toLocaleString()String
          CalendarOfDate               | java.util.GregorianCalendar.<init>(int,int,int)void
          CharsetName                  | java.nio.charset.Charset.displayName()String
          ScansText                    | java.util.Scanner.<init>(String)void
          BuildsCalendar               | java.util.Calendar$Builder.build()Calendar
          GetsBundle                   | java.util.ResourceBundle.getBundle(String)ResourceBundle
          GetsBundleOfLocale           | java.util.ResourceBundle.getBundle(String,Locale)ResourceBundle
          """)
  void reportsDefaultLocaleInOrgCoreOnly(String sample, String offence) {
    ClassReferences type = sample("DefaultLocaleSamples$" + sample);

    assertEquals(
        List.of(
            "[A5] org-core: orgami.checks.samples.DefaultLocaleSamples$"
                + sample
                + ": "
                + offence
                + " (org-core is pure, ARCHITECTURE.md §1)"),
        violations(ProductionModule.ORG_CORE, type).stream().map(Violation::toString).toList());
    assertEquals(Set.of(), rulesBroken(ProductionModule.STORE, type));
  }

  // A6

  @Test
  void reportsOperatingSystemTest() {
    assertReportedInEveryModule("A6", "OperatingSystemSample", "\"os.name\"");
  }

  @ParameterizedTest
  @CsvSource({
    "APP, orgami.app.platform.Host, false",
    "APP, orgami.app.platform.mac.Host, false",
    "APP, orgami.app.platforms.Host, true",
    "APP, orgami.app.Host, true",
    "ENGINE, orgami.app.platform.Host, true",
  })
  void operatingSystemTestIsAllowedInPlatformPackage(
      ProductionModule module, String className, boolean reported) {
    ClassReferences type =
        new ClassReferences(className, sample("OperatingSystemSample").references());

    assertEquals(reported ? Set.of("A6") : Set.of(), rulesBroken(module, type));
  }

  // A7, and the part of A3 on the same library, on synthetic classes.

  @ParameterizedTest
  @CsvSource({
    "ENGINE, orgami.engine.toml.tomlj.Syntax, false",
    "ENGINE, orgami.engine.toml.Syntax, true",
    "ENGINE, orgami.engine.preferences.Reader, true",
    "APP, orgami.engine.toml.tomlj.Syntax, true",
  })
  void tomljIsAllowedInItsPackageOnly(ProductionModule module, String name, boolean reported) {
    Set<Reference> references = classCalling("org.tomlj.Toml", "parse").references();
    ClassReferences type = new ClassReferences(name, references);

    assertEquals(reported ? Set.of("A7") : Set.of(), rulesBroken(module, type));
  }

  // A8

  @ParameterizedTest
  @CsvSource({
    "APP, orgami.app.platform.Host, false",
    "APP, orgami.app.shell.Host, true",
    "STORE, orgami.store.Host, true",
  })
  void nativeCodeIsAllowedInPlatformPackageOnly(
      ProductionModule module, String name, boolean reported) {
    Set<Reference> references =
        classCalling("java.lang.foreign.Linker", "nativeLinker").references();
    ClassReferences type = new ClassReferences(name, references);

    assertEquals(reported ? Set.of("A8") : Set.of(), rulesBroken(module, type));
  }

  // A9

  @ParameterizedTest
  @CsvSource({
    "APP, orgami.app.platform.Host, java.awt.SystemTray, false",
    "APP, orgami.app.shell.Host, java.awt.SystemTray, true",
    "APP, orgami.app.shell.Host, java.awt.image.BufferedImage, true",
    "APP, orgami.app.shell.Host, javax.swing.JFrame, true",
    "ENGINE, orgami.engine.Host, java.awt.Color, true",
  })
  void theOtherToolkitIsAllowedInPlatformPackageOnly(
      ProductionModule module, String name, String owner, boolean reported) {
    ClassReferences type = new ClassReferences(name, classCalling(owner, "toString").references());

    assertEquals(reported ? Set.of("A9") : Set.of(), rulesBroken(module, type));
  }

  // A10

  @ParameterizedTest
  @CsvSource({
    "ENGINE, orgami.engine.calendars.Host, java.net.http.HttpClient, newHttpClient, false",
    "ENGINE, orgami.engine.sync.Host, java.net.http.HttpClient, newHttpClient, true",
    "APP, orgami.engine.calendars.Host, java.net.http.HttpClient, newHttpClient, true",
    "APP, orgami.app.platform.Host, java.net.http.HttpRequest$Builder, GET, true",
    "STORE, orgami.store.Host, java.net.Socket, close, true",
    "STORE, orgami.store.Host, java.net.ServerSocket, close, true",
    "CLI, orgami.cli.Host, java.net.URLConnection, connect, true",
    "CLI, orgami.cli.Host, java.net.HttpURLConnection, disconnect, true",
    "CLI, orgami.cli.Host, java.net.JarURLConnection, getJarFile, true",
    "CLI, orgami.cli.Host, javax.net.ssl.HttpsURLConnection, connect, true",
    "APP, orgami.app.shell.Host, java.net.URL, openConnection, true",
    "APP, orgami.app.shell.Host, java.net.URL, openStream, true",
    "APP, orgami.app.shell.Host, java.net.URL, getContent, true",
    "APP, orgami.app.shell.Host, java.net.URL, toExternalForm, false",
    "APP, orgami.app.shell.Host, java.net.URI, create, false",
    "ENGINE, orgami.engine.Host, java.net.InetAddress, getLoopbackAddress, false",
    "ENGINE, orgami.engine.Host, java.net.UnixDomainSocketAddress, of, false",
    "ENGINE, orgami.engine.Host, java.nio.channels.SocketChannel, open, false",
  })
  void theNetworkIsAllowedInCalendarsPackageOnly(
      ProductionModule module, String name, String owner, String method, boolean reported) {
    ClassReferences type = new ClassReferences(name, classCalling(owner, method).references());

    assertEquals(reported ? Set.of("A10") : Set.of(), rulesBroken(module, type));
  }

  // A11

  @ParameterizedTest
  @CsvSource({
    "ENGINE, orgami.engine.settings.file.SettingsFolder, palette, false",
    "ENGINE, orgami.engine.settings.file.SettingsFolder$Inner, stylesheet, false",
    "STORE, orgami.store.ApplicationFile, palette, false",
    "STORE, orgami.store.ExportFile, palette, true",
    "ENGINE, orgami.engine.settings.SettingsReader, stylesheet, true",
    "APP, orgami.app.session.PaletteFolder, palette, true",
    "APP, orgami.engine.settings.file.SettingsFolder, palette, true",
    "CLI, orgami.cli.settings.SettingsCommand, stylesheet, true",
    "APP, orgami.app.session.PaletteFolder, write, false",
  })
  void styleSheetsAreWrittenByTheSettingsFileOnly(
      ProductionModule module, String name, String method, boolean reported) {
    Set<Reference> references = classCalling("orgami.store.ApplicationFile", method).references();
    ClassReferences type = new ClassReferences(name, references);

    assertEquals(reported ? Set.of("A11") : Set.of(), rulesBroken(module, type));
  }

  @ParameterizedTest
  @CsvSource({
    "ImportPlan, true",
    "ImportPlan$Planned, true",
    "Rebasing, true",
    "SettingsChange, true",
    "SettingsFile$Head, true",
    "SettingsNames, true",
    "SettingsReader, true",
    "SettingsWriter, true",
    "SettingsFolder, false",
    "ImportPlanner, false",
  })
  void theSettingsFileIsPlannedWithoutFiles(String name, boolean reported) {
    ClassReferences type =
        new ClassReferences(
            "orgami.engine.settings.file." + name, sample("ReadingSample").references());

    assertEquals(reported ? Set.of("A11") : Set.of(), rulesBroken(ProductionModule.ENGINE, type));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "java.io.File",
        "java.io.InputStream",
        "java.net.URI",
        "java.nio.file.Files",
        "java.nio.file.Path",
        "java.nio.channels.FileChannel",
      })
  void theSettingsFileIsPlannedWithoutAnyOf(String owner) {
    ClassReferences type =
        new ClassReferences(
            "orgami.engine.settings.file.ImportPlan", classCalling(owner, "toString").references());

    assertEquals(Set.of("A11"), rulesBroken(ProductionModule.ENGINE, type));
  }

  @ParameterizedTest
  @CsvSource({
    "org.tomlj.TomlParseResult, as",
    "org.tomlj.MutableTomlTable, from",
    "org.tomlj.MutableTomlArray, update",
    "org.tomlj.Toml, parseAs",
    "org.tomlj.Toml, toToml",
    "org.tomlj.TomlBindOptions, defaults",
    "org.tomlj.GenericType, type",
  })
  void reportsReflectiveBindingOfTomljInItsPackage(String owner, String method) {
    ClassReferences type =
        new ClassReferences(
            "orgami.engine.toml.tomlj.Syntax", classCalling(owner, method).references());

    assertEquals(Set.of("A3"), rulesBroken(ProductionModule.ENGINE, type));
  }

  // What must pass.

  @ParameterizedTest
  @EnumSource
  void acceptsCompilerGeneratedMachinery(ProductionModule module) throws Exception {
    List<ClassReferences> classes = samplesStartingWith("InnocentSample");

    // The sample itself, its nested types and the synthetic class of the switch on an enum.
    assertTrue(classes.size() >= 6, () -> classes.size() + " classes");
    for (ClassReferences type : classes) {
      assertEquals(List.of(), violations(module, type));
    }
  }

  @ParameterizedTest
  @EnumSource
  void acceptsNeighboursOfForbiddenMembers(ProductionModule module) {
    assertEquals(List.of(), violations(module, sample("ExplicitLocaleSample")));
    assertEquals(List.of(), violations(module, sample("MethodHandleSample")));
  }

  /** Guards the samples of the test above. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          ExplicitLocaleSample | java.lang.String.toLowerCase(Locale)String
          ExplicitLocaleSample | java.lang.String.toUpperCase(Locale)String
          ExplicitLocaleSample | java.lang.String.format(Locale,String,Object[])String
          ExplicitLocaleSample | java.lang.String.equalsIgnoreCase(String)boolean
          ExplicitLocaleSample | java.lang.Character.toLowerCase(char)char
          ExplicitLocaleSample | java.time.format.DateTimeFormatter.ofPattern(String,Locale)DateTimeFormatter
          MethodHandleSample   | java.lang.invoke.MethodHandle.bindTo(Object)MethodHandle
          MethodHandleSample   | java.lang.invoke.MethodHandles$Lookup.accessClass(Class)Class
          MethodHandleSample   | java.lang.constant.ClassDesc.of(String)ClassDesc
          MethodHandleSample   | java.lang.invoke.MethodType.toMethodDescriptorString()String
          InnocentSample       | java.lang.invoke.ConstantBootstraps.invoke(MethodHandles$Lookup,String,Class,MethodHandle,Object[])Object
          InnocentSample       | java.lang.Enum$EnumDesc.of(ClassDesc,String)Enum$EnumDesc
          InnocentSample       | java.lang.constant.ClassDesc.of(String)ClassDesc
          """)
  void neighbourSampleHoldsTheMember(String sample, String member) {
    assertTrue(
        sample(sample).references().stream().map(Reference::toString).anyMatch(member::equals));
  }

  /** Guards the sample itself: it must hold what it claims to exercise. */
  @Test
  void innocentSampleHoldsTheMachinery() throws Exception {
    Set<String> types =
        samplesStartingWith("InnocentSample").stream()
            .flatMap(type -> type.references().stream())
            .filter(Reference.Type.class::isInstance)
            .map(Reference::toString)
            .collect(Collectors.toSet());

    assertTrue(
        types.containsAll(
            Set.of(
                "java.io.Serializable",
                "java.lang.AssertionError",
                "java.lang.MatchException",
                "java.lang.invoke.ConstantBootstraps",
                "java.lang.invoke.LambdaMetafactory",
                "java.lang.invoke.MethodHandles$Lookup",
                "java.lang.invoke.StringConcatFactory",
                "java.lang.runtime.ObjectMethods",
                "java.lang.runtime.SwitchBootstraps")),
        () -> "found only " + types);
  }

  @ParameterizedTest
  @EnumSource(mode = Mode.EXCLUDE, names = "ORG_CORE")
  void acceptsReadingOutsideOrgCore(ProductionModule module) {
    assertEquals(List.of(), violations(module, sample("ReadingSample")));
  }

  // The tables.

  @Test
  void messageNamesRuleModuleClassAndReference() {
    List<Violation> violations =
        ArchitectureRules.A6_OPERATING_SYSTEM.check(
            ProductionModule.ENGINE, sample("OperatingSystemSample"));

    assertEquals(
        List.of(
            "[A6] engine: orgami.checks.samples.OperatingSystemSample: \"os.name\""
                + " (operating-system tests only in orgami.app.platform, DEC-003)"),
        violations.stream().map(Violation::toString).toList());
  }

  /** Every pattern on the JDK matches something in it, so that a misspelt line cannot sit idle. */
  @Test
  void everyPatternNamesSomethingThatExists() throws Exception {
    Set<Reference> known = new HashSet<>();
    for (String packages :
        List.of(
            "java.base/java",
            "java.base/javax",
            "java.desktop/java/awt",
            "java.desktop/javax",
            "java.net.http/java")) {
      known.addAll(publicApi(packages));
    }

    List<String> idle =
        ArchitectureRules.CLASS_RULES.stream()
            .flatMap(rule -> Stream.concat(rule.forbidden().stream(), rule.allowed().stream()))
            .filter(text ->
                text.startsWith("java.") || text.startsWith("javax.") || text.startsWith("*"))
            .filter(text -> known.stream().noneMatch(ReferencePattern.of(text)::matches))
            .toList();

    assertEquals(List.of(), idle);
  }

  private static Set<Reference> publicApi(String packages) throws IOException {
    try (Stream<Path> tree = Files.walk(Path.of(URI.create("jrt:/" + packages)))) {
      return tree.filter(file -> file.toString().endsWith(".class"))
          .map(file -> ClassFile.of().parse(read(file)))
          .flatMap(type -> {
            String name = type.thisClass().asInternalName().replace('/', '.');
            Stream<Reference> members =
                Stream.concat(
                    type.fields().stream()
                        .filter(field -> isAccessible(field.flags().flagsMask()))
                        .map(field ->
                            new Reference.Member(
                                name,
                                field.fieldName().stringValue(),
                                field.fieldType().stringValue())),
                    type.methods().stream()
                        .filter(method -> isAccessible(method.flags().flagsMask()))
                        .map(method ->
                            new Reference.Member(
                                name,
                                method.methodName().stringValue(),
                                method.methodType().stringValue())));
            return Stream.concat(Stream.of(new Reference.Type(name)), members);
          })
          .collect(Collectors.toSet());
    }
  }

  private static boolean isAccessible(int flags) {
    return (flags & (ClassFile.ACC_PUBLIC | ClassFile.ACC_PROTECTED)) != 0;
  }

  private static ClassRule fileWritingAllowedFor(String qualifiedName) {
    return ArchitectureRules.fileWriting(Set.of(qualifiedName));
  }

  private static void assertReportedInEveryModule(String rule, String sample, String offence) {
    ClassReferences type = sample(sample);
    for (ProductionModule module : ProductionModule.values()) {
      List<String> offences = offences(rule, module, type);
      assertTrue(offences.contains(offence), () -> module + " reported only " + offences);
      assertTrue(
          violations(module, type).stream()
              .allMatch(violation -> violation.className().equals(SAMPLES + sample)));
      if (module != ProductionModule.ORG_CORE) {
        assertEquals(Set.of(rule), rulesBroken(module, type));
      }
    }
  }

  private static List<String> moduleOffences(ProductionModule module, ModuleDescriptor descriptor) {
    return ArchitectureRules.A1_MODULES.check(module, descriptor).stream()
        .map(Violation::offence)
        .toList();
  }

  private static List<Violation> violations(ProductionModule module, ClassReferences type) {
    return ArchitectureRules.CLASS_RULES.stream()
        .flatMap(rule -> rule.check(module, type).stream())
        .toList();
  }

  private static List<String> offences(String rule, ProductionModule module, ClassReferences type) {
    return violations(module, type).stream()
        .filter(violation -> violation.rule().equals(rule))
        .map(Violation::offence)
        .toList();
  }

  private static Set<String> rulesBroken(ProductionModule module, ClassReferences type) {
    return violations(module, type).stream().map(Violation::rule).collect(Collectors.toSet());
  }

  /** A class with one method that calls a static method of the given type. */
  private static ClassReferences classCalling(String owner, String method) {
    MethodTypeDesc noArgument = MethodTypeDesc.of(ConstantDescs.CD_void);
    return ClassReferences.parse(
        ClassFile.of()
            .build(
                ClassDesc.of("orgami.sample.Synthetic"),
                type ->
                    type.withMethodBody(
                        "run",
                        noArgument,
                        ClassFile.ACC_STATIC,
                        code ->
                            code.invokestatic(ClassDesc.of(owner), method, noArgument).return_())));
  }

  /** Reads a sample from its class file, without loading it. */
  private static ClassReferences sample(String name) {
    String resource = "samples/" + name + ".class";
    try (InputStream stream = ArchitectureRulesTest.class.getResourceAsStream(resource)) {
      assertNotNull(stream, resource);
      return ClassReferences.parse(stream.readAllBytes());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<ClassReferences> samplesStartingWith(String prefix)
      throws IOException, URISyntaxException {
    Path directory = Path.of(ArchitectureRulesTest.class.getResource("samples").toURI());
    try (Stream<Path> files = Files.list(directory)) {
      return files
          .filter(file -> file.getFileName().toString().startsWith(prefix))
          .map(file -> ClassReferences.parse(read(file)))
          .toList();
    }
  }

  private static byte[] read(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
