package com.pocketbudget.local;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Automatic full backups kept in the app's private storage: one per day, plus one before every
 * import or restore. They protect against mistakes, not against losing the phone, so the app still
 * reminds the owner to save a backup elsewhere.
 */
final class Snapshots {
  static final int KEEP_DAILY = 14, KEEP_EVENTS = 10;
  private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd-HHmmss");

  static final class Snapshot {
    final File file;
    final String label;

    Snapshot(File file, String label) {
      this.file = file;
      this.label = label;
    }
  }

  private Snapshots() {}

  private static File dir(Context context) {
    File d = new File(context.getFilesDir(), "snapshots");
    if (!d.isDirectory() && !d.mkdirs()) throw new IllegalStateException("No snapshot folder.");
    return d;
  }

  /** Saves a snapshot named for {@code reason}, e.g. "daily" or "before-import". */
  static void take(Context context, BudgetDb db, String reason) throws Exception {
    File target =
        new File(dir(context), LocalDateTime.now().format(STAMP) + "_" + reason + ".json");
    File temp = new File(target.getPath() + ".tmp");
    try (OutputStream out = new FileOutputStream(temp)) {
      out.write(db.backup().getBytes(StandardCharsets.UTF_8));
    }
    if (!temp.renameTo(target)) throw new IOException("Could not save snapshot.");
    int daily = 0, events = 0;
    for (Snapshot s : list(context)) {
      boolean isDaily = s.file.getName().contains("_daily");
      if (isDaily ? ++daily > KEEP_DAILY : ++events > KEEP_EVENTS) s.file.delete();
    }
  }

  /** Takes today's snapshot once per day when there is data worth protecting. */
  static void daily(Context context, BudgetDb db) {
    try {
      String today = LocalDate.now().toString();
      for (Snapshot s : list(context))
        if (s.file.getName().startsWith(today) && s.file.getName().contains("_daily")) return;
      if (db.scalar("SELECT COUNT(*) FROM entries") == 0) return;
      take(context, db, "daily");
    } catch (Exception ignored) {
      // A failed automatic snapshot must never block opening the app.
    }
  }

  /** Newest first. */
  static List<Snapshot> list(Context context) {
    File[] files = dir(context).listFiles((d, name) -> name.endsWith(".json"));
    List<Snapshot> result = new ArrayList<>();
    if (files == null) return result;
    Arrays.sort(files, (a, b) -> b.getName().compareTo(a.getName()));
    for (File f : files) result.add(new Snapshot(f, label(f.getName())));
    return result;
  }

  static String label(String name) {
    String stamp = name.substring(0, Math.min(17, name.length()));
    String reason = name.contains("_") ? name.substring(name.indexOf('_') + 1) : "";
    reason = reason.replace(".json", "");
    String when;
    try {
      when =
          LocalDateTime.parse(stamp, STAMP)
              .format(DateTimeFormatter.ofPattern("MMM d, uuuu · h:mm a", Locale.getDefault()));
    } catch (RuntimeException ex) {
      when = stamp;
    }
    switch (reason) {
      case "daily":
        return when + " · Daily";
      case "before-import":
        return when + " · Before import";
      case "before-restore":
        return when + " · Before restore";
      default:
        return when;
    }
  }

  static String read(Snapshot s) throws IOException {
    try (InputStream in = new FileInputStream(s.file);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] chunk = new byte[8192];
      int n;
      while ((n = in.read(chunk)) != -1) out.write(chunk, 0, n);
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
  }
}
