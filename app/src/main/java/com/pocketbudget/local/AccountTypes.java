package com.pocketbudget.local;

import java.util.Arrays;
import java.util.List;

final class AccountTypes {
  static final List<String> IDS =
      Arrays.asList(
          "unspecified",
          "checking",
          "savings",
          "credit_card",
          "loan",
          "mortgage",
          "cash",
          "investment",
          "other");
  static final List<String> LABELS =
      Arrays.asList(
          "Unspecified",
          "Checking",
          "Savings",
          "Credit card",
          "Loan",
          "Mortgage",
          "Cash",
          "Investment",
          "Other");

  static String label(String id) {
    return LABELS.get(IDS.indexOf(id));
  }

  static String defaultKind(String id) {
    return id.equals("loan") || id.equals("mortgage")
        ? "debt"
        : id.equals("investment") ? "investment" : "budget";
  }
}
