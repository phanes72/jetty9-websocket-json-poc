package com.example.websocket.server;

import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.websocket.api.Session;
import org.eclipse.jetty.websocket.api.WebSocketAdapter;
import org.eclipse.jetty.websocket.server.WebSocketHandler;
import org.eclipse.jetty.websocket.servlet.WebSocketServletFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Standalone Jetty 9 WebSocket server targeting Java 17.
 * Jetty manages TCP, HTTP upgrades, WebSocket frames and networking threads.
 * This wrapper manages configuration, startup, shutdown and message delivery.
 * The host application is not a dependency of this class.
 * This legacy-version compatibility experiment is localhost-only and has
 * no TLS, authentication, authorization or origin validation.
 */
public final class WebSocketServer implements AutoCloseable {
    private static final int MAX_MESSAGE = 1024 * 1024;

    // This wrapper owns a separate Jetty Server, not a host application's server.
    private final Server server = new Server();
    private final ServerConnector connector = new ServerConnector(server);

    /**
     * Configures the server without starting it or binding a network port.
     * @param port approved local listening port (0 lets the OS choose)
     * @param messageHandler receives each complete text message before the echo
     */
    public WebSocketServer(int port, Consumer<String> messageHandler) {
        Objects.requireNonNull(messageHandler, "messageHandler");
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Invalid TCP port: " + port);
        }

        // Loopback restricts direct network access to the local machine.
        // It is not authentication: other local programs can connect.
        connector.setHost("127.0.0.1");
        connector.setPort(port);
        server.addConnector(connector);

        // Jetty 9.4 uses a WebSocketHandler and a servlet upgrade factory.
        // The factory creates an endpoint for each accepted upgrade request.
        WebSocketHandler handler = new WebSocketHandler() {
            @Override
            public void configure(WebSocketServletFactory factory) {
                // Jetty 9 uses integer message limits and milliseconds for idle time.
                factory.getPolicy().setMaxTextMessageSize(MAX_MESSAGE);
                factory.getPolicy().setMaxBinaryMessageSize(MAX_MESSAGE);
                factory.getPolicy().setIdleTimeout(300_000);
                factory.setCreator((request, response) -> {
                    // Restrict the endpoint to the root URI path.
                    if (!"/".equals(request.getRequestURI().getPath())) return null;
                    return new JsonEndpoint(messageHandler);
                });
            }
        };
        server.setHandler(handler);
    }

    /** Binds the listening port and starts Jetty-managed threads. */
    public void start() throws Exception {
        server.start();
        System.out.println("Listening on /127.0.0.1:" + connector.getLocalPort());
    }

    /** Stops this server and its connectors; call during the host's shutdown. */
    public void stop() throws Exception {
        server.stop();
    }

    /** Enables try-with-resources for the standalone demonstration. */
    @Override
    public void close() throws Exception {
        stop();
    }

    /**
     * Each WebSocket connection receives its own endpoint instance.
     * WebSocketAdapter stores the Session and provides default event handlers.
     * Jetty may invoke different endpoints on different worker threads, so the
     * shared messageHandler must be thread-safe when multiple clients connect.
     */
    public static final class JsonEndpoint extends WebSocketAdapter {
        private final Consumer<String> messageHandler;

        public JsonEndpoint(Consumer<String> messageHandler) {
            this.messageHandler = messageHandler;
        }

        /** Called only after the HTTP upgrade succeeds. */
        @Override
        public void onWebSocketConnect(Session session) {
            // The superclass stores the session used by getSession()/getRemote().
            super.onWebSocketConnect(session);
            System.out.println("WebSocket connected");
        }

        /** Called by Jetty with a complete, decoded UTF-8 text message. */
        @Override
        public void onWebSocketText(String message) {
            try {
                // JSON is opaque text here; no JSON parser is involved.
                // The callback may save the file or forward to a host controller.
                messageHandler.accept(message);

                // Unlike Jetty 12's sendText/Callback/demand API, this older API
                // offers a synchronous sendString. It returns when the message
                // is sent, not when the peer has processed it. A blocking write
                // is acceptable for this small local POC, not a scalability plan.
                getRemote().sendString(message);
            } catch (IOException | RuntimeException failure) {
                failure.printStackTrace();
                // 1011 is an unexpected server-side failure, not a normal close.
                if (isConnected()) getSession().close(1011, "Message processing failed");
            }
        }

        /** Binary WebSocket messages are deliberately unsupported in this POC. */
        @Override
        public void onWebSocketBinary(byte[] payload, int offset, int length) {
            if (isConnected()) getSession().close(1003, "Text messages only");
        }

        /** Jetty processes the closing handshake before notifying this endpoint. */
        @Override
        public void onWebSocketClose(int statusCode, String reason) {
            System.out.println("WebSocket disconnected: " + statusCode);
            // The adapter clears its stored session on close.
            super.onWebSocketClose(statusCode, reason);
        }

        /** Reports asynchronous protocol or transport errors. */
        @Override
        public void onWebSocketError(Throwable failure) {
            failure.printStackTrace();
        }
    }

    /**
     * Standalone entry point. The host application uses the constructor,
     * start() and stop() instead, without calling this method or join().
     * Arguments: [port] [output-file].
     */
    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 18769;
        Path output = Path.of(args.length > 1 ? args[1] : "received.json");
        // All demo connections write the same file; serialize those writes.
        Object fileLock = new Object();
        try (WebSocketServer demo = new WebSocketServer(port, json -> {
            synchronized (fileLock) {
                try {
                    // Writes UTF-8 text and replaces the previous demo output.
                    Files.writeString(output, json, StandardCharsets.UTF_8);
                    System.out.println("Saved JSON to " + output.toAbsolutePath());
                } catch (IOException failure) {
                    // Consumer<String> cannot declare a checked IOException.
                    // Propagate the failure so an unsuccessful save is not echoed.
                    throw new UncheckedIOException(failure);
                }
            }
        })) {
            // Standalone mode owns its JVM shutdown hook. A host owns its own lifecycle.
            demo.server.setStopAtShutdown(true);
            demo.start();
            // Wait for the server to stop; this is NOT part of reusable start().
            demo.server.join();
        }
    }
}
