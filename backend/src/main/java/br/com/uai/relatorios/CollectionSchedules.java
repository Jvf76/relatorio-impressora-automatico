package br.com.uai.relatorios;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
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

  record Request(
      @Min(1) @Max(31) int day,
      @Min(0) @Max(23) int hour,
      @Min(0) @Max(59) int minute,
      @Email @Size(max = 254) String recipient) {}

  static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

  @GetMapping("/stores/{store}/schedule")
  public List<Map<String, Object>> list(@PathVariable UUID store) {
    return db.queryForList(
        "SELECT"
            + " id,run_at,status,batch_id,monthly_day,monthly_hour,monthly_minute,monthly_period,auto_recipient"
            + " FROM collection_schedule WHERE store_id=? ORDER BY created_at DESC,id LIMIT 10",
        store);
  }

  @PostMapping("/stores/{store}/schedule")
  public Map<String, Object> save(
      @PathVariable UUID store, @Valid @RequestBody Request body, Principal user) {
    Policy.check(body.recipient() != null && !body.recipient().isBlank(), "RECIPIENT_REQUIRED");
    return tx.execute(
        t -> {
          db.queryForMap("SELECT id FROM store WHERE id=? FOR UPDATE", store);
          db.update(
              "UPDATE collection_schedule SET status='CANCELLED' WHERE store_id=? AND"
                  + " status='SCHEDULED'",
              store);
          var next = nextAvailable(store, body);
          UUID id = insertMonthly(store, body, next, user.getName());
          api.audit("MONTHLY_COLLECTION_SAVED", id);
          return Map.of("id", id, "runAt", next.at(), "timezone", ZONE.getId());
        });
  }

  MonthlyCollection.Occurrence nextAvailable(UUID store, Request body) {
    var next = MonthlyCollection.next(Instant.now(), body.day(), body.hour(), body.minute());
    while (db.queryForObject(
            "SELECT count(*) FROM collection_schedule WHERE store_id=? AND monthly_period=? AND"
                + " status NOT IN ('CANCELLED','SCHEDULED')",
            Integer.class,
            store,
            java.sql.Date.valueOf(next.period().atDay(1)))
        > 0)
      next =
          MonthlyCollection.occurrence(
              next.period().plusMonths(1), body.day(), body.hour(), body.minute());
    return next;
  }

  @PostMapping("/stores/{store}/schedule/preview")
  public List<Map<String, Object>> preview(
      @PathVariable UUID store, @Valid @RequestBody Request body) {
    db.queryForMap("SELECT id FROM store WHERE id=?", store);
    var first = nextAvailable(store, body);
    List<Map<String, Object>> dates = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      var o =
          MonthlyCollection.occurrence(
              first.period().plusMonths(i), body.day(), body.hour(), body.minute());
      dates.add(
          Map.of(
              "period",
              o.period().toString(),
              "nominal",
              o.nominal().toString(),
              "runAt",
              o.at(),
              "weekendAdjusted",
              !o.nominal().equals(o.actual())));
    }
    return dates;
  }

  UUID insertMonthly(UUID store, Request body, MonthlyCollection.Occurrence o, String user) {
    UUID id = UUID.randomUUID();
    db.update(
        "INSERT INTO"
            + " collection_schedule(id,store_id,run_at,requested_by,monthly_day,monthly_hour,monthly_minute,monthly_period,auto_recipient)"
            + " VALUES(?,?,?,?,?,?,?,?,?)",
        id,
        store,
        Timestamp.from(o.at()),
        user,
        body.day(),
        body.hour(),
        body.minute(),
        java.sql.Date.valueOf(o.period().atDay(1)),
        body.recipient() == null ? null : body.recipient().trim());
    return id;
  }

  void advance(Map<String, Object> q) {
    if (q.get("monthly_period") == null) return;
    var period =
        YearMonth.from(((java.sql.Date) q.get("monthly_period")).toLocalDate()).plusMonths(1);
    var body =
        new Request(
            (Integer) q.get("monthly_day"),
            (Integer) q.get("monthly_hour"),
            (Integer) q.get("monthly_minute"),
            (String) q.get("auto_recipient"));
    var id =
        insertMonthly(
            (UUID) q.get("store_id"),
            body,
            MonthlyCollection.occurrence(period, body.day(), body.hour(), body.minute()),
            (String) q.get("requested_by"));
    api.audit("MONTHLY_COLLECTION_NEXT", id);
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
          db.execute("SELECT pg_advisory_xact_lock(9012027)");
          var due =
              db.queryForList(
                  "SELECT q.*,s.name,s.printer_model,s.printer_serial,c.id AS"
                      + " collector_id,c.revoked FROM collection_schedule q JOIN store s ON"
                      + " s.id=q.store_id LEFT JOIN collector c ON c.store_id=s.id WHERE"
                      + " q.status='SCHEDULED' AND q.run_at<=now() ORDER BY q.run_at LIMIT 500 FOR"
                      + " UPDATE OF s,q SKIP LOCKED");
          Map<String, UUID> groups = new HashMap<>();
          for (var q : due) {
            var at = ((Timestamp) q.get("run_at")).toInstant();
            if (at.plusSeconds(300).isBefore(Instant.now())) {
              db.update("UPDATE collection_schedule SET status='MISSED' WHERE id=?", q.get("id"));
              api.audit("COLLECTION_SCHEDULE_MISSED", (UUID) q.get("id"));
              advance(q);
              continue;
            }
            String recipient = (String) q.get("auto_recipient");
            boolean automatic = recipient != null && !recipient.isBlank();
            String key =
                automatic
                    ? recipient + "|" + q.get("run_at") + "|" + q.get("monthly_period")
                    : "manual";
            UUID batch = groups.get(key);
            if (batch == null) {
              batch = UUID.randomUUID();
              groups.put(key, batch);
              db.update(
                  "INSERT INTO collection_batch(id,deadline,requested_by,recipient,auto_send)"
                      + " VALUES(?,now()+interval '5 minutes','scheduled',?,?)",
                  batch,
                  recipient,
                  automatic);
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
            advance(q);
          }
        });
  }
}
