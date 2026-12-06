package com.pocketbudget.local;

import static org.junit.Assert.*;

import com.pocketbudget.local.Finance.Entry;
import java.util.*;
import org.junit.Test;

public class FinanceTest {
  @Test
  public void exactMoneyAndFormats() {
    assertEquals(10, Finance.cents("0.10", false));
    assertEquals(123456, Finance.cents("$1,234.56", false));
    assertEquals(-123456, Finance.cents("(1,234.56)", false));
    assertEquals(123456, Finance.cents("€1.234,56", true));
    assertEquals("-0.01", Finance.decimal(-1));
    for (String bad :
        new String[] {"NaN", "1.001", "12,34", "", "1e3", "--1", "9999999999999999999"})
      assertThrows(IllegalArgumentException.class, () -> Finance.cents(bad, false));
  }

  @Test
  public void datesAreStrictAndExplicit() {
    assertEquals("2026-03-02", Finance.date("3/2/2026", "M/d/uuuu"));
    assertEquals("2026-02-03", Finance.date("3/2/2026", "d/M/uuuu"));
    assertThrows(IllegalArgumentException.class, () -> Finance.date("2/29/2026", "M/d/uuuu"));
  }

  @Test
  public void csvHandlesBomQuotesMultilineAndDelimiter() {
    String csv =
        "\uFEFFdate;payee;amount\r\n2026-12-01;\"Coffee; \"\"shop\"\"\nDowntown\";-3,50\r\n";
    assertEquals(';', Finance.delimiter(csv));
    List<List<String>> rows = Finance.parseCsv(csv, ';');
    assertEquals(2, rows.size());
    assertEquals("Coffee; \"shop\"\nDowntown", rows.get(1).get(1));
    assertThrows(IllegalArgumentException.class, () -> Finance.parseCsv("a,b\n\"broken", ','));
  }

  @Test
  public void spreadsheetTextEscapingIsReversible() {
    for (String s :
        new String[] {
          "=HYPERLINK(\"bad\")", "  +123", "@sum", "-payee", "'original", "hello,\nworld"
        }) {
      String cell = Finance.parseCsv(Finance.csvCell(s), ',').get(0).get(0);
      assertEquals(s, Finance.unescapeCell(cell));
      if (s.charAt(0) == '=') assertTrue(cell.startsWith("'="));
    }
  }

  private CsvImport.Mapping mapping() {
    CsvImport.Mapping m = new CsvImport.Mapping();
    m.date = 0;
    m.payee = 1;
    m.amount = 2;
    m.account = "Bank";
    return m;
  }

  @Test
  public void importCountsExistingDuplicatesWithoutDroppingIdenticalNewPurchases() {
    String csv = "Date,Description,Amount\n12/1/2026,Coffee,-5.00\n12/1/2026,Coffee,-5.00";
    Entry e = new Entry();
    e.account = "Bank";
    e.date = "2026-12-01";
    e.payee = "Coffee";
    e.amount = -500;
    CsvImport.Preview p = CsvImport.preview(Finance.parseCsv(csv, ','), mapping(), List.of(e));
    assertEquals(2, p.entries.size());
    assertEquals(1, p.duplicates.size());
    assertTrue(p.errors.isEmpty());
  }

  @Test
  public void debitCreditAndReversedSignedAmounts() {
    CsvImport.Mapping m = mapping();
    m.amount = -1;
    m.debit = 2;
    m.credit = 3;
    CsvImport.Preview p =
        CsvImport.preview(
            Finance.parseCsv(
                "Date,Payee,Debit,Credit\n12/1/2026,Shop,30.10,\n12/2/2026,Pay,,1000.00", ','),
            m,
            List.of());
    assertEquals(-3010, p.entries.get(0).amount);
    assertEquals(100000, p.entries.get(1).amount);
    m = mapping();
    m.reverse = true;
    p =
        CsvImport.preview(
            Finance.parseCsv("Date,Payee,Amount\n12/1/2026,Shop,15.00", ','), m, List.of());
    assertEquals(-1500, p.entries.get(0).amount);
  }

  @Test
  public void invalidRowsAreReportedWithRowNumbers() {
    CsvImport.Preview p =
        CsvImport.preview(
            Finance.parseCsv(
                "Date,Payee,Amount\n2/30/2026,Shop,1.00\n12/1/2026,Shop,1.001\n12/1/2026", ','),
            mapping(),
            List.of());
    assertEquals(3, p.errors.size());
    assertTrue(p.errors.get(0).startsWith("Row 2:"));
    assertTrue(p.entries.isEmpty());
  }
}
