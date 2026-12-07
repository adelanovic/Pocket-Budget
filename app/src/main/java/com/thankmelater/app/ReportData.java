package com.thankmelater.app;

import com.thankmelater.app.Finance.Entry;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/**
 * Figures for the Reports tab, built from the same month statement as the Spending & saving
 * diagram ({@link CashFlowData}), so the two screens always agree. No Android, no I/O.
 *
 * <ul>
 *   <li>Income: money into Ready to assign (not starting balances or transfers).
 *   <li>Spending: categorized spending in budget accounts. Within a month, refunds reduce their own
 *       category's spending. When a category's refunds are larger than its spending that month
 *       (say a purchase in January refunded in February), the difference is a refund, shown on its
 *       own rather than dropped or turned into negative spending.
 *   <li>Left over: income plus refunds minus spending.
 *   <li>Saved: net transfers to the accounts chosen as savings in Spending & saving.
 * </ul>
 *
 * <p>Category totals add up to the spending total, and category refunds to the refund total, so
 * every share is of a whole it belongs to. Payees are netted over the whole range; a payee that
 * gave back more than it was paid is listed as a refund.
 *
 * <p>Entries dated after {@code asOf} are left out, so the current month is "so far".
 */
final class ReportData {
  private ReportData() {}

  static final class Month {
    final YearMonth month;
    final long income, spending, refunds, saved;

    Month(YearMonth month, long income, long spending, long refunds, long saved) {
      this.month = month;
      this.income = income;
      this.spending = spending;
      this.refunds = refunds;
      this.saved = saved;
    }

    long leftOver() {
      return income + refunds - spending;
    }
  }

  static final class Result {
    final List<Month> months = new ArrayList<>();
    long income, spending, refunds, saved;
    boolean savingsChosen;
    /** True when the range was shortened to start at the first month with any activity. */
    boolean trimmed;
    /** First and last day the figures cover (ISO dates); the last is never after "as of". */
    String from, to;
    /** Category to spending over the range, largest first. Adds up to {@link #spending}. */
    final Map<String, Long> categories = new LinkedHashMap<>();
    /** Category to refunds beyond that month's spending, largest first. Adds up to refunds. */
    final Map<String, Long> categoryRefunds = new LinkedHashMap<>();
    /** Payee to net categorized spending over the range, largest first. */
    final Map<String, Long> payees = new LinkedHashMap<>();
    /** Payee to net money back over the range (refunds larger than payments), largest first. */
    final Map<String, Long> payeeRefunds = new LinkedHashMap<>();

    long leftOver() {
      return income + refunds - spending;
    }

    /** Total of {@link #payees}: what the share of each payee is measured against. */
    long payeeTotal() {
      long total = 0;
      for (long v : payees.values()) total = Math.addExact(total, v);
      return total;
    }

    /** Share of income left over, in whole percent, or null when there was no income. */
    Integer leftOverPercent() {
      return income <= 0 ? null : (int) Math.round(leftOver() * 100.0 / income);
    }

    boolean empty() {
      for (Month m : months)
        if (m.income != 0 || m.spending != 0 || m.refunds != 0 || m.saved != 0) return false;
      return categories.isEmpty() && categoryRefunds.isEmpty() && payees.isEmpty();
    }
  }

  /** The {@code count} months ending with {@code last}, every day of them. */
  static Result compute(List<Entry> all, YearMonth last, int count, Set<String> savings) {
    return compute(all, last.atEndOfMonth(), count, savings);
  }

  /** The {@code count} months ending with the month of {@code asOf}, up to and including it. */
  static Result compute(List<Entry> all, LocalDate asOf, int count, Set<String> savings) {
    if (count < 1) throw new IllegalArgumentException("Choose at least one month.");
    Result r = new Result();
    r.savingsChosen = !savings.isEmpty();
    String cutoff = asOf.toString();
    Map<String, String> firstDate = firstDates(all);
    // Transfer pairs share a date, so cutting at a date never splits one.
    List<Entry> known = new ArrayList<>();
    for (Entry e : all) if (e.date.compareTo(cutoff) <= 0) known.add(e);

    YearMonth last = YearMonth.from(asOf), start = last.minusMonths(count - 1);
    // Start where the history starts: months before the first record would only flatten the
    // charts and pull the monthly averages down.
    String earliest = null;
    for (Entry e : known)
      if ((e.accountKind.equals("budget") || savings.contains(e.account))
          && (earliest == null || e.date.compareTo(earliest) < 0)) earliest = e.date;
    if (earliest != null) {
      YearMonth first = YearMonth.parse(earliest.substring(0, 7));
      if (first.isAfter(start) && !first.isAfter(last)) {
        r.trimmed = true;
        start = first;
      }
    }
    r.from = start.atDay(1).toString();
    r.to = cutoff;

    Map<String, Long> categories = new HashMap<>(), refunds = new HashMap<>();
    for (YearMonth m = start; !m.isAfter(last); m = m.plusMonths(1)) {
      CashFlowData.Result c = CashFlowData.compute(known, m, savings);
      r.months.add(new Month(m, c.income, c.spending, c.refunds, c.netSaved()));
      r.income = Math.addExact(r.income, c.income);
      r.spending = Math.addExact(r.spending, c.spending);
      r.refunds = Math.addExact(r.refunds, c.refunds);
      r.saved = Math.addExact(r.saved, c.netSaved());
      for (Map.Entry<String, Long> s : c.categorySpend.entrySet())
        categories.merge(s.getKey(), s.getValue(), Math::addExact);
      for (Map.Entry<String, Long> s : c.categoryRefund.entrySet())
        refunds.merge(s.getKey(), s.getValue(), Math::addExact);
    }
    // Payees use exactly the entries CashFlowData counts as category spending.
    Map<String, Long> payees = new HashMap<>();
    for (Entry e : known)
      if (e.date.compareTo(r.from) >= 0 && counts(e, savings, firstDate))
        payees.merge(e.payee.trim(), -e.amount, Math::addExact);
    Map<String, Long> payeeRefunds = new HashMap<>();
    for (Map.Entry<String, Long> p : payees.entrySet())
      if (p.getValue() < 0) payeeRefunds.put(p.getKey(), -p.getValue());
    sortPositive(categories, r.categories);
    sortPositive(refunds, r.categoryRefunds);
    sortPositive(payees, r.payees);
    sortPositive(payeeRefunds, r.payeeRefunds);
    return r;
  }

  /** Each account's first date, for spotting starting balances the way CashFlowData does. */
  static Map<String, String> firstDates(List<Entry> all) {
    Map<String, String> firstDate = new HashMap<>();
    for (Entry e : all) {
      String first = firstDate.get(e.account);
      if (first == null || e.date.compareTo(first) < 0) firstDate.put(e.account, e.date);
    }
    return firstDate;
  }

  /**
   * Whether an entry counts toward category spending or refunds: categorized, in a budget account
   * that is not a chosen savings account, not a transfer and not a starting balance.
   */
  static boolean counts(Entry e, Set<String> savings, Map<String, String> firstDate) {
    return e.accountKind.equals("budget")
        && !savings.contains(e.account)
        && e.transfer.isEmpty()
        && !e.category.isEmpty()
        && !CashFlowData.openingEntry(e, firstDate);
  }

  /** Which part of a category's figures a drilldown shows. */
  static final String ALL = "", SPENDING = "spending", REFUNDS = "refunds";

  /**
   * The transactions behind one category or payee figure on the report: dated {@code from} to
   * {@code to}, counted the same way, matching the category exactly or the payee exactly (after
   * trimming, as the report groups them). Pass "" for the one not used.
   *
   * <p>A category's spending and its refunds are worked out month by month, so {@code part} picks
   * the months behind each: {@link #SPENDING} keeps the months where the category spent more than
   * it got back, {@link #REFUNDS} the months where it got back more, and {@link #ALL} every month.
   * The transactions kept then add up to exactly the figure tapped. Payees are netted over the
   * whole range, so a payee always shows every month.
   */
  static List<Entry> behind(
      List<Entry> all,
      String from,
      String to,
      Set<String> savings,
      String category,
      String payee,
      String part) {
    Map<String, String> firstDate = firstDates(all);
    List<Entry> result = new ArrayList<>();
    Map<String, Long> monthNet = new HashMap<>();
    for (Entry e : all) {
      if (e.date.compareTo(from) < 0 || e.date.compareTo(to) > 0) continue;
      if (!counts(e, savings, firstDate)) continue;
      if (!category.isEmpty() && !e.category.equals(category)) continue;
      if (!payee.isEmpty() && !e.payee.trim().equals(payee)) continue;
      result.add(e);
      monthNet.merge(e.date.substring(0, 7), e.amount, Math::addExact);
    }
    if (category.isEmpty() || part.equals(ALL)) return result;
    boolean refunds = part.equals(REFUNDS);
    List<Entry> kept = new ArrayList<>();
    for (Entry e : result) {
      long net = monthNet.get(e.date.substring(0, 7));
      if (refunds ? net > 0 : net < 0) kept.add(e);
    }
    return kept;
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
