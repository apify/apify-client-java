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
   * Filter Actors by pricing model: {@code FREE}, {@code PRICE_PER_DATASET_ITEM}, or {@code
   * PAY_PER_EVENT}.
   */
  public T pricingModel(String pricingModel) {
    this.pricingModel = pricingModel;
    return self();
  }

  /**
   * By default, the API leaves out Actors that are not safe to run automatically, such as Actors of
   * developers who have not passed identity verification, or full-permission Actors without a large
   * user base. If {@code true}, it skips that safety filter and includes them.
   */
  public T includeUnrunnableActors(Boolean includeUnrunnableActors) {
    this.includeUnrunnableActors = includeUnrunnableActors;
    return self();
  }

  /**
   * The shape of the response: {@code full} (the default) returns every field, and {@code agent}
   * returns a reduced field set for LLM consumers ({@code id}, {@code title}, {@code name}, {@code
   * username}, {@code description}, {@code notice}, {@code badge}, {@code categories}, and minimal
   * {@code stats}), so the other getters of {@link ActorStoreListItem} return {@code null}.
   */
  public T responseFormat(String responseFormat) {
    this.responseFormat = responseFormat;
    return self();
  }

  /**
   * Include a compact {@code inputSchema} (property types and required properties only) of each
   * Actor's default build in the results, available through {@code ActorStoreListItem#getExtra()}.
   * With this flag the API defaults {@code limit} to {@code 10} and rejects a larger value with a
   * {@code 400} error.
   */
  public T includeInputSchema(Boolean includeInputSchema) {
    this.includeInputSchema = includeInputSchema;
    return self();
  }

  /**
   * Applies every filter as a query parameter.
   *
   * @deprecated Internal helper that takes a type outside the public API. It will be removed in a
   *     future major version.
   */
  @Deprecated(forRemoval = true)
  public void applyFilters(QueryParams q) {
    applyStoreFilters(q);
  }

  /** Applies every filter as a query parameter; the non-deprecated path for this package. */
  void applyStoreFilters(QueryParams q) {
    q.addString("category", category)
        .addString("username", username)
        .addString("pricingModel", pricingModel)
        .addBool("includeUnrunnableActors", includeUnrunnableActors)
        .addString("responseFormat", responseFormat)
        .addBool("includeInputSchema", includeInputSchema);
  }
}
