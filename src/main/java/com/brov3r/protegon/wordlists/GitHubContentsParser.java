package com.brov3r.protegon.wordlists;

import org.spongepowered.include.com.google.gson.stream.JsonReader;
import org.spongepowered.include.com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads the array returned by the GitHub contents API.
 *
 * <p>Uses the JSON reader supplied by the Avrix runtime. Only regular
 * {@code *.txt} files with a download URL are returned.</p>
 */
final class GitHubContentsParser {
    private GitHubContentsParser() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Parses a GitHub contents API response.
     *
     * @param json response body
     * @return discovered regular text files
     * @throws IOException if the payload is not a GitHub contents array
     */
    static List<RemoteFile> parse(String json) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(json == null ? "" : json))) {
            List<RemoteFile> files = new ArrayList<>();
            reader.beginArray();
            while (reader.hasNext()) {
                RemoteFile file = readFile(reader);
                if (file != null) files.add(file);
            }
            reader.endArray();
            return files;
        } catch (IllegalStateException | IllegalArgumentException exception) {
            throw new IOException("GitHub Contents API returned an unexpected payload", exception);
        }
    }

    private static RemoteFile readFile(JsonReader reader) throws IOException {
        String name = null;
        String type = null;
        String downloadUrl = null;

        reader.beginObject();
        while (reader.hasNext()) {
            String key = reader.nextName();
            if ("name".equals(key)) {
                name = readString(reader);
            } else if ("type".equals(key)) {
                type = readString(reader);
            } else if ("download_url".equals(key)) {
                downloadUrl = readString(reader);
            } else {
                reader.skipValue();
            }
        }
        reader.endObject();

        if (!"file".equals(type)
                || name == null
                || !name.toLowerCase(Locale.ROOT).endsWith(".txt")
                || downloadUrl == null
                || downloadUrl.isBlank()) {
            return null;
        }
        return new RemoteFile(name, downloadUrl);
    }

    private static String readString(JsonReader reader) throws IOException {
        JsonToken token = reader.peek();
        if (token == JsonToken.STRING) return reader.nextString();
        if (token == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        reader.skipValue();
        return null;
    }

    /**
     * A regular file discovered in the GitHub contents response.
     *
     * @param name        file name
     * @param downloadUrl raw download URL
     */
    record RemoteFile(String name, String downloadUrl) {
    }
}
