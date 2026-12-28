package orgami.checks.samples;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** One offence against A4 per nested class. Never executed: the tests read the class files. */
final class FileWritingSamples {
  private FileWritingSamples() {}

  static final class CallsWriteString {
    static void write(Path file) throws IOException {
      Files.writeString(file, "");
    }
  }

  static final class UsesFileOutputStream {
    static OutputStream open(File file) throws IOException {
      return new FileOutputStream(file);
    }
  }

  static final class FullyQualifiedWithoutImport {
    static void move(Path from, Path to) throws IOException {
      java.nio.file.Files.move(from, to);
    }
  }

  static final class PrintWriterOnFileName {
    static PrintWriter open(String name) throws IOException {
      return new PrintWriter(name);
    }
  }

  static final class DeletesFile {
    static boolean delete(File file) {
      return file.delete();
    }
  }

  static final class ExtendsFile extends File {
    private static final long serialVersionUID = 1L;

    ExtendsFile(String name) {
      super(name);
    }

    static boolean delete(ExtendsFile file) {
      return file.delete();
    }
  }

  static final class OpensChannel {
    static FileChannel open(Path file) throws IOException {
      return FileChannel.open(file, StandardOpenOption.READ);
    }
  }

  static final class RedirectsProcessOutput {
    static ProcessBuilder redirect(ProcessBuilder builder, File file) {
      return builder.redirectOutput(file);
    }
  }

  static final class HiddenInLambda {
    interface Action {
      void run(Path file) throws IOException;
    }

    static final Action DELETE = file -> Files.delete(file);
  }

  static final class DeleteAsMethodReference {
    static final HiddenInLambda.Action DELETE = Files::delete;
  }

  static final class HiddenInNestedClass {
    static final class Inner {
      static void create(Path file) throws IOException {
        Files.createFile(file);
      }
    }
  }
}
