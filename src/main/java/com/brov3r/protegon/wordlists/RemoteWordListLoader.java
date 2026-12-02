package com.brov3r.protegon.wordlists;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Downloads word lists from explicit URLs and from the GitHub contents API.
 *
 * <p>Every request is independent. A failed request is logged and skipped, while
 * word lists that were downloaded successfully are still returned.</p>
 */
public final class RemoteWordListLoader {
    private static final Logger LOGGER = LoggerFactory.getLogger(RemoteWordListLoader.class);
    private static final String TEXT_EXTENSION = ".txt";

    private final ChatWordFilterSettings settings;
    private final HttpClient httpClient;

    /**
     * Creates a loader whose HTTP client uses the configured request timeout.
     *
     * @param settings filter settings
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    public RemoteWordListLoader(ChatWordFilterSettings settings) {
        this.settings = settings;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(settings.getRequestTimeoutMillis()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * Fetches the explicit word lists and the GitHub word list directory.
     *
     * @return immutable entries from sources that were loaded successfully
     */
    public Set<String> load() {
        Set<String> entries = new LinkedHashSet<>();

        for (String url : settings.getExplicitWordListUrls()) {
            fetchWordList(url).ifPresent(entries::addAll);
        }

        if (!settings.getGitHubRepository().isBlank()) {
            fetchGitHubWordLists().forEach(entries::addAll);
        }

        return Collections.unmodifiableSet(entries);
    }

    private List<Set<String>> fetchGitHubWordLists() {
        String apiUrl = buildGitHubContentsUrl();
        Optional<String> response = fetch(apiUrl, true);
        if (response.isEmpty()) {
            LOGGER.warn("GitHub word list discovery failed; keeping local word lists");
            return List.of();
        }

        List<GitHubContentsParser.RemoteFile> files;
        try {
            files = GitHubContentsParser.parse(response.get());
        } catch (IOException exception) {
            LOGGER.warn("Failed to parse GitHub word list directory: {}", exception.getMessage());
            return List.of();
        }

        if (files.isEmpty()) {
            LOGGER.info("GitHub word list directory '{}' has no regular {} files",
                    settings.getWordListsPath(), TEXT_EXTENSION);
            return List.of();
        }

        List<Set<String>> downloaded = new ArrayList<>();
        int successes = 0;
        for (GitHubContentsParser.RemoteFile file : files) {
            Optional<Set<String>> parsed = fetchWordList(file.downloadUrl());
            if (parsed.isPresent()) {
                downloaded.add(parsed.get());
                successes++;
            } else {
                LOGGER.warn("Failed to download GitHub word list '{}'; continuing with other lists", file.name());
            }
        }
        LOGGER.debug("Discovered {} word list file(s) in GitHub, downloaded {}", files.size(), successes);
        return downloaded;
    }

    private Optional<Set<String>> fetchWordList(String url) {
        return fetch(url, false).map(body -> {
            try {
                Set<String> entries = WordListParser.parse(new StringReader(body));
                LOGGER.debug("Loaded {} entries from word list {}", entries.size(), sanitizeUrl(url));
                return entries;
            } catch (IOException exception) {
                LOGGER.warn("Failed to parse word list {}: {}", sanitizeUrl(url), exception.getMessage());
                return Collections.<String>emptySet();
            }
        }).filter(entries -> !entries.isEmpty());
    }

    private Optional<String> fetch(String url, boolean gitHubApi) {
        try {
            URI uri = URI.create(url);
            HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(settings.getRequestTimeoutMillis()))
                    .header("User-Agent", "Protegon")
                    .GET();

            if (gitHubApi) {
                request.header("Accept", "application/vnd.github+json");
                request.header("X-GitHub-Api-Version", "2022-11-28");
            }

            HttpResponse<String> response = httpClient.send(request.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                LOGGER.warn("Word list request {} returned HTTP {}", sanitizeUrl(url), response.statusCode());
                return Optional.empty();
            }
            return Optional.of(response.body());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            LOGGER.warn("Word list request interrupted: {}", sanitizeUrl(url));
            return Optional.empty();
        } catch (IOException | IllegalArgumentException exception) {
            LOGGER.warn("Word list request failed for {}: {}", sanitizeUrl(url), exception.getMessage());
            return Optional.empty();
        }
    }

    // Query strings and user info can contain access tokens; keep only host and path in logs.
    private static String sanitizeUrl(String url) {
        try {
            URI uri = URI.create(url);
            if (uri.getHost() != null) {
                String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
                String path = uri.getRawPath() == null ? "" : uri.getRawPath();
                return uri.getScheme() + "://" + uri.getHost() + port + path;
            }
        } catch (IllegalArgumentException ignored) {
            // Fall back to a plain query and fragment strip below.
        }

        int queryStart = url.indexOf('?');
        int fragmentStart = url.indexOf('#');
        int end = url.length();
        if (queryStart >= 0) end = Math.min(end, queryStart);
        if (fragmentStart >= 0) end = Math.min(end, fragmentStart);
        return url.substring(0, end);
    }

    private String buildGitHubContentsUrl() {
        String base = settings.getGitHubApiBaseUrl();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String branch = URLEncoder.encode(settings.getGitHubBranch(), StandardCharsets.UTF_8);
        return base + "/repos/" + settings.getGitHubRepository()
                + "/contents/" + settings.getWordListsPath() + "?ref=" + branch;
    }
}
