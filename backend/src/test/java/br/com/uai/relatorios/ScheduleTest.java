package br.com.uai.relatorios;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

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
class ScheduleTest {
  @Autowired JdbcTemplate db;
  @Autowired CollectionSchedules schedules;
  @Autowired MockMvc http;
  @Autowired Api api;
  @Autowired Batches batches;
  UUID store;

  @BeforeEach
  void setup() {
    db.execute(
        "TRUNCATE collection_batch,store,collector,activation,report,delivery,audit,rate_limit"
            + " CASCADE");
    store = UUID.randomUUID();
    db.update(
        "INSERT INTO store(id,name,printer_model,printer_serial) VALUES(?,'Test','Lexmark"
            + " MX511de','TEST')",
        store);
  }

  UUID save() {
    return (UUID)
        schedules.save(store, new CollectionSchedules.Request(5, 14, 37), () -> "admin").get("id");
  }

  @Test
  void futureMinuteUsesBrasiliaAndDoesNotDispatchEarly() {
    var id = save();
    var expected = MonthlyCollection.next(Instant.now(), 5, 14, 37).at();
    assertEquals(
        expected,
        db.queryForObject(
                "SELECT run_at FROM collection_schedule WHERE id=?", java.sql.Timestamp.class, id)
            .toInstant());
    schedules.tick();
    assertEquals(0, db.queryForObject("SELECT count(*) FROM collection_batch", Integer.class));
  }

  @Test
  void replacementCancellationAndInvalidDayRejected() {
    save();
    save();
    assertEquals(
        1,
        db.queryForObject(
            "SELECT count(*) FROM collection_schedule WHERE status='SCHEDULED'", Integer.class));
    schedules.cancel(store);
    assertEquals(
        0,
        db.queryForObject(
            "SELECT count(*) FROM collection_schedule WHERE status='SCHEDULED'", Integer.class));
    assertThrows(
        IllegalArgumentException.class,
        () -> schedules.save(store, new CollectionSchedules.Request(32, 14, 37), () -> "admin"));
  }

  @Test
  void dispatchOnceEvenConcurrentAndMissingCollectorVisible() throws Exception {
    save();
    db.update("UPDATE collection_schedule SET run_at=now()-interval '1 second'");
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var a = pool.submit(() -> schedules.tick());
      var b = pool.submit(() -> schedules.tick());
      a.get();
      b.get();
    }
    schedules.tick();
    assertEquals(1, db.queryForObject("SELECT count(*) FROM collection_batch", Integer.class));
    assertEquals(
        "UNAVAILABLE", db.queryForObject("SELECT status FROM collection_task", String.class));
    assertEquals(
        1,
        db.queryForObject(
            "SELECT count(*) FROM collection_schedule WHERE status='DISPATCHED'", Integer.class));
    assertEquals(
        1,
        db.queryForObject(
            "SELECT count(*) FROM collection_schedule WHERE status='SCHEDULED'", Integer.class));
  }

  @Test
  void missedDateDoesNotRunSilentlyAfterDowntime() {
    save();
    db.update("UPDATE collection_schedule SET run_at=now()-interval '1 day'");
    schedules.tick();
    assertEquals(
        1,
        db.queryForObject(
            "SELECT count(*) FROM collection_schedule WHERE status='MISSED'", Integer.class));
    assertEquals(
        1,
        db.queryForObject(
            "SELECT count(*) FROM collection_schedule WHERE status='SCHEDULED'", Integer.class));
    assertEquals(0, db.queryForObject("SELECT count(*) FROM collection_batch", Integer.class));
  }

  @Test
  void scheduledCollectionUsesExistingCollectorAndResultContract() {
    String secret = Policy.token();
    UUID cid = UUID.randomUUID();
    api.enrollment(new Api.Enrollment((String) api.activate(store).get("token"), cid, secret));
    save();
    db.update("UPDATE collection_schedule SET run_at=now()-interval '1 second'");
    schedules.tick();
    String auth = "Bearer " + cid + ":" + secret;
    var task = batches.claim(auth);
    assertFalse(task.isEmpty());
    var report =
        new Api.Report(
            UUID.randomUUID(),
            Instant.now(),
            "TEST",
            "Lexmark MX511de",
            237418,
            "lexmark.monochrome.media.total",
            Base64.getEncoder().encodeToString("%PDF-test".getBytes()));
    batches.result(auth, (UUID) task.get("id"), new Batches.Result(report, null));
    batches.tick();
    assertEquals("READY", batches.detail((UUID) task.get("batch_id")).get("status"));
    assertEquals(1, db.queryForObject("SELECT count(*) FROM report", Integer.class));
  }

  @Test
  void monthlyOccurrenceCannotDuplicateWhenEditedAfterDispatch() {
    save();
    db.update("UPDATE collection_schedule SET run_at=now()-interval '1 second'");
    schedules.tick();
    save();
    assertEquals(
        0,
        db.queryForObject(
            "SELECT count(*) FROM (SELECT monthly_period FROM collection_schedule WHERE status <>"
                + " 'CANCELLED' GROUP BY monthly_period HAVING count(*)>1) x",
            Integer.class));
  }

  @Test
  void legacySingleDateDoesNotBecomeRecurringSilently() {
    db.update(
        "INSERT INTO collection_schedule(id,store_id,run_at,requested_by) VALUES(?,?,now()-interval"
            + " '1 second','admin')",
        UUID.randomUUID(),
        store);
    schedules.tick();
    assertEquals(1, db.queryForObject("SELECT count(*) FROM collection_schedule", Integer.class));
  }

  @Test
  void previewIsAdminOnlyAndDoesNotCreateSchedule() throws Exception {
    String path = "/api/stores/" + store + "/schedule/preview";
    http.perform(
            post(path)
                .with(user("reader").roles("READ"))
                .with(csrf())
                .contentType("application/json")
                .content("{\"day\":5,\"hour\":14,\"minute\":37}"))
        .andExpect(status().isForbidden());
    http.perform(
            post(path)
                .with(user("admin").roles("ADMIN"))
                .with(csrf())
                .contentType("application/json")
                .content("{\"day\":5,\"hour\":14,\"minute\":37}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(6))
        .andExpect(jsonPath("$[0].runAt").isString());
    assertEquals(0, db.queryForObject("SELECT count(*) FROM collection_schedule", Integer.class));
  }

  @Test
  void authenticationCsrfAndInvalidDate() throws Exception {
    String path = "/api/stores/" + store + "/schedule";
    http.perform(get(path)).andExpect(status().isUnauthorized());
    http.perform(
            post(path)
                .with(user("admin").roles("ADMIN"))
                .contentType("application/json")
                .content("{\"day\":32,\"hour\":14,\"minute\":37}"))
        .andExpect(status().isForbidden());
    http.perform(
            post(path)
                .with(user("admin").roles("ADMIN"))
                .with(csrf())
                .contentType("application/json")
                .content("{\"day\":32,\"hour\":14,\"minute\":37}"))
        .andExpect(status().isBadRequest());
  }
}
