package com.pocketbudget.local;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import org.json.*;

/** Manual, dated off-budget holdings. Mortgage balances belong to their property. */
public final class WealthStore {
  private final BudgetDb helper;

  public WealthStore(BudgetDb helper) {
    this.helper = helper;
  }

  public static void createTables(SQLiteDatabase db) {
    db.execSQL(
        "CREATE TABLE wealth_items(id TEXT PRIMARY KEY NOT NULL,name TEXT NOT NULL,kind TEXT NOT"
            + " NULL CHECK(kind IN ('investment','property','debt','asset')))");
    db.execSQL(
        "CREATE TABLE wealth_values(item_id TEXT NOT NULL REFERENCES wealth_items(id) ON DELETE"
            + " CASCADE,date TEXT NOT NULL,value INTEGER NOT NULL CHECK(value>=0),debt INTEGER NOT"
            + " NULL CHECK(debt>=0),note TEXT NOT NULL,PRIMARY KEY(item_id,date))");
  }

  public static final class Item {
    public final String id, name, kind;

    public Item(String id, String name, String kind) {
      this.id = id;
      this.name = name;
      this.kind = kind;
    }
  }

  public static final class Valuation {
    public String date, note;
    public long value, debt;

    public Valuation(String date, long value, long debt, String note) {
      this.date = date;
      this.value = value;
      this.debt = debt;
      this.note = note;
    }
  }

  public static final class Snapshot {
    public String date;
    public long cash, investments, property, other, liabilities;
    public int missing;

    public long assets() {
      return Math.addExact(Math.addExact(cash, investments), Math.addExact(property, other));
    }

    public long net() {
      return Math.subtractExact(assets(), liabilities);
    }
  }

  public List<Item> items() {
    List<Item> result = new ArrayList<>();
    try (Cursor c =
        helper
            .getReadableDatabase()
            .rawQuery("SELECT id,name,kind FROM wealth_items ORDER BY name COLLATE NOCASE", null)) {
      while (c.moveToNext()) result.add(new Item(c.getString(0), c.getString(1), c.getString(2)));
    }
    return result;
  }

  private void insertItem(Item item) {
    if (item.id.trim().isEmpty()
        || item.name.trim().isEmpty()
        || item.name.length() > 100
        || !Arrays.asList("investment", "property", "debt", "asset").contains(item.kind))
      throw new IllegalArgumentException("Enter a name and a valid holding type.");
    ContentValues values = new ContentValues();
    values.put("id", item.id);
    values.put("name", item.name.trim());
    values.put("kind", item.kind);
    helper.getWritableDatabase().insertOrThrow("wealth_items", null, values);
  }

  public Item add(String name, String kind, Valuation value) {
    Item item = new Item(UUID.randomUUID().toString(), name, kind);
    SQLiteDatabase db = helper.getWritableDatabase();
    db.beginTransaction();
    try {
      insertItem(item);
      record(item, value);
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
    return item;
  }

  public void record(Item item, Valuation value) {
    record(item, value, false);
  }

  private void record(Item item, Valuation value, boolean restoring) {
    Finance.date(value.date, "uuuu-MM-dd");
    if (!restoring && LocalDate.parse(value.date).isAfter(LocalDate.now()))
      throw new IllegalArgumentException("Use today or an earlier valuation date.");
    Finance.cents(Finance.decimal(value.value), false);
    Finance.cents(Finance.decimal(value.debt), false);
    if (value.value < 0 || value.debt < 0 || (!item.kind.equals("property") && value.debt != 0))
      throw new IllegalArgumentException(
          "Enter positive balances. Only property has a separate mortgage balance.");
    ContentValues row = new ContentValues();
    row.put("item_id", item.id);
    row.put("date", value.date);
    row.put("value", value.value);
    row.put("debt", value.debt);
    row.put("note", value.note);
    if (helper
            .getWritableDatabase()
            .insertWithOnConflict("wealth_values", null, row, SQLiteDatabase.CONFLICT_REPLACE)
        == -1) throw new IllegalArgumentException("Could not save this valuation.");
  }

  public List<Valuation> history(Item item) {
    List<Valuation> result = new ArrayList<>();
    try (Cursor c =
        helper
            .getReadableDatabase()
            .rawQuery(
                "SELECT date,value,debt,note FROM wealth_values WHERE item_id=? ORDER BY date DESC",
                new String[] {item.id})) {
      while (c.moveToNext())
        result.add(new Valuation(c.getString(0), c.getLong(1), c.getLong(2), c.getString(3)));
    }
    return result;
  }

  public Valuation latest(Item item, String date) {
    try (Cursor c =
        helper
            .getReadableDatabase()
            .rawQuery(
                "SELECT date,value,debt,note FROM wealth_values WHERE item_id=? AND date<=? ORDER"
                    + " BY date DESC LIMIT 1",
                new String[] {item.id, date})) {
      return c.moveToFirst()
          ? new Valuation(c.getString(0), c.getLong(1), c.getLong(2), c.getString(3))
          : null;
    }
  }

  public void remove(Item item) {
    helper.getWritableDatabase().delete("wealth_items", "id=?", new String[] {item.id});
  }

  public Snapshot snapshot(String date) {
    Finance.date(date, "uuuu-MM-dd");
    Snapshot s = new Snapshot();
    s.date = date;
    try (Cursor c =
        helper
            .getReadableDatabase()
            .rawQuery(
                "SELECT SUM(entries.amount),accounts.kind FROM entries JOIN accounts ON"
                    + " entries.account=accounts.name WHERE date<=? GROUP BY account,accounts.kind",
                new String[] {date})) {
      while (c.moveToNext()) {
        long balance = c.getLong(0);
        if (balance < 0) s.liabilities = Math.addExact(s.liabilities, -balance);
        else if (c.getString(1).equals("investment"))
          s.investments = Math.addExact(s.investments, balance);
        else if (c.getString(1).equals("asset")) s.other = Math.addExact(s.other, balance);
        else s.cash = Math.addExact(s.cash, balance);
      }
    }
    for (Item item : items()) {
      Valuation v = latest(item, date);
      if (v == null) {
        s.missing++;
        continue;
      }
      switch (item.kind) {
        case "investment":
          s.investments = Math.addExact(s.investments, v.value);
          break;
        case "property":
          s.property = Math.addExact(s.property, v.value);
          s.liabilities = Math.addExact(s.liabilities, v.debt);
          break;
        case "debt":
          s.liabilities = Math.addExact(s.liabilities, v.value);
          break;
        default:
          s.other = Math.addExact(s.other, v.value);
      }
    }
    return s;
  }

  public List<Snapshot> timeline(int months) {
    List<Snapshot> result = new ArrayList<>();
    LocalDate now = LocalDate.now();
    for (int i = months - 1; i >= 0; i--) {
      LocalDate day = YearMonth.now().minusMonths(i).atEndOfMonth();
      result.add(snapshot((day.isAfter(now) ? now : day).toString()));
    }
    return result;
  }

  public String csv() {
    StringBuilder out =
        new StringBuilder("item_id,name,type,date,value,mortgage,net_value,note\r\n");
    for (Item item : items())
      for (Valuation value : history(item)) {
        long net = item.kind.equals("debt") ? -value.value : value.value - value.debt;
        out.append(Finance.csvCell(item.id))
            .append(',')
            .append(Finance.csvCell(item.name))
            .append(',')
            .append(item.kind)
            .append(',')
            .append(value.date)
            .append(',')
            .append(Finance.decimal(value.value))
            .append(',')
            .append(Finance.decimal(value.debt))
            .append(',')
            .append(Finance.decimal(net))
            .append(',')
            .append(Finance.csvCell(value.note))
            .append("\r\n");
      }
    return out.toString();
  }

  public void writeBackup(JSONObject root) throws JSONException {
    JSONArray items = new JSONArray(), values = new JSONArray();
    for (Item item : items()) {
      JSONObject row = new JSONObject();
      row.put("id", item.id);
      row.put("name", item.name);
      row.put("kind", item.kind);
      items.put(row);
      for (Valuation v : history(item)) {
        row = new JSONObject();
        row.put("item_id", item.id);
        row.put("date", v.date);
        row.put("value", v.value);
        row.put("debt", v.debt);
        row.put("note", v.note);
        values.put(row);
      }
    }
    root.put("wealth_items", items);
    root.put("wealth_values", values);
  }

  public void readBackup(JSONObject root) throws JSONException {
    Map<String, Item> known = new HashMap<>();
    JSONArray items = root.getJSONArray("wealth_items"),
        values = root.getJSONArray("wealth_values");
    for (int i = 0; i < items.length(); i++) {
      JSONObject row = items.getJSONObject(i);
      Item item = new Item(row.getString("id"), row.getString("name"), row.getString("kind"));
      insertItem(item);
      known.put(item.id, item);
    }
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < values.length(); i++) {
      JSONObject row = values.getJSONObject(i);
      String id = row.getString("item_id"), date = row.getString("date");
      Item item = known.get(id);
      if (item == null || !seen.add(id + "/" + date))
        throw new IllegalArgumentException("Invalid holding reference or duplicate valuation.");
      record(
          item,
          new Valuation(date, integer(row, "value"), integer(row, "debt"), row.getString("note")),
          true);
    }
    for (Item item : known.values())
      if (history(item).isEmpty())
        throw new IllegalArgumentException("Each holding needs at least one valuation.");
  }

  private long integer(JSONObject row, String field) throws JSONException {
    Object n = row.get(field);
    if (!(n instanceof Integer) && !(n instanceof Long))
      throw new IllegalArgumentException("Valuations must be integer cents.");
    return ((Number) n).longValue();
  }
}
