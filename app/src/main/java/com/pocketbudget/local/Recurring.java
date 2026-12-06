package com.pocketbudget.local;

import java.time.LocalDate;
import java.util.*;

/**
 * A repeating transaction such as rent, a paycheck or a subscription. Each occurrence is dated
 * {@code start} plus n periods, so monthly rules that start on the 31st land on the last day of
 * shorter months without drifting.
 */
public final class Recurring {
  public static final List<String> EVERY = Arrays.asList("week", "2weeks", "month", "year");
  public static final List<String> LABELS =
      Arrays.asList("Weekly", "Every 2 weeks", "Monthly", "Yearly");
  /** Safety cap on occurrences entered in one go, e.g. after months without opening the app. */
  static final int MAX_CATCH_UP = 400;

  public String id = UUID.randomUUID().toString(),
      account = "",
      category = "",
      payee = "",
      memo = "",
      every = "month",
      start = LocalDate.now().toString();
  public long amount;
  /** Occurrences already entered (or skipped). */
  public int posted;

  public static LocalDate occurrence(String start, String every, int n) {
    LocalDate s = LocalDate.parse(start);
    switch (every) {
      case "week":
        return s.plusWeeks(n);
      case "2weeks":
        return s.plusWeeks(2L * n);
      case "month":
        return s.plusMonths(n);
      case "year":
        return s.plusYears(n);
      default:
        throw new IllegalArgumentException("Unknown repeat interval.");
    }
  }

  public LocalDate next() {
    return occurrence(start, every, posted);
  }

  public String label() {
    int i = EVERY.indexOf(every);
    return i < 0 ? every : LABELS.get(i);
  }

  void validate() {
    Finance.date(start, "uuuu-MM-dd");
    if (!EVERY.contains(every)) throw new IllegalArgumentException("Choose how often it repeats.");
    if (account.trim().isEmpty() || payee.trim().isEmpty())
      throw new IllegalArgumentException("Account and payee are required.");
    if (amount == 0) throw new IllegalArgumentException("Enter an amount.");
    Finance.cents(Finance.decimal(amount), false);
    if (posted < 0) throw new IllegalArgumentException("Invalid repeat count.");
  }
}
