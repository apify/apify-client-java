package com.apify.client.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.apify.client.ApifyClient;
import com.apify.client.store.ActorStoreListItem;
import com.apify.client.store.StoreListOptions;
import com.apify.client.store.StoreSearchOptions;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class StoreIntegrationTest extends IntegrationBase {

  @Test
  void listStore() {
    ApifyClient client = requireClient();
    var page = client.store().list(new StoreListOptions().limit(5L)).join();
    assertTrue(page.getItems().size() <= 5);
  }

  @Test
  void listStoreItemsCarryTheStoreStats() {
    ApifyClient client = requireClient();
    var page = client.store().list(new StoreListOptions().limit(5L)).join();
    assertFalse(page.getItems().isEmpty());
    assertTrue(
        page.getItems().stream()
            .allMatch(item -> item.getStats() != null && item.getStats().getTotalUsers() != null),
        "every listed Actor has stats.totalUsers");
  }

  @Test
  void searchReturnsTheBestMatchesAsOnePage() {
    ApifyClient client = requireClient();
    var result = client.store().search(new StoreSearchOptions("web scraper").limit(5L)).join();
    // The public Store holds thousands of scrapers, so the page is always full.
    assertEquals(5, result.getItems().size());
    assertEquals(5, result.getLimit());
    assertTrue(
        result.getItems().stream()
            .allMatch(item -> item.getId() != null && item.getUsername() != null));
  }

  @Test
  void searchReturnsAtMostOneHundredActors() {
    ApifyClient client = requireClient();
    var byDefault = client.store().search(new StoreSearchOptions("scraper")).join();
    var large = client.store().search(new StoreSearchOptions("scraper").limit(1000L)).join();
    assertEquals(100, byDefault.getLimit());
    assertEquals(100, byDefault.getItems().size());
    assertEquals(100, large.getLimit());
    assertEquals(100, large.getItems().size());
  }

  @Test
  void searchForAQueryThatMatchesNothingReturnsNoActors() {
    ApifyClient client = requireClient();
    var result = client.store().search(new StoreSearchOptions("qzxjvkwpqzxjvkwp")).join();
    assertTrue(result.getItems().isEmpty());
  }

  @Test
  void searchFiltersByUsername() {
    ApifyClient client = requireClient();
    var result =
        client
            .store()
            .search(new StoreSearchOptions("scraper").limit(10L).username("apify"))
            .join();
    assertFalse(result.getItems().isEmpty());
    assertTrue(result.getItems().stream().allMatch(item -> "apify".equals(item.getUsername())));
  }

  @Test
  void listStoreWithInputSchema() {
    ApifyClient client = requireClient();
    // With includeInputSchema the API defaults limit to (and caps it at) 10.
    var page =
        client.store().list(new StoreListOptions().includeInputSchema(true).limit(3L)).join();
    assertTrue(page.getItems().size() <= 3);
    assertTrue(
        page.getItems().stream().allMatch(item -> item.getExtra().containsKey("inputSchema")),
        "every listed Actor carries its compact inputSchema");
  }

  @Test
  void iterateStore() {
    ApifyClient client = requireClient();
    // Requests items one at a time (real backpressure) and stops once at least 12 have been seen,
    // without ever asking the publisher for more than that - unlike Publishers.collect(...), which
    // would drain the whole (large, shared) Store collection.
    AtomicInteger count = new AtomicInteger();
    Flow.Publisher<ActorStoreListItem> publisher =
        client.store().iterate(new StoreListOptions().limit(20L), 5L);
    CompletableFuture<Void> done = new CompletableFuture<>();
    publisher.subscribe(
        new Flow.Subscriber<>() {
          private Flow.Subscription subscription;

          @Override
          public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
          }

          @Override
          public void onNext(ActorStoreListItem item) {
            assertTrue(item.getId() != null && !item.getId().isEmpty());
            if (count.incrementAndGet() >= 12) {
              subscription.cancel();
              done.complete(null);
            } else {
              subscription.request(1);
            }
          }

          @Override
          public void onError(Throwable throwable) {
            done.completeExceptionally(throwable);
          }

          @Override
          public void onComplete() {
            done.complete(null);
          }
        });
    done.join();
    assertTrue(
        count.get() >= 12, "expected to iterate at least 12 store actors, got " + count.get());
  }
}
