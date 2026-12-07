package com.thankmelater.app;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** The saved master CSV never looks up to date when it isn't. */
@RunWith(RobolectricTestRunner.class)
public class MasterSaveTest {
  private static final String URI = "content://drive/master.csv";
  private SharedPreferences prefs;
  private final Map<String, String> files = new ConcurrentHashMap<>();
  private volatile boolean providerDown, readable = true;
  private Executor original;
  private final List<MasterSave.Outcome> outcomes = new CopyOnWriteArrayList<>();

  private final MasterSave.Writer provider =
      (uri, text) -> {
        if (providerDown) throw new IOException("Drive is offline");
        files.put(uri, text);
        return readable;
      };

  @Before
  public void setup() {
    original = MasterSave.executor;
    MasterSave.executor = Runnable::run;
    MasterSave.resetProcessForTest();
    prefs = RuntimeEnvironment.getApplication().getSharedPreferences("master-test", 0);
    prefs.edit().clear().commit();
    MasterSave.choose(prefs, URI);
  }

  @After
  public void restore() {
    MasterSave.executor = original;
    MasterSave.resetProcessForTest();
  }

  private String status() {
    return MasterSave.status(prefs);
  }

  private void write(String csv, long now) {
    MasterSave.request(prefs, URI, csv, provider, now, outcomes::add);
  }

  private MasterSave.Outcome last() {
    return outcomes.get(outcomes.size() - 1);
  }

  @Test
  public void aFailedUpdateIsRecordedAndARetryFixesIt() {
    assertTrue(MasterSave.needsWrite(prefs, "v1", 1, 1));
    write("v1", 1);
    assertNull(last().failure);
    assertEquals(MasterSave.SAVED, status());
    assertFalse(MasterSave.needsWrite(prefs, "v1", 1, 2));

    providerDown = true;
    assertTrue(MasterSave.needsWrite(prefs, "v2", 1, 3));
    write("v2", 3);
    assertNotNull(last().failure);
    assertEquals(MasterSave.FAILED, status());
    assertEquals("Drive is offline", prefs.getString(MasterSave.ERROR, ""));
    assertEquals("v1", files.get(URI));
    // The failure is not mistaken for success: even unchanged data is written again.
    assertTrue(MasterSave.needsWrite(prefs, "v2", 1, 4));

    providerDown = false;
    write("v2", 5);
    assertNull(last().failure);
    assertEquals(MasterSave.SAVED, status());
    assertEquals("", prefs.getString(MasterSave.ERROR, ""));
    assertEquals(5, prefs.getLong(MasterSave.WHEN, 0));
    assertEquals("v2", files.get(URI));
    assertFalse(MasterSave.needsWrite(prefs, "v2", 1, 6));
  }

  @Test
  public void aWriteThatCantBeCheckedIsNotTrusted() {
    readable = false;
    write("v1", 1);
    assertEquals(MasterSave.UNVERIFIED, status());
    assertEquals(MasterSave.UNVERIFIED, last().status);
    assertTrue(MasterSave.needsWrite(prefs, "v1", 1, 2));
  }

  @Test
  public void choosingAnotherFileStartsItsStatusOver() {
    write("v1", 1);
    MasterSave.choose(prefs, "content://drive/other.csv");
    assertEquals("", status());
    assertTrue(MasterSave.needsWrite(prefs, "v1", 1, 2));
    // A slow write to the old file that finishes late doesn't speak for the new one.
    providerDown = true;
    MasterSave.request(prefs, URI, "v1", provider, 3, outcomes::add);
    assertEquals("", status());
    assertFalse(last().current);
  }

  @Test
  public void anEmptiedBudgetDoesNotWipeTheFileButSaysItIsOlder() {
    write("v1", 1);
    assertFalse(MasterSave.needsWrite(prefs, "", 0, 2));
    assertEquals(MasterSave.EMPTY, status());
    assertEquals("v1", files.get(URI));
    // Once there are transactions again, the file is updated.
    assertTrue(MasterSave.needsWrite(prefs, "v1", 1, 3));
  }

  @Test
  public void aWriteTheAppWasStoppedInIsNotReportedAsChecked() {
    write("v1", 1);
    assertEquals(MasterSave.SAVED, status());
    // The next write is asked for, but the app is stopped before it runs or finishes.
    List<Runnable> never = new ArrayList<>();
    MasterSave.executor = never::add;
    MasterSave.request(prefs, URI, "v2", provider, 2, outcomes::add);
    assertEquals(MasterSave.WRITING, status());
    MasterSave.resetProcessForTest(); // the process is gone; the job with it
    assertEquals(MasterSave.INTERRUPTED, status());
    // Even the copy last checked is written again: the file may be half written.
    assertTrue(MasterSave.needsWrite(prefs, "v1", 1, 3));
    MasterSave.executor = Runnable::run;
    write("v2", 4);
    assertEquals(MasterSave.SAVED, status());
    assertEquals("v2", files.get(URI));
  }

  @Test
  public void aSlowOlderAutomaticWriteNeverLandsOnANewerManualSave() throws Exception {
    ExecutorService queue = Executors.newSingleThreadExecutor();
    MasterSave.executor = queue;
    try {
      CountDownLatch olderStarted = new CountDownLatch(1), releaseOlder = new CountDownLatch(1);
      AtomicInteger writing = new AtomicInteger(), mostAtOnce = new AtomicInteger();
      List<String> order = new CopyOnWriteArrayList<>();
      MasterSave.Writer slow =
          (uri, text) -> {
            mostAtOnce.accumulateAndGet(writing.incrementAndGet(), Math::max);
            try {
              if (text.equals("older")) {
                olderStarted.countDown();
                assertTrue(releaseOlder.await(5, TimeUnit.SECONDS));
              }
              files.put(uri, text);
              order.add(text);
              return true;
            } finally {
              writing.decrementAndGet();
            }
          };
      CountDownLatch bothDone = new CountDownLatch(2);
      Map<String, MasterSave.Outcome> byText = new ConcurrentHashMap<>();
      // Leaving the app queues the older copy; its provider is slow.
      MasterSave.request(
          prefs,
          URI,
          "older",
          slow,
          1,
          o -> {
            byText.put("older", o);
            bothDone.countDown();
          });
      assertTrue(olderStarted.await(5, TimeUnit.SECONDS));
      // Meanwhile the owner saves by hand from Files, with newer data.
      MasterSave.request(
          prefs,
          URI,
          "newer",
          slow,
          2,
          o -> {
            byText.put("newer", o);
            bothDone.countDown();
          });
      assertEquals(MasterSave.WRITING, status());
      assertEquals(List.of(), order); // the newer copy waits; nothing overlaps
      releaseOlder.countDown();
      assertTrue(bothDone.await(5, TimeUnit.SECONDS));

      assertEquals(List.of("older", "newer"), order);
      assertEquals(1, mostAtOnce.get());
      assertEquals("newer", files.get(URI));
      assertFalse(byText.get("older").current);
      assertTrue(byText.get("newer").current);
      assertEquals(MasterSave.SAVED, status());
      assertEquals(MasterSave.hash("newer"), prefs.getString(MasterSave.HASH, ""));
      assertEquals(2, prefs.getLong(MasterSave.WHEN, 0));
      assertFalse(MasterSave.needsWrite(prefs, "newer", 1, 3));
      assertTrue(MasterSave.needsWrite(prefs, "older", 1, 3));
    } finally {
      queue.shutdownNow();
    }
  }

  @Test
  public void aFailedNewerWriteIsNotHiddenByAnOlderSuccess() throws Exception {
    List<Runnable> queued = new ArrayList<>();
    MasterSave.executor = queued::add;
    MasterSave.Writer failsOnNewer =
        (uri, text) -> {
          if (text.equals("newer")) throw new IOException("Drive is offline");
          files.put(uri, text);
          return true;
        };
    MasterSave.request(prefs, URI, "older", failsOnNewer, 1, outcomes::add);
    MasterSave.request(prefs, URI, "newer", failsOnNewer, 2, outcomes::add);
    // The same copy already on its way isn't queued twice.
    assertFalse(MasterSave.needsWrite(prefs, "newer", 1, 3));
    for (Runnable r : queued) r.run();
    assertEquals(MasterSave.FAILED, status());
    assertTrue(MasterSave.needsWrite(prefs, "newer", 1, 4));
  }
}
