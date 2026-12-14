package com.apify.client.store;

import com.apify.client.internal.AbstractCollectionClient;
import com.apify.client.internal.ApiPaths;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.QueryParams;
import com.apify.client.internal.ResourceContext;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * A client for browsing and searching Apify Store ({@code GET /v2/store}). The API serves it in two
 * ways, and this client has one method for each: {@code list} and {@code iterate} browse the whole
 * Store in Store order, page by page, and {@link #search(StoreSearchOptions)} returns the Actors
 * that match a query best, as a single page.
 */
public final class StoreCollectionClient
    extends AbstractCollectionClient<ActorStoreListItem, StoreListOptions> {

  /**
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public StoreCollectionClient(HttpClientCore http, String baseUrl) {
    super(
        ResourceContext.collection(http, baseUrl, ApiPaths.STORE),
        ActorStoreListItem.class,
        StoreListOptions::new);
  }

  /**
   * Searches Apify Store and completes with the Actors that match the query best, ordered by
   * relevance.
   *
   * <p>The API answers a search with a single page of at most 100 Actors. There is no next page and
   * no way to skip results, and the API does not report how many Actors match the query in total. A
   * result holding as many Actors as {@link StoreSearchResult#getLimit()} can therefore be cut off:
   * narrow it down with a more specific query or with the {@code category}, {@code username}, and
   * {@code pricingModel} options. To go through the whole Store, use {@code list} or {@code
   * iterate}.
   *
   * @param options the query, the filters, and the number of results
   * @throws NullPointerException if {@code options} is {@code null}
   */
  public CompletableFuture<StoreSearchResult> search(StoreSearchOptions options) {
    Objects.requireNonNull(options, "options");
    QueryParams params = new QueryParams();
    options.apply(params);
    return listWithParams(params)
        .thenApply(page -> new StoreSearchResult(page.getItems(), page.getLimit()));
  }
}
