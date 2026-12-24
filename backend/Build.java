import javax.tools.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

/**
 * Cross-platform build for the NEETIITPro backend. Needs only a JDK 21+ (no Maven, no internet).
 *   java backend/Build.java          compile + copy resources/libs into backend/build
 *   java backend/Build.java test     also compile and run the JUnit tests (needs PostgreSQL database "neetiitpro_test")
 * Third-party jars live in backend/libs (see THIRD_PARTY_LICENSES.md); the jar prefixed "test-" is used only for tests.
 */
public class Build {
  public static void main(String[] args) throws Exception {
    Path root = Paths.get(System.getProperty("user.dir"));
    Path backend = Files.exists(root.resolve("backend/libs")) ? root.resolve("backend") : root;
    if (!Files.exists(backend.resolve("libs"))) throw new IllegalStateException("Run from the repository root or backend/ directory");
    Path build = backend.resolve("build");
    if (Files.exists(build)) try (var s = Files.walk(build)) { s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete()); }
    Path classes = build.resolve("classes"), tclasses = build.resolve("test-classes"), lib = build.resolve("lib");
    Files.createDirectories(classes); Files.createDirectories(tclasses); Files.createDirectories(lib);

    List<Path> runtime, testOnly;
    try (var s = Files.list(backend.resolve("libs"))) {
      List<Path> all = s.filter(p -> p.toString().endsWith(".jar")).sorted().collect(Collectors.toList());
      runtime = all.stream().filter(p -> !p.getFileName().toString().startsWith("test-")).collect(Collectors.toList());
      testOnly = all.stream().filter(p -> p.getFileName().toString().startsWith("test-")).collect(Collectors.toList());
    }
    for (Path j : runtime) Files.copy(j, lib.resolve(j.getFileName()), StandardCopyOption.REPLACE_EXISTING);
    String sep = File.pathSeparator;
    String runtimeCp = runtime.stream().map(Path::toString).collect(Collectors.joining(sep));

    compile(backend.resolve("src/main/java"), classes, runtimeCp);
    copyTree(backend.resolve("src/main/resources"), classes);
    System.out.println("Backend build OK -> " + build);

    if (args.length > 0 && args[0].equals("test")) {
      String testCp = classes + sep + runtimeCp + sep + testOnly.stream().map(Path::toString).collect(Collectors.joining(sep));
      compile(backend.resolve("src/test/java"), tclasses, testCp);
      List<String> cmd = new ArrayList<>(List.of(Paths.get(System.getProperty("java.home"), "bin", "java").toString(), "-Duser.timezone=UTC", "-cp", tclasses + sep + testCp,
          "org.junit.platform.console.ConsoleLauncher", "--scan-classpath", tclasses.toString(), "--include-classname", "^.*(Test|IT)$",
          "--disable-banner", "--details=tree", "--reports-dir=" + build.resolve("test-reports")));
      Process p = new ProcessBuilder(cmd).directory(backend.toFile()).inheritIO().start();
      int code = p.waitFor();
      System.exit(code);
    }
  }

  static void compile(Path src, Path out, String cp) throws IOException {
    JavaCompiler jc = ToolProvider.getSystemJavaCompiler();
    if (jc == null) throw new IllegalStateException("No Java compiler found. Install a full JDK 21 (not just a JRE).");
    List<File> files;
    try (var s = Files.walk(src)) { files = s.filter(p -> p.toString().endsWith(".java")).map(Path::toFile).collect(Collectors.toList()); }
    try (StandardJavaFileManager fm = jc.getStandardFileManager(null, null, null)) {
      boolean ok = jc.getTask(null, fm, null, List.of("--release", "21", "-Xlint:unchecked", "-d", out.toString(), "-cp", cp), null, fm.getJavaFileObjectsFromFiles(files)).call();
      if (!ok) throw new IllegalStateException("Compilation failed for " + src);
    }
  }

  static void copyTree(Path from, Path to) throws IOException {
    if (!Files.exists(from)) return;
    try (var s = Files.walk(from)) {
      for (Path p : (Iterable<Path>) s::iterator) {
        Path t = to.resolve(from.relativize(p).toString());
        if (Files.isDirectory(p)) Files.createDirectories(t); else Files.copy(p, t, StandardCopyOption.REPLACE_EXISTING);
      }
    }
  }
}
