package com.apify.client.store;

import java.util.List;

/**
 * The single page of results that {@link StoreCollectionClient#search(StoreSearchOptions)}
 * completes with.
 *
 * <p>The API fills the pagination fields of a search response with the number of Actors returned
 * and a zero offset, whatever the query matches, so they would read as the number of matches and a
 * position to continue from. They are left out.
 */
public final class StoreSearchResult {
  private final List<ActorStoreListItem> items;
  private final long limit;

  StoreSearchResult(List<ActorStoreListItem> items, long limit) {
    this.items = List.copyOf(items);
    this.limit = limit;
  }

  /** The Actors matching the query, best match first. */
  public List<ActorStoreListItem> getItems() {
    return items;
  }

  /**
   * The maximum number of Actors the API allowed in this result: the requested {@code limit}, or
   * the API's maximum when no limit or a larger one was requested. With {@code getItems().size()}
   * equal to it, more Actors may match the query than were returned.
   */
  public long getLimit() {
    return limit;
  }
}
