package br.com.uai.relatorios;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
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
class FlowTest {
  @org.springframework.test.context.DynamicPropertySource
  static void credentials(org.springframework.test.context.DynamicPropertyRegistry r) {
    r.add(
        "uai.password-hash",
        () ->
            new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4)
                .encode("test-only-password"));
  }

  @Test
  void realLoginAndLogout() throws Exception {
    http.perform(
            post("/api/login").with(csrf()).param("username", "admin").param("password", "wrong"))
        .andExpect(status().isUnauthorized());
    var result =
        http.perform(
                post("/api/login")
                    .with(csrf())
                    .param("username", "admin")
                    .param("password", "test-only-password"))
            .andExpect(status().isNoContent())
            .andReturn();
    var session =
        (org.springframework.mock.web.MockHttpSession) result.getRequest().getSession(false);
    assertNotNull(session);
    http.perform(get("/api/stores").session(session)).andExpect(status().isOk());
    http.perform(post("/api/logout").session(session).with(csrf()))
        .andExpect(status().isNoContent());
    http.perform(get("/api/stores")).andExpect(status().isUnauthorized());
  }

  @Autowired MockMvc http;
  @Autowired JdbcTemplate db;
  @Autowired Api api;
  @Autowired ObjectMapper json;

  @BeforeEach
  void clear() {
    db.execute("TRUNCATE collection_batch,delivery,report,activation,collector,store,audit,rate_limit CASCADE");
  }

  UUID store() {
    UUID id = UUID.randomUUID();
    db.update(
        "INSERT INTO store(id,name,printer_model,printer_serial) VALUES(?,'Teste','Lexmark"
            + " MX511de','TEST12345')",
        id);
    return id;
  }

  Map<String, Object> enroll(UUID store, UUID installation, String secret) {
    String token = (String) api.activate(store).get("token");
    return api.enrollment(new Api.Enrollment(token, installation, secret));
  }

  @Test
  void authenticationAndCsrf() throws Exception {
    http.perform(get("/api/stores")).andExpect(status().isUnauthorized());
    http.perform(
            post("/api/stores")
                .with(user("admin").roles("ADMIN"))
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isForbidden());
    http.perform(get("/api/stores").with(user("reader").roles("READ")))
        .andExpect(status().isForbidden());
    http.perform(get("/api/stores").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
  }

  @Test
  void activationRecoveryAndReinstall() {
    UUID store = store(), install = UUID.randomUUID();
    String secret = Policy.token(), token = (String) api.activate(store).get("token");
    var request = new Api.Enrollment(token, install, secret);
    var first = api.enrollment(request);
    assertEquals(first, api.enrollment(request));
    assertThrows(
        IllegalArgumentException.class,
        () -> api.enrollment(new Api.Enrollment(token, UUID.randomUUID(), Policy.token())));
    api.revoke(store);
    assertThrows(
        IllegalArgumentException.class, () -> api.auth("Bearer " + first.get("id") + ":" + secret));
    var second = enroll(store, UUID.randomUUID(), Policy.token());
    assertEquals(first.get("id"), second.get("id"));
    assertEquals(1, db.queryForObject("SELECT count(*) FROM collector", Integer.class));
  }

  @Test
  void invalidExpiredRevoked() {
    UUID s = store();
    assertThrows(
        IllegalArgumentException.class,
        () ->
            api.enrollment(new Api.Enrollment(Policy.token(), UUID.randomUUID(), Policy.token())));
    String t = (String) api.activate(s).get("token");
    db.update("UPDATE activation SET expires_at=now()-interval '1 second'");
    assertThrows(
        IllegalArgumentException.class,
        () -> api.enrollment(new Api.Enrollment(t, UUID.randomUUID(), Policy.token())));
    final String revoked = (String) api.activate(s).get("token");
    api.revoke(s);
    assertThrows(
        IllegalArgumentException.class,
        () -> api.enrollment(new Api.Enrollment(revoked, UUID.randomUUID(), Policy.token())));
  }

  @Test
  void reportReplayOwnershipAndRevocation() {
    UUID s = store(), id = UUID.randomUUID();
    String secret = Policy.token();
    enroll(s, id, secret);
    String bearer = "Bearer " + id + ":" + secret;
    var report =
        new Api.Report(
            UUID.randomUUID(),
            Instant.now(),
            "TEST12345",
            "Lexmark MX511de",
            1216,
            "lexmark.monochrome.media.total",
            Base64.getEncoder().encodeToString("%PDF-1.4\nsynthetic test".getBytes()));
    api.report(bearer, report);
    api.report(bearer, report);
    assertEquals(1, db.queryForObject("SELECT count(*) FROM report", Integer.class));
    assertThrows(
        IllegalArgumentException.class,
        () -> api.report("Bearer " + UUID.randomUUID() + ":" + secret, report));
    api.revoke(s);
    assertThrows(IllegalArgumentException.class, () -> api.report(bearer, report));
  }

  @Test
  void activationRace() throws Exception {
    UUID s = store();
    String t = (String) api.activate(s).get("token");
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var results =
          pool.invokeAll(
              List.<java.util.concurrent.Callable<Boolean>>of(() -> attempt(t), () -> attempt(t)));
      int winners = 0;
      for (var r : results) if (r.get()) winners++;
      assertEquals(1, winners);
    }
  }

  boolean attempt(String t) {
    try {
      api.enrollment(new Api.Enrollment(t, UUID.randomUUID(), Policy.token()));
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  @Test
  void attemptLimit() throws Exception {
    for (int i = 0; i < 20; i++)
      http.perform(post("/api/collector/activate").contentType("application/json").content("{}"))
          .andExpect(status().isBadRequest());
    http.perform(post("/api/collector/activate").contentType("application/json").content("{}"))
        .andExpect(status().isTooManyRequests());
  }

  @Test
  void disabledMailAndMissingReadingDoNotBlockOtherStore() throws Exception {
    UUID missing = store(), ready = store();
    db.update(
        "UPDATE store SET enabled=true,send_day=1,send_hour=0,recipient='test@example.invalid'");
    UUID collector = UUID.randomUUID();
    String secret = Policy.token();
    enroll(ready, collector, secret);
    api.report(
        "Bearer " + collector + ":" + secret,
        new Api.Report(
            UUID.randomUUID(),
            Instant.now(),
            "TEST12345",
            "Lexmark MX511de",
            100,
            "lexmark.monochrome.media.total",
            Base64.getEncoder().encodeToString("%PDF-1.4 synthetic".getBytes())));
    var mail = org.mockito.Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class);
    org.mockito.Mockito.when(mail.createMimeMessage())
        .thenAnswer(
            x ->
                new jakarta.mail.internet.MimeMessage(
                    jakarta.mail.Session.getInstance(new Properties())));
    var tx =
        new org.springframework.transaction.support.TransactionTemplate(
            new org.springframework.jdbc.datasource.DataSourceTransactionManager(
                db.getDataSource()));
    new DeliveryScheduler(db, mail, tx, false, "test@example.invalid").tick();
    org.mockito.Mockito.verifyNoInteractions(mail);
    assertEquals(0, db.queryForObject("SELECT count(*) FROM delivery", Integer.class));
    var scheduler = new DeliveryScheduler(db, mail, tx, true, "test@example.invalid");
    scheduler.tick();
    scheduler.tick();
    assertEquals(
        "WAITING_READING",
        db.queryForObject("SELECT status FROM delivery WHERE store_id=?", String.class, missing));
    assertEquals(
        "SENT",
        db.queryForObject("SELECT status FROM delivery WHERE store_id=?", String.class, ready));
    org.mockito.Mockito.verify(mail, org.mockito.Mockito.times(1))
        .send(org.mockito.ArgumentMatchers.any(jakarta.mail.internet.MimeMessage.class));
    db.update("UPDATE delivery SET status='PENDING' WHERE store_id=?", ready);
    org.mockito.Mockito.doThrow(new org.springframework.mail.MailSendException("synthetic failure"))
        .when(mail)
        .send(org.mockito.ArgumentMatchers.any(jakarta.mail.internet.MimeMessage.class));
    scheduler.tick();
    assertEquals(
        "UNKNOWN",
        db.queryForObject("SELECT status FROM delivery WHERE store_id=?", String.class, ready));
    scheduler.tick();
    org.mockito.Mockito.verify(mail, org.mockito.Mockito.times(2))
        .send(org.mockito.ArgumentMatchers.any(jakarta.mail.internet.MimeMessage.class));
  }

  @Test
  void oversizedPayloadRejected() throws Exception {
    http.perform(
            post("/api/collector/reports")
                .contentType("application/json")
                .content(" ".repeat(4500001)))
        .andExpect(status().isPayloadTooLarge());
  }
  @Test
  void minutePersistsAndRejectsOutOfRange() throws Exception {
    String body="{\"name\":\"Loja teste\",\"model\":\"Lexmark MX511de\",\"serial\":\"TEST\",\"recipient\":\"\",\"enabled\":false,\"day\":20,\"hour\":14,\"minute\":30,\"maxAgeHours\":72}";
    var response=http.perform(post("/api/stores").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content(body)).andExpect(status().isOk()).andReturn();
    UUID id=UUID.fromString(json.readTree(response.getResponse().getContentAsString()).get("id").asText());
    assertEquals(30,db.queryForObject("SELECT send_minute FROM store WHERE id=?",Integer.class,id));
    http.perform(put("/api/stores/"+id).with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content(body.replace(":30,",":45,"))).andExpect(status().isOk());
    assertEquals(45,db.queryForObject("SELECT send_minute FROM store WHERE id=?",Integer.class,id));
    for(int invalid:new int[]{-1,60}) http.perform(post("/api/stores").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content(body.replace(":30,",":"+invalid+","))).andExpect(status().isBadRequest());
  }
}
