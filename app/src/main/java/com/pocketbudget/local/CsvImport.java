package com.pocketbudget.local;

import com.pocketbudget.local.Finance.Entry;
import java.util.*;

public final class CsvImport {
  public static final String MASTER_HEADER =
      "id,date,account,category,payee,memo,amount,cleared,transfer_id,account_type,account_subtype";

  public static boolean isMaster(List<String> header) {
    String value = String.join(",", header);
    return value.equals(MASTER_HEADER)
        || value.equals(
            "id,date,account,category,payee,memo,amount,cleared,transfer_id,account_type")
        || value.equals("id,date,account,category,payee,memo,amount,cleared,transfer_id");
  }

  public static class Mapping {
    public int date = -1, payee = -1, amount = -1, debit = -1, credit = -1, memo = -1;
    public boolean reverse, decimalComma;
    public String pattern = "M/d/uuuu", account = "", category = "";
  }

  public static class Preview {
    public final List<Entry> entries = new ArrayList<>();
    public final List<String> errors = new ArrayList<>();
    public final Set<String> duplicates = new HashSet<>(), existingIds = new HashSet<>();
    public boolean master;
  }

  public static int guess(List<String> headers, String... terms) {
    for (String term : terms)
      for (int i = 0; i < headers.size(); i++)
        if (headers.get(i).trim().equalsIgnoreCase(term)) return i;
    return -1;
  }

  private static String cell(List<String> row, int index) {
    return index < 0 ? "" : row.get(index).trim();
  }

  public static Preview preview(List<List<String>> rows, Mapping m, List<Entry> existing) {
    if (rows.size() < 2)
      throw new IllegalArgumentException("CSV needs a header and at least one transaction.");
    Preview p = new Preview();
    p.master = isMaster(rows.get(0));
    if (!p.master && (m.date < 0 || m.payee < 0 || (m.amount < 0 && m.debit < 0 && m.credit < 0)))
      throw new IllegalArgumentException("Map date, payee, and an amount or debit/credit column.");
    Map<String, Integer> counts = new HashMap<>();
    Set<String> ids = new HashSet<>();
    for (Entry e : existing) {
      ids.add(e.id);
      counts.merge(e.fingerprint(), 1, Integer::sum);
    }
    Set<String> fileIds = new HashSet<>();
    for (int i = 1; i < rows.size(); i++)
      try {
        List<String> r = rows.get(i);
        if (r.size() != rows.get(0).size())
          throw new IllegalArgumentException("Column count differs from header.");
        Entry e = new Entry();
        if (p.master) {
          e.id = Finance.unescapeCell(r.get(0));
          e.date = Finance.date(r.get(1), "uuuu-MM-dd");
          e.account = Finance.unescapeCell(r.get(2));
          e.category = Finance.unescapeCell(r.get(3));
          e.payee = Finance.unescapeCell(r.get(4));
          e.memo = Finance.unescapeCell(r.get(5));
          e.amount = Finance.cents(r.get(6), false);
          if (!r.get(7).equals("true") && !r.get(7).equals("false"))
            throw new IllegalArgumentException("Invalid cleared flag.");
          e.cleared = Boolean.parseBoolean(r.get(7));
          e.transfer = Finance.unescapeCell(r.get(8));
          if (r.size() > 9) {
            e.accountKind = r.get(9);
            if (!Arrays.asList("budget", "investment", "debt", "asset").contains(e.accountKind))
              throw new IllegalArgumentException("Invalid account type.");
          }
          if (r.size() > 10) {
            e.accountSubtype = r.get(10);
            if (!AccountTypes.IDS.contains(e.accountSubtype))
              throw new IllegalArgumentException("Invalid account subtype.");
          }
          if (e.id.trim().isEmpty() || e.account.trim().isEmpty() || !fileIds.add(e.id))
            throw new IllegalArgumentException("Missing or repeated transaction ID/account.");
          if (ids.contains(e.id)) {
            p.duplicates.add(e.id);
            p.existingIds.add(e.id);
          }
        } else {
          e.date = Finance.date(cell(r, m.date), m.pattern);
          e.payee = cell(r, m.payee);
          e.memo = cell(r, m.memo);
          e.account = m.account;
          e.category = m.category;
          if (m.amount >= 0)
            e.amount = Finance.cents(cell(r, m.amount), m.decimalComma) * (m.reverse ? -1 : 1);
          else {
            String debit = cell(r, m.debit), credit = cell(r, m.credit);
            long d = debit.isEmpty() ? 0 : Finance.cents(debit, m.decimalComma),
                c = credit.isEmpty() ? 0 : Finance.cents(credit, m.decimalComma);
            if (d < 0 || c < 0)
              throw new IllegalArgumentException(
                  "Debit/credit columns must be positive; use signed Amount for negative values.");
            e.amount = c - d;
          }
          int count = counts.getOrDefault(e.fingerprint(), 0);
          if (count > 0) {
            p.duplicates.add(e.id);
            counts.put(e.fingerprint(), count - 1);
          }
        }
        if (e.payee.trim().isEmpty()) throw new IllegalArgumentException("Payee is blank.");
        p.entries.add(e);
      } catch (RuntimeException ex) {
        p.errors.add("Row " + (i + 1) + ": " + ex.getMessage());
      }
    return p;
  }
}
