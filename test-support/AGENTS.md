# Test support - Agents Guide

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)

Shared support for the integration tests (`*IT`) of the other modules. Never a
compile dependency: consumers declare it with `<scope>test</scope>`.

## Elasticsearch container shared by the JVM (GOU-4811)

- `SharedElasticsearchContainer`: one Elasticsearch container per test JVM,
  started on first use and removed by the Testcontainers Ryuk container when
  the JVM ends. Image `docker.elastic.co/elasticsearch/elasticsearch:9.5.1`,
  `xpack.security.enabled=false`, `discovery.type=single-node`, startup
  timeout 4 min: the settings of the former per-class containers. The start
  waits for `GET /_cluster/health?wait_for_status=yellow` to answer 200, within
  that timeout: the "started" log line comes before the cluster state is
  recovered, when Elasticsearch still answers 503 (GOU-5313).
- `@SharedElasticsearch` on a test class registers
  `SharedElasticsearchExtension`, which deletes every index whose name does
  not start with a dot (aliases go with them) before the class, before its
  `@BeforeAll` methods: each class starts on an empty cluster, as it did with
  its own container. Index templates, data streams and cluster settings are
  kept: a class that creates any removes it in `@AfterAll`, as
  `IcecatIndexVersionManagerIT` does with `action.destructive_requires_name`.
- Failsafe keeps its defaults (`forkCount=1`, `reuseForks=true`): one JVM,
  hence one container, per module. With more forks, each fork starts its own.
  Classes must not run in parallel inside a JVM: the annotation holds a JUnit
  `@ResourceLock` that serialises them if parallel execution is ever enabled.
- A `@TestInstance(PER_CLASS)` class is instantiated before the emptying
  (JUnit creates the instance before the `BeforeAllCallback`): create indices
  in `@BeforeAll`, never in fields or the constructor.
- The emptying deletes the indices by explicit names, in batches that stay
  under the 4 KB request line of Elasticsearch
  (`http.max_initial_line_length`).
- A background thread outlives its class and can write to the emptied cluster
  of the next one. Build a `ProductRepository` that has indexation queues with
  `setProductWorkers(0)` and `setPartialProductWorkers(0)`; a test that needs
  the queue written drains it itself (`ReferenceProjectionServiceIT.indexed`).
  `ProductIndexWriterIT` covers a real worker thread, and stops it.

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

Modules migrated: every module with `*IT` classes on Elasticsearch, namely
`services/product-repository`, `services/contribution`, `services/icecat`,
`api` and `front-api`. One exception: `ElasticsearchSizeLimitsIT`
(`services/product-repository`) starts its own container, because it lowers
`http.max_content_length`, a static setting of the node.

## Build and test

`SharedElasticsearchIT` covers the container and the emptying of the cluster
(Docker required):

```bash
mvn -Pit verify -pl test-support -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false
```

It runs in the `services` leg of `integration-tests.yml`.

A single class of another module, with `test-support` built from the checkout:

```bash
mvn -Pit verify -pl <module> -am -Dit.test=<class> -Dtest=NONE \
  -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false
```

The last property is required with `-am`: no `*IT` of the upstream modules
matches `<class>`.
