package tasks;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class TaskApplication {
    private static final int HTTP_PORT = 8080;
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final Logger LOGGER = Logger.getLogger(TaskApplication.class.getName());

    private record Task(long id, String title) {}

    public static void main(String[] args) throws IOException, SQLException {
        var database = new PGSimpleDataSource();
        database.setServerNames(new String[]{requiredEnv("DB_HOST")});
        database.setPortNumbers(new int[]{databasePort()});
        database.setDatabaseName(requiredEnv("DB_NAME"));
        database.setUser(requiredEnv("DB_USER"));
        database.setPassword(requiredEnv("DB_PASSWORD"));
        try (var connection = database.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS tasks (
                        id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                        title TEXT NOT NULL
                    )
                    """);
        }

        var server = HttpServer.create(new InetSocketAddress(HTTP_PORT), 0);
        server.createContext("/tasks", exchange -> handleTasks(exchange, database));
        server.start();
        LOGGER.info(() -> "HTTP server listening on port " + HTTP_PORT);
    }

    private static void handleTasks(HttpExchange exchange, DataSource database) throws IOException {
        String request = exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawPath();
        try (exchange) {
            if (!"/tasks".equals(exchange.getRequestURI().getPath())) {
                sendJson(exchange, 404, Map.of("error", "Not found"));
                return;
            }

            try {
                switch (exchange.getRequestMethod()) {
                    case "GET" -> sendJson(exchange, 200, listTasks(database));
                    case "POST" -> {
                        String title = readTitle(exchange);
                        if (title == null) {
                            sendJson(exchange, 400, Map.of("error", "Expected a non-blank title string"));
                        } else {
                            sendJson(exchange, 201, createTask(database, title));
                        }
                    }
                    default -> {
                        exchange.getResponseHeaders().set("Allow", "GET, POST");
                        sendJson(exchange, 405, Map.of("error", "Method not allowed"));
                    }
                }
            } catch (SQLException exception) {
                LOGGER.log(Level.SEVERE, "Database error while handling " + request, exception);
                sendJson(exchange, 500, Map.of("error", "Database error"));
            }
        } finally {
            int status = exchange.getResponseCode();
            if (status != -1) {
                LOGGER.info(() -> request + " -> " + status);
            }
        }
    }

    private static String readTitle(HttpExchange exchange) {
        var reader = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
        try {
            JsonObject body = JSON.fromJson(reader, JsonObject.class);
            JsonElement value = body == null ? null : body.get("title");
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                return null;
            }
            String title = value.getAsString();
            return title.isBlank() || title.indexOf(0) >= 0 ? null : title;
        } catch (JsonParseException exception) {
            return null;
        }
    }

    private static List<Task> listTasks(DataSource database) throws SQLException {
        var tasks = new ArrayList<Task>();
        try (var connection = database.getConnection();
             var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT id, title FROM tasks ORDER BY id")) {
            while (rows.next()) {
                tasks.add(new Task(rows.getLong("id"), rows.getString("title")));
            }
        }
        return tasks;
    }

    private static Task createTask(DataSource database, String title) throws SQLException {
        try (var connection = database.getConnection();
             var statement = connection.prepareStatement("INSERT INTO tasks (title) VALUES (?) RETURNING id")) {
            statement.setString(1, title);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return new Task(rows.getLong("id"), title);
            }
        }
    }

    private static void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = JSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Required environment variable: " + name);
        }
        return value;
    }

    private static int databasePort() {
        String value = requiredEnv("DB_PORT");
        try {
            int port = Integer.parseInt(value);
            if (port >= 1 && port <= 65535) {
                return port;
            }
        } catch (NumberFormatException ignored) {
            // Report the same configuration error for any invalid value.
        }
        throw new IllegalArgumentException("DB_PORT must be an integer between 1 and 65535");
    }
}
