package com.apify.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.apify.client.actor.Actor;
import com.apify.client.actor.ActorListOptions;
import com.apify.client.actor.ActorStartOptions;
import com.apify.client.actor.ActorVersion;
import com.apify.client.dataset.DatasetDownloadOptions;
import com.apify.client.dataset.DatasetListItemsOptions;
import com.apify.client.dataset.DownloadItemsFormat;
import com.apify.client.http.ApifyApiException;
import com.apify.client.http.ApifyTransportException;
import com.apify.client.http.NotFoundError;
import com.apify.client.keyvalue.KeyValueStore;
import com.apify.client.keyvalue.KeyValueStoreRecord;
import com.apify.client.keyvalue.ListKeysOptions;
import com.apify.client.keyvalue.SetRecordOptions;
import com.apify.client.requestqueue.BatchAddRequestsOptions;
import com.apify.client.requestqueue.BatchAddResult;
import com.apify.client.requestqueue.RequestQueueRequest;
import com.apify.client.run.ActorRun;
import com.apify.client.run.LastRunOptions;
import com.apify.client.run.MetamorphOptions;
import com.apify.client.run.RunChargeOptions;
import com.apify.client.run.SetStatusMessageOptions;
import com.apify.client.schedule.ScheduleInvoked;
import com.apify.client.store.ActorStoreListItem;
import com.apify.client.store.StoreListOptions;
import com.apify.client.store.StoreSearchOptions;
import com.apify.client.store.StoreSearchResult;
import com.apify.client.webhook.NestedWebhookCollectionClient;
import com.apify.client.webhook.Webhook;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Offline regression tests pinning client behaviours: idempotency-key derivation, filter
 * propagation through nested clients, retry/timeout policy, request chunking, pagination/iteration
 * termination, and wait/poll semantics.
 */
class ClientBehaviourRegressionTest {

  private static ApifyClient client(MockTransport backend) {
    return client(backend, 0);
  }

  private static ApifyClient client(MockTransport backend, int maxRetries) {
    return ApifyClient.builder()
        .token("test-token")
        .httpTransport(backend)
        .maxRetries(maxRetries)
        .minDelayBetweenRetries(Duration.ofMillis(1))
        .build();
  }

  @Test
  void chargeSendsIdempotencyKey() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{}}");
    client(backend).run("run123").charge(new RunChargeOptions("my-event")).join();
    String key = backend.lastHeaders.firstValue("idempotency-key").orElse("");
    assertTrue(
        key.startsWith("run123-my-event-"), "idempotency key should embed run id + event: " + key);
    assertTrue(backend.lastBody.contains("\"eventName\":\"my-event\""), backend.lastBody);
  }

  @Test
  void lastRunForwardsStatusFilterToNestedStorages() {
    // A status/origin-filtered last-run client must forward those filters to its nested
    // dataset/key-value-store/request-queue/log accessors, so they resolve the same run.
    MockTransport ds = MockTransport.ofConstant(200, "[]");
    client(ds)
        .actor("me/x")
        .lastRun("SUCCEEDED")
        .dataset()
        .listItems(new DatasetListItemsOptions())
        .join();
    assertTrue(ds.lastUrl.contains("runs/last/dataset/items"), ds.lastUrl);
    assertTrue(ds.lastUrl.contains("status=SUCCEEDED"), ds.lastUrl);

    MockTransport log = MockTransport.ofConstant(200, "log-text");
    client(log)
        .actor("me/x")
        .lastRun(new LastRunOptions().status("SUCCEEDED").origin("API"))
        .log()
        .get()
        .join();
    assertTrue(log.lastUrl.contains("runs/last/log"), log.lastUrl);
    assertTrue(log.lastUrl.contains("status=SUCCEEDED"), log.lastUrl);
    assertTrue(log.lastUrl.contains("origin=API"), log.lastUrl);
  }

  @Test
  void lastRunAbortRebootAndMetamorphCallTheLastRunEndpointsWithTheFilters() {
    // The spec documents runs/last/{abort,reboot,metamorph} for Actors and tasks, so these calls
    // on a filtered last-run client must keep the pinned status and origin filters.
    LastRunOptions filters = new LastRunOptions().status("RUNNING").origin("API");
    String runBody = "{\"data\":{\"id\":\"run123\"}}";

    MockTransport abort = MockTransport.ofConstant(200, runBody);
    client(abort).actor("me/x").lastRun(filters).abort(null).join();
    assertLastRunUrl(abort.lastUrl, "actors/me~x/runs/last/abort");

    MockTransport reboot = MockTransport.ofConstant(200, runBody);
    client(reboot).actor("me/x").lastRun(filters).reboot().join();
    assertLastRunUrl(reboot.lastUrl, "actors/me~x/runs/last/reboot");

    MockTransport metamorph = MockTransport.ofConstant(200, runBody);
    client(metamorph)
        .actor("me/x")
        .lastRun(filters)
        .metamorph("apify/other-actor", Map.of("foo", "bar"), new MetamorphOptions())
        .join();
    assertLastRunUrl(metamorph.lastUrl, "actors/me~x/runs/last/metamorph");

    MockTransport taskAbort = MockTransport.ofConstant(200, runBody);
    client(taskAbort).task("me/t").lastRun(filters).abort(null).join();
    assertLastRunUrl(taskAbort.lastUrl, "actor-tasks/me~t/runs/last/abort");
  }

  private static void assertLastRunUrl(String url, String expectedPath) {
    assertTrue(url.contains(expectedPath), url);
    assertTrue(url.contains("status=RUNNING"), url);
    assertTrue(url.contains("origin=API"), url);
  }

  @Test
  void plainRunNestedStoragesCarryNoInheritedFilter() {
    // A non-last-run client has no pinned params, so nested accessors stay filter-free.
    MockTransport ds = MockTransport.ofConstant(200, "[]");
    client(ds).run("run123").dataset().listItems(new DatasetListItemsOptions()).join();
    assertTrue(ds.lastUrl.contains("actor-runs/run123/dataset/items"), ds.lastUrl);
    assertFalse(ds.lastUrl.contains("status="), ds.lastUrl);
  }

  @Test
  void chargeHonorsExplicitIdempotencyKey() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{}}");
    client(backend)
        .run("run123")
        .charge(new RunChargeOptions("e").idempotencyKey("fixed-key"))
        .join();
    assertEquals("fixed-key", backend.lastHeaders.firstValue("idempotency-key").orElse(""));
  }

  @Test
  void chargeSendsRequestIdOnlyWhenSet() {
    MockTransport withId = MockTransport.ofConstant(200, "{\"data\":{}}");
    client(withId)
        .run("run123")
        .charge(new RunChargeOptions("e").requestId("7Hs2kQw9LxP4mN1vB"))
        .join();
    assertTrue(withId.lastBody.contains("\"requestId\":\"7Hs2kQw9LxP4mN1vB\""), withId.lastBody);

    MockTransport without = MockTransport.ofConstant(200, "{\"data\":{}}");
    client(without).run("run123").charge(new RunChargeOptions("e")).join();
    assertFalse(without.lastBody.contains("requestId"), without.lastBody);
  }

  @Test
  void chargeRejectsMissingEventName() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{}}");
    ApifyClient client = client(backend);
    assertThrows(
        IllegalArgumentException.class, () -> client.run("r").charge(new RunChargeOptions(null)));
    assertThrows(
        IllegalArgumentException.class, () -> client.run("r").charge(new RunChargeOptions("")));
    assertEquals(0, backend.calls, "no request should be sent for an invalid charge");
  }

  // The setStatusMessage success path with ACTOR_RUN_ID set is not tested: the JVM environment
  // cannot be changed in-process without reflection into JDK internals, and a live test is not an
  // Actor run. This test covers the unset case.
  @Test
  void setStatusMessageThrowsWhenActorRunIdUnset() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{}}");
    ApifyClient client = client(backend);
    assertThrows(
        IllegalStateException.class,
        () -> client.setStatusMessage("hello", new SetStatusMessageOptions()));
    assertEquals(0, backend.calls, "no request should be sent when ACTOR_RUN_ID is unset");
  }

  @Test
  void metamorphSendsTargetActorIdBuildAndInputBody() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"run123\"}}");
    client(backend)
        .run("run123")
        .metamorph("apify/other-actor", Map.of("foo", "bar"), new MetamorphOptions().build("1.2.3"))
        .join();
    assertTrue(backend.lastUrl.contains("actor-runs/run123/metamorph"), backend.lastUrl);
    // targetActorId is normalized to the URL-safe username~actor-name form before sending
    // (ResourceContext.toSafeId); '~' is then percent-encoded like any other query value.
    assertTrue(backend.lastUrl.contains("targetActorId=apify%7Eother-actor"), backend.lastUrl);
    assertTrue(backend.lastUrl.contains("build=1.2.3"), backend.lastUrl);
    assertTrue(backend.lastBody.contains("\"foo\":\"bar\""), backend.lastBody);
    assertEquals("POST", backend.lastMethod);
  }

  @Test
  void metamorphRejectsMissingTargetActorId() {
    // Mirrors chargeRejectsMissingEventName's validation of RunChargeOptions.eventName.
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"run123\"}}");
    ApifyClient client = client(backend);
    assertThrows(
        IllegalArgumentException.class,
        () -> client.run("run123").metamorph(null, null, new MetamorphOptions()));
    assertThrows(
        IllegalArgumentException.class,
        () -> client.run("run123").metamorph("", null, new MetamorphOptions()));
    assertEquals(0, backend.calls, "no request should be sent for an invalid metamorph");
  }

  @Test
  void requiredOptionsArgumentsRejectNullWithClearException() {
    // metamorph/resurrect/build all use their options argument unconditionally, so a null would
    // otherwise surface as a raw NullPointerException deep inside the method; guard it with a
    // clear IllegalArgumentException instead, matching call()/validateInput()'s own null-defaulting
    // (those default to an empty options instance because they are single-purpose convenience
    // overloads; these three take options as their only way to configure a required action, so a
    // missing options object is a caller error worth surfacing rather than silently defaulting).
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"run123\"}}");
    ApifyClient client = client(backend);
    assertThrows(
        IllegalArgumentException.class,
        () -> client.run("run123").metamorph("apify/other-actor", null, null));
    assertThrows(IllegalArgumentException.class, () -> client.run("run123").resurrect(null));
    assertThrows(IllegalArgumentException.class, () -> client.actor("actor123").build("0.0", null));
    assertEquals(0, backend.calls, "no request should be sent for a null required options arg");
  }

  @Test
  void rebootSendsPostToRebootWithNoBody() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"run123\"}}");
    ActorRun run = client(backend).run("run123").reboot().join();
    assertEquals("run123", run.getId());
    assertTrue(backend.lastUrl.contains("actor-runs/run123/reboot"), backend.lastUrl);
    assertEquals("POST", backend.lastMethod);
  }

  @Test
  void getRecordDefaultsAttachment() {
    MockTransport backend = MockTransport.ofConstant(200, "raw-bytes");
    client(backend).keyValueStore("store1").getRecord("OUTPUT").join();
    assertTrue(backend.lastUrl.contains("attachment=1"), backend.lastUrl);
  }

  @Test
  void keyValueStoreRecordDefensivelyCopiesBytes() {
    MockTransport backend = MockTransport.ofConstant(200, "raw-bytes");
    KeyValueStoreRecord record =
        client(backend).keyValueStore("s").getRecord("OUTPUT").join().orElseThrow();
    byte[] first = record.getValue();
    first[0] = 0; // mutate the returned array
    assertEquals('r', record.getValue()[0], "mutating a returned copy must not affect the record");
    assertEquals(
        "raw-bytes", new String(record.getValue(), java.nio.charset.StandardCharsets.UTF_8));
  }

  @Test
  void setRecordDoesNotRetryTimeoutsWhenOptedOut() {
    MockTransport timeouts = new MockTransport(List.of(MockTransport.timeoutError()));
    assertThrows(
        ApifyTransportException.class,
        () ->
            TestAsync.await(
                client(timeouts, 3)
                    .keyValueStore("s")
                    .setRecord(
                        "k",
                        new byte[] {1},
                        "application/octet-stream",
                        new SetRecordOptions().doNotRetryTimeouts(true))));
    assertEquals(1, timeouts.calls, "a timeout must not be retried when doNotRetryTimeouts is set");
  }

  @Test
  void setRecordRetriesTimeoutsByDefault() {
    MockTransport timeouts = new MockTransport(List.of(MockTransport.timeoutError()));
    assertThrows(
        ApifyTransportException.class,
        () ->
            TestAsync.await(
                client(timeouts, 3)
                    .keyValueStore("s")
                    .setRecord("k", new byte[] {1}, "text/plain")));
    assertEquals(4, timeouts.calls, "timeouts should be retried (maxRetries + 1 attempts)");
  }

  @Test
  void createKeysPublicUrlForwardsFilterOptions() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"store1\"}}");
    String url =
        client(backend)
            .keyValueStore("store1")
            .createKeysPublicUrl(new ListKeysOptions().prefix("img-").limit(10L), null)
            .join();
    assertTrue(url.contains("prefix=img-"), url);
    assertTrue(url.contains("limit=10"), url);
    assertFalse(url.contains("signature="), "a public store should get no signature: " + url);
  }

  @Test
  void createKeysPublicUrlRejectsAnInvalidExpiryBeforeAnyRequest() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"store1\"}}");
    var store = client(backend).keyValueStore("store1");
    for (long expiresInSecs : new long[] {0L, -1L, Long.MAX_VALUE}) {
      assertThrows(IllegalArgumentException.class, () -> store.createKeysPublicUrl(expiresInSecs));
      assertThrows(
          IllegalArgumentException.class,
          () -> store.createKeysPublicUrl(new ListKeysOptions(), expiresInSecs));
    }
    assertEquals(0, backend.calls, "an invalid expiresInSecs must fail before any request");
  }

  @Test
  void createKeysPublicUrlSignsAPrivateStoreWithAPositiveExpiry() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"id\":\"store1\",\"urlSigningSecretKey\":\"secret\"}}");
    String url = client(backend).keyValueStore("store1").createKeysPublicUrl(3600L).join();
    assertTrue(url.contains("signature="), url);
  }

  @Test
  void downloadItemsForwardsItemSelectionParams() {
    MockTransport backend = MockTransport.ofConstant(200, "col1,col2\n");
    client(backend)
        .dataset("d1")
        .downloadItems(
            DownloadItemsFormat.CSV,
            new DatasetDownloadOptions()
                .items(new DatasetListItemsOptions().limit(5L).desc(true).fields(List.of("a", "b")))
                .bom(true))
        .join();
    assertTrue(backend.lastUrl.contains("format=csv"), backend.lastUrl);
    assertTrue(backend.lastUrl.contains("limit=5"), backend.lastUrl);
    assertTrue(backend.lastUrl.contains("desc=1"), backend.lastUrl);
    assertTrue(backend.lastUrl.contains("bom=1"), backend.lastUrl);
    assertTrue(backend.lastUrl.contains("fields=a%2Cb"), backend.lastUrl);
  }

  @Test
  void batchAddRequestsChunks() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"processedRequests\":[],\"unprocessedRequests\":[]}}");
    List<RequestQueueRequest> requests = new ArrayList<>();
    for (int i = 0; i < 60; i++) {
      requests.add(new RequestQueueRequest("https://example.com", "k" + i));
    }
    client(backend)
        .requestQueue("q1")
        .batchAddRequests(
            requests,
            false,
            new BatchAddRequestsOptions().maxParallel(1).maxUnprocessedRequestsRetries(0))
        .join();
    assertEquals(3, backend.calls); // 25 + 25 + 10
  }

  @Test
  void batchAddRequestsSplitsChunksByPayloadSize() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"processedRequests\":[],\"unprocessedRequests\":[]}}");
    // Five requests, each carrying a ~4 MiB payload: three of them already exceed the ~9 MiB
    // per-call limit, so byte-size chunking must split this single 5-request batch (well under
    // the 25-request count limit alone) into more than one HTTP call.
    String bigPayload = "x".repeat(4 * 1024 * 1024);
    List<RequestQueueRequest> requests = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      requests.add(new RequestQueueRequest("https://example.com", "k" + i).setPayload(bigPayload));
    }
    client(backend)
        .requestQueue("q1")
        .batchAddRequests(
            requests,
            false,
            new BatchAddRequestsOptions().maxParallel(1).maxUnprocessedRequestsRetries(0))
        .join();
    assertTrue(backend.calls > 1, "large requests should be split across multiple batch calls");
  }

  @Test
  void batchAddRequestsThrowsWhenSingleRequestExceedsPayloadLimit() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{}}");
    String hugePayload = "x".repeat(10 * 1024 * 1024); // exceeds the ~9 MiB limit on its own
    List<RequestQueueRequest> requests =
        List.of(new RequestQueueRequest("https://example.com", "k0").setPayload(hugePayload));
    // Chunk splitting (and this validation) runs synchronously before any async call is made, so
    // the exception is thrown directly, not via the returned future.
    assertThrows(
        IllegalArgumentException.class,
        () -> client(backend).requestQueue("q1").batchAddRequests(requests, false));
  }

  @Test
  void paginateRequestsTrimsPageToTotalLimitWhenServerOvershoots() {
    // If the server ignores (or overshoots) the requested per-page `limit` and returns more items
    // than the caller's totalLimit cap allows, the publisher must still yield exactly totalLimit
    // items.
    MockTransport backend =
        MockTransport.ofConstant(
            200,
            "{\"data\":{\"items\":["
                + "{\"id\":\"1\",\"url\":\"https://example.com/1\",\"uniqueKey\":\"k1\"},"
                + "{\"id\":\"2\",\"url\":\"https://example.com/2\",\"uniqueKey\":\"k2\"},"
                + "{\"id\":\"3\",\"url\":\"https://example.com/3\",\"uniqueKey\":\"k3\"},"
                + "{\"id\":\"4\",\"url\":\"https://example.com/4\",\"uniqueKey\":\"k4\"},"
                + "{\"id\":\"5\",\"url\":\"https://example.com/5\",\"uniqueKey\":\"k5\"}"
                + "],\"limit\":3,\"nextCursor\":null}}");
    List<RequestQueueRequest> got =
        Publishers.collect(client(backend).requestQueue("q1").paginateRequests(3L, null, null))
            .join();
    List<String> ids = got.stream().map(RequestQueueRequest::getId).toList();
    assertEquals(List.of("1", "2", "3"), ids);
  }

  @Test
  void batchAddRequestsRetriesUnprocessed() {
    MockTransport backend =
        new MockTransport(
            List.of(
                MockTransport.ok(
                    200,
                    "{\"data\":{\"processedRequests\":[{\"uniqueKey\":\"k0\",\"requestId\":\"r0\"}],"
                        + "\"unprocessedRequests\":[{\"uniqueKey\":\"k1\",\"url\":\"https://example.com\"}]}}"),
                MockTransport.ok(
                    200,
                    "{\"data\":{\"processedRequests\":[{\"uniqueKey\":\"k1\",\"requestId\":\"r1\"}],"
                        + "\"unprocessedRequests\":[]}}")));
    List<RequestQueueRequest> requests =
        List.of(
            new RequestQueueRequest("https://example.com", "k0"),
            new RequestQueueRequest("https://example.com", "k1"));
    BatchAddResult result =
        client(backend)
            .requestQueue("q1")
            .batchAddRequests(
                requests,
                false,
                new BatchAddRequestsOptions().minDelayBetweenUnprocessedRequestsRetriesMillis(1L))
            .join();
    assertEquals(2, backend.calls, "the unprocessed request should trigger one retry call");
    assertEquals(2, result.getProcessedRequests().size());
    assertTrue(result.getUnprocessedRequests().isEmpty(), "all requests should end up processed");
  }

  @Test
  void getWithWaitForwardsWaitForFinish() {
    MockTransport backend =
        MockTransport.ofConstant(200, "{\"data\":{\"id\":\"r1\",\"status\":\"RUNNING\"}}");
    Optional<ActorRun> run = client(backend).run("r1").getWithWait(30L).join();
    assertTrue(run.isPresent(), "run should be present");
    assertEquals("r1", run.get().getId());
    assertTrue(backend.lastUrl.contains("waitForFinish=30"), backend.lastUrl);
  }

  @Test
  @SuppressWarnings("deprecation") // the deprecated timeout(Duration) alias is what is under test
  void builderRejectsZeroOrNegativeTimeout() {
    // Unlike the delay params (where zero legitimately means "no delay"), a zero/negative timeout
    // must be rejected at build time: it would otherwise build a client whose first request fails
    // deep inside the transport (HttpRequest.Builder#timeout rejects a non-positive duration).
    assertThrows(
        IllegalArgumentException.class, () -> ApifyClient.builder().timeout(Duration.ZERO));
    assertThrows(
        IllegalArgumentException.class,
        () -> ApifyClient.builder().timeout(Duration.ofSeconds(-1)));
  }

  @Test
  void getResourceReturnsEmptyOnNullData() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":null}");
    Optional<KeyValueStore> store = client(backend).keyValueStore("s").get().join();
    assertTrue(store.isEmpty(), "a 200 with null data must map to an empty Optional, not throw");
  }

  @Test
  void storeIterateDoesNotMutateCallerOptionsAndHonorsOffset() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"items\":[],\"total\":0,\"offset\":0,\"limit\":0,\"count\":0}}");
    StoreListOptions options = new StoreListOptions().offset(100L).limit(50L);
    Publishers.collect(client(backend).store().iterate(options, null)).join();
    // The caller's initial offset must be honored for paging and left untouched afterwards.
    assertTrue(backend.lastUrl.contains("offset=100"), backend.lastUrl);
    assertEquals(100L, options.offsetValue(), "iteration must not mutate the caller's options");
  }

  @Test
  void storeIterateWalksMultiplePages() {
    MockTransport backend =
        new MockTransport(
            List.of(
                MockTransport.ok(
                    200,
                    "{\"data\":{\"items\":[{},{}],\"total\":3,\"offset\":0,\"limit\":2,\"count\":2}}"),
                MockTransport.ok(
                    200,
                    "{\"data\":{\"items\":[{}],\"total\":3,\"offset\":2,\"limit\":2,\"count\":1}}"),
                // Trailing empty page: the publisher stops on an empty page (it does not trust the
                // reported total, which some endpoints under-report), so a final empty page is
                // required to terminate an uncapped walk.
                MockTransport.ok(
                    200,
                    "{\"data\":{\"items\":[],\"total\":3,\"offset\":3,\"limit\":2,\"count\":0}}")));
    // No total cap; page size 2 drives paging until the empty page.
    List<ActorStoreListItem> items =
        Publishers.collect(client(backend).store().iterate(new StoreListOptions(), 2L)).join();
    assertEquals(3, items.size(), "iteration should walk across both non-empty pages");
    assertEquals(3, backend.calls, "two data pages plus the terminating empty page");
  }

  @Test
  void storeSearchSendsOneRequestWithTheQueryTheLimitAndTheFilters() {
    MockTransport backend =
        MockTransport.ofConstant(
            200,
            "{\"data\":{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"}],\"total\":2,\"offset\":0,"
                + "\"limit\":10,\"count\":2}}");
    StoreSearchResult result =
        client(backend)
            .store()
            .search(new StoreSearchOptions("crawler").limit(10L).username("apify"))
            .join();
    assertEquals(2, result.getItems().size());
    assertEquals(10, result.getLimit());
    assertEquals(1, backend.calls, "a search is one page");
    assertTrue(backend.lastUrl.contains("search=crawler"), backend.lastUrl);
    assertTrue(backend.lastUrl.contains("limit=10"), backend.lastUrl);
    assertTrue(backend.lastUrl.contains("username=apify"), backend.lastUrl);
    assertFalse(backend.lastUrl.contains("offset="), backend.lastUrl);
  }

  @Test
  void storeSearchSendsOnlyTheQueryByDefault() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"items\":[],\"total\":0,\"offset\":0,\"limit\":100,\"count\":0}}");
    StoreSearchResult result =
        client(backend).store().search(new StoreSearchOptions("crawler")).join();
    assertTrue(result.getItems().isEmpty());
    assertEquals(100, result.getLimit(), "the limit is the one the API applied");
    assertTrue(backend.lastUrl.endsWith("/v2/store?search=crawler"), backend.lastUrl);
  }

  @Test
  void storeSearchOptionsRejectAnEmptyQueryAndANonPositiveLimit() {
    assertThrows(IllegalArgumentException.class, () -> new StoreSearchOptions(null));
    assertThrows(IllegalArgumentException.class, () -> new StoreSearchOptions(""));
    StoreSearchOptions options = new StoreSearchOptions("crawler");
    assertThrows(IllegalArgumentException.class, () -> options.limit(0L));
    assertThrows(IllegalArgumentException.class, () -> options.limit(-1L));
  }

  @Test
  void storeListNeverSendsASearchQuery() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"items\":[],\"total\":0,\"offset\":0,\"limit\":1000,\"count\":0}}");
    client(backend).store().list(new StoreListOptions().username("apify").offset(5L)).join();
    assertTrue(backend.lastUrl.contains("username=apify"), backend.lastUrl);
    assertTrue(backend.lastUrl.contains("offset=5"), backend.lastUrl);
    assertFalse(backend.lastUrl.contains("search="), backend.lastUrl);
  }

  @Test
  void storeItemParsesTheStoreShape() {
    MockTransport backend =
        MockTransport.ofConstant(
            200,
            "{\"data\":{\"items\":[{\"id\":\"a\",\"userFullName\":\"Jane Doe\","
                + "\"categories\":[\"AI_AND_ML\",\"GENERATE_LEADS\"],\"notice\":\"UNDER_MAINTENANCE\","
                + "\"stats\":{\"totalUsers\":6,\"totalRuns\":16,\"totalUsers7Days\":2,"
                + "\"totalUsers30Days\":6,\"totalUsers90Days\":6,\"actorReviewRating\":4.7,"
                + "\"actorReviewCount\":69},\"isWhiteListedForAgenticPayments\":true,"
                + "\"isVerified\":true,\"badge\":null},"
                + "{\"id\":\"b\",\"categories\":null,\"stats\":{\"totalUsers\":1}}],"
                + "\"total\":2,\"offset\":0,\"limit\":2,\"count\":2}}");
    List<ActorStoreListItem> items =
        client(backend).store().list(new StoreListOptions()).join().getItems();
    ActorStoreListItem first = items.get(0);
    assertEquals("Jane Doe", first.getUserFullName());
    assertEquals(List.of("AI_AND_ML", "GENERATE_LEADS"), first.getCategories());
    assertEquals("UNDER_MAINTENANCE", first.getNotice());
    assertEquals(6L, first.getStats().getTotalUsers());
    assertEquals(16L, first.getStats().getTotalRuns());
    assertEquals(2L, first.getStats().getTotalUsers7Days());
    assertEquals(6L, first.getStats().getTotalUsers30Days());
    assertEquals(6L, first.getStats().getTotalUsers90Days());
    assertEquals(4.7, first.getStats().getActorReviewRating());
    assertEquals(69L, first.getStats().getActorReviewCount());
    assertEquals(Boolean.TRUE, first.getIsWhiteListedForAgenticPayments());
    assertEquals(Boolean.TRUE, first.getIsVerified());
    assertNull(first.getBadge());
    assertTrue(items.get(1).getCategories().isEmpty(), "null categories read as an empty list");
  }

  @Test
  void storeIterateSkipsEntriesTheApiDroppedAfterCountingThem() {
    // The Store list can drop entries after counting them: a page that counted 2 rows returns 1
    // item. The next page must start after both rows, or it would read the dropped one again, and
    // a page that counted rows but returned none must not end the iteration.
    MockTransport backend =
        new MockTransport(
            List.of(
                MockTransport.ok(
                    200,
                    "{\"data\":{\"items\":[{}],\"total\":5,\"offset\":0,\"limit\":2,\"count\":2}}"),
                MockTransport.ok(
                    200,
                    "{\"data\":{\"items\":[],\"total\":5,\"offset\":2,\"limit\":2,\"count\":2}}"),
                MockTransport.ok(
                    200,
                    "{\"data\":{\"items\":[{}],\"total\":5,\"offset\":4,\"limit\":2,\"count\":1}}"),
                MockTransport.ok(
                    200,
                    "{\"data\":{\"items\":[],\"total\":5,\"offset\":5,\"limit\":2,\"count\":0}}")));
    List<ActorStoreListItem> items =
        Publishers.collect(client(backend).store().iterate(new StoreListOptions(), 2L)).join();
    assertEquals(2, items.size());
    assertEquals(4, backend.calls, "a page that counted rows continues even without items");
    assertTrue(backend.urls.get(1).contains("offset=2"), backend.urls.get(1));
    assertTrue(backend.urls.get(2).contains("offset=4"), backend.urls.get(2));
  }

  @Test
  void collectionIterateSingleArgDelegatesToServerDefaultPageSize() {
    // The arg-less-chunkSize convenience overload must page correctly (delegates with null chunk).
    MockTransport backend =
        new MockTransport(
            List.of(
                MockTransport.ok(
                    200,
                    "{\"data\":{\"items\":[{},{}],\"total\":2,\"offset\":0,\"limit\":2,\"count\":2}}"),
                MockTransport.ok(
                    200,
                    "{\"data\":{\"items\":[],\"total\":2,\"offset\":2,\"limit\":2,\"count\":0}}")));
    List<Actor> items =
        Publishers.collect(client(backend).actors().iterate(new ActorListOptions())).join();
    assertEquals(2, items.size(), "single-arg iterate should yield every item");
    assertFalse(
        backend.lastUrl.contains("limit="), "no chunkSize => no limit param (server default)");
  }

  @Test
  void iterateSnapshotsOptionsSoLaterMutationsDoNotLeak() {
    // The publisher must capture the options (offset/limit AND filters) at call time; mutating the
    // caller's options object afterwards must not change subsequent page requests. Note this
    // backend always returns the same non-empty page (it never signals "empty page" / exhaustion -
    // see AsyncPaginatedPublisher's class doc on why it never stops on a short page or reported
    // total), so the test must not fully drain the publisher (that would fetch pages forever); it
    // only needs to request a single item to trigger the one page fetch it is asserting on.
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"items\":[{}],\"total\":1,\"offset\":0,\"limit\":0,\"count\":1}}");
    ActorListOptions options = new ActorListOptions().sortBy("createdAt");
    var publisher = client(backend).actors().iterate(options);
    options.sortBy("modifiedAt"); // mutate after obtaining the publisher
    AtomicReference<Flow.Subscription> subscriptionRef = new AtomicReference<>();
    publisher.subscribe(
        new Flow.Subscriber<Actor>() {
          @Override
          public void onSubscribe(Flow.Subscription subscription) {
            subscriptionRef.set(subscription);
          }

          @Override
          public void onNext(Actor item) {}

          @Override
          public void onError(Throwable throwable) {}

          @Override
          public void onComplete() {}
        });
    // MockTransport completes synchronously, so this request(1) triggers (and finishes) the first
    // page fetch reentrantly, before returning here.
    subscriptionRef.get().request(1);
    assertTrue(backend.lastUrl.contains("sortBy=createdAt"), backend.lastUrl);
    assertFalse(backend.lastUrl.contains("modifiedAt"), backend.lastUrl);
  }

  @Test
  void runCollectionListToleratesNullOptionsAndFilter() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"items\":[],\"total\":0,\"offset\":0,\"limit\":0,\"count\":0}}");
    PaginationList<ActorRun> runs = client(backend).runs().list(null, null).join();
    assertEquals(0, runs.getItems().size());
  }

  @Test
  void nestedWebhookCollectionListsWithoutCreate() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"items\":[],\"total\":0,\"offset\":0,\"limit\":0,\"count\":0}}");
    // Compile-time guarantee: the nested collection type has no create(); it only lists.
    NestedWebhookCollectionClient nested = client(backend).task("t1").webhooks();
    assertEquals(0, nested.list(new ListOptions()).join().getItems().size());
  }

  @Test
  void accountWebhookCollectionCanCreate() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"wh1\"}}");
    Webhook created = client(backend).webhooks().create(Map.of("eventTypes", List.of())).join();
    assertEquals("wh1", created.getId());
    assertTrue(backend.lastUrl.endsWith("/webhooks"), backend.lastUrl);
  }

  @Test
  void updateLimitsSendsPutToMeLimits() {
    MockTransport backend = MockTransport.ofConstant(200, "{}");
    client(backend).me().updateLimits(Map.of("maxMonthlyUsageUsd", 100)).join();
    assertTrue(backend.lastUrl.endsWith("/users/me/limits"), backend.lastUrl);
    assertTrue(backend.lastBody.contains("\"maxMonthlyUsageUsd\":100"), backend.lastBody);
    assertEquals(1, backend.calls);
  }

  @Test
  void batchAddRequestsNeverThrowsOnNonRetryableClientError() {
    // Even a hard 4xx (such as a bad token) is not thrown: it is reported as unprocessed.
    MockTransport backend =
        MockTransport.ofConstant(
            403, "{\"error\":{\"type\":\"insufficient-permissions\",\"message\":\"no\"}}");
    RequestQueueRequest request = new RequestQueueRequest("https://example.com", "k0");
    BatchAddResult result =
        client(backend)
            .requestQueue("q1")
            .batchAddRequests(
                List.of(request),
                false,
                new BatchAddRequestsOptions().maxUnprocessedRequestsRetries(0))
            .join();
    assertEquals(0, result.getProcessedRequests().size());
    assertEquals(1, result.getUnprocessedRequests().size());
    assertEquals("k0", result.getUnprocessedRequests().get(0).getUniqueKey());
  }

  @Test
  void batchAddRequestsRunsChunksInParallel() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"processedRequests\":[],\"unprocessedRequests\":[]}}");
    List<RequestQueueRequest> requests = new ArrayList<>();
    for (int i = 0; i < 60; i++) {
      requests.add(new RequestQueueRequest("https://example.com", "k" + i));
    }
    client(backend)
        .requestQueue("q1")
        .batchAddRequests(
            requests,
            false,
            new BatchAddRequestsOptions().maxParallel(3).maxUnprocessedRequestsRetries(0))
        .join();
    assertEquals(3, backend.calls, "60 requests must be sent as 3 parallel chunks of 25/25/10");
  }

  @Test
  void batchAddRequestsNeverThrowsOnPersistentTransportFailure() {
    // Sibling of `batchAddRequestsNeverThrowsOnNonRetryableClientError`: a transport-level failure
    // (ApifyTransportException, e.g. connection refused or timeout, so the request never reached
    // the API) must be treated the same as an API-level failure (ApifyApiException). Both are
    // ApifyClientException subtypes, and batchAddRequests' never-throws contract must hold across
    // both. Sequential path (single chunk, default maxParallel).
    MockTransport backend = new MockTransport(List.of(MockTransport.networkError()));
    RequestQueueRequest request = new RequestQueueRequest("https://example.com", "k0");
    BatchAddResult result =
        client(backend)
            .requestQueue("q1")
            .batchAddRequests(
                List.of(request),
                false,
                new BatchAddRequestsOptions().maxUnprocessedRequestsRetries(0))
            .join();
    assertEquals(0, result.getProcessedRequests().size());
    assertEquals(1, result.getUnprocessedRequests().size());
    assertEquals("k0", result.getUnprocessedRequests().get(0).getUniqueKey());
  }

  @Test
  void batchAddRequestsNeverThrowsOnPersistentTransportFailureWithParallelChunks() {
    // Same as above but exercising the `maxParallel > 1` path, where each chunk fails
    // independently. The never-throws contract must hold there too, and every request across every
    // chunk must come back via getUnprocessedRequests().
    MockTransport backend = new MockTransport(List.of(MockTransport.networkError()));
    List<RequestQueueRequest> requests = new ArrayList<>();
    for (int i = 0; i < 60; i++) {
      requests.add(new RequestQueueRequest("https://example.com", "k" + i));
    }
    BatchAddResult result =
        client(backend)
            .requestQueue("q1")
            .batchAddRequests(
                requests,
                false,
                new BatchAddRequestsOptions().maxParallel(3).maxUnprocessedRequestsRetries(0))
            .join();
    assertEquals(0, result.getProcessedRequests().size());
    assertEquals(60, result.getUnprocessedRequests().size());
    assertEquals(
        3, backend.calls, "60 requests must be sent as 3 parallel chunks, each failing once");
  }

  @Test
  void waitForFinishReturnsWhenResourceAppearsAfter404() {
    // A just-started run can transiently 404 (replica lag); the wait must keep polling until it
    // appears and reaches a terminal state rather than giving up on the first 404.
    MockTransport backend =
        new MockTransport(
            List.of(
                MockTransport.ok(
                    404, "{\"error\":{\"type\":\"record-not-found\",\"message\":\"missing\"}}"),
                MockTransport.ok(200, "{\"data\":{\"id\":\"r1\",\"status\":\"SUCCEEDED\"}}")));
    ActorRun run = client(backend).run("r1").waitForFinish(5L).join();
    assertEquals("r1", run.getId());
    assertEquals("SUCCEEDED", run.getStatus());
    assertEquals(2, backend.calls, "one 404 poll then the terminal poll");
  }

  @Test
  void waitForFinishToleratesNullDataBodyAsNotYetAvailable() {
    // A 200 response with a null `data` body (as opposed to a 404) must be tolerated the same way -
    // treated as "not yet available" and retried - not thrown as an NPE from testing a null value
    // for terminality.
    MockTransport backend =
        new MockTransport(
            List.of(
                MockTransport.ok(200, "{\"data\":null}"),
                MockTransport.ok(200, "{\"data\":{\"id\":\"r1\",\"status\":\"SUCCEEDED\"}}")));
    ActorRun run = client(backend).run("r1").waitForFinish(5L).join();
    assertEquals("r1", run.getId());
    assertEquals("SUCCEEDED", run.getStatus());
    assertEquals(2, backend.calls, "one null-data poll then the terminal poll");
  }

  @Test
  void waitForFinishThrowsWhenResourceNeverAppears() {
    // If the resource is never fetchable within the budget, the wait must fail loudly rather than
    // return a phantom result, and it must fail with the actual 404, not a generic wrapped error.
    MockTransport backend =
        MockTransport.ofConstant(
            404, "{\"error\":{\"type\":\"record-not-found\",\"message\":\"missing\"}}");
    NotFoundError ex =
        assertThrows(
            NotFoundError.class,
            () -> TestAsync.await(client(backend).run("r1").waitForFinish(0L)));
    assertEquals(404, ex.getStatusCode());
  }

  @Test
  void waitForFinishGivesUpOnSustained404BeforeTheFullWaitBudget() {
    // A run/build id that never existed 404s forever. waitForFinish must not poll it for the whole
    // (here effectively indefinite, waitSecs omitted) wait budget - it gives up once the resource
    // has been missing continuously for a few seconds, bounding how long a bad id can hang the
    // caller.
    MockTransport backend =
        MockTransport.ofConstant(
            404, "{\"error\":{\"type\":\"record-not-found\",\"message\":\"missing\"}}");
    long startedAt = System.currentTimeMillis();
    assertThrows(
        NotFoundError.class, () -> TestAsync.await(client(backend).run("r1").waitForFinish(null)));
    long elapsedMillis = System.currentTimeMillis() - startedAt;
    assertTrue(
        elapsedMillis < 10_000,
        "a sustained 404 must give up within a few seconds, not run for the full wait budget, took "
            + elapsedMillis
            + "ms");
  }

  @Test
  void startDoesNotRetryAResourceLimitErrorByDefault() {
    // waitForResources is opt-in; without it, a start rejected for lack of resources is thrown
    // immediately like any other error, with no retry.
    MockTransport backend =
        MockTransport.ofConstant(
            400,
            "{\"error\":{\"type\":\"actor-memory-limit-exceeded\",\"message\":\"not enough memory\"}}");
    assertThrows(
        ApifyApiException.class,
        () -> TestAsync.await(client(backend).actor("a1").start(null, new ActorStartOptions())));
    assertEquals(1, backend.calls, "no retry without waitForResources");
  }

  @Test
  void startDoesNotRetryANonResourceLimitErrorEvenWithWaitForResources() {
    // Only the two resource-limit error types are retried; any other error (even with
    // waitForResources enabled) is thrown on the first attempt.
    MockTransport backend =
        MockTransport.ofConstant(
            400, "{\"error\":{\"type\":\"invalid-input\",\"message\":\"bad input\"}}");
    assertThrows(
        ApifyApiException.class,
        () ->
            TestAsync.await(
                client(backend)
                    .actor("a1")
                    .start(null, new ActorStartOptions().waitForResources(true))));
    assertEquals(1, backend.calls, "a non-resource-limit error must not be retried");
  }

  @Test
  void startRetriesOnResourceLimitErrorUntilItStarts() {
    // The first attempt is rejected for lack of resources; the retry (bounded here to keep the test
    // fast) succeeds once resources free up, and the caller sees the created run, not the error.
    MockTransport backend =
        new MockTransport(
            List.of(
                MockTransport.ok(
                    400,
                    "{\"error\":{\"type\":\"concurrent-runs-limit-exceeded\",\"message\":\"too many"
                        + " runs\"}}"),
                MockTransport.ok(200, "{\"data\":{\"id\":\"run1\",\"status\":\"READY\"}}")));
    ActorRun run =
        TestAsync.await(
            client(backend).actor("a1").start(null, new ActorStartOptions().waitForResources(3L)));
    assertEquals("run1", run.getId());
    assertEquals(2, backend.calls, "one rejected attempt, then the retry that succeeds");
  }

  @Test
  void startGivesUpOnResourceLimitErrorOnceTheBoundIsExceeded() {
    // Resources never free up within the caller's bound, so the last resource-limit error is
    // eventually thrown rather than retrying forever.
    MockTransport backend =
        MockTransport.ofConstant(
            400,
            "{\"error\":{\"type\":\"actor-memory-limit-exceeded\",\"message\":\"not enough"
                + " memory\"}}");
    ApifyApiException ex =
        assertThrows(
            ApifyApiException.class,
            () ->
                TestAsync.await(
                    client(backend)
                        .actor("a1")
                        .start(null, new ActorStartOptions().waitForResources(1L))));
    assertEquals("actor-memory-limit-exceeded", ex.getType());
    assertTrue(backend.calls >= 2, "must have retried at least once before giving up");
  }

  @Test
  void logStreamThrowsOnNonSuccessStatus() {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(
        403, "{\"error\":{\"type\":\"insufficient-permissions\",\"message\":\"no\"}}");
    ApifyApiException ex =
        assertThrows(
            ApifyApiException.class, () -> TestAsync.await(client(backend).log("run1").stream()));
    assertEquals(403, ex.getStatusCode());
  }

  @Test
  void versionsIterateSingleFetchTerminatesAndDoesNotDuplicate() {
    // GET /v2/actors/{actorId}/versions is NOT offset/limit paginated: the server ignores `offset`
    // and returns the full {total, items} list on every request. `ofConstant` reproduces exactly
    // that (same non-empty page for every call). Draining the publisher must terminate and yield
    // each version once. Routing this endpoint through the offset/limit paging engine looped
    // forever (empty-page termination never triggers), so this pins the single-fetch behaviour. A
    // bounded timeout converts a termination regression (infinite pagination) into a clean test
    // failure instead of a hang.
    MockTransport backend =
        MockTransport.ofConstant(
            200,
            "{\"data\":{\"total\":3,\"items\":["
                + "{\"versionNumber\":\"0.1\"},"
                + "{\"versionNumber\":\"0.2\"},"
                + "{\"versionNumber\":\"0.3\"}]}}");
    List<ActorVersion> items =
        Publishers.collect(client(backend).actor("me/actor").versions().iterate(new ListOptions()))
            .orTimeout(5, TimeUnit.SECONDS)
            .join();
    List<String> yielded = items.stream().map(ActorVersion::getVersionNumber).toList();
    assertEquals(List.of("0.1", "0.2", "0.3"), yielded, "each version yielded once, in order");
    assertEquals(1, backend.calls, "non-paginated versions endpoint must be fetched exactly once");
  }

  @Test
  void versionsIterateHonorsTotalLimitCap() {
    MockTransport backend =
        MockTransport.ofConstant(
            200,
            "{\"data\":{\"total\":3,\"items\":["
                + "{\"versionNumber\":\"0.1\"},"
                + "{\"versionNumber\":\"0.2\"},"
                + "{\"versionNumber\":\"0.3\"}]}}");
    List<ActorVersion> items =
        Publishers.collect(
                client(backend).actor("me/actor").versions().iterate(new ListOptions().limit(2L)))
            .join();
    List<String> yielded = items.stream().map(ActorVersion::getVersionNumber).toList();
    assertEquals(List.of("0.1", "0.2"), yielded, "limit caps the number yielded");
  }

  @Test
  void scheduleGetLogDecodesEnvelopeArray() {
    MockTransport backend =
        MockTransport.ofConstant(
            200,
            "{\"data\":["
                + "{\"message\":\"Schedule invoked\",\"level\":\"INFO\",\"createdAt\":\"2019-03-26T12:28:00.370Z\"},"
                + "{\"message\":\"boom\",\"level\":\"ERROR\",\"createdAt\":\"2019-03-26T12:30:00.325Z\"}]}");
    List<ScheduleInvoked> log = client(backend).schedule("s1").getLog().join();
    assertEquals(2, log.size());
    assertEquals("Schedule invoked", log.get(0).getMessage());
    assertEquals("INFO", log.get(0).getLevel());
    assertTrue(backend.lastUrl.contains("schedules/s1/log"), backend.lastUrl);
  }

  @Test
  void scheduleGetLogThrowsNotFoundOn404() {
    MockTransport backend =
        MockTransport.ofConstant(
            404, "{\"error\":{\"type\":\"record-not-found\",\"message\":\"not found\"}}");
    assertThrows(
        CompletionException.class, () -> client(backend).schedule("missing").getLog().join());
  }

  @Test
  void datasetGetStatisticsThrowsNotFoundOn404InsteadOfEmpty() {
    MockTransport backend =
        MockTransport.ofConstant(
            404, "{\"error\":{\"type\":\"record-not-found\",\"message\":\"not found\"}}");
    CompletionException e =
        assertThrows(
            CompletionException.class,
            () -> client(backend).dataset("missing").getStatistics().join());
    assertTrue(e.getCause() instanceof NotFoundError);
  }

  @Test
  void taskGetInputThrowsNotFoundOn404() {
    MockTransport backend =
        MockTransport.ofConstant(
            404, "{\"error\":{\"type\":\"record-not-found\",\"message\":\"not found\"}}");
    CompletionException e =
        assertThrows(
            CompletionException.class, () -> client(backend).task("missing").getInput().join());
    assertTrue(e.getCause() instanceof NotFoundError);
  }

  @Test
  void taskGetInputReturnsRawJsonOnSuccess() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"foo\":\"bar\"}");
    var input = client(backend).task("t1").getInput().join();
    assertEquals("bar", input.get("foo").asString());
    assertTrue(backend.lastUrl.contains("actor-tasks/t1/input"), backend.lastUrl);
  }

  @Test
  void createItemsPublicUrlWithFormatSetsQueryParam() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"d1\"}}");
    String url =
        client(backend)
            .dataset("d1")
            .createItemsPublicUrl(new DatasetListItemsOptions(), null, DownloadItemsFormat.CSV)
            .join();
    assertTrue(url.contains("format=csv"), url);
  }

  @Test
  void createItemsPublicUrlRejectsAnInvalidExpiryBeforeAnyRequest() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"d1\"}}");
    var dataset = client(backend).dataset("d1");
    for (long expiresInSecs : new long[] {0L, -1L, Long.MAX_VALUE}) {
      assertThrows(
          IllegalArgumentException.class,
          () -> dataset.createItemsPublicUrl(new DatasetListItemsOptions(), expiresInSecs));
      assertThrows(
          IllegalArgumentException.class,
          () ->
              dataset.createItemsPublicUrl(
                  new DatasetListItemsOptions(), expiresInSecs, DownloadItemsFormat.CSV));
    }
    assertEquals(0, backend.calls, "an invalid expiresInSecs must fail before any request");
  }

  @Test
  void createItemsPublicUrlSignsAPrivateDatasetWithAPositiveExpiry() {
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"id\":\"d1\",\"urlSigningSecretKey\":\"secret\"}}");
    String url =
        client(backend)
            .dataset("d1")
            .createItemsPublicUrl(new DatasetListItemsOptions(), 3600L)
            .join();
    assertTrue(url.contains("signature="), url);
  }

  @Test
  void createItemsPublicUrlCountsTheValidityFromAfterTheLookup() {
    AtomicLong lookupDoneAt = new AtomicLong();
    MockTransport backend =
        MockTransport.ofRouter(
            request -> {
              try {
                Thread.sleep(300);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              lookupDoneAt.set(System.currentTimeMillis());
              return new MockTransport.Scripted(
                  200, "{\"data\":{\"id\":\"d1\",\"urlSigningSecretKey\":\"secret\"}}", null);
            });
    String url =
        client(backend)
            .dataset("d1")
            .createItemsPublicUrl(new DatasetListItemsOptions(), 60L)
            .join();
    String signature = url.substring(url.indexOf("signature=") + "signature=".length());
    String decoded = new String(Base64.getUrlDecoder().decode(signature), StandardCharsets.UTF_8);
    long expiresAt = Long.parseLong(decoded.split("\\.")[1]);
    assertTrue(expiresAt >= lookupDoneAt.get() + 60_000L, decoded + " signed before the lookup");
  }

  @Test
  void createItemsPublicUrlWithoutFormatOmitsQueryParam() {
    MockTransport backend = MockTransport.ofConstant(200, "{\"data\":{\"id\":\"d1\"}}");
    String url =
        client(backend)
            .dataset("d1")
            .createItemsPublicUrl(new DatasetListItemsOptions(), null)
            .join();
    assertFalse(url.contains("format="), url);
  }

  @Test
  void setRecordForwardsContentEncodingAndSkipsDoubleCompression() {
    MockTransport backend = MockTransport.ofConstant(200, "");
    // Larger than HttpClientCore's auto-compression threshold (1024 bytes) and trivially
    // compressible, so sending it verbatim (rather than gzipping it again) is what proves the
    // explicit header suppressed the client's own compression.
    byte[] precompressed = "a".repeat(2000).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    client(backend)
        .keyValueStore("s")
        .setRecord(
            "k",
            precompressed,
            "application/octet-stream",
            new SetRecordOptions().contentEncoding("gzip"))
        .join();
    assertEquals("gzip", backend.lastHeaders.firstValue("Content-Encoding").orElse(null));
    assertArrayEquals(precompressed, backend.lastBodyBytes);
  }

  @Test
  void setRecordRejectsBlankContentEncoding() {
    MockTransport backend = MockTransport.ofConstant(200, "");
    assertThrows(
        IllegalArgumentException.class,
        () ->
            client(backend)
                .keyValueStore("s")
                .setRecord(
                    "k",
                    new byte[] {1},
                    "application/octet-stream",
                    new SetRecordOptions().contentEncoding("  ")));
    assertEquals(0, backend.calls, "no request should be sent for a blank contentEncoding");
  }

  @Test
  void setRecordTrimsContentEncodingBeforeForwarding() {
    MockTransport backend = MockTransport.ofConstant(200, "");
    client(backend)
        .keyValueStore("s")
        .setRecord(
            "k",
            new byte[] {1},
            "application/octet-stream",
            new SetRecordOptions().contentEncoding("  gzip  "))
        .join();
    assertEquals(
        "gzip",
        backend.lastHeaders.firstValue("Content-Encoding").orElse(null),
        "the header value must be trimmed");
  }

  @Test
  void streamItemsResolvesToReadableStreamOfExport() throws java.io.IOException {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, "a;b\n1;2\n");
    java.io.InputStream stream =
        TestAsync.await(
            client(backend)
                .dataset("d1")
                .streamItems(DownloadItemsFormat.CSV, new DatasetDownloadOptions()));
    byte[] bytes = stream.readAllBytes();
    assertEquals("a;b\n1;2\n", new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
    assertTrue(backend.lastUrl.contains("format=csv"), backend.lastUrl);
  }

  @Test
  void streamItemsThrowsOnNonSuccessStatus() {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(404, "{\"error\":{\"type\":\"record-not-found\",\"message\":\"no\"}}");
    ApifyApiException ex =
        assertThrows(
            ApifyApiException.class,
            () ->
                TestAsync.await(
                    client(backend)
                        .dataset("d1")
                        .streamItems(DownloadItemsFormat.JSON, new DatasetDownloadOptions())));
    assertEquals(404, ex.getStatusCode());
  }

  @Test
  void streamItemsRetriesARetryableStatusUntilTheHeadersArrive() throws java.io.IOException {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(503, "{\"error\":{\"type\":\"x\",\"message\":\"busy\"}}");
    backend.scriptStream(200, "a;b\n1;2\n");
    java.io.InputStream stream =
        TestAsync.await(
            client(backend, 2)
                .dataset("d1")
                .streamItems(DownloadItemsFormat.CSV, new DatasetDownloadOptions()));
    assertEquals(
        "a;b\n1;2\n", new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    assertEquals(2, backend.calls, "the 503 is retried");
  }

  @Test
  void logStreamRetriesARetryableStatusUntilTheHeadersArrive() throws java.io.IOException {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(503, "{\"error\":{\"type\":\"x\",\"message\":\"busy\"}}");
    backend.scriptStream(200, "log line\n");
    java.io.InputStream stream = TestAsync.await(client(backend, 2).run("r1").log().stream());
    assertEquals(
        "log line\n", new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    assertEquals(2, backend.calls, "the 503 is retried");
  }

  @Test
  void logGetAsBytesReturnsRawBytes() {
    MockTransport backend = MockTransport.ofConstant(200, "log line 1\nlog line 2\n");
    byte[] bytes = client(backend).log("l1").getAsBytes().join().orElseThrow();
    assertEquals(
        "log line 1\nlog line 2\n", new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
  }
}
