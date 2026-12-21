# Test support - Agents Guide

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)

Shared support for the integration tests (`*IT`) of the other modules. Never a
compile dependency: consumers declare it with `<scope>test</scope>`.

## Elasticsearch container shared by the JVM (GOU-4811)

- `SharedElasticsearchContainer`: one Elasticsearch container per test JVM,
  started on first use and removed by the Testcontainers Ryuk container when
  the JVM ends. Image `docker.elastic.co/elasticsearch/elasticsearch:9.5.1`,
  `xpack.security.enabled=false`, `discovery.type=single-node`, startup
  timeout 4 min: the settings of the former per-class containers.
- `@SharedElasticsearch` on a test class registers
  `SharedElasticsearchExtension`, which deletes every index whose name does
  not start with a dot (aliases go with them) before the class, before its
  `@BeforeAll` methods: each class starts on an empty cluster, as it did with
  its own container. Index templates, data streams and cluster settings are
  kept.
- Failsafe keeps its defaults (`forkCount=1`, `reuseForks=true`): one JVM,
  hence one container, per module. With more forks, each fork starts its own.
  Classes must not run in parallel inside a JVM: the annotation holds a JUnit
  `@ResourceLock` that serialises them if parallel execution is ever enabled.
- A `@TestInstance(PER_CLASS)` class is instantiated before the emptying
  (JUnit creates the instance before the `BeforeAllCallback`): create indices
  in `@BeforeAll`, never in fields or the constructor.
- The emptying deletes the indices by explicit names in one request. With many
  indices (the ~100 `products-v-*` of `api`), split it in batches to stay under
  the 4 KB request line of Elasticsearch (`http.max_initial_line_length`).

### Adopt it in a module

1. Add the dependency (it brings `org.testcontainers:elasticsearch`):

   ```xml
   <dependency>
     <groupId>org.open4goods</groupId>
     <artifactId>test-support</artifactId>
     <version>${global.version}</version>
     <scope>test</scope>
   </dependency>
   ```

2. In each `*IT` class, replace `@Testcontainers` and the
   `@Container static ElasticsearchContainer` field by `@SharedElasticsearch`,
   and connect to `SharedElasticsearchContainer.httpHostAddress()` in a
   `@BeforeAll` method. Never keep `@Testcontainers` with a `@Container`
   field pointing at the shared container: the extension would stop it after
   the first class.
3. Look for state a class kept from its own container: a Spring test context
   cached across classes that created its indices at startup (the cluster is
   emptied before the next class), or an assertion on every index of the
   cluster. Drop the direct `org.testcontainers` dependencies the module no
   longer uses.

Modules migrated: `services/product-repository`. Still on a container per
class: `api`, `front-api`, `services/contribution`, `services/icecat`.

## Build and test

`SharedElasticsearchIT` covers the container and the emptying of the cluster
(Docker required):

```bash
mvn -Pit verify -pl test-support -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false
```

It runs in the `services` leg of `integration-tests.yml`.

The single-class commands of the migrated `*IT` Javadocs (`-pl <module>`
without `-am`) resolve `test-support` from `~/.m2`: install it once with
`mvn install -pl test-support -DskipTests`. Adding `-am` instead fails with
`-Dit.test=<class>`, since no test of `test-support` matches.
