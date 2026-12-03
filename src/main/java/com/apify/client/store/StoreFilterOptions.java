package com.apify.client.store;

import com.apify.client.internal.QueryParams;

/**
 * Filters shared by {@link StoreListOptions} (browsing the Store) and {@link StoreSearchOptions}
 * (searching it).
 *
 * @param <T> the concrete options type, returned by every setter so calls can be chained
 */
public abstract class StoreFilterOptions<T extends StoreFilterOptions<T>> {
  private String category;
  private String username;
  private String pricingModel;
  private Boolean includeUnrunnableActors;
  private Boolean allowsAgenticUsers;
  private String responseFormat;
  private Boolean includeInputSchema;

  /** The concrete options object, for chaining. */
  abstract T self();

  /**
   * Filter Actors by category. Accepts one or more category IDs (e.g. {@code "AI_AND_ML"}),
   * separated by commas and case-insensitive; an Actor must match all of them. Legacy keys such as
   * {@code social_media} are still accepted, and an unknown category fails with a {@code 400}
   * error.
   */
  public T category(String category) {
    this.category = category;
    return self();
  }

  /** Filter Actors by owner username. */
  public T username(String username) {
    this.username = username;
    return self();
  }

  /**
   * Filter Actors by pricing model ({@code FREE}, {@code PRICE_PER_DATASET_ITEM}, {@code
   * PAY_PER_EVENT}). The rental model ({@code FLAT_PRICE_PER_MONTH}) is deprecated and no longer
   * supported, so it is no longer documented as a filter value and matches no Actors.
   */
  public T pricingModel(String pricingModel) {
    this.pricingModel = pricingModel;
    return self();
  }

  /** Include Actors the current user cannot run. */
  public T includeUnrunnableActors(Boolean includeUnrunnableActors) {
    this.includeUnrunnableActors = includeUnrunnableActors;
    return self();
  }

  /** Filter to Actors that allow agentic users. */
  public T allowsAgenticUsers(Boolean allowsAgenticUsers) {
    this.allowsAgenticUsers = allowsAgenticUsers;
    return self();
  }

  /** The response format ({@code full}, {@code agent}). */
  public T responseFormat(String responseFormat) {
    this.responseFormat = responseFormat;
    return self();
  }

  /**
   * Include a compact {@code inputSchema} (property types and required properties only) of each
   * Actor's default build in the results, available through {@code ActorStoreListItem#getExtra()}.
   * With this flag the API defaults {@code limit} to, and caps it at, {@code 10}.
   */
  public T includeInputSchema(Boolean includeInputSchema) {
    this.includeInputSchema = includeInputSchema;
    return self();
  }

  /** Applies every filter as a query parameter. */
  public void applyFilters(QueryParams q) {
    q.addString("category", category)
        .addString("username", username)
        .addString("pricingModel", pricingModel)
        .addBool("includeUnrunnableActors", includeUnrunnableActors)
        .addBool("allowsAgenticUsers", allowsAgenticUsers)
        .addString("responseFormat", responseFormat)
        .addBool("includeInputSchema", includeInputSchema);
  }
}
