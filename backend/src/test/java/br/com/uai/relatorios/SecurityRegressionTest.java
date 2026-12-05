package br.com.uai.relatorios;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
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
class SecurityRegressionTest {
  @Autowired JdbcTemplate db;
  @Autowired Api api;
  @Autowired MockMvc http;

  @BeforeEach
  void clear() {
    db.execute(
        "TRUNCATE"
            + " collection_batch,delivery,report,activation,collector,store,audit,rate_limit"
            + " CASCADE");
  }

  @Test
  void oldCredentialCannotMutateAfterRotationDuringLockWait() throws Exception {
    for (String operation : List.of("report", "unregister", "heartbeat")) {
      UUID store = UUID.randomUUID(), collector = UUID.randomUUID();
      String oldSecret = Policy.token(), replacement = Policy.token();
      db.update(
          "INSERT INTO store(id,name,printer_model,printer_serial)"
              + " VALUES(?,'Synthetic','Lexmark MX511de','TEST')",
          store);
      db.update(
          "INSERT INTO collector(id,store_id,credential_hash) VALUES(?,?,?)",
          collector,
          store,
          Policy.hash(oldSecret));
      String bearer = "Bearer " + collector + ":" + oldSecret;
      try (var connection = db.getDataSource().getConnection();
          var pool = Executors.newSingleThreadExecutor()) {
        connection.setAutoCommit(false);
        try (var lock =
            connection.prepareStatement("SELECT id FROM collector WHERE id=? FOR UPDATE")) {
          lock.setObject(1, collector);
          lock.executeQuery().close();
        }
        Future<Boolean> accepted =
            pool.submit(
                () -> {
                  try {
                    switch (operation) {
                      case "report" ->
                          api.report(
                              bearer,
                              new Api.Report(
                                  UUID.randomUUID(),
                                  Instant.now(),
                                  "TEST",
                                  "Lexmark MX511de",
                                  100,
                                  "lexmark.monochrome.media.total",
                                  Base64.getEncoder()
                                      .encodeToString("%PDF-1.4 synthetic".getBytes())));
                      case "unregister" -> api.unregister(bearer);
                      case "heartbeat" -> api.heartbeat(bearer, new Api.Heartbeat("synthetic-old"));
                    }
                    return true;
                  } catch (IllegalArgumentException rejected) {
                    return false;
                  }
                });
        try {
          long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
          boolean waiting = false;
          while (System.nanoTime() < deadline) {
            waiting =
                db.queryForObject(
                        "SELECT count(*) FROM pg_stat_activity WHERE"
                            + " datname=current_database() AND"
                            + " wait_event_type='Lock' AND query ILIKE"
                            + " '%collector%'",
                        Integer.class)
                    > 0;
            if (waiting) break;
            Thread.sleep(20);
          }
          assertTrue(waiting, "Request must reach the database lock: " + operation);
          try (var rotate =
              connection.prepareStatement(
                  "UPDATE collector SET credential_hash=?,revoked=false WHERE" + " id=?")) {
            rotate.setString(1, Policy.hash(replacement));
            rotate.setObject(2, collector);
            rotate.executeUpdate();
          }
        } finally {
          connection.commit();
        }
        assertFalse(accepted.get(8, TimeUnit.SECONDS), "Stale credential accepted: " + operation);
      }
      assertNotNull(api.auth("Bearer " + collector + ":" + replacement));
      assertEquals(
          0,
          db.queryForObject(
              "SELECT count(*) FROM report WHERE collector_id=?", Integer.class, collector));
      assertNull(
          db.queryForObject(
              "SELECT last_seen FROM collector WHERE id=?", java.sql.Timestamp.class, collector));
    }
  }

  @Test
  void adminReadsRequireRoleAndNeverExposeSecrets() throws Exception {
    UUID id = UUID.randomUUID();
    for (String path :
        List.of(
            "stores",
            "reports?storeId=" + id,
            "reports/" + id + "/pdf",
            "deliveries",
            "batches",
            "batches/" + id,
            "batches/" + id + "/pdf",
            "mail/status",
            "stores/" + id + "/schedule",
            "me")) {
      http.perform(get("/api/" + path)).andExpect(status().isUnauthorized());
      http.perform(get("/api/" + path).with(user("reader").roles("READ")))
          .andExpect(status().isForbidden());
    }
    String secret = Policy.token();
    db.update(
        "INSERT INTO store(id,name,printer_model,printer_serial)"
            + " VALUES(?,'Synthetic','Lexmark MX511de','TEST')",
        id);
    db.update(
        "INSERT INTO collector(id,store_id,credential_hash) VALUES(?,?,?)",
        UUID.randomUUID(),
        id,
        Policy.hash(secret));
    String response =
        http.perform(get("/api/stores").with(user("admin").roles("ADMIN")))
            .andExpect(status().isOk())
            .andExpect(
                header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
            .andReturn()
            .getResponse()
            .getContentAsString();
    for (String forbidden :
        List.of(
            secret,
            Policy.hash(secret),
            "credential_hash",
            "token_hash",
            "proof_hash",
            "SMTP_PASSWORD")) assertFalse(response.contains(forbidden));
  }

  @Test
  void adminMutationsRequireCsrfAndRoleAndCollectorDoesNotGrantAdmin() throws Exception {
    UUID id = UUID.randomUUID();
    for (String path :
        List.of(
            "stores",
            "stores/" + id + "/activation",
            "stores/" + id + "/revoke",
            "batches",
            "batches/" + id + "/send",
            "stores/" + id + "/schedule")) {
      http.perform(
              post("/api/" + path)
                  .with(user("admin").roles("ADMIN"))
                  .contentType("application/json")
                  .content("{}"))
          .andExpect(status().isForbidden());
      http.perform(
              post("/api/" + path)
                  .with(user("reader").roles("READ"))
                  .with(csrf())
                  .contentType("application/json")
                  .content("{}"))
          .andExpect(status().isForbidden());
    }
    http.perform(get("/api/stores").header("Authorization", "Bearer " + id + ":" + Policy.token()))
        .andExpect(status().isUnauthorized());
    http.perform(get("/api/stores").header("Origin", "https://untrusted.invalid"))
        .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    http.perform(
            post("/api/collector/heartbeat")
                .contentType("application/json")
                .content("{\"version\":\"test\"}"))
        .andExpect(status().isUnauthorized());
    http.perform(get("/api/collector/release")).andExpect(status().isUnauthorized());
  }
}
