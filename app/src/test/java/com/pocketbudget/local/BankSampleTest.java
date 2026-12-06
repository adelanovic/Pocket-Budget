package com.pocketbudget.local;

import static org.junit.Assert.*;

import java.nio.file.*;
import java.util.*;
import org.junit.Test;

public class BankSampleTest {
  @Test
  public void syntheticAmexAndChaseSamplesPreservePurchaseRefundAndPaymentSigns() throws Exception {
    for (String bank : List.of("amex", "chase")) {
      String text = new String(Files.readAllBytes(Paths.get("../samples/" + bank + "-format-synthetic.csv")),java.nio.charset.StandardCharsets.UTF_8);
      var rows = Finance.parseCsv(text, ',');
      var header = rows.get(0);
      var mapping = new CsvImport.Mapping();
      mapping.date = CsvImport.guess(header, "Transaction Date", "Date");
      mapping.payee = CsvImport.guess(header, "Description");
      mapping.amount = CsvImport.guess(header, "Amount");
      mapping.reverse = bank.equals("amex");
      mapping.account = "Demo " + bank;
      var preview = CsvImport.preview(rows, mapping, List.of());
      assertTrue(preview.errors.toString(), preview.errors.isEmpty());
      assertEquals(4, preview.entries.size());
      long[] expected = {-8240, -1760, 1000, 5000};
      long total = 0;
      for (int i = 0; i < 4; i++) {
        assertEquals(expected[i], preview.entries.get(i).amount);
        total += preview.entries.get(i).amount;
      }
      assertEquals(-4000, total);
      assertEquals(4, CsvImport.preview(rows, mapping, preview.entries).duplicates.size());
    }
  }
}
