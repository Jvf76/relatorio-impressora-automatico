package br.com.uai.relatorios;

import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class DeliveryScheduler {
  final JdbcTemplate db;
  final JavaMailSender mail;
  final TransactionTemplate tx;
  final boolean enabled;
  final String from;

  public DeliveryScheduler(
      JdbcTemplate d,
      JavaMailSender m,
      TransactionTemplate t,
      @Value("${uai.legacy-mail-enabled:false}") boolean e,
      @Value("${uai.mail-from}") String f) {
    db = d;
    mail = m;
    tx = t;
    enabled = e;
    from = f;
  }

  @Scheduled(fixedDelay = 60000)
  public void tick() {
    if (!enabled || from.isBlank()) return;
    var now = ZonedDateTime.now(ZoneId.of("America/Sao_Paulo"));
    for (var s : db.queryForList("SELECT * FROM store WHERE enabled")) {
      if (!Policy.due((Integer) s.get("send_day"), (Integer) s.get("send_hour"), (Integer) s.get("send_minute"), now)) continue;
      db.update(
          "INSERT INTO delivery(id,store_id,month,status,recipient) VALUES(?,?,?,'PENDING',?) ON"
              + " CONFLICT(store_id,month) DO NOTHING",
          UUID.randomUUID(),
          s.get("id"),
          YearMonth.from(now).toString(),
          s.get("recipient"));
    }
    // A process crash after SMTP acceptance is ambiguous: never resend automatically.
    db.update(
        "UPDATE delivery SET status='UNKNOWN',finished_at=now() WHERE status='SENDING' AND"
            + " created_at < now()-interval '20 minutes'");
    for (var candidate :
        db.queryForList(
            "SELECT id FROM delivery WHERE status IN ('PENDING','WAITING_READING') AND month=?"
                + " ORDER BY created_at LIMIT 100",
            YearMonth.from(now).toString())) {
      Map<String, Object> job =
          tx.execute(
              status -> {
                var rows =
                    db.queryForList(
                        "SELECT d.*,s.max_age_hours,s.name FROM delivery d JOIN store s ON"
                            + " s.id=d.store_id WHERE d.status IN ('PENDING','WAITING_READING') AND"
                            + " s.enabled AND d.id=? FOR UPDATE OF d SKIP LOCKED",
                        candidate.get("id"));
                if (rows.isEmpty()) return null;
                var j = rows.getFirst();
                var reports =
                    db.queryForList(
                        "SELECT id,collected_at,warning FROM report WHERE store_id=? ORDER BY"
                            + " collected_at DESC LIMIT 1",
                        j.get("store_id"));
                boolean ready =
                    !reports.isEmpty()
                        && reports.getFirst().get("warning") == null
                        && ((java.sql.Timestamp) reports.getFirst().get("collected_at"))
                            .toInstant()
                            .isAfter(
                                Instant.now()
                                    .minusSeconds(
                                        ((Number) j.get("max_age_hours")).longValue() * 3600));
                if (!ready) {
                  db.update("UPDATE delivery SET status='WAITING_READING' WHERE id=?", j.get("id"));
                  return null;
                }
                j.put("report_id", reports.getFirst().get("id"));
                db.update(
                    "UPDATE delivery SET status='SENDING',report_id=?,created_at=now() WHERE id=?",
                    j.get("report_id"),
                    j.get("id"));
                return j;
              });
      if (job == null) continue;
      try {
        var report =
            db.queryForMap("SELECT pdf,collected_at FROM report WHERE id=?", job.get("report_id"));
        var msg = mail.createMimeMessage();
        var h = new MimeMessageHelper(msg, true, "UTF-8");
        h.setFrom(from);
        h.setTo((String) job.get("recipient"));
        h.setSubject("Relatório de impressora — " + job.get("name") + " — " + job.get("month"));
        h.setText(
            "Leitura coletada em "
                + report.get("collected_at")
                + ". O anexo contém o contador acumulado, não o consumo mensal.");
        h.addAttachment(
            "relatorio-" + job.get("month") + ".pdf",
            new ByteArrayResource((byte[]) report.get("pdf")));
        mail.send(msg);
        finish(job, "SENT");
      } catch (Exception e) {
        finish(job, "UNKNOWN");
      }
    }
  }

  void finish(Map<String, Object> job, String status) {
    db.update("UPDATE delivery SET status=?,finished_at=now() WHERE id=?", status, job.get("id"));
    db.update(
        "INSERT INTO audit(action,subject) VALUES(?,?)",
        "DELIVERY_" + status,
        job.get("id").toString());
  }
}
