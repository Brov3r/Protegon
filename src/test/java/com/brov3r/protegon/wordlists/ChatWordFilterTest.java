package com.brov3r.protegon.wordlists;

import com.brov3r.protegon.modules.ChatWordFilter;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies bundled list discovery, word list parsing, remote discovery, and partial
 * failure handling without contacting external services.
 */
class ChatWordFilterTest {

    @TempDir
    Path tempDirectory;

    @Test
    void englishListDoesNotOvermatch() throws Exception {
        Set<String> entries;
        try (InputStream input = ChatWordFilterTest.class.getClassLoader()
                .getResourceAsStream("wordlists/filter_english_ldnoobw.txt")) {
            assertThat(input)
                    .as("English word list on the test classpath")
                    .isNotNull();
            entries = WordListParser.parse(input);
        }

        ChatWordFilterSettings settings = ChatWordFilterSettings.builder()
                .blackListWords(List.copyOf(entries))
                .whiteListWords(List.of("ass", "bitch", "anal"))
                .build();

        try (ChatWordFilter filter = new ChatWordFilter(settings)) {
            assertThat(filter.isAllowed("hello class")).as("ordinary word 'class'").isTrue();
            assertThat(filter.isAllowed("assassin")).as("ordinary word 'assassin'").isTrue();
            assertThat(filter.isAllowed("document")).as("ordinary word 'document'").isTrue();
            assertThat(filter.isAllowed("bass guitar")).as("ordinary word 'bass'").isTrue();
            assertThat(filter.isAllowed("big black car")).as("ordinary phrase").isTrue();
            assertThat(filter.isAllowed("girl on the bus")).as("ordinary phrase").isTrue();
            assertThat(filter.isAllowed("he is an ass")).as("whitelisted 'ass'").isTrue();
            assertThat(filter.isAllowed("he said bitch")).as("whitelisted 'bitch'").isTrue();
            assertThat(filter.isForbiddenWord("two girls one cup"))
                    .as("explicit list phrase")
                    .isTrue();
        }
    }

    @Test
    void offlineBundledListsAreDiscovered() throws Exception {
        Path directory = Files.createDirectories(tempDirectory.resolve("wordlists"));
        Files.writeString(directory.resolve("known_offline.txt"), "offlineknown\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("second_unknown_offline_71c.txt"),
                "secondofflineword\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("notes.md"), "notaword\n", StandardCharsets.UTF_8);
        Path nested = Files.createDirectories(directory.resolve("nested"));
        Files.writeString(nested.resolve("deep.txt"), "nestedword\n", StandardCharsets.UTF_8);

        Set<String> entries = BundledWordLists.load(tempDirectory);

        assertThat(entries)
                .as("bundled word list entries")
                .contains("offlineknown", "secondofflineword")
                .doesNotContain("notaword", "nestedword");
    }

    @Test
    void wordListParserHandlesBomCrLfAndPhrases() throws Exception {
        Set<String> parsed = WordListParser.parse(new ByteArrayInputStream(
                ("\uFEFFfirst\r\nsecond entry\r\n# comment\r\n").getBytes(StandardCharsets.UTF_8)));

        assertThat(parsed)
                .as("parsed entries")
                .containsExactly("first", "second entry");
    }

    @Test
    void remoteListsWithUnknownNamesAreDiscovered() throws Exception {
        HttpServer server = createServer();
        ExecutorService serverExecutor = createServerExecutor("fake-github");
        server.setExecutor(serverExecutor);

        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/repos/test/Protegon/contents/wordlists", exchange -> {
            String json = "["
                    + "{\"name\":\"first_known.txt\",\"type\":\"file\",\"download_url\":\"" + base
                    + "/raw/first_known.txt\",\"size\":1},"
                    + "{\"name\":\"second_unknown_name_5e9.txt\",\"type\":\"file\",\"download_url\":\"" + base
                    + "/raw/second_unknown_name_5e9.txt\",\"size\":1},"
                    + "{\"name\":\"notes.md\",\"type\":\"file\",\"download_url\":\"" + base + "/raw/notes.md\"},"
                    + "{\"name\":\"nested\",\"type\":\"dir\",\"download_url\":null}"
                    + "]";
            respond(exchange, 200, json);
        });
        server.createContext("/raw/first_known.txt", exchange ->
                respond(exchange, 200, "remoteknown\nremoteallowed\ntwo word phrase\n"));
        server.createContext("/raw/second_unknown_name_5e9.txt", exchange ->
                respond(exchange, 200, "secondremoteword\n"));

        ChatWordFilterSettings settings = ChatWordFilterSettings.builder()
                .gitHubApiBaseUrl(base)
                .gitHubRepository("test/Protegon")
                .gitHubBranch("main")
                .requestTimeoutMillis(2000)
                .blackListWords(List.of("localfallback"))
                .whiteListWords(List.of("remoteallowed"))
                .patternListWords(List.of("\\w*badpattern\\w*"))
                .build();

        server.start();
        try (ChatWordFilter filter = new ChatWordFilter(settings)) {
            assertThat(filter.isForbiddenWord("localfallback"))
                    .as("local dictionary before refresh")
                    .isTrue();

            filter.start();

            assertThat(filter.awaitInitialLoad(Duration.ofSeconds(5)))
                    .as("remote refresh completion")
                    .isTrue();
            assertThat(filter.isForbiddenWord("remoteknown"))
                    .as("known remote file")
                    .isTrue();
            assertThat(filter.isForbiddenWord("secondremoteword"))
                    .as("unknown remote file")
                    .isTrue();
            assertThat(filter.isForbiddenWord("two word phrase"))
                    .as("remote multi-word phrase")
                    .isTrue();
            assertThat(filter.isForbiddenWord("xxbadpatternyy"))
                    .as("configured regular expression")
                    .isTrue();
            assertThat(filter.isAllowed("hello remoteallowed"))
                    .as("whiteListed remote entry")
                    .isTrue();
            assertThat(filter.isForbiddenWord("localfallback"))
                    .as("local fallback after refresh")
                    .isTrue();
        } finally {
            stopServer(server, serverExecutor);
        }
    }

    @Test
    void partialFailureKeepsSuccessfulLists() throws Exception {
        HttpServer server = createServer();
        ExecutorService serverExecutor = createServerExecutor("fake-github-failure");
        server.setExecutor(serverExecutor);

        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/repos/test/Protegon/contents/wordlists", exchange ->
                respond(exchange, 403, "{\"message\":\"rate limit exceeded\"}"));
        server.createContext("/raw/success.txt", exchange ->
                respond(exchange, 200, "successword\n"));
        server.createContext("/raw/failure.txt", exchange ->
                respond(exchange, 500, "failureword\n"));

        ChatWordFilterSettings settings = ChatWordFilterSettings.builder()
                .gitHubApiBaseUrl(base)
                .gitHubRepository("test/Protegon")
                .explicitWordListUrls(List.of(base + "/raw/success.txt", base + "/raw/failure.txt"))
                .blackListWords(List.of("localfallback"))
                .requestTimeoutMillis(2000)
                .build();

        server.start();
        try (ChatWordFilter filter = new ChatWordFilter(settings)) {
            assertThat(filter.isForbiddenWord("localfallback"))
                    .as("local dictionary during a GitHub error")
                    .isTrue();

            filter.start();

            assertThat(filter.awaitInitialLoad(Duration.ofSeconds(5)))
                    .as("partial refresh completion")
                    .isTrue();
            assertThat(filter.isForbiddenWord("successword"))
                    .as("successful explicit list")
                    .isTrue();
            assertThat(filter.isForbiddenWord("failureword"))
                    .as("failed explicit list")
                    .isFalse();
            assertThat(filter.isForbiddenWord("localfallback"))
                    .as("local fallback after a partial failure")
                    .isTrue();
        } finally {
            stopServer(server, serverExecutor);
        }
    }

    private static HttpServer createServer() throws IOException {
        return HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    }

    private static ExecutorService createServerExecutor(String threadName) {
        return Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
    }

    private static void stopServer(HttpServer server, ExecutorService serverExecutor)
            throws InterruptedException {
        server.stop(0);
        serverExecutor.shutdownNow();
        serverExecutor.awaitTermination(5, TimeUnit.SECONDS);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
