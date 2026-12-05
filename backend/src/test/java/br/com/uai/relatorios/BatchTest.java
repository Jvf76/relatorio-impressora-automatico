package br.com.uai.relatorios;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.*;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "uai.password-hash=$2a$12$00000000000000000000000000000000000000000000000000000",
      "uai.mail-enabled=false"
    })
@AutoConfigureMockMvc
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(
    named = "DATABASE_URL",
    matches = ".*printers_test")
class BatchTest {
  @Autowired org.springframework.transaction.support.TransactionTemplate tx;
  @Autowired JdbcTemplate db;
  @Autowired Api api;
  @Autowired Batches batches;
  @Autowired MockMvc http;

  @BeforeEach
  void clear() {
    db.execute(
        "TRUNCATE collection_batch,delivery,report,activation,collector,store,audit,rate_limit"
            + " CASCADE");
  }

  String auth;
  UUID store;

  void setup() {
    store = UUID.randomUUID();
    db.update(
        "INSERT INTO store(id,name,printer_model,printer_serial) VALUES(?,'Loja teste','Lexmark"
            + " MX511de','TEST12345')",
        store);
    String secret = Policy.token();
    UUID cid = UUID.randomUUID();
    api.enrollment(new Api.Enrollment((String) api.activate(store).get("token"), cid, secret));
    auth = "Bearer " + cid + ":" + secret;
  }

  UUID batch() {
    return (UUID) batches.create(() -> "admin").get("id");
  }

  Api.Report report() {
    return new Api.Report(
        UUID.randomUUID(),
        Instant.now(),
        "TEST12345",
        "Lexmark MX511de",
        237416,
        "lexmark.monochrome.media.total",
        Base64.getEncoder().encodeToString("%PDF-test-only".getBytes()));
  }

  @Test
  void smtpStatusRequiresAdminAndNeverReturnsCredentials() throws Exception {
    http.perform(get("/api/mail/status")).andExpect(status().isUnauthorized());
    http.perform(get("/api/mail/status").with(user("reader").roles("READ")))
        .andExpect(status().isForbidden());
    http.perform(get("/api/mail/status").with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().json("{\"enabled\":false}", true));
  }

  @Test
  void sentFeedFiltersBeforePaginationAndStoreHistoryIncludesFailures() throws Exception {
    setup();
    UUID old = batch();
    db.update(
        "UPDATE collection_batch SET status='SENT',sent_at=now()-interval '1"
            + " day',created_at=now()-interval '2 days' WHERE id=?",
        old);
    db.update(
        "UPDATE collection_task SET status='FAILED',error_code='CAPTURE_FAILED' WHERE batch_id=?",
        old);
    for (int i = 0; i < 30; i++)
      db.update(
          "INSERT INTO collection_batch(id,deadline,requested_by,status)"
              + " VALUES(?,now(),'test','READY')",
          UUID.randomUUID());
    var sent = batches.list(true, null, 0);
    assertEquals(1, sent.size());
    assertEquals(old, sent.getFirst().get("id"));
    var history = batches.list(false, store, 0);
    assertEquals(1, history.size());
    assertEquals("FAILED", history.getFirst().get("collection_status"));
    assertTrue(batches.list(false, UUID.randomUUID(), 0).isEmpty());
    assertEquals(25, batches.list(false, null, 0).size());
    assertEquals(6, batches.list(false, null, 1).size());
    http.perform(get("/api/batches?sentOnly=true")).andExpect(status().isUnauthorized());
    http.perform(get("/api/batches?storeId=" + store).with(user("reader").roles("READ")))
        .andExpect(status().isForbidden());
    http.perform(get("/api/batches?page=-1").with(user("admin").roles("ADMIN")))
        .andExpect(status().isBadRequest());
    assertEquals(31, db.queryForObject("SELECT count(*) FROM collection_batch", Integer.class));
  }

  @Test
  void completeIdempotentAndConsolidated() throws Exception {
    setup();
    UUID b = batch();
    var job = batches.claim(auth);
    UUID task = (UUID) job.get("id");
    assertTrue(batches.claim(auth).isEmpty());
    var r = report();
    batches.result(auth, task, new Batches.Result(r, null));
    batches.result(auth, task, new Batches.Result(r, null));
    assertEquals(1, db.queryForObject("SELECT count(*) FROM report", Integer.class));
    batches.tick();
    assertEquals("READY", batches.detail(b).get("status"));
    byte[] pdf = batches.pdf(b).getBody();
    try (var d = Loader.loadPDF(pdf)) {
      assertEquals(1, d.getNumberOfPages());
      String text = new PDFTextStripper().getText(d);
      assertTrue(text.contains("237416"));
      assertTrue(text.contains("Loja teste"));
      assertTrue(text.strip().startsWith("Loja: Loja teste"));
      assertFalse(text.contains("Solicitacao:"));
      assertFalse(text.contains("Solicitado em:"));
      assertFalse(text.contains("Contadores acumulados"));
      assertFalse(text.contains("Documento gerado"));
      assertTrue(text.contains("Modelo: Lexmark MX511de | Serie: TEST12345"));
      assertTrue(text.contains("Coleta:"));
      assertTrue(text.contains("-03:00"));
    }
    assertThrows(
        IllegalArgumentException.class,
        () -> batches.send(b, new Batches.Send("test@example.org", true)));
  }

  @Test
  void offlineAndUnsupportedNeverUseOldReadings() throws Exception {
    setup();
    UUID other = UUID.randomUUID();
    db.update(
        "INSERT INTO store(id,name,printer_model,printer_serial) VALUES(?,'Ricoh referencia','Ricoh"
            + " SP 3710SF','PENDENTE')",
        other);
    UUID b = batch();
    db.update("UPDATE collection_batch SET deadline=now()-interval '1 second' WHERE id=?", b);
    batches.tick();
    assertEquals(
        "EXPIRED",
        db.queryForObject(
            "SELECT status FROM collection_task WHERE store_id=?", String.class, store));
    assertEquals(
        "UNSUPPORTED",
        db.queryForObject(
            "SELECT status FROM collection_task WHERE store_id=?", String.class, other));
    try (var d = Loader.loadPDF(batches.pdf(b).getBody())) {
      assertTrue(new PDFTextStripper().getText(d).contains("SEM LEITURA"));
    }
  }

  @Test
  void expiredTaskCannotAcceptReport() {
    setup();
    batch();
    UUID task = (UUID) batches.claim(auth).get("id");
    db.update("UPDATE collection_batch SET deadline=now()-interval '1 second'");
    assertThrows(
        IllegalArgumentException.class,
        () -> batches.result(auth, task, new Batches.Result(report(), null)));
    assertEquals(0, db.queryForObject("SELECT count(*) FROM report", Integer.class));
  }

  @Test
  void otherCollectorAndRevokedBlocked() {
    setup();
    batch();
    UUID task = (UUID) batches.claim(auth).get("id");
    String first = auth;
    setup();
    assertThrows(
        IllegalArgumentException.class,
        () -> batches.result(auth, task, new Batches.Result(report(), null)));
    db.update("UPDATE collector SET revoked=true");
    assertThrows(IllegalArgumentException.class, () -> batches.claim(first));
  }

  @Test
  void oldReadingAndDuplicateRequestsRejected() {
    setup();
    batch();
    assertThrows(IllegalArgumentException.class, () -> batch());
    UUID task = (UUID) batches.claim(auth).get("id");
    var r = report();
    var old =
        new Api.Report(
            r.id(),
            Instant.now().minusSeconds(60),
            r.serial(),
            r.model(),
            r.counter(),
            r.field(),
            r.pdfBase64());
    assertThrows(
        IllegalArgumentException.class,
        () -> batches.result(auth, task, new Batches.Result(old, null)));
  }

  @Test
  void failedCaptureAndLeaseRecovery() {
    setup();
    UUID b = batch();
    UUID task = (UUID) batches.claim(auth).get("id");
    db.update("UPDATE collection_task SET lease_until=now()-interval '1 second' WHERE id=?", task);
    assertEquals(task, batches.claim(auth).get("id"));
    batches.result(auth, task, new Batches.Result(null, "CAPTURE_FAILED"));
    batches.tick();
    assertEquals("READY", batches.detail(b).get("status"));
  }

  @Test
  void permissionsAndCsrf() throws Exception {
    http.perform(get("/api/batches")).andExpect(status().isUnauthorized());
    http.perform(post("/api/batches").with(user("a").roles("ADMIN")))
        .andExpect(status().isForbidden());
    http.perform(get("/api/batches").with(user("r").roles("READ")))
        .andExpect(status().isForbidden());
    http.perform(post("/api/collector/tasks/claim")).andExpect(status().isUnauthorized());
  }

  @Test
  void oneMailOneAttachmentNoDuplicate() throws Exception {
    setup();
    UUID b = batch();
    UUID task = (UUID) batches.claim(auth).get("id");
    batches.result(auth, task, new Batches.Result(report(), null));
    batches.tick();
    var sender = org.mockito.Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class);
    var message = new jakarta.mail.internet.MimeMessage((jakarta.mail.Session) null);
    org.mockito.Mockito.when(sender.createMimeMessage()).thenReturn(message);
    var enabled = new Batches(db, api, tx, sender, true, "test@example.org");
    enabled.send(b, new Batches.Send("destination@example.org", false));
    enabled.tick();
    enabled.tick();
    org.mockito.Mockito.verify(sender, org.mockito.Mockito.times(1)).send(message);
    assertEquals("SENT", enabled.detail(b).get("status"));
    assertThrows(
        IllegalArgumentException.class,
        () -> enabled.send(b, new Batches.Send("destination@example.org", false)));
    var parts = (jakarta.mail.Multipart) message.getContent();
    int attachments = 0;
    for (int i = 0; i < parts.getCount(); i++)
      if (parts.getBodyPart(i).getFileName() != null) attachments++;
    assertEquals(1, attachments);
  }

  @Test
  void uncertainDeliveryNeverRetriesAutomatically() {
    setup();
    UUID b = batch();
    db.update("UPDATE collection_batch SET deadline=now()-interval '1 second'");
    batches.tick();
    var sender = org.mockito.Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class);
    org.mockito.Mockito.when(sender.createMimeMessage())
        .thenThrow(new RuntimeException("simulated"));
    var enabled = new Batches(db, api, tx, sender, true, "test@example.org");
    assertThrows(
        IllegalArgumentException.class,
        () -> enabled.send(b, new Batches.Send("destination@example.org", false)));
    enabled.send(b, new Batches.Send("destination@example.org", true));
    enabled.tick();
    enabled.tick();
    assertEquals("UNKNOWN", enabled.detail(b).get("status"));
    org.mockito.Mockito.verify(sender, org.mockito.Mockito.times(1)).createMimeMessage();
  }

  @Test
  void concurrentClaimsReturnOnlyOneTask() throws Exception {
    setup();
    batch();
    try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var a = executor.submit(() -> batches.claim(auth));
      var b = executor.submit(() -> batches.claim(auth));
      assertEquals(1, (a.get().isEmpty() ? 0 : 1) + (b.get().isEmpty() ? 0 : 1));
    }
  }

  @Test
  void claimWireContract() throws Exception {
    setup();
    batch();
    var response =
        http.perform(post("/api/collector/tasks/claim").header("Authorization", auth))
            .andExpect(status().isOk())
            .andReturn();
    var tree =
        new com.fasterxml.jackson.databind.ObjectMapper()
            .readTree(response.getResponse().getContentAsString());
    System.out.println(
        "CLAIM_WIRE deadline_type="
            + tree.get("deadline").getNodeType()
            + " id_type="
            + tree.get("id").getNodeType());
    assertTrue(
        tree.get("deadline").isTextual(), "The Windows client expects an ISO timestamp string");
    java.time.OffsetDateTime.parse(tree.get("deadline").asText());
  }
}
