package com.apify.client.dataset;

import com.apify.client.PaginationList;
import com.apify.client.http.ApiResponse;
import com.apify.client.http.Timeout;
import com.apify.client.internal.ApiPaths;
import com.apify.client.internal.AsyncPaginatedPublisher;
import com.apify.client.internal.Extras;
import com.apify.client.internal.HttpClientCore;
import com.apify.client.internal.Json;
import com.apify.client.internal.QueryParams;
import com.apify.client.internal.ResourceContext;
import com.apify.client.internal.Signatures;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;

/** A client for a specific dataset (and run-nested variants). */
public final class DatasetClient {

  /** Header reporting the total number of items available (not just in this page). */
  private static final String HEADER_PAGINATION_TOTAL = "X-Apify-Pagination-Total";

  /** Header reporting the offset this page started at. */
  private static final String HEADER_PAGINATION_OFFSET = "X-Apify-Pagination-Offset";

  /** Header reporting the effective page size limit applied to this page. */
  private static final String HEADER_PAGINATION_LIMIT = "X-Apify-Pagination-Limit";

  /**
   * Header reporting the number of rows the API scanned to produce this page, before any item-level
   * filtering ({@code clean}/{@code skipEmpty}/{@code skipHidden}) is applied. Absent on older API
   * responses; see {@link PaginationList#getCount()}.
   */
  private static final String HEADER_PAGINATION_COUNT = "X-Apify-Pagination-Count";

  private final HttpClientCore http;
  private final ResourceContext ctx;

  /**
   * Creates a client for a dataset addressed by ID or name, reached only through the API host.
   *
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public DatasetClient(HttpClientCore http, String baseUrl, String id) {
    this(http, ResourceContext.single(http, baseUrl, ApiPaths.DATASETS, id));
  }

  /**
   * Creates a client for a dataset addressed by ID or name, whose {@code createItemsPublicUrl}
   * builds URLs against {@code publicBaseUrl} instead of {@code baseUrl}.
   *
   * @deprecated Internal constructor that takes a type outside the public API; obtain clients from
   *     {@link com.apify.client.ApifyClient} instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public DatasetClient(HttpClientCore http, String baseUrl, String id, String publicBaseUrl) {
    this(
        http,
        ResourceContext.single(http, baseUrl, ApiPaths.DATASETS, id)
            .withPublicOrigin(publicBaseUrl));
  }

  private DatasetClient(HttpClientCore http, ResourceContext ctx) {
    this.http = http;
    this.ctx = ctx;
  }

  /**
   * Creates a dataset client for a run's default dataset (nested path only, no ID).
   *
   * @deprecated Internal factory that takes a type outside the public API; obtain clients from the
   *     parent client instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public static DatasetClient nested(HttpClientCore http, String base, String subPath) {
    return nested(http, base, subPath, null);
  }

  /**
   * As {@link #nested(HttpClientCore, String, String)} but inheriting parent query params.
   *
   * @deprecated Internal factory that takes a type outside the public API; obtain clients from the
   *     parent client instead. It will be removed in a future major version.
   */
  @Deprecated(forRemoval = true)
  public static DatasetClient nested(
      HttpClientCore http, String base, String subPath, QueryParams inherited) {
    return new DatasetClient(
        http, ResourceContext.nestedCollection(http, base, subPath, inherited));
  }

  /**
   * Fetches the dataset metadata, or empty if it does not exist.
   *
   * <p>On a client reached through a run/task without an explicit dataset id (e.g. {@code
   * run.dataset()}), a 404 is ambiguous between "the run is gone" and "the run has no dataset", so
   * it throws {@link com.apify.client.http.NotFoundError} instead of resolving to empty.
   */
  public CompletableFuture<Optional<Dataset>> get() {
    return ctx.getResourceUnlessAmbiguous("", new QueryParams(), Dataset.class);
  }

  /** Updates the dataset metadata (e.g. name, title) and returns the updated object. */
  public CompletableFuture<Dataset> update(Object newFields) {
    return ctx.updateResource("", newFields, Dataset.class);
  }

  /**
   * Deletes the dataset. See {@link #get()} for why a client without an explicit dataset id throws
   * on a 404 instead of treating it as a no-op.
   */
  public CompletableFuture<Void> delete() {
    return ctx.deleteResourceUnlessAmbiguous("");
  }

  /**
   * Lists items from the dataset, decoding each into a generic {@link JsonNode}. For typed decoding
   * use {@link #listItems(DatasetListItemsOptions, Class)}.
   */
  public CompletableFuture<PaginationList<JsonNode>> listItems(DatasetListItemsOptions options) {
    return listItems(options, JsonNode.class);
  }

  /**
   * Lists items from the dataset, decoding each item into {@code itemClass}.
   *
   * <p>The dataset items endpoint returns a bare JSON array (not a data envelope) and reports
   * pagination via {@code X-Apify-Pagination-*} headers, surfaced in the returned {@link
   * PaginationList}.
   */
  public <T> CompletableFuture<PaginationList<T>> listItems(
      DatasetListItemsOptions options, Class<T> itemClass) {
    QueryParams params = new QueryParams();
    options.apply(params);
    return fetchItemsPage(params, options.descValue(), itemClass);
  }

  /**
   * Returns a lazy, backpressure-aware publisher over the dataset's items, decoding each into a
   * generic {@link JsonNode}. For typed decoding use {@link #iterateItems(DatasetListItemsOptions,
   * Long, Class)}.
   */
  public Flow.Publisher<JsonNode> iterateItems(DatasetListItemsOptions options, Long chunkSize) {
    return iterateItems(options, chunkSize, JsonNode.class);
  }

  /** As {@link #iterateItems(DatasetListItemsOptions, Long)} with the server-default page size. */
  public Flow.Publisher<JsonNode> iterateItems(DatasetListItemsOptions options) {
    return iterateItems(options, null, JsonNode.class);
  }

  /**
   * Returns a lazy, backpressure-aware publisher over the dataset's items, decoding each into
   * {@code itemClass}, fetching pages on demand. The options' {@code limit} caps the total number
   * of dataset <em>rows</em> read ({@code null} or non-positive = all); {@code chunkSize} is the
   * per-request page size ({@code null} = server default).
   *
   * <p>A server-side item filter ({@code skipEmpty}, {@code skipHidden}, {@code clean}, {@code
   * simplified}) or {@code unwind} can make a page return fewer or more items than the rows it
   * covers, so the iterator advances by {@link PaginationList#getCount()} rather than by the items
   * returned: it never repeats rows, skips rows, or ends early.
   *
   * <p>Without {@code chunkSize}, each request gets the API's default page size, capped by the
   * remaining {@code limit}. Dataset items have no default limit, so iterating without {@code
   * chunkSize} loads the whole dataset, or all {@code limit} rows, in one response. Pass {@code
   * chunkSize} to iterate a large dataset.
   */
  public <T> Flow.Publisher<T> iterateItems(
      DatasetListItemsOptions options, Long chunkSize, Class<T> itemClass) {
    DatasetListItemsOptions opts = options != null ? options : new DatasetListItemsOptions();
    // Snapshot the filters/offset/limit/desc once so mutating the options mid-iteration cannot
    // leak.
    QueryParams filters = new QueryParams();
    opts.applyFilters(filters);
    Boolean desc = opts.descValue();
    return new AsyncPaginatedPublisher<>(
        opts.limitValue(),
        chunkSize,
        opts.offsetValue(),
        (offset, pageLimit) -> {
          QueryParams p = new QueryParams().addLong("offset", offset).addLong("limit", pageLimit);
          p.extend(filters);
          return fetchItemsPage(p, desc, itemClass);
        });
  }

  /**
   * Fetches a single page of dataset items for the already-built query {@code params}. The dataset
   * items endpoint returns a bare JSON array (not a data envelope) and reports pagination via
   * {@code X-Apify-Pagination-*} headers, surfaced in the returned {@link PaginationList}.
   */
  private <T> CompletableFuture<PaginationList<T>> fetchItemsPage(
      QueryParams params, Boolean desc, Class<T> itemClass) {
    String url = ctx.mergedParams(params).applyToUrl(ctx.subUrl("items"));
    return http.call("GET", url, null, "", Timeout.LONG)
        .thenApply(
            resp -> {
              JavaType listType = Json.parametric(List.class, Json.type(itemClass));
              List<T> items = Json.parse(resp.body(), listType);
              long returned = items.size();
              Long scanned = headerLongOrNull(resp, HEADER_PAGINATION_COUNT);

              PaginationList<T> result = new PaginationList<>();
              result.setItems(items);
              // See PaginationList#getCount for why the header alone is not the count.
              result.setCount(Math.max(scanned == null ? 0 : scanned, returned));
              result.setTotal(headerLong(resp, HEADER_PAGINATION_TOTAL, returned));
              result.setOffset(headerLong(resp, HEADER_PAGINATION_OFFSET, 0));
              result.setLimit(headerLong(resp, HEADER_PAGINATION_LIMIT, returned));
              setScannedCountCompat(result, scanned);
              if (desc != null) {
                result.setDesc(desc);
              }
              return result;
            });
  }

  /**
   * Keeps filling the deprecated scanned-rows value so callers that still read {@link
   * PaginationList#getScannedCount()} get it until it is removed.
   */
  @SuppressWarnings("deprecation")
  private static void setScannedCountCompat(PaginationList<?> page, Long scanned) {
    page.setScannedCount(scanned);
  }

  /**
   * Downloads dataset items serialized in the given format, returning the raw bytes. Unlike {@link
   * #listItems} (parsed items), this returns the items already serialized to JSON, CSV, XLSX, XML,
   * RSS or HTML, which is useful for exporting.
   */
  public CompletableFuture<byte[]> downloadItems(
      DownloadItemsFormat format, DatasetDownloadOptions options) {
    String url = itemsUrl(format, options);
    return http.call("GET", url, null, "", Timeout.LONG).thenApply(ApiResponse::body);
  }

  /**
   * As {@link #downloadItems}, but resolves to the response body as a live {@link InputStream}
   * instead of fully buffering it, so a large export can be processed in chunks without holding all
   * of it in memory. The caller is responsible for closing the returned stream (or reading it to
   * the end). The request is retried like any other, until the response headers arrive; an error
   * status that is not retried, or the last one once the retries run out, is read to completion and
   * thrown as an {@link com.apify.client.http.ApifyApiException}. A failure while reading the body
   * is not retried.
   */
  public CompletableFuture<InputStream> streamItems(
      DownloadItemsFormat format, DatasetDownloadOptions options) {
    return http.streamOrThrow(itemsUrl(format, options));
  }

  /**
   * Builds the export URL shared by {@link #downloadItems} and {@link #streamItems}: the {@code
   * items} sub-path with {@code format} and the given options applied as query params.
   */
  private String itemsUrl(DownloadItemsFormat format, DatasetDownloadOptions options) {
    QueryParams params = new QueryParams();
    params.addString("format", format.wireValue());
    options.apply(params);
    return ctx.mergedParams(params).applyToUrl(ctx.subUrl("items"));
  }

  /**
   * Pushes one or more items to the dataset. The API accepts only a JSON object or an array of
   * objects, so {@code items} must be one of:
   *
   * <ul>
   *   <li>a single item that serializes to a JSON object (a {@link java.util.Map}, a POJO, a {@link
   *       JsonNode} object, ...);
   *   <li>an array or {@link java.util.Collection} of such items;
   *   <li>a {@link String} that already is the JSON serialization of either; it is sent as it is.
   * </ul>
   *
   * Anything else (a plain string, a number, an array of strings, ...) is rejected with an {@link
   * IllegalArgumentException} before a request is sent, since the API would reject it anyway. A
   * push that times out is not retried, so the items cannot be stored twice.
   */
  public CompletableFuture<Void> pushItems(Object items) {
    byte[] body = items instanceof String json ? serializedItems(json) : serializedItems(items);
    // mergedParams applies pinned run filters, so a lastRun(...).dataset() client writes to the
    // same dataset it reads.
    String url = ctx.mergedParams(new QueryParams()).applyToUrl(ctx.subUrl("items"));
    return http.call(
            "POST", url, body, ResourceContext.CONTENT_TYPE_JSON_CHARSET, Timeout.MEDIUM, true)
        .thenApply(resp -> null);
  }

  /** Validates a pre-serialized {@code pushItems} payload and returns its bytes unchanged. */
  private static byte[] serializedItems(String json) {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    JsonNode tree;
    try {
      tree = Json.parse(bytes, JsonNode.class);
    } catch (RuntimeException e) {
      throw new IllegalArgumentException(
          "pushItems: a String must be the JSON serialization of an item or an array of items", e);
    }
    requireItemShape(tree);
    return bytes;
  }

  /** Serializes a {@code pushItems} payload after checking that it has an accepted shape. */
  private static byte[] serializedItems(Object items) {
    JsonNode tree = items == null ? null : Json.toTree(items);
    requireItemShape(tree);
    return Json.toBytes(tree);
  }

  private static void requireItemShape(JsonNode tree) {
    boolean valid = tree != null && (tree.isObject() || isArrayOfObjects(tree));
    if (!valid) {
      throw new IllegalArgumentException(
          "pushItems: items must be a JSON object or an array of JSON objects");
    }
  }

  private static boolean isArrayOfObjects(JsonNode tree) {
    if (!tree.isArray()) {
      return false;
    }
    for (JsonNode element : tree) {
      if (!element.isObject()) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns statistical information about the dataset.
   *
   * <p>A 404 throws {@link com.apify.client.http.NotFoundError} rather than resolving to empty:
   * unlike {@link #get()}, there is no meaningful "statistics are absent" state distinct from "the
   * dataset is gone", so a missing dataset is reported as a failure here too.
   */
  public CompletableFuture<JsonNode> getStatistics() {
    return ctx.getResourceRequired("statistics", new QueryParams(), JsonNode.class, Timeout.SHORT);
  }

  /**
   * Builds a public URL for downloading this dataset's items.
   *
   * <p>It fetches the dataset, and if the dataset exposes a URL-signing secret key (i.e. it is
   * private), appends an HMAC-SHA256 signature so the URL grants access without an API token.
   * {@code expiresInSecs} optionally bounds the validity of a signed URL ({@code null} for
   * non-expiring); it must be positive and at most 4611686018427387. The URL is built from the
   * configured public base URL.
   *
   * <p>The URL grants read access to the whole dataset until it expires. The signature covers only
   * the dataset, not {@code options}: they set the default shape of the response, and anyone
   * holding the URL can change or drop them.
   *
   * @throws IllegalArgumentException before any request is sent, if {@code expiresInSecs} is not
   *     {@code null} and is not positive or exceeds that maximum
   */
  public CompletableFuture<String> createItemsPublicUrl(
      DatasetListItemsOptions options, Long expiresInSecs) {
    return createItemsPublicUrl(options, expiresInSecs, null);
  }

  /**
   * As {@link #createItemsPublicUrl(DatasetListItemsOptions, Long)}, additionally setting the
   * {@code format} the URL serves items in (e.g. {@code csv}, {@code xml}); {@code null} leaves it
   * unset, which the API serves as {@code json}.
   */
  public CompletableFuture<String> createItemsPublicUrl(
      DatasetListItemsOptions options, Long expiresInSecs, DownloadItemsFormat format) {
    Signatures.requireValidExpiresInSecs(expiresInSecs);
    QueryParams params = new QueryParams();
    options.apply(params);
    if (format != null) {
      params.addString("format", format.wireValue());
    }
    return get()
        .thenApply(
            dataset -> {
              if (dataset.isPresent()) {
                String secret =
                    Extras.extractString(dataset.get().getExtra(), "urlSigningSecretKey");
                if (secret != null) {
                  String sig =
                      Signatures.signStorageContent(secret, dataset.get().getId(), expiresInSecs);
                  params.addString("signature", sig);
                }
              }
              // The public URL is the resource path, the explicit options and the signature of the
              // resolved dataset id. Seeded filters are not carried, so a last-run client keeps the
              // unpinned ".../runs/last/dataset" path; see docs/storages.md.
              return params.applyToUrl(ctx.publicUrl("items"));
            });
  }

  private static long headerLong(ApiResponse resp, String name, long fallback) {
    return resp.headers().firstValueAsLong(name).orElse(fallback);
  }

  /**
   * As {@link #headerLong}, but returns {@code null} (rather than a fallback value) when the header
   * is absent, which {@link PaginationList#getScannedCount()} reports as {@code null}.
   */
  private static Long headerLongOrNull(ApiResponse resp, String name) {
    var value = resp.headers().firstValueAsLong(name);
    return value.isPresent() ? value.getAsLong() : null;
  }
}
