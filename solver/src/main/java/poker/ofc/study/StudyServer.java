package poker.ofc.study;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

public final class StudyServer {
    private static final int MAX_REQUEST_BYTES = 8_192;
    private static final String ANALYZE_PATH = "/api/v1/analyze";
    private static final String FANTASYLAND_PATH = "/api/v1/fantasyland";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final EndgameSolver SOLVER = new EndgameSolver();
    private static final FantasylandSolver FANTASYLAND = new FantasylandSolver();
    private static final System.Logger LOG = System.getLogger(StudyServer.class.getName());

    private StudyServer() {}

    public static void main(String[] args) throws IOException {
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 8787;
        boolean apiOnly = args.length > 0 && args[0].equals("--api-only");
        if (apiOnly) {
            String proxyHost = System.getenv("OFC_STUDY_PROXY_HOST");
            if (proxyHost == null || proxyHost.isBlank()) {
                throw new IllegalArgumentException("Set OFC_STUDY_PROXY_HOST to the proxy's upstream Host header.");
            }
            start(null, new InetSocketAddress("0.0.0.0", port), proxyHost);
            System.out.println("OFC Study API listening on port " + port);
        } else {
            Path webRoot = Path.of(args.length > 0 ? args[0] : "solver/web/dist").toRealPath();
            if (!Files.isRegularFile(webRoot.resolve("index.html"))) {
                throw new IOException("Build the study UI first. index.html is missing in " + webRoot);
            }
            var server = start(webRoot, new InetSocketAddress("127.0.0.1", port), null);
            System.out.println("OFC Study is running at http://127.0.0.1:" + server.getAddress().getPort());
        }
    }

    private static HttpServer start(Path webRoot, InetSocketAddress address, String proxyHost) throws IOException {
        HttpServer server = HttpServer.create(address, 16);
        String expectedHost = proxyHost == null ? "127.0.0.1:" + server.getAddress().getPort() : proxyHost;
        Semaphore solveSlot = new Semaphore(1);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            try (exchange) {
                String host = exchange.getRequestHeaders().getFirst("Host");
                if (!expectedHost.equals(host)) {
                    error(exchange, 403, Map.of("spot", "The study server received an unexpected host."));
                    return;
                }
                String path = exchange.getRequestURI().getPath();
                if (path.equals(ANALYZE_PATH) || path.equals(FANTASYLAND_PATH)) {
                    long started = System.nanoTime();
                    try {
                        analyze(exchange, solveSlot, path.equals(FANTASYLAND_PATH));
                    } finally {
                        LOG.log(System.Logger.Level.INFO, "Analyze status={0} duration_ms={1}",
                                exchange.getResponseCode(), (System.nanoTime() - started) / 1_000_000);
                    }
                } else if (webRoot != null) {
                    serveFile(exchange, webRoot);
                } else {
                    exchange.sendResponseHeaders(404, -1);
                }
            }
        });
        server.start();
        return server;
    }

    private static void analyze(HttpExchange exchange, Semaphore solveSlot, boolean fantasyland) throws IOException {
        if (!exchange.getRequestMethod().equals("POST")) {
            exchange.getResponseHeaders().set("Allow", "POST");
            error(exchange, 405, Map.of("spot", "Use POST to analyze a spot."));
            return;
        }
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.split(";", 2)[0].strip().equalsIgnoreCase("application/json")) {
            error(exchange, 415, Map.of("spot", "Send the spot as application/json."));
            return;
        }
        byte[] body = exchange.getRequestBody().readNBytes(MAX_REQUEST_BYTES + 1);
        if (body.length > MAX_REQUEST_BYTES) {
            error(exchange, 413, Map.of("spot", "The spot is too large."));
            return;
        }
        try {
            Supplier<?> solve = parse(body, fantasyland);
            if (!solveSlot.tryAcquire()) {
                exchange.getResponseHeaders().set("Retry-After", "1");
                error(exchange, 429, Map.of("spot", "VPS busy. Try again or use On-device."));
                return;
            }
            Object analysis;
            try {
                analysis = solve.get();
            } finally {
                solveSlot.release();
            }
            writeJson(exchange, 200, analysis);
        } catch (StudyRequest.InvalidSpot invalid) {
            error(exchange, 400, invalid.fields);
        } catch (JsonMappingException invalid) {
            List<String> path = invalid.getPath().stream().map(JsonMappingException.Reference::getFieldName)
                    .filter(Objects::nonNull).toList();
            error(exchange, 400, Map.of(path.isEmpty() ? "spot" : String.join(".", path),
                    "Check this field's JSON format."));
        } catch (JsonProcessingException invalid) {
            error(exchange, 400, Map.of("spot", "Enter a valid JSON spot."));
        }
    }

    private static Supplier<?> parse(byte[] body, boolean fantasyland) throws IOException {
        var reader = JSON.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        if (fantasyland) {
            FantasylandSolver.Request request = reader.forType(FantasylandSolver.Request.class).readValue(body);
            if (request == null) throw missingSpot();
            var draw = request.validate();
            return () -> FANTASYLAND.analyze(draw);
        }
        StudyRequest request = reader.forType(StudyRequest.class).readValue(body);
        if (request == null) throw missingSpot();
        var spot = request.validate();
        return () -> SOLVER.analyze(spot);
    }

    private static StudyRequest.InvalidSpot missingSpot() {
        return new StudyRequest.InvalidSpot(Map.of("spot", "Enter a JSON object describing the spot."));
    }

    private static void serveFile(HttpExchange exchange, Path webRoot) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (!exchange.getRequestMethod().equals("GET") || (!path.equals("/") && !path.startsWith("/assets/"))) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        Path file = webRoot.resolve(path.equals("/") ? "index.html" : path.substring(1)).normalize();
        if (!file.startsWith(webRoot) || !Files.isRegularFile(file) || !file.toRealPath().startsWith(webRoot)) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        String contentType = switch (name.substring(name.lastIndexOf('.') + 1)) {
            case "html" -> "text/html; charset=utf-8";
            case "js" -> "text/javascript; charset=utf-8";
            case "css" -> "text/css; charset=utf-8";
            case "wasm" -> "application/wasm";
            default -> "application/octet-stream";
        };
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(200, Files.size(file));
        Files.copy(file, exchange.getResponseBody());
    }

    private static void error(HttpExchange exchange, int status, Map<String, String> fields) throws IOException {
        writeJson(exchange, status, Map.of("errors", fields));
    }

    private static void writeJson(HttpExchange exchange, int status, Object value) throws IOException {
        byte[] bytes = JSON.writeValueAsString(value).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
