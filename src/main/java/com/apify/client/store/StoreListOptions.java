package com.apify.client.store;

import com.apify.client.internal.ListOptionsLike;
import com.apify.client.internal.QueryParams;

/**
 * Options for listing/iterating Apify Store ({@code GET /v2/store}). The Actors come in Store
 * order, which the API has no option to change. To find Actors by a text query, use {@link
 * StoreSearchOptions} with {@link StoreCollectionClient#search(StoreSearchOptions)}.
 */
public final class StoreListOptions extends StoreFilterOptions<StoreListOptions>
    implements ListOptionsLike {
  private Long offset;
  private Long limit;

  @Override
  StoreListOptions self() {
    return this;
  }

  /** Number of Actors to skip. */
  public StoreListOptions offset(Long offset) {
    this.offset = offset;
    return this;
  }

  /**
   * Maximum number of Actors to return. The API default and maximum is {@code 1000}; with {@link
   * #includeInputSchema(Boolean)} the default is {@code 10} and a larger value is rejected. Sent
   * verbatim by {@code list(...)} (so {@code 0} returns zero Actors); in {@code iterate(...)} a
   * non-positive/zero {@code limit} means "no cap" (all).
   */
  public StoreListOptions limit(Long limit) {
    this.limit = limit;
    return this;
  }

  @Override
  public Long limitValue() {
    return limit;
  }

  @Override
  public Long offsetValue() {
    return offset;
  }

  /**
   * @deprecated Internal helper that takes a type outside the public API. It will be removed in a
   *     future major version.
   */
  @Override
  @Deprecated(forRemoval = true)
  public void apply(QueryParams q) {
    q.addLong("offset", offset).addLong("limit", limit);
    applyStoreFilters(q);
  }
}
