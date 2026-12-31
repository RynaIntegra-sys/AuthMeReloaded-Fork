# Building and Development Commands

This page documents the main build, test, and tooling commands used in this repository.

## Requirements

- **JDK 17+** for the Java 17 base modules:
  - `authme-premium`
  - `authme-core`
  - `authme-tools`
  - `authme-spigot-legacy`
- **JDK 21+** additionally activates the Java 21 modules:
  - `authme-bungee`
  - `authme-spigot-1.21`
  - `authme-paper-common`
  - `authme-paper`
  - `authme-folia`
  - `authme-velocity`
- **JDK 25+** additionally activates the Minecraft 26.x / Velocity 4 modules:
  - `authme-spigot-26`
  - `authme-paper-common-26`
  - `authme-paper-26`
  - `authme-folia-26`
  - `authme-velocity-26`
- The included Maven Wrapper pins Maven 3.9.12; a separate Maven installation is not required.

Maven activates the `java21-modules` and `java25-modules` profiles based on the JDK running Maven. A JDK 25 build includes the base, Java 21, and Java 25 modules. A JDK 21 build does not compile the Java 25 modules.

## Build commands

From the repository root:

```bash
# Build all modules supported by the active JDK
./mvnw clean package

# Build without running tests
./mvnw clean package -DskipTests

# Build while skipping long hash tests
./mvnw clean package -P skipLongHashTests

# Build Java 21 proxy and server modules with their dependencies
./mvnw clean package -pl authme-bungee -am
./mvnw clean package -pl authme-velocity -am
./mvnw clean package -pl authme-paper-common -am
./mvnw clean package -pl authme-paper -am
./mvnw clean package -pl authme-folia -am
./mvnw clean package -pl authme-spigot-1.21 -am

# Build Minecraft 26.x / Velocity 4 modules (requires JDK 25+)
./mvnw clean package -pl authme-spigot-26 -am
./mvnw clean package -pl authme-paper-common-26 -am
./mvnw clean package -pl authme-paper-26 -am
./mvnw clean package -pl authme-folia-26 -am
./mvnw clean package -pl authme-velocity-26 -am

# Build without generating Javadoc
./mvnw clean package -P skipJavadocGeneration
```

On JDK 21+, the root Maven build configures an aggregate Javadoc execution under
`target/reports/apidocs`. It runs with the same JDK that launches Maven and is configured with
Javadoc source level 21. On JDK 25+, both the Java 21 and Java 25 module profiles are active;
however, the aggregate Javadoc configuration remains at source level 21. Do not treat this
aggregate output as Java 25 API documentation for the Minecraft 26.x / Velocity 4 modules.

## Test commands

```bash
# Run tests in authme-core
./mvnw test -pl authme-core

# Run tests in authme-bungee
./mvnw test -pl authme-bungee -am

# Run tests in authme-velocity
./mvnw test -pl authme-velocity -am

# Run tests in Paper-derived modules
./mvnw test -am -pl authme-paper-common,authme-paper,authme-folia

# Run tests in 1.21 version modules
./mvnw test -am -pl authme-spigot-1.21,authme-paper,authme-folia

# Run tests in Minecraft 26.x modules (requires JDK 25+)
./mvnw test -am -pl authme-paper-common-26,authme-paper-26,authme-folia-26
./mvnw test -am -pl authme-spigot-26
./mvnw test -am -pl authme-velocity-26

# Run the full test suite for modules activated by the current JDK
./mvnw test -P skipLongHashTests

# Run one authme-core test class or method
./mvnw test -Dtest=ClassName -pl authme-core
./mvnw test -Dtest=ClassName#methodName -pl authme-core

# Run all unit/component tests and generate per-module plus aggregate coverage
./scripts/test-unit.sh

# Run H2-backed integration suites and optional live database smoke tests
./scripts/test-integration.sh

# Aggregate coverage report (all modules active for the current JDK)
# authme-coverage/target/site/jacoco-aggregate/index.html
# authme-coverage/target/site/jacoco-aggregate/jacoco.xml
```

See [docs/testing/TESTING.md](testing/TESTING.md) for test layers, disposable MySQL/PostgreSQL
configuration, and CI coverage artifacts.

## Running development tools

The tooling lives in `authme-tools`, but you can run it directly from the repository root through the Maven reactor.

```bash
# Show the interactive task runner
./mvnw -q -pl authme-tools -am -P run-tools process-test-classes

# Regenerate repository docs
./mvnw -q -pl authme-tools -am -P run-tools process-test-classes "-Dexec.args=updateDocs"

# Regenerate generated command/plugin manifests
./mvnw -q -pl authme-tools -am -P run-tools process-test-classes "-Dexec.args=generateCommandsYml generatePluginYml"
```

## Generated files

- `docs/commands.md`
- `docs/config.md`
- `docs/hash_algorithms.md`
- `docs/permission_nodes.md`
- `docs/translations.md`
- `docs/proxies/bungee/config.yml`
- `docs/proxies/velocity/config.yml`
- `authme-core/src/main/resources/commands.yml`
- `authme-core/src/main/resources/plugin.yml`
- `authme-core/src/test/resources/plugin.yml`
- version-module `plugin.yml` files

If you change a generator or template, commit both the source change and the regenerated output.
