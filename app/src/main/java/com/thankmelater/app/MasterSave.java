package com.thankmelater.app;

import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Bookkeeping for the saved master CSV: which file it goes to, what was last written there, and
 * how the last attempt went, so the Files tab can say when the file is out of date instead of
 * looking fine. The status always belongs to the current file; choosing another file starts it
 * over. Kept in the app's private preferences and shown only inside the app.
 *
 * <p>Every write of the master file, automatic or by hand, goes through one queue, one at a time
 * and in the order asked for, so an older copy can never land on top of a newer one and two writes
 * never mix their bytes. Each request is numbered; only the newest request for the current file
 * records its outcome, so the status always describes the newest copy asked for.
 */
final class MasterSave {
  static final String URI = "master_uri",
      HASH = "master_hash",
      STATUS = "master_status",
      WHEN = "master_when",
      ERROR = "master_error";
  /** The file was written and read back identical. */
  static final String SAVED = "saved";
  /** The file was written, but its location can't be read back to check it. */
  static final String UNVERIFIED = "unverified";
  /** The last write failed; the file holds an older copy, or may be damaged. */
  static final String FAILED = "failed";
  /** Not written because the budget has no transactions; the file still holds older ones. */
  static final String EMPTY = "empty";
  /** A write was asked for and hasn't finished. Stored, so a write the app was stopped in shows. */
  static final String PENDING = "pending";
  /** Shown, not stored: a write is running in this process right now. */
  static final String WRITING = "writing";
  /** Shown, not stored: a write started earlier never finished (the app was stopped). */
  static final String INTERRUPTED = "interrupted";

  interface Writer {
    /** Writes the whole file; returns whether it was read back and matched. */
    boolean write(String uri, String text) throws Exception;
  }

  /** How one write went. */
  static final class Outcome {
    /** {@link #SAVED}, {@link #UNVERIFIED} or {@link #FAILED}. */
    final String status;

    final Exception failure;
    /**
     * False when a newer request, or a change of file, came in before this write finished: its
     * outcome was not recorded because it no longer describes the file the app keeps updated.
     */
    final boolean current;

    Outcome(String status, Exception failure, boolean current) {
      this.status = status;
      this.failure = failure;
      this.current = current;
    }
  }

  interface Done {
    /** Called on the writing thread once the write has finished. */
    void done(Outcome outcome);
  }

  /** One writer for every master write. Replaced only by tests. */
  static Executor executor =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "master-csv");
            t.setDaemon(true);
            return t;
          });

  private static final Object LOCK = new Object();
  /** Number of the newest request, or change of file. Newer requests have higher numbers. */
  private static long latest;
  /** Writes queued or running in this process. */
  private static int inFlight;
  /** The file and contents of the newest request, while it is queued or running. */
  private static String queuedUri, queuedHash;

  private MasterSave() {}

  static String hash(String text) {
    try {
      byte[] d =
          MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
      StringBuilder b = new StringBuilder();
      for (byte x : d) b.append(String.format("%02x", x));
      return b.toString();
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }

  /** A new file was chosen: nothing known about it yet, and writes still queued don't count. */
  static void choose(SharedPreferences prefs, String uri) {
    synchronized (LOCK) {
      latest++;
      queuedUri = queuedHash = null;
      prefs
          .edit()
          .putString(URI, uri)
          .remove(HASH)
          .remove(STATUS)
          .remove(WHEN)
          .remove(ERROR)
          .commit();
    }
  }

  /** No file is kept updated any more, e.g. because the chosen one can't be written to later. */
  static void forget(SharedPreferences prefs) {
    choose(prefs, "");
    prefs.edit().remove(URI).commit();
  }

  /**
   * The status to show. A stored {@link #PENDING} is {@link #WRITING} while this process is still
   * working on it, and {@link #INTERRUPTED} otherwise: the app was stopped before the write ended,
   * so the file may hold an older or partial copy, whatever the status before it said.
   */
  static String status(SharedPreferences prefs) {
    synchronized (LOCK) {
      String s = prefs.getString(STATUS, "");
      if (!PENDING.equals(s)) return s;
      return inFlight > 0 ? WRITING : INTERRUPTED;
    }
  }

  /**
   * Whether the automatic update has anything to write. With no transactions at all it writes
   * nothing, so an emptied budget can't wipe the file by accident, and records that the file is
   * now older than the budget.
   */
  static boolean needsWrite(SharedPreferences prefs, String csv, long entries, long now) {
    synchronized (LOCK) {
      if (entries == 0) {
        if (!EMPTY.equals(prefs.getString(STATUS, ""))) {
          // Writes still queued would describe a budget that no longer exists.
          latest++;
          queuedUri = queuedHash = null;
          prefs.edit().putString(STATUS, EMPTY).putLong(WHEN, now).remove(HASH).commit();
        }
        return false;
      }
      String uri = prefs.getString(URI, "");
      String h = hash(csv);
      // The same copy is already on its way to the same file.
      if (inFlight > 0 && uri.equals(queuedUri) && h.equals(queuedHash)) return false;
      return !(SAVED.equals(prefs.getString(STATUS, "")) && h.equals(prefs.getString(HASH, "")));
    }
  }

  /**
   * Queues a write of {@code csv} to the chosen file {@code uri} and records how it went. Marks the
   * file as being written first, so if the app is stopped part way the status says so. {@code
   * done} is told the outcome (on the writing thread); nothing is recorded if a newer request or
   * another file came in meanwhile.
   */
  static void request(
      SharedPreferences prefs, String uri, String csv, Writer writer, long now, Done done) {
    long number;
    String h = hash(csv);
    synchronized (LOCK) {
      number = ++latest;
      inFlight++;
      queuedUri = uri;
      queuedHash = h;
      if (uri.equals(prefs.getString(URI, "")))
        prefs
            .edit()
            .putString(STATUS, PENDING)
            .putLong(WHEN, now)
            .remove(HASH)
            .remove(ERROR)
            .commit();
    }
    run(
        () -> {
          Exception failure = null;
          boolean verified = false;
          try {
            verified = writer.write(uri, csv);
          } catch (Exception ex) {
            failure = ex;
          }
          String status = failure != null ? FAILED : verified ? SAVED : UNVERIFIED;
          boolean current;
          synchronized (LOCK) {
            inFlight--;
            current = number == latest && uri.equals(prefs.getString(URI, ""));
            if (current) {
              queuedUri = queuedHash = null;
              SharedPreferences.Editor e = prefs.edit().putLong(WHEN, now).putString(STATUS, status);
              if (failure != null)
                e.putString(ERROR, failure.getMessage() == null ? "" : failure.getMessage())
                    .remove(HASH);
              else if (verified) e.putString(HASH, h).remove(ERROR);
              // Unchecked writes keep no hash, so the next update writes again rather than trust
              // them.
              else e.remove(HASH).remove(ERROR);
              e.commit();
            }
          }
          if (done != null) done.done(new Outcome(status, failure, current));
        },
        true,
        done);
  }

  /**
   * Writes a file the app won't keep updated (it couldn't keep access to it), in the same queue so
   * it never runs alongside a master write. Records nothing.
   */
  static void once(String uri, String csv, Writer writer, Done done) {
    run(
        () -> {
          Exception failure = null;
          boolean verified = false;
          try {
            verified = writer.write(uri, csv);
          } catch (Exception ex) {
            failure = ex;
          }
          done.done(
              new Outcome(failure != null ? FAILED : verified ? SAVED : UNVERIFIED, failure, true));
        },
        false,
        done);
  }

  private static void run(Runnable job, boolean counted, Done done) {
    try {
      executor.execute(job);
    } catch (RuntimeException rejected) {
      if (counted)
        synchronized (LOCK) {
          inFlight--;
        }
      if (done != null) done.done(new Outcome(FAILED, rejected, false));
    }
  }

  /** Forgets what this process was doing, as if the app had been stopped. For tests. */
  static void resetProcessForTest() {
    synchronized (LOCK) {
      inFlight = 0;
      queuedUri = queuedHash = null;
    }
  }
}
