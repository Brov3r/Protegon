package com.brov3r.protegon.modules;

import com.brov3r.protegon.wordlists.BundledWordLists;
import com.brov3r.protegon.wordlists.ChatWordFilterSettings;
import com.brov3r.protegon.wordlists.RemoteWordListLoader;
import com.brov3r.protegon.wordlists.WordListParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Chat word filter with local and remotely refreshed word lists.
 *
 * <p>The local dictionary is available immediately after construction. {@link #start()}
 * refreshes it in the background, so startup does not wait for the network. Failed
 * sources are logged and do not discard entries that were loaded successfully.</p>
 */
public final class ChatWordFilter implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatWordFilter.class);

    private final Set<String> whiteListWords;
    private final Set<String> blackListWords;
    private final List<Pattern> patterns;
    private final Set<String> localWords;
    private final RemoteWordListLoader remoteLoader;
    private final ExecutorService executor;

    private volatile WordIndex index;
    private CompletableFuture<Void> refreshFuture;

    /**
     * Creates a filter and loads the local dictionary without network access.
     *
     * @param settings filter settings
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    public ChatWordFilter(ChatWordFilterSettings settings) {
        Objects.requireNonNull(settings, "settings");
        this.whiteListWords = normalizeEntries(settings.getWhiteListWords());
        this.blackListWords = normalizeEntries(settings.getBlackListWords());
        this.patterns = compilePatterns(settings.getPatternListWords());

        Set<String> local = new LinkedHashSet<>(blackListWords);
        local.addAll(BundledWordLists.load());
        this.localWords = Collections.unmodifiableSet(local);
        this.index = WordIndex.from(localWords);

        this.remoteLoader = new RemoteWordListLoader(settings);
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "protegon-wordlists");
            thread.setDaemon(true);
            return thread;
        });

        LOGGER.debug("Chat word filter prepared with {} local entries", localWords.size());
    }

    /**
     * Starts an asynchronous remote refresh.
     *
     * <p>This method returns immediately. Until the refresh completes, the filter
     * continues to use the local dictionary.</p>
     */
    public void start() {
        refreshAsync();
    }

    /**
     * Starts a remote refresh if one is not already running.
     */
    public synchronized void refreshAsync() {
        if (executor.isShutdown()) return;
        if (refreshFuture != null && !refreshFuture.isDone()) return;

        refreshFuture = CompletableFuture
                .supplyAsync(remoteLoader::load, executor)
                .thenAccept(this::applyRemoteEntries)
                .exceptionally(exception -> {
                    LOGGER.warn("Remote word list refresh failed; keeping local word lists: {}",
                            exception.getMessage());
                    return null;
                });
    }

    /**
     * Waits for the current remote refresh to finish.
     *
     * @param timeout maximum time to wait
     * @return {@code true} when the refresh finished or was never started; {@code false}
     *         when the wait timed out or was interrupted
     * @throws NullPointerException if {@code timeout} is {@code null}
     */
    public boolean awaitInitialLoad(Duration timeout) {
        CompletableFuture<Void> current;
        synchronized (this) {
            current = refreshFuture;
        }
        if (current == null) return true;

        try {
            current.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException exception) {
            return false;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException exception) {
            LOGGER.warn("Remote word list refresh finished with an error: {}", exception.getMessage());
            return true;
        }
    }

    /**
     * Checks whether a chat message is allowed.
     *
     * @param message full chat message
     * @return {@code true} when no forbidden word or pattern was found
     */
    public boolean isAllowed(String message) {
        return findForbiddenWord(message).isEmpty();
    }

    /**
     * Checks a single word or message for a forbidden entry.
     *
     * @param text text to check
     * @return {@code true} when the text contains a forbidden entry
     */
    public boolean isForbiddenWord(String text) {
        return findForbiddenWord(text).isPresent();
    }

    /**
     * Finds the first forbidden word or pattern match in a chat message.
     *
     * <p>Multi-word dictionary entries are matched only when the whole normalized
     * message equals the entry. This prevents short list fragments from blocking
     * ordinary sentences.</p>
     *
     * @param message full chat message
     * @return the offending token or whole-message phrase, or an empty optional
     */
    public Optional<String> findForbiddenWord(String message) {
        if (message == null || message.isBlank()) return Optional.empty();

        List<Token> tokens = tokenize(message);
        if (tokens.isEmpty()) return Optional.empty();

        for (Token token : tokens) {
            if (whiteListWords.contains(token.normalized())) continue;
            if (blackListWords.contains(token.normalized())) return Optional.of(token.raw());

            for (Pattern pattern : patterns) {
                if (pattern.matcher(token.lowerCase()).find()) return Optional.of(token.raw());
            }
        }

        WordIndex currentIndex = index;
        for (Token token : tokens) {
            if (!whiteListWords.contains(token.normalized()) && currentIndex.words().contains(token.normalized())) {
                return Optional.of(token.raw());
            }
        }

        if (!currentIndex.phrases().isEmpty()) {
            StringBuilder builder = new StringBuilder();
            for (Token token : tokens) {
                if (!builder.isEmpty()) builder.append(' ');
                builder.append(token.normalized());
            }
            String normalizedMessage = builder.toString();
            for (String phrase : currentIndex.phrases()) {
                if (normalizedMessage.equals(phrase)) {
                    return Optional.of(phrase);
                }
            }
        }

        return Optional.empty();
    }

    /**
     * Stops the background refresh thread.
     */
    @Override
    public void close() {
        executor.shutdownNow();
    }

    private void applyRemoteEntries(Set<String> remoteEntries) {
        Set<String> merged = new LinkedHashSet<>(localWords);
        merged.addAll(remoteEntries);
        index = WordIndex.from(merged);
        LOGGER.info("Chat word filter ready with {} entries ({} remote)", merged.size(), remoteEntries.size());
    }

    private static Set<String> normalizeEntries(List<String> entries) {
        Set<String> normalized = new LinkedHashSet<>();
        for (String entry : entries) {
            String value = normalizeDictionaryEntry(entry);
            if (!value.isEmpty()) normalized.add(value);
        }
        return Collections.unmodifiableSet(normalized);
    }

    private static List<Pattern> compilePatterns(List<String> patterns) {
        List<Pattern> compiled = new ArrayList<>();
        for (String pattern : patterns) {
            try {
                compiled.add(Pattern.compile(pattern));
            } catch (PatternSyntaxException exception) {
                LOGGER.warn("Ignoring invalid chat filter pattern '{}': {}", pattern, exception.getDescription());
            }
        }
        return List.copyOf(compiled);
    }

    private static List<Token> tokenize(String message) {
        String[] rawTokens = message.trim().split("\\s+");
        List<Token> tokens = new ArrayList<>(rawTokens.length);
        for (String raw : rawTokens) {
            String lowerCase = raw.toLowerCase(Locale.ROOT);
            String normalized = normalizeToken(lowerCase);
            if (!normalized.isEmpty()) {
                tokens.add(new Token(raw, lowerCase, normalized));
            }
        }
        return tokens;
    }

    private static String normalizeDictionaryEntry(String entry) {
        return normalizeToken(WordListParser.normalizeEntry(entry));
    }

    private static String normalizeToken(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && !Character.isLetterOrDigit(value.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetterOrDigit(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(start, end);
    }

    private record Token(String raw, String lowerCase, String normalized) {
    }

    private record WordIndex(Set<String> words, List<String> phrases) {
        private static WordIndex from(Set<String> entries) {
            Set<String> words = new LinkedHashSet<>();
            Set<String> phrases = new LinkedHashSet<>();
            for (String entry : entries) {
                String normalized = normalizeDictionaryEntry(entry);
                if (normalized.isEmpty()) continue;
                if (normalized.indexOf(' ') >= 0) {
                    phrases.add(normalized);
                } else {
                    words.add(normalized);
                }
            }
            return new WordIndex(Collections.unmodifiableSet(words), List.copyOf(phrases));
        }
    }
}
