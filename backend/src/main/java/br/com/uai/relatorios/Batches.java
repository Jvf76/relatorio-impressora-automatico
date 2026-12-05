package br.com.uai.relatorios;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class Batches {
  final JdbcTemplate db;
  final Api api;
  final TransactionTemplate tx;
  final JavaMailSender mail;
  final boolean mailEnabled;
  final String from;

  public Batches(
      JdbcTemplate db,
      Api api,
      TransactionTemplate tx,
      JavaMailSender mail,
      @Value("${uai.mail-enabled}") boolean enabled,
      @Value("${uai.mail-from}") String from) {
    this.db = db;
    this.api = api;
    this.tx = tx;
    this.mail = mail;
    this.mailEnabled = enabled;
    this.from = from;
  }

  @GetMapping("/mail/status")
  public Map<String, Object> mailStatus() {
    return Map.of("enabled", mailEnabled && !from.isBlank());
  }

  @PostMapping("/batches")
  public Map<String, Object> create(Principal user) {
    return tx.execute(
        t -> {
          db.execute("SELECT pg_advisory_xact_lock(9012026)");
          Policy.check(
              db.queryForObject(
                      "SELECT count(*) FROM collection_batch WHERE status='COLLECTING'",
                      Integer.class)
                  == 0,
              "COLLECTION_ALREADY_RUNNING");
          var stores =
              db.queryForList(
                  "SELECT s.*,c.id AS collector_id,c.revoked FROM store s LEFT JOIN collector c ON"
                      + " c.store_id=s.id ORDER BY s.name LIMIT 501");
          Policy.check(!stores.isEmpty() && stores.size() <= 500, "STORE_COUNT_INVALID");
          UUID id = UUID.randomUUID();
          db.update(
              "INSERT INTO collection_batch(id,deadline,requested_by) VALUES(?,now()+interval '5"
                  + " minutes',?)",
              id,
              user.getName());
          for (var s : stores) {
            String state =
                !"Lexmark MX511de".equals(s.get("printer_model"))
                    ? "UNSUPPORTED"
                    : s.get("collector_id") == null || Boolean.TRUE.equals(s.get("revoked"))
                        ? "UNAVAILABLE"
                        : "WAITING";
            db.update(
                "INSERT INTO"
                    + " collection_task(id,batch_id,store_id,collector_id,store_name,model,serial,status)"
                    + " VALUES(?,?,?,?,?,?,?,?)",
                UUID.randomUUID(),
                id,
                s.get("id"),
                s.get("collector_id"),
                s.get("name"),
                s.get("printer_model"),
                s.get("printer_serial"),
                state);
          }
          api.audit("BATCH_REQUESTED", id);
          return Map.of("id", id);
        });
  }

  @GetMapping("/batches")
  public List<Map<String, Object>> list(
      @RequestParam(defaultValue = "false") boolean sentOnly,
      @RequestParam(required = false) UUID storeId,
      @RequestParam(defaultValue = "0") int page) {
    Policy.check(page >= 0 && page <= 100000, "PAGE_INVALID");
    String columns =
        "b.id,b.created_at,b.deadline,b.status,b.recipient,b.sent_at,b.auto_send,b.mail_error";
    if (storeId != null)
      return db.queryForList(
          "SELECT "
              + columns
              + ",t.status AS collection_status,t.error_code AS"
              + " collection_error,t.report_id,r.counter,r.collected_at FROM collection_batch b"
              + " JOIN collection_task t ON t.batch_id=b.id LEFT JOIN report r ON r.id=t.report_id"
              + " WHERE t.store_id=?"
              + (sentOnly ? " AND b.status='SENT'" : "")
              + " ORDER BY b.created_at DESC,b.id DESC LIMIT 25 OFFSET ?",
          storeId,
          page * 25);
    return db.queryForList(
        "SELECT "
            + columns
            + " FROM collection_batch b"
            + (sentOnly ? " WHERE b.status='SENT'" : "")
            + " ORDER BY "
            + (sentOnly ? "b.sent_at" : "b.created_at")
            + " DESC,b.id DESC LIMIT 25 OFFSET ?",
        page * 25);
  }

  @GetMapping("/batches/{id}")
  public Map<String, Object> detail(@PathVariable UUID id) {
    var b =
        db.queryForMap(
            "SELECT id,created_at,deadline,status,recipient,sent_at,auto_send,mail_error FROM"
                + " collection_batch WHERE id=?",
            id);
    b.put("tasks", rows(id));
    return b;
  }

  List<Map<String, Object>> rows(UUID id) {
    return db.queryForList(
        "SELECT"
            + " t.id,t.store_name,t.model,t.serial,t.status,t.error_code,r.counter,r.collected_at,r.warning"
            + " FROM collection_task t LEFT JOIN report r ON r.id=t.report_id WHERE t.batch_id=?"
            + " ORDER BY t.store_name,t.id",
        id);
  }

  @PostMapping("/collector/tasks/claim")
  public Map<String, Object> claim(
      @RequestHeader(value = "Authorization", required = false) String h) {
    return tx.execute(
        t -> {
          var c = api.auth(h);
          db.queryForMap(
              "SELECT id FROM collector WHERE id=? AND NOT revoked FOR UPDATE", c.get("id"));
          api.auth(h); // Recheck after acquiring the lock: revocation/rotation may have raced.
          api.rate(c.get("id"), "claim", 180);
          var jobs =
              db.queryForList(
                  "SELECT t.id,t.batch_id,t.model,t.serial,b.created_at,b.deadline FROM"
                      + " collection_task t JOIN collection_batch b ON b.id=t.batch_id WHERE"
                      + " t.collector_id=? AND b.status='COLLECTING' AND b.deadline>now() AND"
                      + " (t.status='WAITING' OR (t.status='COLLECTING' AND t.lease_until<now()))"
                      + " ORDER BY b.created_at FOR UPDATE OF t SKIP LOCKED LIMIT 1",
                  c.get("id"));
          if (jobs.isEmpty()) return Map.of();
          var job = jobs.getFirst();
          db.update(
              "UPDATE collection_task SET status='COLLECTING',lease_until=now()+interval '90"
                  + " seconds' WHERE id=?",
              job.get("id"));
          return job;
        });
  }

  record Result(
      @Valid Api.Report report,
      @Pattern(regexp = "PRINTER_UNAVAILABLE|CAPTURE_FAILED|IDENTITY_MISMATCH") String error) {}

  @PostMapping("/collector/tasks/{id}/result")
  public Map<String, Object> result(
      @RequestHeader(value = "Authorization", required = false) String h,
      @PathVariable UUID id,
      @Valid @RequestBody Result body) {
    return tx.execute(
        t -> {
          var c = api.auth(h);
          db.queryForMap(
              "SELECT id FROM collector WHERE id=? AND NOT revoked FOR UPDATE", c.get("id"));
          api.auth(h);
          var task =
              db.queryForMap(
                  "SELECT t.*,b.created_at,b.deadline,b.status AS batch_status FROM collection_task"
                      + " t JOIN collection_batch b ON b.id=t.batch_id WHERE t.id=? FOR UPDATE OF"
                      + " t",
                  id);
          Policy.check(c.get("id").equals(task.get("collector_id")), "TASK_FORBIDDEN");
          if ("DONE".equals(task.get("status"))) {
            Policy.check(
                body.report != null && body.report.id().equals(task.get("report_id")),
                "TASK_RESULT_CONFLICT");
            api.report(h, body.report);
            return Map.of("accepted", true);
          }
          Policy.check(
              "COLLECTING".equals(task.get("status"))
                  && "COLLECTING".equals(task.get("batch_status"))
                  && ((java.sql.Timestamp) task.get("deadline")).toInstant().isAfter(Instant.now()),
              "TASK_EXPIRED");
          Policy.check((body.report == null) != (body.error == null), "RESULT_INVALID");
          if (body.error != null)
            db.update(
                "UPDATE collection_task SET status='FAILED',error_code=? WHERE id=?",
                body.error,
                id);
          else {
            Policy.check(
                body.report.collectedAt() != null
                    && !body.report
                        .collectedAt()
                        .isBefore(
                            ((java.sql.Timestamp) task.get("created_at"))
                                .toInstant()
                                .minusSeconds(5)),
                "READING_PRECEDES_REQUEST");
            api.report(h, body.report);
            Policy.check(
                task.get("model").equals(body.report.model())
                    && task.get("serial").equals(body.report.serial()),
                "PRINTER_IDENTITY_MISMATCH");
            db.update(
                "UPDATE collection_task SET status='DONE',report_id=? WHERE id=?",
                body.report.id(),
                id);
          }
          api.audit("TASK_RESULT", id);
          return Map.of("accepted", true);
        });
  }

  @GetMapping("/batches/{id}/pdf")
  public ResponseEntity<byte[]> pdf(@PathVariable UUID id) throws Exception {
    var b = db.queryForMap("SELECT status,created_at,pdf FROM collection_batch WHERE id=?", id);
    Policy.check(!"COLLECTING".equals(b.get("status")), "COLLECTION_NOT_FINISHED");
    byte[] bytes =
        b.get("pdf") == null
            ? BatchPdf.create(id, b.get("created_at"), rows(id))
            : (byte[]) b.get("pdf");
    api.audit("BATCH_PDF_DOWNLOADED", id);
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header("Cache-Control", "no-store")
        .header("Content-Disposition", "attachment; filename=impressoras-" + id + ".pdf")
        .body(bytes);
  }

  record Send(@NotBlank @Email @Size(max = 254) String recipient, boolean confirmIncomplete) {}

  @PostMapping("/batches/{id}/send")
  public Map<String, Object> send(@PathVariable UUID id, @Valid @RequestBody Send body) {
    return tx.execute(
        t -> {
          Policy.check(mailEnabled && !from.isBlank(), "MAIL_DISABLED");
          var b =
              db.queryForMap(
                  "SELECT status,created_at FROM collection_batch WHERE id=? FOR UPDATE", id);
          Policy.check("READY".equals(b.get("status")), "BATCH_NOT_SENDABLE");
          var rows = rows(id);
          Policy.check(
              body.confirmIncomplete
                  || rows.stream()
                      .allMatch(r -> "DONE".equals(r.get("status")) && r.get("warning") == null),
              "INCOMPLETE_CONFIRMATION_REQUIRED");
          try {
            byte[] pdf = BatchPdf.create(id, b.get("created_at"), rows);
            db.update(
                "UPDATE collection_batch SET"
                    + " status='QUEUED',recipient=?,pdf=?,auto_send=false,mail_error=NULL WHERE"
                    + " id=?",
                body.recipient,
                pdf,
                id);
          } catch (java.io.IOException e) {
            throw new IllegalStateException("PDF_FAILED");
          }
          api.audit("BATCH_SEND_QUEUED", id);
          return Map.of("queued", true);
        });
  }

  void queueAutomatic() {
    if (!mailEnabled || from.isBlank()) {
      db.update(
          "UPDATE collection_batch SET mail_error='MAIL_DISABLED' WHERE status='READY' AND"
              + " auto_send AND mail_error IS DISTINCT FROM 'PDF_FAILED'");
      return;
    }
    tx.executeWithoutResult(
        t -> {
          var pending =
              db.queryForList(
                  "SELECT id,created_at,recipient FROM collection_batch WHERE status='READY' AND"
                      + " auto_send AND (mail_error IS NULL OR mail_error='MAIL_DISABLED') ORDER BY"
                      + " created_at FOR UPDATE SKIP LOCKED LIMIT 50");
          for (var b : pending) {
            try {
              byte[] pdf =
                  BatchPdf.create(
                      (UUID) b.get("id"), b.get("created_at"), rows((UUID) b.get("id")));
              db.update(
                  "UPDATE collection_batch SET status='QUEUED',pdf=?,mail_error=NULL WHERE id=?",
                  pdf,
                  b.get("id"));
              api.audit("BATCH_AUTO_SEND_QUEUED", (UUID) b.get("id"));
            } catch (java.io.IOException e) {
              db.update(
                  "UPDATE collection_batch SET mail_error='PDF_FAILED' WHERE id=?", b.get("id"));
              api.audit("BATCH_AUTO_PDF_FAILED", (UUID) b.get("id"));
            }
          }
        });
  }

  @Scheduled(fixedDelay = 10000)
  public void tick() {
    db.update(
        "UPDATE collection_task SET status='EXPIRED',error_code='DEADLINE_EXCEEDED' WHERE status IN"
            + " ('WAITING','COLLECTING') AND batch_id IN (SELECT id FROM collection_batch WHERE"
            + " deadline<now())");
    db.update(
        "UPDATE collection_batch b SET status='READY' WHERE status='COLLECTING' AND NOT"
            + " EXISTS(SELECT 1 FROM collection_task t WHERE t.batch_id=b.id AND t.status IN"
            + " ('WAITING','COLLECTING'))");
    db.update(
        "UPDATE collection_batch SET status='UNKNOWN',mail_error='DELIVERY_UNCERTAIN' WHERE"
            + " status='SENDING' AND send_started_at<now()-interval '10 minutes'");
    queueAutomatic();
    if (!mailEnabled || from.isBlank()) return;
    var job =
        tx.execute(
            t -> {
              var r =
                  db.queryForList(
                      "SELECT id,recipient,pdf FROM collection_batch WHERE status='QUEUED' ORDER BY"
                          + " created_at FOR UPDATE SKIP LOCKED LIMIT 1");
              if (r.isEmpty()) return null;
              var b = r.getFirst();
              db.update(
                  "UPDATE collection_batch SET status='SENDING',send_started_at=now() WHERE id=?",
                  b.get("id"));
              return b;
            });
    if (job == null) return;
    String state = "SENT";
    try {
      var message = mail.createMimeMessage();
      var helper = new MimeMessageHelper(message, true, "UTF-8");
      helper.setFrom(from);
      helper.setTo((String) job.get("recipient"));
      helper.setSubject("Uai Telecom - Relatório consolidado de impressoras");
      helper.setText(
          "Contadores acumulados, com datas de coleta e indicação das lojas sem leitura. Confira o"
              + " PDF anexo.");
      helper.addAttachment(
          "relatorio-impressoras.pdf", new ByteArrayResource((byte[]) job.get("pdf")));
      mail.send(message);
    } catch (Exception e) {
      state = "UNKNOWN";
    }
    db.update(
        "UPDATE collection_batch SET status=?,sent_at=now(),mail_error=? WHERE id=?",
        state,
        "UNKNOWN".equals(state) ? "DELIVERY_UNCERTAIN" : null,
        job.get("id"));
    api.audit("BATCH_MAIL_" + state, job.get("id"));
  }
}
