## Live server startup and plugin-loading tests

The live-server layer verifies that the shaded platform JAR can be discovered and enabled by a real server process, rather than only compiling against API stubs.

Run locally (Docker is required for Paper, Folia, BungeeCord and Velocity; Spigot additionally requires a BuildTools-produced server JAR):

```sh
./mvnw -B -DskipTests -Dmaven.javadoc.skip=true package

# Paper / Folia / BungeeCord / Velocity
./scripts/test-live-server.sh paper authme-paper/target/AuthMe-6.1.1-SNAPSHOT-Paper.jar
./scripts/test-live-server.sh folia authme-folia/target/AuthMe-6.1.1-SNAPSHOT-Folia.jar
./scripts/test-live-server.sh bungee authme-bungee/target/AuthMe-6.1.1-SNAPSHOT-Bungee.jar
./scripts/test-live-server.sh velocity authme-velocity/target/AuthMe-6.1.1-SNAPSHOT-Velocity.jar

# Spigot: build the matching server with the official Spigot BuildTools first.
SERVER_JAR=/path/to/spigot-1.21.11.jar \
  ./scripts/test-live-server.sh spigot authme-spigot-1.21/target/AuthMe-6.1.1-SNAPSHOT-Spigot-1.21.jar
```

The GitHub Actions workflow builds the five shaded plugin variants once, then runs an isolated smoke test for each platform. Paper and Folia use the maintained `itzg/minecraft-server` image; BungeeCord and Velocity use `itzg/mc-proxy`; Spigot is built from the official BuildTools distribution because automated Spigot binary mirrors are not a dependable source. Each job waits for both the platform's startup signal and AuthMe's successful plugin-load log message, fails on startup/plugin errors, and removes its disposable server afterwards.

The matrix currently targets the Java 21 / Minecraft 1.21.11 platform variants. The separate 26.x modules remain covered by compile/unit CI; they are not represented as live-tested until matching 26.x server distributions are added to this matrix. Proxy tests verify plugin discovery/loading, not a full proxy-to-backend player session. The Minecraft server tests do not simulate a real player login.
