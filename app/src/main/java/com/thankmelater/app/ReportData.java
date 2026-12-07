package com.thankmelater.app;

import com.thankmelater.app.Finance.Entry;
import java.time.YearMonth;
import java.util.*;

/**
 * Figures for the Reports tab, built from the same month statement as the Spending & saving
 * diagram ({@link CashFlowData}), so the two screens always agree. No Android, no I/O.
 *
 * <ul>
 *   <li>Income: money into Ready to assign (not starting balances or transfers).
 *   <li>Spending: categorized spending in budget accounts, net of refunds. Uncategorized outflows
 *       and debt payments are not spending.
 *   <li>Left over: income minus spending.
 *   <li>Saved: net transfers to the accounts chosen as savings in Spending & saving.
 * </ul>
 */
final class ReportData {
  private ReportData() {}

  static final class Month {
    final YearMonth month;
    final long income, spending, saved;

    Month(YearMonth month, long income, long spending, long saved) {
      this.month = month;
      this.income = income;
      this.spending = spending;
      this.saved = saved;
    }

    long leftOver() {
      return income - spending;
    }
  }

  static final class Result {
    final List<Month> months = new ArrayList<>();
    long income, spending, saved;
    boolean savingsChosen;
    /** True when the range was shortened to start at the first month with any activity. */
    boolean trimmed;
    /** Category to net spending over the whole range, largest first. */
    final Map<String, Long> categories = new LinkedHashMap<>();
    /** Payee to net categorized spending over the whole range, largest first. */
    final Map<String, Long> payees = new LinkedHashMap<>();

    long leftOver() {
      return income - spending;
    }

    /** Share of income left over, in whole percent, or null when there was no income. */
    Integer leftOverPercent() {
      return income <= 0 ? null : (int) Math.round(leftOver() * 100.0 / income);
    }

    boolean empty() {
      for (Month m : months) if (m.income != 0 || m.spending != 0 || m.saved != 0) return false;
      return true;
    }
  }

  /** The {@code count} months ending with {@code last}, oldest first. */
  static Result compute(List<Entry> all, YearMonth last, int count, Set<String> savings) {
    if (count < 1) throw new IllegalArgumentException("Choose at least one month.");
    Result r = new Result();
    r.savingsChosen = !savings.isEmpty();
    Map<String, Long> categories = new HashMap<>(), payees = new HashMap<>();
    Map<String, String> firstDate = new HashMap<>();
    for (Entry e : all) {
      String first = firstDate.get(e.account);
      if (first == null || e.date.compareTo(first) < 0) firstDate.put(e.account, e.date);
    }
    YearMonth start = last.minusMonths(count - 1);
    for (int i = 0; i < count; i++) {
      YearMonth m = start.plusMonths(i);
      CashFlowData.Result c = CashFlowData.compute(all, m, savings);
      r.months.add(new Month(m, c.income, c.spending, c.netSaved()));
      r.income = Math.addExact(r.income, c.income);
      r.spending = Math.addExact(r.spending, c.spending);
      r.saved = Math.addExact(r.saved, c.netSaved());
      for (Map.Entry<String, Long> s : c.categorySpend.entrySet())
        categories.merge(s.getKey(), s.getValue(), Math::addExact);
      for (Map.Entry<String, Long> s : c.categoryRefund.entrySet())
        categories.merge(s.getKey(), -s.getValue(), Math::addExact);
    }
    // Payees use exactly the entries CashFlowData counts as category spending.
    String from = start.atDay(1).toString(), to = last.atEndOfMonth().toString();
    for (Entry e : all) {
      if (e.date.compareTo(from) < 0 || e.date.compareTo(to) > 0) continue;
      if (!e.accountKind.equals("budget") || savings.contains(e.account)) continue;
      if (!e.transfer.isEmpty() || e.category.isEmpty()) continue;
      if (CashFlowData.openingEntry(e, firstDate)) continue;
      payees.merge(e.payee.trim(), -e.amount, Math::addExact);
    }
    sortPositive(categories, r.categories);
    sortPositive(payees, r.payees);
    // Start where the history starts: empty months before it would only flatten the charts and
    // pull the monthly averages down.
    while (r.months.size() > 1 && r.months.get(0).income == 0 && r.months.get(0).spending == 0
        && r.months.get(0).saved == 0 && !r.empty()) {
      r.months.remove(0);
      r.trimmed = true;
    }
    return r;
  }

  private static void sortPositive(Map<String, Long> from, Map<String, Long> into) {
    List<Map.Entry<String, Long>> list = new ArrayList<>();
    for (Map.Entry<String, Long> e : from.entrySet()) if (e.getValue() > 0) list.add(e);
    list.sort(
        (a, b) ->
            b.getValue().equals(a.getValue())
                ? a.getKey().compareToIgnoreCase(b.getKey())
                : Long.compare(b.getValue(), a.getValue()));
    for (Map.Entry<String, Long> e : list) into.put(e.getKey(), e.getValue());
  }
}
