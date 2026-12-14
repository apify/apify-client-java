package com.apify.client.dataset;

import com.apify.client.StorageListOptions;
import com.apify.client.internal.AbstractCollectionClient;
import com.apify.client.internal.ApiPaths;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.ResourceContext;
import java.util.concurrent.CompletableFuture;

/** A client for the dataset collection ({@code GET/POST /v2/datasets}). */
public final class DatasetCollectionClient
    extends AbstractCollectionClient<Dataset, StorageListOptions> {

  /**
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public DatasetCollectionClient(HttpClientCore http, String baseUrl) {
    super(
        ResourceContext.collection(http, baseUrl, ApiPaths.DATASETS),
        Dataset.class,
        StorageListOptions::new);
  }

  /**
   * Gets the dataset with the given name, creating it if it does not exist. An empty/{@code null}
   * name creates a new unnamed dataset.
   */
  public CompletableFuture<Dataset> getOrCreate(String name) {
    return getOrCreate(name, null);
  }

  /**
   * Gets the dataset with the given name, creating it if it does not exist, applying the given
   * {@code schema} on creation. A {@code null} schema behaves like {@link #getOrCreate(String)}.
   */
  public CompletableFuture<Dataset> getOrCreate(String name, Object schema) {
    return ctx.getOrCreateNamedWithSchema(name, schema, Dataset.class);
  }
}
