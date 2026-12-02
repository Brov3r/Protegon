package com.brov3r.protegon.wordlists;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Loads word lists bundled next to the plugin classes.
 *
 * <p>An optional {@code wordlists/index.list} selects the files; without it, every
 * {@code wordlists/*.txt} file in the class source (an exploded classes directory or
 * the plugin JAR) is loaded.</p>
 */
public final class BundledWordLists {
    private static final Logger LOGGER = LoggerFactory.getLogger(BundledWordLists.class);
    private static final String DIRECTORY = "wordlists";
    private static final String INDEX_FILE = DIRECTORY + "/index.list";
    private static final String TEXT_EXTENSION = ".txt";

    private BundledWordLists() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Loads all bundled {@code wordlists/*.txt} entries from the class source.
     *
     * @return immutable entries; empty when no bundled lists are available
     */
    public static Set<String> load() {
        Set<String> indexed = loadFromClasspathIndex();
        if (indexed != null) return indexed;

        try {
            CodeSource codeSource = BundledWordLists.class.getProtectionDomain().getCodeSource();
            if (codeSource == null) return Collections.emptySet();

            URL location = codeSource.getLocation();
            Path sourcePath = Path.of(location.toURI());
            if (Files.isDirectory(sourcePath)) {
                return load(sourcePath);
            }
            if (sourcePath.toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                return loadFromJar(sourcePath);
            }
        } catch (URISyntaxException | IOException | RuntimeException exception) {
            LOGGER.warn("Failed to load bundled word lists: {}", exception.getMessage());
        }
        return Collections.emptySet();
    }

    private static Set<String> loadFromClasspathIndex() {
        ClassLoader classLoader = BundledWordLists.class.getClassLoader();
        if (classLoader == null) classLoader = ClassLoader.getSystemClassLoader();

        InputStream indexStream = classLoader.getResourceAsStream(INDEX_FILE);
        if (indexStream == null) return null;

        Set<String> entries = new LinkedHashSet<>();
        List<String> names = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(indexStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String name = line.trim();
                if (name.isEmpty() || name.startsWith("#")) continue;
                if (!isWordListName(name)) {
                    LOGGER.warn("Ignoring invalid bundled word list name '{}'", name);
                    continue;
                }
                names.add(name);
            }
        } catch (IOException exception) {
            LOGGER.warn("Failed to read the bundled word list index: {}", exception.getMessage());
            return Collections.emptySet();
        }

        for (String name : names) {
            try (InputStream input = classLoader.getResourceAsStream(DIRECTORY + "/" + name)) {
                if (input == null) {
                    LOGGER.warn("Bundled word list '{}' listed in the index is missing", name);
                    continue;
                }
                entries.addAll(WordListParser.parse(input));
            } catch (IOException exception) {
                LOGGER.warn("Failed to read bundled word list '{}': {}", name, exception.getMessage());
            }
        }
        LOGGER.debug("Loaded {} bundled word list file(s) from the generated index", names.size());
        return Collections.unmodifiableSet(entries);
    }

    /**
     * Loads bundled word lists from an exploded classpath root. Visible for tests.
     *
     * @param classpathRoot directory that contains the {@code wordlists} directory
     * @return immutable entries
     * @throws IOException if the directory cannot be read
     */
    static Set<String> load(Path classpathRoot) throws IOException {
        Path directory = classpathRoot.resolve(DIRECTORY);
        if (!Files.isDirectory(directory)) return Collections.emptySet();

        Path index = directory.resolve("index.list");
        if (Files.isRegularFile(index)) {
            return loadFromIndex(directory, index);
        }
        return loadFromDirectory(directory);
    }

    private static Set<String> loadFromJar(Path jarPath) throws IOException {
        Set<String> entries = new LinkedHashSet<>();
        try (JarFile jarFile = new JarFile(jarPath.toFile())) {
            List<String> names = new ArrayList<>();
            var jarEntries = jarFile.entries();
            while (jarEntries.hasMoreElements()) {
                JarEntry entry = jarEntries.nextElement();
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (!name.startsWith(DIRECTORY + "/")) continue;
                String fileName = name.substring(DIRECTORY.length() + 1);
                if (isWordListName(fileName)) names.add(fileName);
            }
            Collections.sort(names);
            for (String name : names) {
                try (InputStream input = jarFile.getInputStream(jarFile.getJarEntry(DIRECTORY + "/" + name))) {
                    entries.addAll(WordListParser.parse(input));
                } catch (IOException exception) {
                    LOGGER.warn("Failed to read bundled word list '{}': {}", name, exception.getMessage());
                }
            }
            if (!names.isEmpty()) {
                LOGGER.debug("Loaded {} bundled word list file(s) from the plugin JAR", names.size());
            }
        }
        return Collections.unmodifiableSet(entries);
    }

    private static Set<String> loadFromDirectory(Path directory) throws IOException {
        Set<String> entries = new LinkedHashSet<>();
        List<Path> files;
        try (Stream<Path> stream = Files.list(directory)) {
            files = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> isWordListName(path.getFileName().toString()))
                    .sorted()
                    .toList();
        }
        for (Path file : files) {
            try (InputStream input = Files.newInputStream(file)) {
                entries.addAll(WordListParser.parse(input));
            } catch (IOException exception) {
                LOGGER.warn("Failed to read bundled word list '{}': {}", file.getFileName(), exception.getMessage());
            }
        }
        if (!files.isEmpty()) {
            LOGGER.debug("Loaded {} bundled word list file(s) from the classes directory", files.size());
        }
        return Collections.unmodifiableSet(entries);
    }

    private static Set<String> loadFromIndex(Path directory, Path index) throws IOException {
        Set<String> entries = new LinkedHashSet<>();
        List<String> names = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(index, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String name = line.trim();
                if (name.isEmpty() || name.startsWith("#")) continue;
                if (!isWordListName(name)) {
                    LOGGER.warn("Ignoring invalid bundled word list name '{}'", name);
                    continue;
                }
                names.add(name);
            }
        }
        for (String name : names) {
            Path file = directory.resolve(name);
            if (!Files.isRegularFile(file)) {
                LOGGER.warn("Bundled word list '{}' listed in the index is missing", name);
                continue;
            }
            try (InputStream input = Files.newInputStream(file)) {
                entries.addAll(WordListParser.parse(input));
            } catch (IOException exception) {
                LOGGER.warn("Failed to read bundled word list '{}': {}", name, exception.getMessage());
            }
        }
        LOGGER.debug("Loaded {} bundled word list file(s) from the generated index", names.size());
        return Collections.unmodifiableSet(entries);
    }

    private static boolean isWordListName(String name) {
        if (name == null || name.isBlank()) return false;
        if (name.contains("/") || name.contains("\\") || name.contains("..")) return false;
        return name.toLowerCase(Locale.ROOT).endsWith(TEXT_EXTENSION);
    }
}
