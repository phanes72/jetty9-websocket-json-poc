# Jetty 9 WebSocket JSON POC

A standalone Java 17 experiment comparing an embedded Jetty WebSocket server with a hand-written protocol implementation. The server receives UTF-8 JSON text, saves it to a file and echoes it. The client uses the standard Java 17 WebSocket API.

## Quick reference for compatibility testing

- Java 17 JDK; run `java -version` and `mvn -version` to confirm the runtime and Maven JDK.
- Default endpoint: `ws://127.0.0.1:18769/` (loopback only).
- Server program arguments: `18769 received.json`.
- Client program arguments: `ws://127.0.0.1:18769/ message.json`.
- Use the server module directory as the server working directory, and the client module directory as the client working directory.
- Run `mvn clean install` from the repository root; start the server first. For a server-only build, use `mvn -f websocket-server/pom.xml clean install`.
- After editing or rebuilding the server, terminate the old JVM and relaunch it. Maven does not restart running applications.
- If a connection fails, run `ss -ltnp | grep 18769`. A connection refusal usually means no listener or the wrong port. HTTP 404 during the upgrade suggests an incorrect endpoint or missing mapping. HTTP 101 confirms the upgrade only.

### Independent server module in a host application

1. Verify the host's runtime JDK, approved dependencies, and available ports before importing source. For a host using Maven, inspect its dependency tree if the dependency plugin is available:

   ```sh
   mvn dependency:tree -Dincludes='org.eclipse.jetty*:*'
   ```

2. Initially build and run only `websocket-server` independently. Test it locally using Firefox or the Java client, with synthetic data. No client module is needed inside the host.
3. If embedding is approved, add `websocket-server` to the host aggregator's `<modules>` if appropriate. Keep its POM independent (no host `<parent>`). Add the dependency below to the consuming module, not to the aggregator merely to aggregate it.

   ```xml
   <dependency>
       <groupId>com.example.jetty9poc</groupId>
       <artifactId>jetty9-poc-websocket-server</artifactId>
       <version>1.0-SNAPSHOT</version>
   </dependency>
   ```

4. Use the server's `start()` and `stop()` methods in the host lifecycle; retain the server reference and hand received messages to the host using the callback. The standalone `main()` is for local tests, not a required host entry point.
5. Check the resolved runtime classpath and any RPM packaging rules. Aggregation alone does not put the JAR or its dependencies on the host runtime classpath. Include only the selected implementation; these POCs share Java class names and are alternatives, not modules to load together.
6. Complete security and integration review before deployment; this loopback-only POC lacks TLS, authentication and origin validation. Keep employer-specific details and real data out of the public repository.

For Jetty variants, match the approved Jetty version and its transitive dependencies to the host runtime. If the host already owns a Jetty listener, consider registering an endpoint on that listener instead of starting another server. A standalone build does not prove shared-classpath compatibility.

**Legacy reference:** Jetty 9, 10 and 11 are end-of-life. Use these only for approved compatibility evaluation; do not treat them as new production deployment recommendations.

## Layout

- `websocket-server`: independent Maven JAR using Jetty 9.
- `websocket-client`: independent Maven JAR with no third-party dependencies.
- Root `pom.xml`: optional build aggregator, not a parent POM.

The Maven group and artifact IDs are distinct from the native WebSocket POC. No Spring or JSON parsing library is required. Jetty uses the legacy javax.servlet API internally; the project uses no Jakarta namespace APIs or Spring. Jetty dependencies and their transitive libraries must be available in your approved Maven repositories. The version selected for this example is 9.4.58.v20250814; do not assume older major versions are source-compatible.

## Build

From the repository root:

```sh
java -version
mvn -version
mvn clean install
```

Build separately if desired:

```sh
mvn -f websocket-server/pom.xml clean install
mvn -f websocket-client/pom.xml clean install
```

The server POM declares `org.eclipse.jetty:jetty-server` and `org.eclipse.jetty.websocket:websocket-server` at the same version. Maven resolves their transitive dependencies. Check the resolved tree using `mvn -f websocket-server/pom.xml dependency:tree` if the plugin is available. No repositories or credentials are configured. Offline builds require all artifacts and build plugins to be cached. Maven plugin versions are not pinned to accommodate environments with limited plugin availability.

## Run in Eclipse

Import through **File > Import > Maven > Existing Maven Projects**. Select the repository root and all three POMs. If you have the native POC in the same workspace, keep the project names distinct (the artifact IDs include `jetty9-poc-`). Set both Java modules to JavaSE-17.

Create two **Java Application** configurations through **Run > Run Configurations**:

| Setting | Server | Client |
|---|---|---|
| Name | Jetty 9 WebSocket Server | Jetty 9 WebSocket Client |
| Project | jetty9-poc-websocket-server | jetty9-poc-websocket-client |
| Main class | `com.example.websocket.server.WebSocketServer` | `com.example.websocket.client.WebSocketClient` |
| Program arguments | `18769 received.json` | `ws://127.0.0.1:18769/ message.json` |
| JRE | JavaSE-17 | JavaSE-17 |
| Working directory | Server module directory | Client module directory |

Use the actual Eclipse project names if they differ. In the Arguments tab use the default working directory (the corresponding module). Keep the default runtime classpath including Maven Dependencies. Under Common save as a local file. Start the server first, then the client. The client should verify the echo and close with code 1000. Stop the server with Terminate. Refresh the server project to see `received.json`.

## Run in two terminals

Unlike the native server, the Jetty server needs its dependency JARs on the runtime classpath. From the repository root, build as described above. In terminal 1:

```sh
cd websocket-server
mvn dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
java -cp "target/classes:$(cat target/classpath.txt)" com.example.websocket.server.WebSocketServer
```

The classpath goal requires an available Maven dependency plugin. Eclipse can launch with Maven Dependencies instead. A missing SLF4J logging provider may cause a warning; the demo uses standard console output.

In terminal 2, from the repository root:

```sh
cd websocket-client
java -cp target/classes com.example.websocket.client.WebSocketClient
```

From the repository root, compare files after a Java client test:

```sh
diff -u websocket-client/message.json websocket-server/received.json
```

The default endpoint is `ws://127.0.0.1:18769/`. The other POCs use distinct default ports and Eclipse project names. To change ports or file paths, pass `[port] [output-file]` to the server or `[ws-uri] [input-file]` to the client. Stop the server with Ctrl+C.

## Test with Firefox

Start the server. Open `about:blank`, press F12 and select Console. Type the following commands yourself if paste protection is enabled:

```javascript
var socket = new WebSocket("ws://127.0.0.1:18769/");
socket.onmessage = e => console.log(e.data);
socket.readyState
```

Wait for state `1` (OPEN), then send:

```javascript
socket.send('{"message":"Hello from Firefox!"}');
```

Expect the same text in the browser console and in `received.json`. Close the connection:

```javascript
socket.close(1000);
```

## Test with curl

If `curl --version` lists `ws` and `wss`, try:

```sh
curl -v -N --max-time 5 ws://127.0.0.1:18769/
```

Expect HTTP 101 Switching Protocols. A timeout after a successful handshake is acceptable for this handshake-only test. This command does not verify JSON transmission.

## Integration example

```java
import com.example.websocket.server.WebSocketServer;

WebSocketServer server = new WebSocketServer(18769, json -> {
    System.out.println("Received JSON: " + json);
});
server.start();
// Keep the reference and call server.stop() when the host shuts down.
```

Both lifecycle methods may throw checked exceptions. Jetty manages its own threads and can handle multiple sessions. The callback runs on Jetty-managed threads and must be thread-safe; avoid lengthy blocking work and hand off UI operations to the appropriate thread. The standalone demo serializes writes to its single output file, which is overwritten by the most recent write. The host must include compatible Jetty dependencies at runtime and check for classpath/version conflicts. An independent POM does not guarantee runtime isolation.

## What Jetty handles

The TCP listener, HTTP upgrade, frame encoding, masking, fragmentation, ping/pong, close processing and networking threads are provided by Jetty. Our application configures the endpoint, receives complete text messages, saves the file and echoes messages. The `WebSocketAdapter` callbacks deliver complete messages. This POC uses blocking `getRemote().sendString(message)` for a simple echo; avoid blocking Jetty worker threads for lengthy application processing.

## Scope and limitations

- Loopback only; root endpoint `/`; UTF-8 text with a 1 MiB limit; binary messages are rejected.
- JSON is not parsed or validated. No filename is transmitted.
- No TLS, authentication, authorization or browser origin validation. Use only synthetic data and stop the server after the test. Loopback is not an authentication boundary.
- This is a local experiment, not a production configuration. Review dependency versions, security requirements, lifecycle and resource limits before any deployment.
- Jetty 9 is a legacy compatibility reference, not a claim of availability. Jetty 9, 10 and 11 are end-of-life and are not recommended for new production deployments. Use only approved dependencies, and match the exact version already in use if embedding in a shared JVM. Older patch versions may differ; rebuild and retest.

## Version selection and independent module integration

The default version is `9.4.58.v20250814`. To try an approved patch release within the same major version, set `jetty.version` in `websocket-server/pom.xml` or use:

```sh
mvn -f websocket-server/pom.xml -Djetty.version=APPROVED_VERSION clean install
```

Replace `APPROVED_VERSION` with the exact version available. All Jetty dependencies must align. A successful independent build does not establish compatibility with another application's runtime classpath. Do not put multiple incompatible Jetty versions on one shared classpath. Inspect `dependency:tree` in both projects if the plugin is available. Use only an approved repository and approved ports; do not bypass workplace restrictions.

To embed this project, only the `websocket-server` directory is needed. Add it to the host aggregator's `<modules>` if appropriate, and declare its JAR as a dependency of the consuming module. The server POM has no `<parent>` and no host-specific dependencies. Its standalone `main()` remains independently usable. The host manages startup/shutdown and any required packaging. The client stays outside the host. If the host already has a Jetty server, evaluate registering an endpoint there instead of starting another listener.

## Verification status

Local Java 17 proof-of-concept testing completed on 2026-12-13.

| Check | Result |
|---|---|
| Root `mvn clean install` | Passed |
| Server startup on loopback | Passed |
| JDK client connection and JSON echo verification | Passed |
| Normal client close (1000) | Passed |
| Firefox JSON round trip | Not yet verified for this variant |
| curl HTTP 101 upgrade (handshake only) | Not yet verified for this variant |
| Host integration, workplace dependencies and packaging | Not yet verified |
| TLS, authentication and production security | Not implemented / not verified |

These are manual local test results, not automated regression tests. Repeat the build and the server/client tests in the approved target environment. Use `diff -u websocket-client/message.json websocket-server/received.json` from the repository root after a Java client test to check the output file. The file is overwritten by subsequent messages. Stop the server after testing.

## References

- [Jetty 9 API documentation](https://javadoc.jetty.org/jetty-9/)
- [Jetty releases and support status](https://jetty.org/download.html)
- [Jetty support](https://jetty.org/support.html)
- [Jetty 9 WebSocketServletFactory API](https://javadoc.jetty.org/jetty-9/org/eclipse/jetty/websocket/servlet/WebSocketServletFactory.html)

Keep this repository generic and use only independently written examples and synthetic data. Generated files and Eclipse metadata are excluded from Git.
