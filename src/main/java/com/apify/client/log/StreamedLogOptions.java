package com.apify.client.log;

import com.apify.client.run.RunClient;
import java.time.Instant;
import java.util.function.Consumer;

/**
 * Configures {@link RunClient#getStreamedLog(StreamedLogOptions)} log redirection.
 *
 * <p>Sets the destination ({@code toLog}) and the time from which messages are redirected ({@code
 * since}).
 */
public final class StreamedLogOptions {

  private Consumer<String> toLog;
  private String prefix;
  private Instant since;

  /**
   * Destination for redirected log messages. Each complete log message is passed to the consumer.
   * When left unset, messages go to an SLF4J {@code Logger} at {@code INFO} level with an
   * auto-built per-run prefix.
   */
  public StreamedLogOptions toLog(Consumer<String> toLog) {
    this.toLog = toLog;
    return this;
  }

  /**
   * Prefix prepended to each message by the default destination logger. Ignored when a custom
   * {@link #toLog(Consumer)} destination is set. When unset, a per-run prefix (Actor name and run
   * id) is built automatically.
   */
  public StreamedLogOptions prefix(String prefix) {
    this.prefix = prefix;
    return this;
  }

  /**
   * Redirect only the log messages logged at this time or later. By default, the whole log is
   * redirected. Redirecting only the recent messages can be useful for long-running Actors, such as
   * Server Actors.
   */
  public StreamedLogOptions since(Instant since) {
    this.since = since;
    return this;
  }

  public Consumer<String> destination() {
    return toLog;
  }

  public String prefixValue() {
    return prefix;
  }

  public Instant sinceValue() {
    return since;
  }
}
