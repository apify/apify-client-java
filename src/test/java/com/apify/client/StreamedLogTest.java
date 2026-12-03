package com.apify.client;

import static com.apify.client.integration.IntegrationBase.pollUntil;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.apify.client.log.StreamedLog;
import com.apify.client.log.StreamedLogOptions;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Offline tests for the {@link StreamedLog} log-redirection helper: it must forward complete
 * timestamped messages to the destination, drop messages older than {@code since}, flush a final
 * unterminated line, and enforce its start/stop lifecycle.
 */
@Timeout(30)
class StreamedLogTest {

  /** Poll interval used while waiting for a background reader to redirect expected messages. */
  private static final long REDIRECT_POLL_MILLIS = 5;

  /**
   * {@link #pollUntil} attempt count giving a 5-second total budget at {@link
   * #REDIRECT_POLL_MILLIS} per attempt, used by every "wait for N messages to be redirected" check
   * in this suite.
   */
  private static final int REDIRECT_POLL_ATTEMPTS = (int) (5_000 / REDIRECT_POLL_MILLIS);

  /** Covers the one-second pause before a broken stream is reopened, plus a margin. */
  private static final long REOPEN_WAIT_MILLIS = 2_500;

  /** Long enough for the reader to handle a broken stream and sleep before reopening it. */
  private static final long BREAK_HANDLED_MILLIS = 300;

  private static ApifyClient client(MockTransport backend) {
    return ApifyClient.builder().token("test-token").httpTransport(backend).maxRetries(0).build();
  }

  /** Drives a run's log stream from a scripted body and collects redirected messages. */
  private static List<String> redirect(String streamBody, StreamedLogOptions options)
      throws InterruptedException {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, streamBody);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend).run("run123").getStreamedLog(options.toLog(collected::add)).join();
    streamedLog.start().join();
    // The scripted stream is finite, so redirection finishes on its own; stop() joins the thread.
    streamedLog.stop();
    return collected;
  }

  @Test
  void redirectsCompleteTimestampedMessages() throws InterruptedException {
    List<String> messages =
        redirect(
            "2999-01-01T00:00:00.000Z line A\n2999-01-01T00:00:01.000Z line B\n",
            new StreamedLogOptions());
    assertEquals(
        List.of("2999-01-01T00:00:00.000Z line A", "2999-01-01T00:00:01.000Z line B"), messages);
  }

  @Test
  void keepsMultiLineMessagesTogether() throws InterruptedException {
    // A message whose body spans multiple lines must not be split at the inner newline; only a
    // leading timestamp starts a new message.
    List<String> messages =
        redirect(
            "2999-01-01T00:00:00.000Z first line\ncontinued\n2999-01-01T00:00:01.000Z second\n",
            new StreamedLogOptions());
    assertEquals(2, messages.size());
    assertEquals("2999-01-01T00:00:00.000Z first line\ncontinued", messages.get(0));
    assertEquals("2999-01-01T00:00:01.000Z second", messages.get(1));
  }

  @Test
  void flushesFinalUnterminatedMessage() throws InterruptedException {
    List<String> messages =
        redirect("2999-01-01T00:00:00.000Z only line, no newline", new StreamedLogOptions());
    assertEquals(List.of("2999-01-01T00:00:00.000Z only line, no newline"), messages);
  }

  @Test
  void sinceDropsOldMessages() throws InterruptedException {
    // The year-2000 line is older than `since` and dropped; the year-2999 line is kept.
    List<String> messages =
        redirect(
            "2000-01-01T00:00:00.000Z old\n2999-01-01T00:00:00.000Z new\n",
            new StreamedLogOptions().since(Instant.parse("2020-01-01T00:00:00Z")));
    assertEquals(List.of("2999-01-01T00:00:00.000Z new"), messages);
  }

  @Test
  void defaultDestinationDoesNotThrow() throws InterruptedException {
    // With no toLog, getStreamedLog fetches the run + Actor to build the prefix, then logs to JUL.
    MockTransport backend =
        MockTransport.ofConstant(
            200, "{\"data\":{\"id\":\"run123\",\"actId\":\"act1\",\"name\":\"a\"}}");
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z hello\n");
    StreamedLog streamedLog = client(backend).run("run123").getStreamedLog().join();
    streamedLog.start().join();
    streamedLog.stop();
    // No assertion on output (goes to the default SLF4J logger); the point is it runs without
    // throwing.
  }

  @Test
  void throwingConsumerDoesNotKillDaemonThreadUncaught() throws InterruptedException {
    // The destination consumer runs on the background daemon reader thread. A user consumer that
    // throws must not escape as an uncaught exception that silently kills that thread (and, via the
    // final flush, throws again). Redirection must degrade to a logged warning. We capture any
    // exception that reaches the reader thread's uncaught handler and assert none does, while
    // confirming the consumer was actually exercised.
    AtomicReference<Throwable> uncaught = new AtomicReference<>();
    Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(
        (t, e) -> {
          if ("apify-streamed-log".equals(t.getName())) {
            uncaught.set(e);
          } else if (previous != null) {
            previous.uncaughtException(t, e);
          }
        });
    try {
      MockTransport backend = MockTransport.ofConstant(200, "");
      backend.scriptStream(200, "2999-01-01T00:00:00.000Z boom\n2999-01-01T00:00:01.000Z after\n");
      AtomicInteger calls = new AtomicInteger();
      StreamedLog streamedLog =
          client(backend)
              .run("run123")
              .getStreamedLog(
                  new StreamedLogOptions()
                      .toLog(
                          message -> {
                            calls.incrementAndGet();
                            throw new RuntimeException("consumer failed");
                          }))
              .join();
      streamedLog.start().join();
      streamedLog.stop(); // joins the reader; if it died uncaught, the handler above has fired
      assertNull(
          uncaught.get(),
          "a throwing destination consumer must not escape as an uncaught daemon-thread exception");
      // Two complete lines are streamed, but redirection must unwind on the first throw and forward
      // nothing further (no re-invocation for the remaining line or the final flush).
      assertEquals(
          1, calls.get(), "the destination consumer must not be invoked again after it throws");
    } finally {
      Thread.setDefaultUncaughtExceptionHandler(previous);
    }
  }

  @Test
  void startTwiceThrows() throws InterruptedException {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z x\n");
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(m -> {}))
            .join();
    streamedLog.start().join();
    assertThrows(IllegalStateException.class, streamedLog::start);
    streamedLog.stop();
  }

  @Test
  void stopWithoutStartThrows() {
    MockTransport backend = MockTransport.ofConstant(200, "");
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(m -> {}))
            .join();
    assertThrows(IllegalStateException.class, streamedLog::stop);
  }

  @Test
  void closeWithoutStartIsNoOp() {
    MockTransport backend = MockTransport.ofConstant(200, "");
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(m -> {}))
            .join();
    // close() on a never-started helper must not throw (supports try-with-resources).
    streamedLog.close();
  }

  @Test
  void deliversLastMessageWhenStoppingLiveStream() {
    // A live stream never reaches end-of-stream on its own. The reader buffers three complete lines
    // (a, b, c): a and b are emitted immediately while c is retained as the possibly-still-growing
    // last message. Then the read blocks. stop() closes the stream, which unblocks the read with an
    // IOException; the retained last message (c) must still be flushed and delivered. A finite
    // ByteArrayInputStream cannot exercise this because read() returns -1 by itself, so we drive a
    // purpose-built blocking stream instead.
    String body =
        "2999-01-01T00:00:00.000Z a\n"
            + "2999-01-01T00:00:01.000Z b\n"
            + "2999-01-01T00:00:02.000Z c\n";
    BlockingStream stream = new BlockingStream(body);
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, stream);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    // Wait until a and b have been redirected, which proves the reader has consumed the body and is
    // now blocked with c held back as the pending last message.
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> collected.size() >= 2);
    assertEquals(2, collected.size(), "a and b should be redirected before stop()");
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z a",
            "2999-01-01T00:00:01.000Z b",
            "2999-01-01T00:00:02.000Z c"),
        collected,
        "the retained last message must be delivered after stop()");
  }

  @Test
  void flushesTheLastMessageWithoutAnInterruptPendingOnTheReaderThread() {
    BlockingStream stream = new BlockingStream("2999-01-01T00:00:00.000Z a\n");
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, stream);
    List<Boolean> interruptedPerMessage = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(
                new StreamedLogOptions()
                    .toLog(
                        message ->
                            interruptedPerMessage.add(Thread.currentThread().isInterrupted())))
            .join();
    streamedLog.start().join();
    // The reader has consumed the body and blocks, holding back "a" as the last message.
    assertTrue(pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stream::isBlocked));

    streamedLog.stop();

    assertEquals(
        List.of(false), interruptedPerMessage, "the flush must not run the consumer interrupted");
  }

  @Test
  void closeFromInsideTheConsumerWhileAnotherThreadClosesDoesNotDeadlock() {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(
        200,
        "2999-01-01T00:00:00.000Z a\n2999-01-01T00:00:01.000Z b\n2999-01-01T00:00:02.000Z c\n");
    List<String> interruptedPerMessage = new CopyOnWriteArrayList<>();
    AtomicReference<StreamedLog> streamedLog = new AtomicReference<>();
    streamedLog.set(
        client(backend)
            .run("run123")
            .getStreamedLog(
                new StreamedLogOptions()
                    .toLog(
                        message -> {
                          interruptedPerMessage.add(
                              message.substring(message.length() - 1)
                                  + "="
                                  + Thread.currentThread().isInterrupted());
                          if (message.endsWith(" a")) {
                            streamedLog.get().close();
                          }
                        }))
            .join());
    streamedLog.get().start().join();

    streamedLog.get().close();

    assertEquals(List.of("a=false", "b=false", "c=false"), interruptedPerMessage);
  }

  @Test
  void closeFromAnInterruptedThreadStillEndsTheReader() {
    BlockingStream stream = new BlockingStream("2999-01-01T00:00:00.000Z a\n");
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, stream);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    assertTrue(pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stream::isBlocked));

    Thread.currentThread().interrupt();
    streamedLog.close();
    // Clear the flag that close() restores, so it does not fail the polling below.
    assertTrue(Thread.interrupted());

    assertTrue(
        pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stream::isClosed),
        "close() must end the live stream even when its join is interrupted");
    assertTrue(
        pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> collected.size() == 1),
        "the retained last message must still be flushed");
  }

  @Test
  void startAfterAStopFromInsideTheConsumerIsRejectedUntilTheReaderHasStopped()
      throws InterruptedException {
    BlockingStream stream =
        new BlockingStream("2999-01-01T00:00:00.000Z a\n2999-01-01T00:00:01.000Z b\n");
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, stream);
    CountDownLatch consumerStopped = new CountDownLatch(1);
    CountDownLatch releaseConsumer = new CountDownLatch(1);
    List<String> collected = new CopyOnWriteArrayList<>();
    AtomicReference<StreamedLog> streamedLog = new AtomicReference<>();
    streamedLog.set(
        client(backend)
            .run("run123")
            .getStreamedLog(
                new StreamedLogOptions()
                    .toLog(
                        message -> {
                          collected.add(message.substring(message.length() - 1));
                          if (message.endsWith(" a")) {
                            streamedLog.get().close();
                            consumerStopped.countDown();
                            try {
                              releaseConsumer.await();
                            } catch (InterruptedException e) {
                              Thread.currentThread().interrupt();
                            }
                          }
                        }))
            .join());
    streamedLog.get().start().join();
    assertTrue(consumerStopped.await(5, TimeUnit.SECONDS));

    // The reader is still inside the consumer: a start() now would reset the stop flag under it.
    assertThrows(IllegalStateException.class, () -> streamedLog.get().start());
    releaseConsumer.countDown();
    streamedLog.get().close();

    assertEquals(List.of("a", "b"), collected, "the retained message is flushed after the stop");
    assertTrue(stream.isClosed());
  }

  @Test
  void stopFromAnotherThreadDoesNotInterruptAConsumerThatIsBlocked() throws InterruptedException {
    BlockingStream stream =
        new BlockingStream("2999-01-01T00:00:00.000Z a\n2999-01-01T00:00:01.000Z b\n");
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, stream);
    CountDownLatch consumerEntered = new CountDownLatch(1);
    CountDownLatch releaseConsumer = new CountDownLatch(1);
    List<String> outcomePerMessage = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(
                new StreamedLogOptions()
                    .toLog(
                        message -> {
                          String name = message.substring(message.length() - 1);
                          if (name.equals("a")) {
                            consumerEntered.countDown();
                            try {
                              releaseConsumer.await();
                              outcomePerMessage.add("a=ok");
                            } catch (InterruptedException e) {
                              outcomePerMessage.add("a=interrupted");
                            }
                          } else {
                            outcomePerMessage.add(
                                name + "=" + Thread.currentThread().isInterrupted());
                          }
                        }))
            .join();
    streamedLog.start().join();
    assertTrue(consumerEntered.await(5, TimeUnit.SECONDS));
    Thread stopper = new Thread(streamedLog::stop);
    stopper.start();
    // stop() has signaled the reader once it waits for the reader thread to finish.
    assertTrue(
        pollUntil(
            REDIRECT_POLL_ATTEMPTS,
            REDIRECT_POLL_MILLIS,
            () -> stopper.getState() == Thread.State.WAITING));

    releaseConsumer.countDown();
    stopper.join();

    assertEquals(List.of("a=ok", "b=false"), outcomePerMessage);
  }

  @Test
  void closeAfterStopIsNoOp() throws InterruptedException {
    // Sequential idempotency: after an explicit stop() (which nulls the running thread), a trailing
    // close() - e.g. from try-with-resources - and any repeat close() must be no-ops, not throws,
    // honouring the documented "no-op otherwise" contract. (The concurrent stop()/close() race is
    // covered separately by concurrentCloseNeverThrowsWhileStopRaces.)
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z x\n");
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(m -> {}))
            .join();
    streamedLog.start().join();
    streamedLog.stop();
    streamedLog.close(); // must be a no-op, not an IllegalStateException
    streamedLog.close(); // idempotent on repeat
  }

  @Test
  void concurrentCloseNeverThrowsWhileStopRaces() throws InterruptedException {
    // A stop() and a close() fire simultaneously. close() never throws; stop() may throw when it
    // loses the race, so only close() is asserted. Many rounds make the interleaving likely.
    for (int round = 0; round < 50; round++) {
      MockTransport backend = MockTransport.ofConstant(200, "");
      backend.scriptStream(200, "2999-01-01T00:00:00.000Z x\n");
      StreamedLog streamedLog =
          client(backend)
              .run("run123")
              .getStreamedLog(new StreamedLogOptions().toLog(m -> {}))
              .join();
      streamedLog.start().join();

      CountDownLatch go = new CountDownLatch(1);
      AtomicReference<Throwable> closeError = new AtomicReference<>();
      Thread stopper =
          new Thread(
              () -> {
                awaitQuietly(go);
                try {
                  streamedLog.stop();
                } catch (IllegalStateException ignored) {
                  // Allowed: stop() throws when it loses the race to close().
                }
              });
      Thread closer =
          new Thread(
              () -> {
                awaitQuietly(go);
                try {
                  streamedLog.close();
                } catch (Throwable t) {
                  closeError.set(t);
                }
              });
      stopper.start();
      closer.start();
      go.countDown(); // release both together to maximise the overlap
      stopper.join();
      closer.join();
      assertNull(closeError.get(), "close() must never throw, even when racing stop()");
    }
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @Test
  void closeStopsActiveRedirection() throws InterruptedException {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z x\n");
    List<String> collected = new CopyOnWriteArrayList<>();
    try (StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join()) {
      streamedLog.start().join();
      // give the finite stream a moment to be consumed
      Thread.sleep(Duration.ofMillis(50).toMillis());
    }
    assertTrue(collected.contains("2999-01-01T00:00:00.000Z x"));
  }

  @Test
  void stopFromInsideConsumerDoesNotDeadlock() {
    // The destination consumer runs on the background reader thread. A user may stop redirection
    // from inside it ("stop once I see line X"). Because that call runs on the reader thread
    // itself, an unguarded join would wait for the thread on itself and hang forever. The self-join
    // guard must let the call return so the reader breaks its loop and flushes the retained
    // message. If it deadlocked, "b" would never be flushed and the poll below would time out with
    // only "a" collected. A blocking stream is required: a finite one would end on its own and mask
    // the hang.
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(
        200, new BlockingStream("2999-01-01T00:00:00.000Z a\n2999-01-01T00:00:01.000Z b\n"));
    List<String> collected = new CopyOnWriteArrayList<>();
    AtomicReference<StreamedLog> ref = new AtomicReference<>();
    AtomicBoolean stopRequested = new AtomicBoolean(false);
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(
                new StreamedLogOptions()
                    .toLog(
                        message -> {
                          collected.add(message);
                          // Self-stop on the reader thread, once.
                          if (stopRequested.compareAndSet(false, true)) {
                            ref.get().stop();
                          }
                        }))
            .join();
    ref.set(streamedLog);
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> collected.size() >= 2);
    assertEquals(
        List.of("2999-01-01T00:00:00.000Z a", "2999-01-01T00:00:01.000Z b"),
        collected,
        "self-stop from inside the consumer must not deadlock and must flush the retained message");
  }

  @Test
  void closeFromInsideConsumerDoesNotDeadlock() {
    // Same self-join hazard as stopFromInsideConsumerDoesNotDeadlock, via close(). close() is
    // idempotent, so the consumer can call it on every message without guarding.
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(
        200, new BlockingStream("2999-01-01T00:00:00.000Z a\n2999-01-01T00:00:01.000Z b\n"));
    List<String> collected = new CopyOnWriteArrayList<>();
    AtomicReference<StreamedLog> ref = new AtomicReference<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(
                new StreamedLogOptions()
                    .toLog(
                        message -> {
                          collected.add(message);
                          ref.get().close(); // idempotent self-close on the reader thread
                        }))
            .join();
    ref.set(streamedLog);
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> collected.size() >= 2);
    assertEquals(
        List.of("2999-01-01T00:00:00.000Z a", "2999-01-01T00:00:01.000Z b"),
        collected,
        "self-close from inside the consumer must not deadlock and must flush the retained message");
  }

  @Test
  void reopensEmptyStreamUntilItDeliversContent() {
    // The API serves the log of a run that has not logged anything yet as a stream that ends at
    // once. The first open is scripted empty (as if the run were still queued/starting); the
    // redirector must reopen rather than giving up, and the second open's content must still be
    // delivered.
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, "");
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z hello\n");
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> !collected.isEmpty());
    streamedLog.stop();
    assertEquals(List.of("2999-01-01T00:00:00.000Z hello"), collected);
  }

  @Test
  void stopBeforeAnyBytesStreamedFallsBackToOneShotFetch() {
    // If stop() is requested before any stream ever delivers a byte, redirection must not simply
    // end with nothing: it fetches the log in one plain request instead, so whatever was logged by
    // then is still delivered.
    MockTransport backend = MockTransport.ofConstant(200, "fallback content");
    backend.scriptStream(200, ""); // every streamed open stays empty - the run never logs anything
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    streamedLog.stop();
    assertEquals(List.of("fallback content"), collected);
  }

  @Test
  void stopDuringAnInFlightReopenStillCompletesPromptly() {
    // stop() must end redirection promptly when it races a reopen that is already in flight. Every
    // scripted open is empty, so the reader must take the "stopped, fetch once" path instead of
    // reopening for the whole backoff schedule.
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, "");
    backend.scriptStream(200, "");
    backend.scriptStream(200, "");
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(m -> {}))
            .join();
    streamedLog.start().join();
    long startedAt = System.currentTimeMillis();
    assertTimeoutPreemptively(
        Duration.ofSeconds(10),
        streamedLog::stop,
        "stop() must not hang while a stream reopen is in flight");
    assertTrue(
        System.currentTimeMillis() - startedAt < 10_000,
        "stop() should return well within the full empty-stream backoff/retry schedule");
  }

  /** Redirects the scripted streams of a run and returns what reached the destination. */
  private static List<String> redirectUntil(
      MockTransport backend, StreamedLogOptions options, int expectedMessages) {
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend).run("run123").getStreamedLog(options.toLog(collected::add)).join();
    streamedLog.start().join();
    pollUntil(
        REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> collected.size() >= expectedMessages);
    streamedLog.stop();
    return collected;
  }

  @Test
  void reopensAStreamThatBrokeOffAndSkipsTheMessagesItAlreadyRedirected() {
    // A stream cut off while the run goes on is reopened. The reopened stream replays the log from
    // its start, so the messages redirected before the break must not come again, and the
    // held-back last message of the broken stream is redirected once, from the reopened one.
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C\n"));
    backend.scriptStream(
        200,
        "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C\n"
            + "2999-01-01T00:00:03.000Z D\n");
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 4);
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C",
            "2999-01-01T00:00:03.000Z D"),
        collected);
    assertEquals(2, backend.calls, "one open, one reopen");
  }

  @Test
  void aReopenSkipsOnlyAsManyMessagesAsItRedirectedAtTheSharedTimestamp() {
    // Several messages can share a millisecond: the replay skips exactly the ones already
    // redirected there, and redirects the rest.
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-01-01T00:00:00.000Z a\n2999-01-01T00:00:00.000Z b\n2999-01-01T00:00:00.000Z c\n"));
    backend.scriptStream(
        200,
        "2999-01-01T00:00:00.000Z a\n2999-01-01T00:00:00.000Z b\n2999-01-01T00:00:00.000Z c\n"
            + "2999-01-01T00:00:01.000Z d\n");
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 4);
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z a",
            "2999-01-01T00:00:00.000Z b",
            "2999-01-01T00:00:00.000Z c",
            "2999-01-01T00:00:01.000Z d"),
        collected);
  }

  @Test
  void aReopenedStreamThatBreaksOffBeforeTheLastRedirectedMessageEndsTheRedirection()
      throws InterruptedException {
    // The first stream redirected A and B and held C back. The reopened one breaks off after A,
    // before it replayed B. A stream that keeps breaking off before it catches up would reopen
    // without end. The redirection reads the log once instead, which delivers C, and ends without
    // a third stream.
    MockTransport backend = MockTransport.ofConstant(200, LOG_ABC);
    backend.scriptStream(200, new BrokenStream(LOG_ABC));
    backend.scriptStream(200, new BrokenStream("2999-01-01T00:00:00.000Z A\n"));
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z never read\n");
    List<String> collected = redirect(backend, new StreamedLogOptions());
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C"),
        collected);
    assertEquals(3, backend.calls, "two streams and one read of the log");
  }

  @Test
  void aStreamThatEndsWithoutAnErrorIsNotReopened() throws InterruptedException {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n");
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z never read\n");
    List<String> collected = redirect(backend, new StreamedLogOptions());
    assertEquals(List.of("2999-01-01T00:00:00.000Z A", "2999-01-01T00:00:01.000Z B"), collected);
    assertEquals(1, backend.calls);
  }

  @Test
  void aStreamThatBreaksOffBeforeItsFirstByteEndsTheRedirection() throws InterruptedException {
    // Nothing was delivered yet, so there is nothing to resume: the error ends the redirection.
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, new BrokenStream(""));
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z never read\n");
    assertEquals(List.of(), redirect(backend, new StreamedLogOptions()));
    assertEquals(1, backend.calls);
  }

  @Test
  void lastRedirectedAtIsTheTimestampOfTheLastRedirectedMessage() throws InterruptedException {
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.500Z B\n");
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(m -> {}))
            .join();
    assertTrue(streamedLog.getLastRedirectedAt().isEmpty(), "nothing redirected yet");
    streamedLog.start().join();
    streamedLog.stop();
    assertEquals(
        Instant.parse("2999-01-01T00:00:01.500Z"), streamedLog.getLastRedirectedAt().orElseThrow());
  }

  private static final String LOG_ABC =
      "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C\n";

  @Test
  void stopDuringThePauseBeforeAReopenStillRedirectsTheHeldBackMessage()
      throws InterruptedException {
    // The broken stream held C back, expecting the reopened stream to replay it. A stop that comes
    // before the reopen reads the whole log once instead, and the replay filter skips A and B.
    MockTransport backend = MockTransport.ofConstant(200, LOG_ABC);
    backend.scriptStream(200, new BrokenStream(LOG_ABC));
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> collected.size() >= 2);
    Thread.sleep(BREAK_HANDLED_MILLIS);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C"),
        collected);
    assertEquals(
        Instant.parse("2999-01-01T00:00:02.000Z"), streamedLog.getLastRedirectedAt().orElseThrow());
  }

  @Test
  void aFailedReopenStillRedirectsTheHeldBackMessage() {
    // The reopen and the one-off read of the log both fail, so the lines the broken stream held
    // back are all that is left to redirect.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(200, new BrokenStream(LOG_ABC));
    backend.scriptStream(403, error);
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 3);
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C"),
        collected);
  }

  @Test
  void stopWhileAReopenedStreamIsStillReplayingRedirectsTheRest() {
    // The reopened stream serves A and then stalls, before it reaches B and C. Stopping then reads
    // the whole log once, which delivers C and skips what was already redirected.
    MockTransport backend = MockTransport.ofConstant(200, LOG_ABC);
    backend.scriptStream(200, new BrokenStream(LOG_ABC));
    BlockingStream stalled = new BlockingStream("2999-01-01T00:00:00.000Z A\n");
    backend.scriptStream(200, stalled);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stalled::isBlocked);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C"),
        collected);
  }

  @Test
  void aRestartRedirectsTheWholeLogEvenAfterAStopDuringAReopen() throws InterruptedException {
    // The first redirection stops during the pause before a reopen. The one-off read of the log is
    // empty, so the replay filter stays armed for A. A new start() reads the log from its start and
    // must not skip anything.
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(
        200, new BrokenStream("2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n"));
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n");
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> !collected.isEmpty());
    Thread.sleep(BREAK_HANDLED_MILLIS);
    streamedLog.stop();
    assertEquals(List.of("2999-01-01T00:00:00.000Z A"), collected);
    collected.clear();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> collected.size() >= 2);
    streamedLog.stop();
    assertEquals(List.of("2999-01-01T00:00:00.000Z A", "2999-01-01T00:00:01.000Z B"), collected);
  }

  @Test
  void stopAfterTheReplayCaughtUpDoesNotRedirectTheLastMessageTwice() {
    // The reopened stream replayed A and B, up to the last redirected message, and then stalls.
    // Stopping reads the whole log once: B must not come a second time, and C must.
    MockTransport backend = MockTransport.ofConstant(200, LOG_ABC);
    backend.scriptStream(200, new BrokenStream(LOG_ABC));
    BlockingStream stalled =
        new BlockingStream("2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n");
    backend.scriptStream(200, stalled);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stalled::isBlocked);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C"),
        collected);
  }

  @Test
  void stopAfterTheReplayUsedPartOfTheSkipCountDoesNotRepeatMessagesOfTheSameMillisecond() {
    // B1 and B2 share a millisecond. The reopened stream replayed only B1 before it stalled, so the
    // read of the whole log at the stop must still skip both.
    String log =
        "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B1\n"
            + "2999-01-01T00:00:01.000Z B2\n2999-01-01T00:00:02.000Z C\n";
    MockTransport backend = MockTransport.ofConstant(200, log);
    backend.scriptStream(200, new BrokenStream(log));
    BlockingStream stalled =
        new BlockingStream("2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B1\n");
    backend.scriptStream(200, stalled);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stalled::isBlocked);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B1",
            "2999-01-01T00:00:01.000Z B2",
            "2999-01-01T00:00:02.000Z C"),
        collected);
  }

  @Test
  void aHeldBackMessageThatSharesAMillisecondWithTheLastRedirectedOneIsStillRedirected() {
    // C was held back and shares B's millisecond. With the reopen and the read of the log both
    // failing, the held-back C must not be taken for a replay of B.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:01.000Z C\n"));
    backend.scriptStream(403, error);
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 3);
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:01.000Z C"),
        collected);
  }

  @Test
  void stopWhileAReopenedStreamIsReplayingRedirectsTheHeldBackMessageWhenTheLogCannotBeRead() {
    // The reopened stream stalls after A, before the held-back C, and reading the log fails: the
    // held-back message of the first stream is still redirected.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(200, new BrokenStream(LOG_ABC));
    BlockingStream stalled = new BlockingStream("2999-01-01T00:00:00.000Z A\n");
    backend.scriptStream(200, stalled);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stalled::isBlocked);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C"),
        collected);
  }

  @Test
  void aRestartDoesNotSkipMessagesBecauseOfWhatThePreviousRedirectionSent()
      throws InterruptedException {
    // The first redirection sent A. After a restart, the stream holds A back and breaks off. The
    // replay filter must not be built from the first redirection's A, which would drop it.
    MockTransport backend = MockTransport.ofConstant(200, "");
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z A\n");
    backend.scriptStream(200, new BrokenStream("2999-01-01T00:00:00.000Z A\n"));
    backend.scriptStream(200, "2999-01-01T00:00:00.000Z A\n");
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> !collected.isEmpty());
    streamedLog.stop();
    collected.clear();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, () -> !collected.isEmpty());
    streamedLog.stop();
    assertEquals(List.of("2999-01-01T00:00:00.000Z A"), collected);
  }

  @Test
  void aReplayCutOffInsideTheHeldBackMessageDoesNotRedirectATruncatedCopy()
      throws InterruptedException {
    // The first stream redirected A and B and held C back. The reopened stream breaks off in the
    // middle of C, so only the start of it arrived. The read of the log delivers the whole C.
    String log =
        "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z Cfull\n";
    MockTransport backend = MockTransport.ofConstant(200, log);
    backend.scriptStream(200, new BrokenStream(log));
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z Cf"));
    List<String> collected = redirect(backend, new StreamedLogOptions());
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z Cfull"),
        collected);
  }

  @Test
  void aStopInsideTheHeldBackMessageOfAReplayDoesNotRedirectATruncatedCopy() {
    String log =
        "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z Cfull\n";
    MockTransport backend = MockTransport.ofConstant(200, log);
    backend.scriptStream(200, new BrokenStream(log));
    BlockingStream stalled =
        new BlockingStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z Cf");
    backend.scriptStream(200, stalled);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stalled::isBlocked);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z Cfull"),
        collected);
  }

  @Test
  void aReopenedStreamThatBreaksBeforeAnyMessageKeepsTheHeldBackMessage() {
    // A was held back by the first stream. The second one breaks off before it delivers anything,
    // and then the reopen and the read of the log fail, so the held-back A is all that is left.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(200, new BrokenStream("2999-01-01T00:00:00.000Z A\n"));
    backend.scriptStream(200, new BrokenStream(""));
    backend.scriptStream(403, error);
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 1);
    assertEquals(List.of("2999-01-01T00:00:00.000Z A"), collected);
  }

  @Test
  void aStopAfterTheReplayPassedTheHeldBackMessageDoesNotLoseTheNextOne() {
    // The reopened stream replayed A, B and C and has only the start of D when it is stopped. D is
    // neither redirected truncated nor lost: the read of the log delivers it whole.
    String log =
        "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C\n"
            + "2999-01-01T00:00:03.000Z Dfull\n";
    MockTransport backend = MockTransport.ofConstant(200, log);
    backend.scriptStream(200, new BrokenStream(LOG_ABC));
    BlockingStream stalled = new BlockingStream(LOG_ABC + "2999-01-01T00:00:03.000Z Df");
    backend.scriptStream(200, stalled);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stalled::isBlocked);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C",
            "2999-01-01T00:00:03.000Z Dfull"),
        collected);
  }

  @Test
  void aStopInsideAMultiLineHeldBackMessageRedirectsItWhole() {
    // C spans two lines. The reopened stream is stopped after its first line, so the read of the
    // log delivers both.
    String log =
        "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C line1\n"
            + "line2\n";
    MockTransport backend = MockTransport.ofConstant(200, log);
    backend.scriptStream(200, new BrokenStream(log));
    BlockingStream stalled =
        new BlockingStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C line1\n");
    backend.scriptStream(200, stalled);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stalled::isBlocked);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C line1\nline2"),
        collected);
  }

  @Test
  void aCutShortReplayThatPassedTheHeldBackMessageKeepsItsFullerCopyWhenTheLogCannotBeRead() {
    // The first stream held back the first line of C. The reopened stream got the second line too
    // before it was stopped, and reading the log fails, so the fuller copy is what is redirected.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C line1\n"));
    BlockingStream stalled =
        new BlockingStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C line1\n"
                + "line2\n2999-01-01T00:00:03.000Z Df");
    backend.scriptStream(200, stalled);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stalled::isBlocked);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C line1\nline2"),
        collected);
  }

  @Test
  void aCutShortReplayKeepsTheLongerHeldBackMessageWhenTheLogCannotBeRead() {
    // The first stream held back both lines of C. The reopened stream is stopped after the first
    // line of C and part of the second, so the first stream's copy stays.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C line1\nline2\n"));
    BlockingStream stalled =
        new BlockingStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C line1\nli");
    backend.scriptStream(200, stalled);
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend)
            .run("run123")
            .getStreamedLog(new StreamedLogOptions().toLog(collected::add))
            .join();
    streamedLog.start().join();
    pollUntil(REDIRECT_POLL_ATTEMPTS, REDIRECT_POLL_MILLIS, stalled::isBlocked);
    streamedLog.stop();
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C line1\nline2"),
        collected);
  }

  @Test
  void aReopenedStreamThatBreaksOffShorterKeepsTheLongerHeldBackMessage() {
    // The second stream breaks off after the first line of C, while the first one had both lines.
    // The reopen and the read of the log then fail, so the longer copy is redirected.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C line1\nline2\n"));
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-01-01T00:00:00.000Z A\n2999-01-01T00:00:01.000Z B\n2999-01-01T00:00:02.000Z C line1\n"));
    backend.scriptStream(403, error);
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 3);
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C line1\nline2"),
        collected);
  }

  @Test
  void aHeldBackMessageThatWasRedirectedLaterIsNotRedirectedAgain() {
    // A was held back by the first stream. The second stream redirects A and B and holds C back,
    // and then the reopen and the read of the log fail: C is redirected, and A is not sent again.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(200, new BrokenStream("2999-01-01T00:00:00.000Z A\n"));
    backend.scriptStream(200, new BrokenStream(LOG_ABC));
    backend.scriptStream(403, error);
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 3);
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C"),
        collected);
  }

  @Test
  void aTwoLineHeldBackMessageThatWasRedirectedLaterIsNotRedirectedAgain() {
    // As the single-line case: the first stream held back both lines of A, the second one redirects
    // A with B and holds C back, and then the reopen and the read of the log fail.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(200, new BrokenStream("2999-01-01T00:00:00.000Z A line1\nline2\n"));
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-01-01T00:00:00.000Z A line1\nline2\n2999-01-01T00:00:01.000Z B\n"
                + "2999-01-01T00:00:02.000Z C\n"));
    backend.scriptStream(403, error);
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 3);
    assertEquals(
        List.of(
            "2999-01-01T00:00:00.000Z A line1\nline2",
            "2999-01-01T00:00:01.000Z B",
            "2999-01-01T00:00:02.000Z C"),
        collected);
  }

  @Test
  void aRepeatedMessageWithAnUnparsableTimestampKeepsTheLongerHeldBackMessage() {
    // The timestamp of X has the right shape but is not a date, so the replay filter cannot tell
    // that X was redirected before, and the reopened stream sends it again. That must not discard
    // the fuller copy of the held-back C.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    String head = "2999-01-01T00:00:00.000Z A\n2999-99-01T00:00:00.000Z X\n";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(200, new BrokenStream(head + "2999-01-01T00:00:02.000Z C line1\nline2\n"));
    backend.scriptStream(200, new BrokenStream(head + "2999-01-01T00:00:02.000Z C line1\n"));
    backend.scriptStream(403, error);
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 4);
    assertEquals("2999-01-01T00:00:02.000Z C line1\nline2", collected.get(collected.size() - 1));
  }

  @Test
  void aHeldBackMessageWithoutAParsableTimestampIsReplacedByALaterOne() {
    // X was held back, and its timestamp is not a date, so redirecting it does not clear the copy.
    // The second stream redirects X again and holds back Z: Z must be the one that is left.
    String error = "{\"error\":{\"type\":\"forbidden\",\"message\":\"no\"}}";
    MockTransport backend = MockTransport.ofConstant(403, error);
    backend.scriptStream(200, new BrokenStream("2999-99-01T00:00:00.000Z XXXXXXXXXXXX\n"));
    backend.scriptStream(
        200,
        new BrokenStream(
            "2999-99-01T00:00:00.000Z XXXXXXXXXXXX\n2999-99-01T00:00:01.000Z Y\n"
                + "2999-99-01T00:00:02.000Z Z\n"));
    backend.scriptStream(403, error);
    List<String> collected = redirectUntil(backend, new StreamedLogOptions(), 3);
    assertEquals("2999-99-01T00:00:02.000Z Z", collected.get(collected.size() - 1));
  }

  /** As {@link #redirectUntil}, for a finite script: the reader ends on its own. */
  private static List<String> redirect(MockTransport backend, StreamedLogOptions options)
      throws InterruptedException {
    List<String> collected = new CopyOnWriteArrayList<>();
    StreamedLog streamedLog =
        client(backend).run("run123").getStreamedLog(options.toLog(collected::add)).join();
    streamedLog.start().join();
    Thread.sleep(REOPEN_WAIT_MILLIS);
    streamedLog.stop();
    return collected;
  }

  @Test
  void defaultPrefixLookupFailureStillCreatesHelper() {
    // The no-arg getStreamedLog() builds a cosmetic per-run prefix by GETting the run (and its
    // Actor). Those getters swallow only 404; a 401/403/5xx-after-retries would otherwise fail the
    // returned future and abort helper creation even though streaming might work. The lookup is
    // wrapped so it falls back to the runId-only prefix instead of failing.
    MockTransport backend = new MockTransport(List.of(MockTransport.ok(401, "{\"error\":{}}")));
    StreamedLog streamedLog =
        assertDoesNotThrow(() -> client(backend).run("run123").getStreamedLog().join());
    assertNotNull(streamedLog);
  }

  /**
   * An {@link InputStream} that serves a fixed payload and then fails with an {@link IOException}
   * on its own, as a log stream does when the connection is cut off.
   */
  private static final class BrokenStream extends InputStream {
    private final byte[] data;
    private int pos;

    BrokenStream(String data) {
      this.data = data.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (pos >= data.length) {
        throw new IOException("Connection reset");
      }
      int n = Math.min(len, data.length - pos);
      System.arraycopy(data, pos, b, off, n);
      pos += n;
      return n;
    }

    @Override
    public int read() throws IOException {
      byte[] one = new byte[1];
      int n = read(one, 0, 1);
      return n == -1 ? -1 : one[0] & 0xff;
    }
  }

  /**
   * An {@link InputStream} that serves a fixed payload once and then blocks on {@code read()} until
   * it is closed, throwing an {@link IOException} when unblocked by the close. This models a live
   * log stream that produces some bytes and then stays open with no further data until the client
   * stops redirection - the case a finite {@link java.io.ByteArrayInputStream} cannot reproduce.
   */
  private static final class BlockingStream extends InputStream {
    private final byte[] data;
    private int pos;
    private final CountDownLatch closed = new CountDownLatch(1);
    private volatile boolean blocked;

    BlockingStream(String data) {
      this.data = data.getBytes(StandardCharsets.UTF_8);
    }

    boolean isBlocked() {
      return blocked;
    }

    boolean isClosed() {
      return closed.getCount() == 0;
    }

    @Override
    public synchronized int read(byte[] b, int off, int len) throws IOException {
      if (pos < data.length) {
        int n = Math.min(len, data.length - pos);
        System.arraycopy(data, pos, b, off, n);
        pos += n;
        return n;
      }
      // Payload exhausted: block like a live stream awaiting more bytes, until close() unblocks us.
      try {
        blocked = true;
        closed.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      throw new IOException("stream closed");
    }

    @Override
    public int read() throws IOException {
      byte[] one = new byte[1];
      int n = read(one, 0, 1);
      return n == -1 ? -1 : one[0] & 0xff;
    }

    @Override
    public void close() {
      closed.countDown();
    }
  }
}
