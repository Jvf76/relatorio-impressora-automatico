package br.com.uai.relatorios;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.security.Principal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class CollectionSchedules {
  final JdbcTemplate db;
  final TransactionTemplate tx;
  final Api api;

  public CollectionSchedules(JdbcTemplate db, TransactionTemplate tx, Api api) {
    this.db = db;
    this.tx = tx;
    this.api = api;
  }

  record Request(@NotNull LocalDateTime localTime) {}

  static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

  @GetMapping("/stores/{store}/schedule")
  public List<Map<String, Object>> list(@PathVariable UUID store) {
    return db.queryForList(
        "SELECT id,run_at,status,batch_id FROM collection_schedule WHERE store_id=? ORDER BY"
            + " created_at DESC,id LIMIT 10",
        store);
  }

  @PostMapping("/stores/{store}/schedule")
  public Map<String, Object> save(
      @PathVariable UUID store, @Valid @RequestBody Request body, Principal user) {
    Policy.check(body.localTime() != null, "SCHEDULE_DATE_REQUIRED");
    var at = body.localTime().atZone(ZONE).toInstant();
    Policy.check(
        at.isAfter(Instant.now()) && at.isBefore(Instant.now().plus(Duration.ofDays(366))),
        "SCHEDULE_DATE_INVALID");
    Policy.check(
        body.localTime().getSecond() == 0 && body.localTime().getNano() == 0,
        "SCHEDULE_MINUTE_REQUIRED");
    return tx.execute(
        t -> {
          db.queryForMap("SELECT id FROM store WHERE id=? FOR UPDATE", store);
          db.update(
              "UPDATE collection_schedule SET status='CANCELLED' WHERE store_id=? AND"
                  + " status='SCHEDULED'",
              store);
          UUID id = UUID.randomUUID();
          db.update(
              "INSERT INTO collection_schedule(id,store_id,run_at,requested_by) VALUES(?,?,?,?)",
              id,
              store,
              Timestamp.from(at),
              user.getName());
          api.audit("COLLECTION_SCHEDULED", id);
          return Map.of("id", id, "runAt", at, "timezone", ZONE.getId());
        });
  }

  @DeleteMapping("/stores/{store}/schedule")
  public void cancel(@PathVariable UUID store) {
    tx.executeWithoutResult(
        t -> {
          db.queryForMap("SELECT id FROM store WHERE id=? FOR UPDATE", store);
          db.update(
              "UPDATE collection_schedule SET status='CANCELLED' WHERE store_id=? AND"
                  + " status='SCHEDULED'",
              store);
          api.audit("COLLECTION_SCHEDULE_CANCELLED", store);
        });
  }

  @Scheduled(fixedDelay = 10000)
  public void tick() {
    tx.executeWithoutResult(
        t -> {
          var due =
              db.queryForList(
                  "SELECT q.*,s.name,s.printer_model,s.printer_serial,c.id AS"
                      + " collector_id,c.revoked FROM collection_schedule q JOIN store s ON"
                      + " s.id=q.store_id LEFT JOIN collector c ON c.store_id=s.id WHERE"
                      + " q.status='SCHEDULED' AND q.run_at<=now() ORDER BY q.run_at LIMIT 500 FOR"
                      + " UPDATE OF q SKIP LOCKED");
          UUID batch = null;
          for (var q : due) {
            var at = ((Timestamp) q.get("run_at")).toInstant();
            if (at.plusSeconds(300).isBefore(Instant.now())) {
              db.update("UPDATE collection_schedule SET status='MISSED' WHERE id=?", q.get("id"));
              api.audit("COLLECTION_SCHEDULE_MISSED", (UUID) q.get("id"));
              continue;
            }
            if (batch == null) {
              batch = UUID.randomUUID();
              db.update(
                  "INSERT INTO collection_batch(id,deadline,requested_by) VALUES(?,now()+interval"
                      + " '5 minutes','scheduled')",
                  batch);
            }
            String state =
                !"Lexmark MX511de".equals(q.get("printer_model"))
                    ? "UNSUPPORTED"
                    : q.get("collector_id") == null || Boolean.TRUE.equals(q.get("revoked"))
                        ? "UNAVAILABLE"
                        : "WAITING";
            db.update(
                "INSERT INTO"
                    + " collection_task(id,batch_id,store_id,collector_id,store_name,model,serial,status)"
                    + " VALUES(?,?,?,?,?,?,?,?)",
                UUID.randomUUID(),
                batch,
                q.get("store_id"),
                q.get("collector_id"),
                q.get("name"),
                q.get("printer_model"),
                q.get("printer_serial"),
                state);
            db.update(
                "UPDATE collection_schedule SET status='DISPATCHED',batch_id=? WHERE id=?",
                batch,
                q.get("id"));
            api.audit("COLLECTION_SCHEDULE_DISPATCHED", (UUID) q.get("id"));
          }
        });
  }
}
