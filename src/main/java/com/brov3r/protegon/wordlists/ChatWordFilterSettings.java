package com.brov3r.protegon.wordlists;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Immutable configuration for the chat word filter and its word list sources.
 *
 * <p>Word list file names are not part of the configuration. The filter discovers
 * every regular {@code *.txt} file in the configured GitHub directory on each refresh.</p>
 */
public final class ChatWordFilterSettings {
    private static final String DEFAULT_GITHUB_API_BASE_URL = "https://api.github.com";
    private static final String DEFAULT_GITHUB_REPOSITORY = "Brov3r/Protegon";
    private static final String DEFAULT_GITHUB_BRANCH = "main";
    private static final String DEFAULT_WORD_LISTS_PATH = "wordlists";
    private static final int DEFAULT_REQUEST_TIMEOUT_MILLIS = 5000;

    private final List<String> whiteListWords;
    private final List<String> blackListWords;
    private final List<String> patternListWords;
    private final List<String> explicitWordListUrls;
    private final String gitHubApiBaseUrl;
    private final String gitHubRepository;
    private final String gitHubBranch;
    private final String wordListsPath;
    private final int requestTimeoutMillis;

    private ChatWordFilterSettings(Builder builder) {
        this.whiteListWords = List.copyOf(clean(builder.whiteListWords));
        this.blackListWords = List.copyOf(clean(builder.blackListWords));
        this.patternListWords = List.copyOf(clean(builder.patternListWords));
        this.explicitWordListUrls = List.copyOf(clean(builder.explicitWordListUrls));
        this.gitHubApiBaseUrl = nonEmptyOrDefault(stripTrailingSlashes(
                valueOrDefault(builder.gitHubApiBaseUrl, DEFAULT_GITHUB_API_BASE_URL)), DEFAULT_GITHUB_API_BASE_URL);
        this.gitHubRepository = valueOrDefault(builder.gitHubRepository, DEFAULT_GITHUB_REPOSITORY);
        this.gitHubBranch = valueOrDefault(builder.gitHubBranch, DEFAULT_GITHUB_BRANCH);
        this.wordListsPath = nonEmptyOrDefault(stripSlashes(
                valueOrDefault(builder.wordListsPath, DEFAULT_WORD_LISTS_PATH)), DEFAULT_WORD_LISTS_PATH);
        this.requestTimeoutMillis = builder.requestTimeoutMillis > 0
                ? builder.requestTimeoutMillis
                : DEFAULT_REQUEST_TIMEOUT_MILLIS;
    }

    /**
     * Creates a new settings builder with production defaults.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns words that are skipped by token and pattern checks.
     *
     * @return immutable whitelist entries
     */
    public List<String> getWhiteListWords() {
        return whiteListWords;
    }

    /**
     * Returns the words configured as the local blacklist.
     *
     * @return immutable blacklist entries
     */
    public List<String> getBlackListWords() {
        return blackListWords;
    }

    /**
     * Returns regular expressions applied to every token of a chat message.
     *
     * @return immutable regular expression list
     */
    public List<String> getPatternListWords() {
        return patternListWords;
    }

    /**
     * Returns explicit word list URLs preserved from the user configuration.
     *
     * @return immutable URL list
     */
    public List<String> getExplicitWordListUrls() {
        return explicitWordListUrls;
    }

    /**
     * Returns the base URL of the GitHub REST API.
     *
     * @return GitHub API base URL without a trailing slash
     */
    public String getGitHubApiBaseUrl() {
        return gitHubApiBaseUrl;
    }

    /**
     * Returns the GitHub repository in {@code owner/name} form.
     *
     * @return GitHub repository
     */
    public String getGitHubRepository() {
        return gitHubRepository;
    }

    /**
     * Returns the Git branch or tag whose word list directory is read.
     *
     * @return GitHub branch or tag
     */
    public String getGitHubBranch() {
        return gitHubBranch;
    }

    /**
     * Returns the repository directory that contains the discovered word lists.
     *
     * @return directory path relative to the repository root
     */
    public String getWordListsPath() {
        return wordListsPath;
    }

    /**
     * Returns the timeout applied to each HTTP request.
     *
     * @return request timeout in milliseconds
     */
    public int getRequestTimeoutMillis() {
        return requestTimeoutMillis;
    }

    private static List<String> clean(Collection<String> values) {
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (value == null) continue;
            String cleaned = value.trim();
            if (!cleaned.isEmpty()) result.add(cleaned);
        }
        return result;
    }

    private static String valueOrDefault(String value, String defaultValue) {
        if (value == null || value.isBlank()) return defaultValue;
        return value.trim();
    }

    private static String nonEmptyOrDefault(String value, String defaultValue) {
        return value == null || value.isEmpty() ? defaultValue : value;
    }

    private static String stripTrailingSlashes(String value) {
        String result = value;
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static String stripSlashes(String value) {
        String result = value;
        while (result.startsWith("/")) {
            result = result.substring(1);
        }
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    /**
     * Builder for {@link ChatWordFilterSettings}.
     */
    public static final class Builder {
        private Collection<String> whiteListWords = List.of();
        private Collection<String> blackListWords = List.of();
        private Collection<String> patternListWords = List.of();
        private Collection<String> explicitWordListUrls = List.of();
        private String gitHubApiBaseUrl = DEFAULT_GITHUB_API_BASE_URL;
        private String gitHubRepository = DEFAULT_GITHUB_REPOSITORY;
        private String gitHubBranch = DEFAULT_GITHUB_BRANCH;
        private String wordListsPath = DEFAULT_WORD_LISTS_PATH;
        private int requestTimeoutMillis = DEFAULT_REQUEST_TIMEOUT_MILLIS;

        private Builder() {
        }

        /**
         * Sets words that are skipped by token and pattern checks.
         *
         * @param words whitelist entries; may be {@code null}
         * @return this builder
         */
        public Builder whiteListWords(Collection<String> words) {
            this.whiteListWords = words == null ? List.of() : words;
            return this;
        }

        /**
         * Sets the configured local blacklist entries.
         *
         * @param words blacklist entries; may be {@code null}
         * @return this builder
         */
        public Builder blackListWords(Collection<String> words) {
            this.blackListWords = words == null ? List.of() : words;
            return this;
        }

        /**
         * Sets regular expressions applied to message tokens.
         *
         * @param patterns regular expression patterns; may be {@code null}
         * @return this builder
         */
        public Builder patternListWords(Collection<String> patterns) {
            this.patternListWords = patterns == null ? List.of() : patterns;
            return this;
        }

        /**
         * Sets explicit word list URLs that are fetched in addition to GitHub discovery.
         *
         * @param urls word list URLs; may be {@code null}
         * @return this builder
         */
        public Builder explicitWordListUrls(Collection<String> urls) {
            this.explicitWordListUrls = urls == null ? List.of() : urls;
            return this;
        }

        /**
         * Sets the GitHub REST API base URL.
         *
         * @param apiBaseUrl API base URL, for example {@code https://api.github.com}
         * @return this builder
         * @throws NullPointerException if {@code apiBaseUrl} is {@code null}
         */
        public Builder gitHubApiBaseUrl(String apiBaseUrl) {
            this.gitHubApiBaseUrl = Objects.requireNonNull(apiBaseUrl, "apiBaseUrl");
            return this;
        }

        /**
         * Sets the GitHub repository in {@code owner/name} form.
         *
         * @param repository repository name
         * @return this builder
         * @throws NullPointerException if {@code repository} is {@code null}
         */
        public Builder gitHubRepository(String repository) {
            this.gitHubRepository = Objects.requireNonNull(repository, "repository");
            return this;
        }

        /**
         * Sets the Git branch or tag used by the GitHub Contents API.
         *
         * @param branch branch or tag name
         * @return this builder
         * @throws NullPointerException if {@code branch} is {@code null}
         */
        public Builder gitHubBranch(String branch) {
            this.gitHubBranch = Objects.requireNonNull(branch, "branch");
            return this;
        }

        /**
         * Sets the repository directory that contains word list files.
         *
         * @param path directory path relative to the repository root
         * @return this builder
         * @throws NullPointerException if {@code path} is {@code null}
         */
        public Builder wordListsPath(String path) {
            this.wordListsPath = Objects.requireNonNull(path, "path");
            return this;
        }

        /**
         * Sets the timeout for every HTTP request.
         *
         * @param timeoutMillis timeout in milliseconds; non-positive values use the default
         * @return this builder
         */
        public Builder requestTimeoutMillis(int timeoutMillis) {
            this.requestTimeoutMillis = timeoutMillis;
            return this;
        }

        /**
         * Builds an immutable settings instance.
         *
         * @return immutable settings
         */
        public ChatWordFilterSettings build() {
            return new ChatWordFilterSettings(this);
        }
    }
}
