package com.moneyreserve.service.ingest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * V1.38.0: more banks, their senders (inactive) and template drafts, checked against the samples
 * behind them. Flyway is off on the test profile, so this reads the SQL file itself, like
 * {@link BankSmsTemplateSeedTest}. A phone reads a template only for the senders in its field map,
 * so each sample is matched against the templates of its own sender.
 */
@DisplayName("More banks (V1.38.0): inactive senders and template drafts against their samples")
class MoreBanksDraftTemplatesTest {

  private static final String MIGRATION = "/db/migration/common/V1.38.0__more_banks_draft_templates.sql";
  private static final String SAMPLES = "/bank-sms/v1_38-draft-samples.json";
  private static final LocalDate RECEIVED = LocalDate.of(2026, 9, 21);
  private static final ObjectMapper JSON = new ObjectMapper();

  private static final Pattern DRAFT_ROW =
      Pattern.compile(
          "\\('([0-9a-f-]{36})'::uuid, '([^']+)', '([^']+)',\\s*\\$re\\$(.*?)\\$re\\$,"
              + "\\s*\\$fm\\$(.*?)\\$fm\\$::jsonb\\)",
          Pattern.DOTALL);
  private static final Pattern SENDER_ROW =
      Pattern.compile("\\('([0-9a-f-]{36})'::uuid, '([0-9]{4})', '([^']+)', 'LK', (true|false)\\)");
  private static final Pattern BANK_ROW = Pattern.compile("\\('([0-9]{4})', '((?:[^']|'')+)', true, now\\(\\)\\)");
  private static final Pattern GROUP_NAME = Pattern.compile("\\(\\?<([a-zA-Z][a-zA-Z0-9]*)>");
  private static final Pattern ACCOUNT_LIKE = Pattern.compile("[0-9]*[X*]{2,}[0-9]{2,}");
  private static final Set<String> EVIDENCE = Set.of("PUBLIC_REDACTED_REAL_SMS", "RECONSTRUCTED_NOT_REAL_SMS");

  private record Template(String id, String bank, String type, Pattern pattern, JsonNode map) {
    boolean readsFrom(String sender) {
      for (JsonNode s : map.path("senders")) {
        if (s.asText().equals(sender)) return true;
      }
      return false;
    }
  }

  @Test
  @DisplayName("14 banks by CBSL code, 9 senders all inactive, 14 drafts on new ids")
  void rowsAreWellFormed() throws IOException {
    String sql = resource(MIGRATION);
    Matcher b = BANK_ROW.matcher(sql);
    Set<String> banks = new HashSet<>();
    while (b.find()) assertTrue(banks.add(b.group(1)), "duplicate bank " + b.group(1));
    assertEquals(14, banks.size(), "bank count");
    assertTrue(banks.containsAll(Set.of("7135", "7719", "7214", "7162", "7454", "7311")));

    Map<String, String> senders = senders(sql);
    assertEquals(9, senders.size(), "sender count");

    List<Template> drafts = drafts(sql);
    assertEquals(14, drafts.size(), "draft count");
    String older = resource("/db/migration/common/V1.3.0__bank_sms_parser_seed.sql")
        + resource("/db/migration/common/V1.20.0__combank_atm_template.sql")
        + resource("/db/migration/common/V1.22.0__draft_bank_templates.sql")
        + resource("/db/migration/common/V1.23.0__payment_attempts.sql");
    Set<String> ids = new HashSet<>();
    Set<String> keys = new HashSet<>();
    for (Template d : drafts) {
      assertTrue(ids.add(d.id()), "duplicate id " + d.id());
      assertFalse(older.contains(d.id()), "id already used: " + d.id());
      assertTrue(keys.add(d.bank() + " " + d.type()), "two drafts for " + d.bank() + " " + d.type());
      d.map().path("senders").forEach(s ->
          assertEquals(d.bank(), senders.get(s.asText()), d.type() + ": sender " + s.asText() + " not added for its bank"));
    }
    for (String id : senders.keySet()) assertTrue(id.length() <= 32, "sender_id too long: " + id);
  }

  @Test
  @DisplayName("drafts are saved switched off, so their inactive senders never block an admin publish")
  void draftsAreSavedOff() throws IOException {
    String sql = resource(MIGRATION);
    assertTrue(sql.contains("'templateVersion', 1, 'active', false, 'builderSpec', NULL)"));
    assertFalse(sql.contains("'active', true"));
  }

  @Test
  @DisplayName("the admin publish check finds nothing wrong with any draft (pattern and field map)")
  void publishCheckAcceptsEveryDraft() throws IOException {
    for (Template t : drafts(resource(MIGRATION))) {
      String p = t.pattern().pattern();
      assertEquals(List.of(), TemplatePatternValidator.problems(p), t.bank() + " " + t.type());
      assertEquals(List.of(), TemplateFieldMap.check(t.map(), TemplatePatternValidator.groupNames(p)).errors(),
          t.bank() + " " + t.type());
    }
  }

  @Test
  @DisplayName("every pattern is anchored and portable; every field map is complete and graded")
  void templatesAreSelfConsistent() throws IOException {
    for (Template t : drafts(resource(MIGRATION))) {
      String p = t.pattern().pattern();
      String name = t.bank() + " " + t.type();
      assertTrue(p.startsWith("^"), name + ": anchored");
      assertFalse(p.contains("(?i") || p.contains("(?s") || p.contains("(?m"), name + ": inline flag");
      assertFalse(p.contains("(?<=") || p.contains("(?<!"), name + ": lookbehind");
      Set<String> groups = new HashSet<>();
      Matcher g = GROUP_NAME.matcher(p);
      while (g.find()) groups.add(g.group(1));
      JsonNode m = t.map();
      assertEquals(1, m.path("fieldMapVersion").asInt(), name);
      assertTrue(Set.of("CARD", "BANK").contains(m.path("instrumentType").asText()), name);
      assertTrue(groups.contains(m.path("amount").path("group").asText()), name + ": amount");
      JsonNode dir = m.path("direction");
      if (dir.has("value")) {
        assertTrue(Set.of("DEBIT", "CREDIT").contains(dir.get("value").asText()), name);
      } else {
        assertTrue(groups.contains(dir.path("group").asText()), name + ": direction group");
        dir.path("map").forEach(v -> assertTrue(Set.of("DEBIT", "CREDIT").contains(v.asText()), name));
      }
      assertTrue(groups.contains(m.path("merchant").path("group").asText()), name + ": merchant");
      if (m.path("txnDate").has("group")) {
        assertTrue(groups.contains(m.path("txnDate").path("group").asText()), name + ": date");
      }
      if (m.path("maskedTail").has("group")) {
        assertTrue(groups.contains(m.path("maskedTail").path("group").asText()), name + ": tail");
      }
      String evidence = m.path("evidence").path("status").asText();
      assertTrue(EVIDENCE.contains(evidence), name + ": evidence " + evidence);
      // Only People's Bank account alerts are from real messages; everything else must say so.
      assertEquals(t.readsFrom("PeoplesBank"), "PUBLIC_REDACTED_REAL_SMS".equals(evidence), name + ": grade");
      if (!t.readsFrom("PeoplesBank")) {
        assertTrue(m.path("evidence").path("warning").asText().contains("Do not publish"), name + ": warning");
      }
    }
  }

  @Test
  @DisplayName("each sample matches exactly one template of its sender and yields the expected fields")
  void samplesParseToTheExpectedFields() throws IOException {
    List<Template> drafts = drafts(resource(MIGRATION));
    JsonNode samples = samples().path("samples");
    List<String> failures = new ArrayList<>();
    Set<String> exercised = new HashSet<>();
    for (JsonNode s : samples) {
      String sms = s.path("sms").asText();
      String sender = s.path("sender").asText();
      String want = s.path("bankCode").asText() + " " + s.path("messageType").asText();
      List<Template> hits =
          drafts.stream().filter(t -> t.readsFrom(sender) && t.pattern().matcher(sms).find()).toList();
      if (hits.size() != 1 || !want.equals(hits.get(0).bank() + " " + hits.get(0).type())) {
        failures.add(want + " matched " + hits.stream().map(h -> h.bank() + " " + h.type()).toList() + ": " + sms);
        continue;
      }
      Template t = hits.get(0);
      exercised.add(want);
      boolean real = "real".equals(s.path("evidence").asText());
      if (real != "PUBLIC_REDACTED_REAL_SMS".equals(t.map().path("evidence").path("status").asText())) {
        failures.add(want + ": sample evidence does not match the template's grade");
      }
      Map<String, String> got = interpret(t, sms);
      s.path("expected").fields().forEachRemaining(e -> {
        String expected = e.getValue().isNull() ? null : e.getValue().asText();
        if (!Objects.equals(expected, got.get(e.getKey()))) {
          failures.add(want + " " + e.getKey() + ": expected " + expected + ", got " + got.get(e.getKey()));
        }
      });
      String merchant = got.get("merchant");
      if (merchant != null && ACCOUNT_LIKE.matcher(merchant).find()) {
        failures.add(want + ": merchant carries an account number: " + merchant);
      }
    }
    assertTrue(failures.isEmpty(), String.join("\n", failures));
    Set<String> all = new HashSet<>();
    drafts.forEach(t -> all.add(t.bank() + " " + t.type()));
    all.removeAll(exercised);
    assertTrue(all.isEmpty(), "drafts with no sample behind them: " + all);
  }

  @Test
  @DisplayName("OTP, login, promo, declined, statement and double-counting confirmations match nothing")
  void nonTransactionsMatchNothing() throws IOException {
    List<Template> drafts = drafts(resource(MIGRATION));
    JsonNode negatives = samples().path("mustNotMatch");
    assertTrue(negatives.size() >= 16);
    for (JsonNode n : negatives) {
      String sms = n.path("sms").asText();
      List<Template> hits = drafts.stream().filter(t -> t.pattern().matcher(sms).find()).toList();
      assertTrue(hits.isEmpty(), n.path("why").asText() + " matched " + hits.stream().map(h -> h.bank() + " " + h.type()).toList());
    }
  }

  @Test
  @DisplayName("V1.38.1 switches on People's Bank only: its four drafts as they are, and the PeoplesBank sender")
  void peoplesBankSwitchOn() throws IOException {
    String on = resource("/db/migration/common/V1.38.1__peoples_bank_on.sql");
    Pattern live =
        Pattern.compile(
            "\\('([0-9a-f-]{36})'::uuid, '([^']+)', '([^']+)',\\s*\\$re\\$(.*?)\\$re\\$,"
                + "\\s*\\$fm\\$(.*?)\\$fm\\$::jsonb,\\s*1, true\\)",
            Pattern.DOTALL);
    Map<String, Template> drafts = new LinkedHashMap<>();
    for (Template d : drafts(resource(MIGRATION))) drafts.put(d.id(), d);
    Matcher m = live.matcher(on);
    Set<String> types = new HashSet<>();
    while (m.find()) {
      Template d = drafts.get(m.group(1));
      assertNotNull(d, "not a V1.38.0 draft: " + m.group(1));
      assertEquals("7135", m.group(2));
      assertEquals(d.type(), m.group(3));
      assertEquals(d.pattern().pattern(), m.group(4), "pattern changed: " + d.type());
      assertEquals(d.map(), JSON.readTree(m.group(5)), "field map changed: " + d.type());
      assertEquals("PUBLIC_REDACTED_REAL_SMS", d.map().path("evidence").path("status").asText());
      types.add(m.group(3));
    }
    assertEquals(Set.of("POS_TXN", "ATM_RECEIPT", "CRM_DEPOSIT", "ACCOUNT_TXN"), types);
    assertTrue(on.contains("WHERE bank_code = '7135' AND sender_id = 'PeoplesBank' AND NOT is_active;"));
    assertFalse(on.contains("sender_id = 'PeoplesCard'"), "People's credit cards stay off");
    assertTrue(on.contains("INSERT INTO budget_insights.bi_reference_release"), "phones must see a new version");
  }

  // ---------------------------------------------------------------------------------------------

  /** As the phone reads a template (parser.ts readTemplate): the fields it sends. */
  private static Map<String, String> interpret(Template t, String sms) {
    Matcher m = t.pattern().matcher(sms);
    assertTrue(m.find());
    JsonNode fm = t.map();
    Map<String, String> out = new LinkedHashMap<>();
    String amount = m.group(fm.path("amount").path("group").asText()).replace(",", "");
    if (amount.startsWith(".")) amount = "0" + amount;
    out.put("amount", new BigDecimal(amount).setScale(2).toPlainString());
    JsonNode cur = fm.path("currency");
    out.put("currency", cur.has("value") ? cur.get("value").asText() : m.group(cur.path("group").asText()));
    JsonNode dir = fm.path("direction");
    out.put("direction", dir.has("value")
        ? dir.get("value").asText()
        : dir.path("map").path(m.group(dir.path("group").asText()).replaceAll("\\s+", "").toLowerCase(Locale.ROOT)).asText(null));
    JsonNode merchant = fm.path("merchant");
    String v = m.group(merchant.path("group").asText());
    if ((v == null || v.isBlank()) && merchant.has("fallbackGroup")) v = m.group(merchant.get("fallbackGroup").asText());
    out.put("merchant", v == null ? null : v.trim().replaceAll("\\s+", " "));
    JsonNode date = fm.path("txnDate");
    out.put("txnDate", date.has("source")
        ? RECEIVED.toString()
        : LocalDate.parse(m.group(date.path("group").asText()),
            DateTimeFormatter.ofPattern(date.path("format").asText(), Locale.ROOT)).toString());
    JsonNode tail = fm.path("maskedTail");
    out.put("maskedTail", tail.has("group") ? m.group(tail.get("group").asText()) : null);
    return out;
  }

  private static List<Template> drafts(String sql) throws IOException {
    List<Template> out = new ArrayList<>();
    Matcher m = DRAFT_ROW.matcher(sql);
    while (m.find()) {
      out.add(new Template(m.group(1), m.group(2), m.group(3), Pattern.compile(m.group(4)), JSON.readTree(m.group(5))));
    }
    return out;
  }

  private static Map<String, String> senders(String sql) {
    Map<String, String> out = new LinkedHashMap<>();
    Matcher m = SENDER_ROW.matcher(sql);
    while (m.find()) {
      assertFalse(Boolean.parseBoolean(m.group(4)), "sender must be inactive until reviewed: " + m.group(3));
      assertFalse(out.containsKey(m.group(3)), "duplicate sender " + m.group(3));
      out.put(m.group(3), m.group(2));
    }
    return out;
  }

  private static JsonNode samples() throws IOException {
    return JSON.readTree(resource(SAMPLES));
  }

  private static String resource(String path) throws IOException {
    try (InputStream in = MoreBanksDraftTemplatesTest.class.getResourceAsStream(path)) {
      assertNotNull(in, path + " is not on the classpath");
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
