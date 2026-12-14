package com.apify.client.store;

import com.apify.client.internal.QueryParams;

/**
 * Options for searching Apify Store ({@code GET /v2/store} with a {@code search} query). The API
 * ranks the results by relevance and returns them as a single page of at most 100 Actors, so there
 * is no {@code offset}. Narrow a search with {@link #category(String)}, {@link #username(String)},
 * or {@link #pricingModel(String)}.
 */
public final class StoreSearchOptions extends StoreFilterOptions<StoreSearchOptions> {
  private final String search;
  private Long limit;

  /**
   * Creates the options of a search.
   *
   * @param search text to search for
   * @throws IllegalArgumentException if {@code search} is {@code null} or empty, since the API
   *     answers an empty query with the Store listing
   */
  public StoreSearchOptions(String search) {
    if (search == null || search.isEmpty()) {
      throw new IllegalArgumentException("search must not be empty");
    }
    this.search = search;
  }

  @Override
  StoreSearchOptions self() {
    return this;
  }

  /**
   * Maximum number of Actors to return. The API returns at most {@code 100} Actors for a search,
   * which is also the default, and reduces a larger value to {@code 100}. With {@link
   * #includeInputSchema(Boolean)}, the default is {@code 10} and a larger value is rejected.
   *
   * @throws IllegalArgumentException if {@code limit} is not positive
   */
  public StoreSearchOptions limit(Long limit) {
    if (limit != null && limit <= 0) {
      throw new IllegalArgumentException("limit must be positive");
    }
    this.limit = limit;
    return this;
  }

  /** Applies the query, the limit, and every filter as query parameters. */
  void apply(QueryParams q) {
    q.addString("search", search).addLong("limit", limit);
    applyStoreFilters(q);
  }
}
