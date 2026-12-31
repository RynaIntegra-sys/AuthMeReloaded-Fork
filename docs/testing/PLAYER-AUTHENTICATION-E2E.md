# Real-player authentication end-to-end test

The player authentication test starts an isolated Paper 1.21.11 server with AuthMe installed and connects using a real Minecraft protocol client. It verifies the registration prompt, successful registration, login prompt after reconnect, rejection of an incorrect password, and successful login with the registered password.

## Run locally

Requirements: Java 21, Docker, Node.js, and npm.

```sh
mvn -B -DskipTests -Dmaven.javadoc.skip=true package
./scripts/test-player-authentication.sh \
  authme-paper/target/AuthMe-6.1.1-SNAPSHOT-Paper.jar
```

The script uses an offline-mode server and a dedicated test username. It creates a temporary server directory and removes the container and directory on exit. The test is intended for disposable environments only.

This test does not exercise online-mode account verification, proxy forwarding, multi-server session sharing, or database-server integrations. Those remain separate roadmap items.
