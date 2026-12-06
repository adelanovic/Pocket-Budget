package com.thankmelater.app;

import static org.junit.Assert.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class YnabImportTest {
  private BudgetDb db;
  private static final String HEADER =
      "Account,Flag,Date,Payee,Category Group,Category,Memo,Outflow,Inflow,Cleared\n";
  private static final String REGISTER =
      HEADER
          + "Checking,,01/01/2025,Starting Balance,Inflow,Ready to Assign,,0,1000,Cleared\n"
          + "Checking,,01/02/2025,Shop,Living,Food,,50,0,Cleared\n"
          + "Checking,,01/03/2025,Transfer : Savings,,,,100,0,Cleared\n"
          + "Savings,,01/03/2025,Transfer : Checking,,,,0,100,Cleared\n"
          + "Fund,,01/01/2025,Starting Balance,,,,0,5000,Reconciled\n"
          + "Checking,,01/04/2025,Transfer : Fund,Future,Investing,,200,0,Cleared\n"
          + "Fund,,01/04/2025,Transfer : Checking,,,,0,200,Cleared\n";
  private static final String PLAN =
      "Month,Category Group,Category,Assigned,Activity,Available\n"
          + "Jan 2025,Living,Food,100,-50,50\n"
          + "Jan 2025,Future,Investing,200,-200,0\n"
          + "Jan 2025,Credit Card Payments,Visa,50,0,50\n";

  @Before
  public void before() {
    RuntimeEnvironment.getApplication().deleteDatabase("pocket-budget.db");
    db = new BudgetDb(RuntimeEnvironment.getApplication());
  }

  @After
  public void after() {
    db.close();
  }

  private Map<String, String> kinds() {
    Map<String, String> m = new LinkedHashMap<>();
    m.put("Checking", "budget");
    m.put("Savings", "budget");
    m.put("Fund", "investment");
    return m;
  }

  private YnabImport.Preview preview(String register, String plan) {
    YnabImport.Sources s = new YnabImport.Sources();
    s.addText(register);
    if (plan != null) s.addText(plan);
    return YnabImport.preview(s, "M/d/uuuu", false, kinds(), plan != null);
  }

  @Test
  public void accountTypesCanBeChosenDuringMigration() {
    YnabImport.Sources s = new YnabImport.Sources();
    s.addText(REGISTER);
    Map<String, String> k = kinds();
    k.put("Savings", "budget/savings");
    k.put("Fund", "investment/investment");
    YnabImport.Preview p = YnabImport.preview(s, "M/d/uuuu", false, k, false);
    assertEquals(Collections.emptyList(), p.errors);
    assertEquals("investment", p.accountKinds.get("Fund"));
    YnabImport.commit(db, p);
    assertEquals("savings", db.accountSubtype("Savings"));
    assertEquals("investment", db.accountSubtype("Fund"));
    assertEquals("investment", db.accountKind("Fund"));
    assertEquals("budget/credit_card", YnabImportActivity.guessKind("Chase Visa"));
    assertEquals("debt/mortgage", YnabImportActivity.guessKind("Home Mortgage"));
    assertEquals("investment/investment", YnabImportActivity.guessKind("Roth IRA"));
    assertEquals("budget/savings", YnabImportActivity.guessKind("Ally HYSA"));
    assertEquals("budget/checking", YnabImportActivity.guessKind("Everyday"));
  }

  @Test
  public void migrationPreservesBalancesAndKeepsTrackingOutsideBudget() {
    YnabImport.Preview p = preview(REGISTER, PLAN);
    assertEquals(Collections.emptyList(), p.errors);
    assertEquals(1, p.transferPairs);
    assertEquals(2, p.allocations.size());
    YnabImport.commit(db, p);
    assertEquals(65000, db.scalar("SELECT SUM(amount) FROM entries WHERE account=?", "Checking"));
    assertEquals(520000, db.scalar("SELECT SUM(amount) FROM entries WHERE account=?", "Fund"));
    assertEquals(70000, db.ready("2025-01"));
    assertEquals(5000, db.available("2025-01", "Food"));
    assertEquals("Living", db.categoryGroups().get("Food"));
    assertEquals(595000, new WealthStore(db).snapshot("2025-01-31").net());
    assertEquals("investment", db.accountKind("Fund"));
  }

  @Test
  public void repeatedMigrationAndAllocationConflictsDoNotPartiallyWrite() {
    YnabImport.Preview p = preview(REGISTER, PLAN);
    YnabImport.commit(db, p);
    assertThrows(
        IllegalArgumentException.class, () -> YnabImport.commit(db, preview(REGISTER, PLAN)));
    assertEquals(7, db.entries().size());
  }

  @Test
  public void incompleteTransferAndSplitSummaryBlockImport() {
    YnabImport.Preview p =
        preview(HEADER + "Checking,,01/02/2025,Transfer : Savings,,,,10,0,Cleared\n", null);
    assertFalse(p.errors.isEmpty());
    assertThrows(IllegalArgumentException.class, () -> YnabImport.commit(db, p));
    assertTrue(db.entries().isEmpty());
    assertFalse(
        preview(HEADER + "Checking,,01/02/2025,Shop,,Split,,10,0,Cleared\n", null)
            .errors
            .isEmpty());
  }

  @Test
  public void zipAndTsvAreReadWithoutExtractingPaths() throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      zip.putNextEntry(new ZipEntry("../../Register.tsv"));
      zip.write(REGISTER.replace(',', '\t').getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
      zip.putNextEntry(new ZipEntry("Plan.csv"));
      zip.write(PLAN.getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    YnabImport.Sources s = new YnabImport.Sources();
    s.add(new ByteArrayInputStream(bytes.toByteArray()));
    assertEquals(7, YnabImport.preview(s, "M/d/uuuu", false, kinds(), true).entries.size());
    assertNotNull(s.plan);
  }

  @Test
  public void backupAndMasterPreserveTrackingTypes() throws Exception {
    YnabImport.commit(db, preview(REGISTER, PLAN));
    String backup = db.backup(), master = db.masterCsv();
    db.restore(backup);
    assertEquals("investment", db.accountKind("Fund"));
    assertEquals(70000, db.ready("2025-01"));
    assertTrue(master.contains("account_type"));
    assertTrue(master.contains("investment"));
    CsvImport.Preview parsed =
        CsvImport.preview(Finance.parseCsv(master, ','), new CsvImport.Mapping(), List.of());
    assertTrue(parsed.errors.toString(), parsed.errors.isEmpty());
    db.close();
    RuntimeEnvironment.getApplication().deleteDatabase("pocket-budget.db");
    db = new BudgetDb(RuntimeEnvironment.getApplication());
    db.importEntries(parsed.entries, true);
    assertEquals("investment", db.accountKind("Fund"));
    assertEquals(595000, new WealthStore(db).snapshot("2025-01-31").net());
  }

  @Test
  public void europeanAmountsAndDatesRequireExplicitFormats() {
    YnabImport.Sources s = new YnabImport.Sources();
    s.addText(HEADER + "Checking,,31/01/2025,Opening,,,,0,\"EUR 1.234,56\",Cleared\n");
    YnabImport.Preview p = YnabImport.preview(s, "d/M/uuuu", true, kinds(), false);
    assertTrue(p.errors.toString(), p.errors.isEmpty());
    assertEquals(123456, p.entries.get(0).amount);
    assertEquals("2025-01-31", p.entries.get(0).date);
    assertFalse(YnabImport.preview(s, "M/d/uuuu", false, kinds(), false).errors.isEmpty());
  }

  @Test
  public void allocationConflictRollsBackNewAccounts() {
    db.addName("categories", "Food");
    db.allocate("2025-01", "Food", 12300);
    assertThrows(
        IllegalArgumentException.class, () -> YnabImport.commit(db, preview(REGISTER, PLAN)));
    assertTrue(db.names("accounts").isEmpty());
    assertTrue(db.entries().isEmpty());
    assertEquals(12300, db.assigned("2025-01", "Food"));
  }

  @Test
  public void creditCardsGetAPayoffEnvelopeWithTheirPlanAmounts() {
    Map<String, String> k = kinds();
    k.put("Visa", "budget/credit_card");
    YnabImport.Sources s = new YnabImport.Sources();
    s.addText(
        HEADER
            + "Checking,,01/01/2025,Starting Balance,Inflow,Ready to Assign,,0,1000,Cleared\n"
            + "Visa,,01/01/2025,Starting Balance,Inflow,Ready to Assign,,300,0,Cleared\n");
    s.addText(
        "Month,Category Group,Category,Assigned,Activity,Available\n"
            + "Jan 2025,Credit Card Payments,Visa,120,0,120\n");
    YnabImport.Preview p = YnabImport.preview(s, "M/d/uuuu", false, k, true);
    assertEquals(Collections.emptyList(), p.errors);
    YnabImport.commit(db, p);
    assertEquals("Visa", db.envelope("Visa"));
    assertEquals("Credit Card Payments", db.categoryGroups().get("Visa"));
    assertEquals(12000, db.assigned("2025-01", "Visa"));
    assertEquals(-18000, db.available("2025-01", "Visa"));
    assertEquals(88000, db.ready("2025-01"));
  }

  @Test
  public void groupsBecomeRealGroupsWithoutEmoji() {
    String register =
        HEADER
            + "Checking,,01/01/2025,Job,Inflow,Ready to Assign,,0,1000,Cleared\n"
            + "Checking,,01/02/2025,Gas,\uD83C\uDFE0 Needs,\uD83D\uDE97 Transportation,,40,0,Cleared\n"
            + "Checking,,01/03/2025,Bowling,\uD83D\uDE0E Wants,Misc,,20,0,Cleared\n"
            + "Checking,,01/04/2025,Tape,\uD83C\uDFE0 Needs,Misc,,5,0,Cleared\n"
            + "Checking,,01/05/2025,Phone,\u2014 Bills \u2014,\uD83D\uDCF1\uFE0F Phone,,60,0,Cleared\n";
    YnabImport.Preview p = preview(register, null);
    assertEquals(Collections.emptyList(), p.errors);
    YnabImport.commit(db, p);
    Map<String, String> groups = db.categoryGroups();
    assertEquals("Needs", groups.get("Transportation"));
    assertEquals("Wants", groups.get("Misc"));
    assertEquals("Needs", groups.get("Misc (Needs)"));
    assertEquals("Bills", groups.get("Phone"));
    assertEquals(List.of("Bills", "Needs", "Wants"), db.groupNames());
    assertEquals(-4000, db.activity("2025-01", "Transportation"));
    for (String name : db.names("categories")) assertFalse(name, name.contains(" / "));
  }
}
