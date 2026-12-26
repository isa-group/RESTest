package io.restest.arch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PublishedBytecodeTest {

    private static final int JAVA_21 = 65;

    private static final String MODULE_DESCRIPTOR = "module-info.class";

    @Test
    @DisplayName("every published class file is Java 21 bytecode (ADR-0003)")
    void every_published_class_file_is_java_21_bytecode() {
        List<Path> classFiles = publishedClassFiles();

        assertThat(classFiles)
                .describedAs("Nothing was examined, so a pass here would read as evidence that the "
                        + "published bytecode is Java 21 when nothing was measured. The domain "
                        + "model is compiled, so an empty scan means the reactor was not "
                        + "built rather than that there is nothing to scan")
                .isNotEmpty();

        Map<String, Integer> wrongVersion = new LinkedHashMap<>();
        for (Path classFile : classFiles) {
            int major = majorVersionOf(classFile);
            if (major != JAVA_21) {
                wrongVersion.put(RepositoryRoot.locate().relativize(classFile).toString(), major);
            }
        }

        assertThat(wrongVersion)
                .describedAs("A consumer on Java 21 cannot load a class compiled for a later "
                        + "release, whatever the class does. Class files examined: %d",
                        classFiles.size())
                .isEmpty();
    }

    @Test
    @DisplayName("the header reader returns the major version a class file declares")
    void reads_the_major_version_from_a_class_file_header() throws IOException {
        assertThat(majorVersionOf(classFileHeader(JAVA_21))).isEqualTo(JAVA_21);
        assertThat(majorVersionOf(classFileHeader(69))).isEqualTo(69);

        Path notAClassFile = Files.createTempFile("not-a-class", ".bin");
        Files.write(notAClassFile, new byte[] {0, 1, 2, 3, 4, 5, 6, 7});
        assertThatThrownBy(() -> majorVersionOf(notAClassFile))
                .describedAs("a file that is not a class file must be reported, not read as "
                        + "whatever its fourth and fifth bytes happen to be")
                .isInstanceOf(AssertionError.class);
    }

    private static Path classFileHeader(int major) throws IOException {
        Path file = Files.createTempFile("header-" + major, ".class");
        ByteBuffer header = ByteBuffer.allocate(8)
                .putInt(0xCAFEBABE)
                .putShort((short) 0)
                .putShort((short) major);
        Files.write(file, header.array());
        return file;
    }

    @Test
    @DisplayName("every published jar says which RESTest it is")
    void every_published_jar_names_its_own_version() {
        List<Path> jars = publishedJars();

        assertThat(jars)
                .describedAs("Nothing was examined, so a pass here would read as evidence that the "
                        + "published jars carry a version when nothing was measured. An empty scan "
                        + "means the reactor was packaged nowhere rather than that there is nothing "
                        + "to scan")
                .isNotEmpty();

        Map<String, String> unnamed = new LinkedHashMap<>();
        for (Path jar : jars) {
            String version = implementationVersionOf(jar);
            if (version == null || version.isBlank()) {
                unnamed.put(RepositoryRoot.locate().relativize(jar).toString(), "absent");
            }
        }

        assertThat(unnamed)
                .describedAs("A run's report says which RESTest produced it by reading this, and "
                        + "with nothing to read it says 'unknown'. A result nobody can attribute to "
                        + "a version is no use for comparing one campaign with another. Jars "
                        + "examined: %d", jars.size())
                .isEmpty();
    }

    private static List<Path> publishedJars() {
        Path root = RepositoryRoot.locate();
        List<Path> jars = new ArrayList<>();
        for (String module : RepositoryRoot.declaredModules()) {
            Path target = root.resolve(module).resolve("target");
            if (!Files.isDirectory(target)) {
                continue;
            }
            try (Stream<Path> files = Files.list(target)) {
                files.filter(Files::isRegularFile)
                        .filter(file -> file.getFileName().toString().startsWith(module + "-"))
                        .filter(file -> file.getFileName().toString().endsWith(".jar"))
                        .forEach(jars::add);
            } catch (IOException e) {
                throw new UncheckedIOException("Could not list " + target, e);
            }
        }
        return jars;
    }

    private static String implementationVersionOf(Path jar) {
        try (JarFile opened = new JarFile(jar.toFile())) {
            Manifest manifest = opened.getManifest();
            return manifest == null
                    ? null
                    : manifest.getMainAttributes().getValue("Implementation-Version");
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + jar, e);
        }
    }

    private static List<Path> publishedClassFiles() {
        Path root = RepositoryRoot.locate();
        List<Path> classes = new ArrayList<>();
        for (String module : RepositoryRoot.declaredModules()) {
            Path output = root.resolve(module).resolve("target/classes");
            if (!Files.isDirectory(output)) {
                // A module with no main sources, or a reactor that has not been built yet.
                continue;
            }
            try (Stream<Path> tree = Files.walk(output)) {
                tree.filter(Files::isRegularFile)
                        .filter(path -> path.toString().endsWith(".class"))
                        .filter(path -> !path.getFileName().toString().equals(MODULE_DESCRIPTOR))
                        .forEach(classes::add);
            } catch (IOException e) {
                throw new UncheckedIOException("Could not walk " + output, e);
            }
        }
        return classes;
    }

    private static int majorVersionOf(Path classFile) {
        try (InputStream in = Files.newInputStream(classFile);
                DataInputStream data = new DataInputStream(in)) {
            int magic = data.readInt();
            assertThat(magic)
                    .describedAs("%s does not start with the class file magic number", classFile)
                    .isEqualTo(0xCAFEBABE);
            data.readUnsignedShort();
            return data.readUnsignedShort();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the header of " + classFile, e);
        }
    }
}
