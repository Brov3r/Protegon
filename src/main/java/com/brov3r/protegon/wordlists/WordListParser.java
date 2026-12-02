package com.brov3r.protegon.wordlists;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Parses word list text into normalized entries.
 *
 * <p>Each non-blank line is split on commas, so one line may contain several entries.
 * Lines starting with {@code #} are ignored. Entries may contain spaces, which allows
 * phrase entries.</p>
 */
public final class WordListParser {
    private static final char BYTE_ORDER_MARK = '\uFEFF';

    private WordListParser() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Reads and parses a UTF-8 word list and closes the stream.
     *
     * @param input word list content
     * @return immutable, deduplicated entries in file order
     * @throws IOException if the stream cannot be read
     */
    public static Set<String> parse(InputStream input) throws IOException {
        return parse(new InputStreamReader(input, StandardCharsets.UTF_8));
    }

    /**
     * Reads and parses a word list from a reader and closes the reader.
     *
     * @param reader word list content
     * @return immutable, deduplicated entries in file order
     * @throws IOException if the reader cannot be read
     */
    public static Set<String> parse(Reader reader) throws IOException {
        Set<String> entries = new LinkedHashSet<>();
        try (BufferedReader bufferedReader = new BufferedReader(reader)) {
            String line;
            boolean firstLine = true;
            while ((line = bufferedReader.readLine()) != null) {
                if (firstLine) {
                    if (!line.isEmpty() && line.charAt(0) == BYTE_ORDER_MARK) {
                        line = line.substring(1);
                    }
                    firstLine = false;
                }

                String cleanedLine = line.trim();
                if (cleanedLine.isEmpty() || cleanedLine.startsWith("#")) continue;

                for (String part : cleanedLine.split(",")) {
                    String entry = normalizeEntry(part);
                    if (!entry.isEmpty()) entries.add(entry);
                }
            }
        }
        return Collections.unmodifiableSet(entries);
    }

    /**
     * Normalizes a single entry for dictionary matching.
     *
     * @param value raw entry
     * @return lower-case entry with collapsed whitespace, or an empty string
     */
    public static String normalizeEntry(String value) {
        if (value == null) return "";
        return value.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
    }
}
