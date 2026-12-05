package br.com.uai.relatorios;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class Api {
  final JdbcTemplate db;

  public Api(JdbcTemplate db) {
    this.db = db;
  }

  @GetMapping("/csrf")
  public Map<String, String> csrf(CsrfToken t) {
    return Map.of("token", t.getToken(), "header", t.getHeaderName());
  }

  @GetMapping("/me")
  public Map<String, String> me(java.security.Principal p) {
    return Map.of("name", p.getName());
  }

  record Store(
      @NotBlank @Size(max = 120) String name,
      @NotBlank @Size(max = 80) String model,
      @NotBlank @Size(max = 100) String serial,
      @Email @Size(max = 254) String recipient,
      boolean enabled,
      @Min(1) @Max(28) int day,
      @Min(0) @Max(23) int hour,
      @Min(0) @Max(59) int minute,
      @Min(1) @Max(168) int maxAgeHours) {}

  @GetMapping("/stores")
  public List<Map<String, Object>> stores(@RequestParam(defaultValue = "0") int page) {
    Policy.check(page >= 0 && page <= 100000, "PAGE_INVALID");
    return db.queryForList(
        "SELECT s.*,(SELECT min(run_at) FROM collection_schedule WHERE store_id=s.id AND"
            + " status='SCHEDULED') AS"
            + " next_collection_at,c.last_seen,c.version,c.revoked,r.counter,r.collected_at,r.warning"
            + " FROM store s LEFT JOIN collector c ON c.store_id=s.id LEFT JOIN LATERAL(SELECT"
            + " counter,collected_at,warning FROM report WHERE store_id=s.id ORDER BY collected_at"
            + " DESC LIMIT 1) r ON true ORDER BY s.name,s.id LIMIT 25 OFFSET ?",
        page * 25);
  }

  @PostMapping("/stores")
  public Map<String, Object> create(@Valid @RequestBody Store s) {
    UUID id = UUID.randomUUID();
    validate(s);
    db.update(
        "INSERT INTO"
            + " store(id,name,printer_model,printer_serial,recipient,enabled,send_day,send_hour,send_minute,max_age_hours)"
            + " VALUES(?,?,?,?,?,?,?,?,?,?)",
        id,
        s.name,
        s.model,
        s.serial,
        s.recipient,
        s.enabled,
        s.day,
        s.hour,
        s.minute,
        s.maxAgeHours);
    audit("STORE_CREATED", id);
    return Map.of("id", id);
  }

  @PutMapping("/stores/{id}")
  public void edit(@PathVariable UUID id, @Valid @RequestBody Store s) {
    validate(s);
    Policy.check(
        db.update(
                "UPDATE store SET"
                    + " name=?,printer_model=?,printer_serial=?,recipient=?,enabled=?,send_day=?,send_hour=?,send_minute=?,max_age_hours=?"
                    + " WHERE id=?",
                s.name,
                s.model,
                s.serial,
                s.recipient,
                s.enabled,
                s.day,
                s.hour,
                s.minute,
                s.maxAgeHours,
                id)
            == 1,
        "STORE_NOT_FOUND");
    audit("STORE_UPDATED", id);
  }

  void validate(Store s) {
    Policy.check(
        !s.enabled || (s.recipient != null && !s.recipient.isBlank()), "RECIPIENT_REQUIRED");
  }

  @PostMapping("/stores/{id}/activation")
  @Transactional
  public Map<String, Object> activate(@PathVariable UUID id) {
    db.queryForMap("SELECT id FROM store WHERE id=? FOR UPDATE", id);
    Policy.check(
        db.queryForObject(
                "SELECT count(*) FROM collector WHERE store_id=? AND NOT revoked",
                Integer.class,
                id)
            == 0,
        "REVOKE_EXISTING_COLLECTOR_FIRST");
    db.update("UPDATE activation SET revoked=true WHERE store_id=? AND used_by IS NULL", id);
    String token = Policy.token();
    Instant expires = Instant.now().plusSeconds(600);
    db.update(
        "INSERT INTO activation(id,store_id,token_hash,expires_at) VALUES(?,?,?,?)",
        UUID.randomUUID(),
        id,
        Policy.hash(token),
        java.sql.Timestamp.from(expires));
    audit("ACTIVATION_ISSUED", id);
    return Map.of("token", token, "expiresAt", expires);
  }

  @PostMapping("/stores/{id}/revoke")
  @Transactional
  public void revoke(@PathVariable UUID id) {
    db.queryForMap("SELECT id FROM store WHERE id=? FOR UPDATE", id);
    db.update("UPDATE collector SET revoked=true WHERE store_id=?", id);
    db.update("UPDATE activation SET revoked=true WHERE store_id=?", id);
    audit("COLLECTOR_REVOKED", id);
  }

  record Enrollment(
      @NotBlank @Size(max = 100) String token,
      @NotNull UUID installationId,
      @Pattern(regexp = "[A-Za-z0-9_-]{43}") String secret) {}

  @PostMapping("/collector/activate")
  @Transactional
  public Map<String, Object> enrollment(@Valid @RequestBody Enrollment e) {
    Policy.check(e.secret != null, "PROOF_REQUIRED");
    var rows =
        db.queryForList("SELECT store_id FROM activation WHERE token_hash=?", Policy.hash(e.token));
    Policy.check(rows.size() == 1, "ACTIVATION_INVALID");
    UUID store = (UUID) rows.getFirst().get("store_id");
    // Every credential mutation locks the store before activation/collector rows.
    db.queryForMap("SELECT id FROM store WHERE id=? FOR UPDATE", store);
    var a =
        db.queryForMap(
            "SELECT * FROM activation WHERE token_hash=? FOR UPDATE", Policy.hash(e.token));
    Policy.check(!(Boolean) a.get("revoked"), "ACTIVATION_REVOKED");
    if (a.get("used_by") != null) {
      Policy.check(
          a.get("used_by").equals(e.installationId)
              && Policy.equal((String) a.get("proof_hash"), Policy.hash(e.secret)),
          "ACTIVATION_USED");
      UUID retained =
          db.queryForObject("SELECT id FROM collector WHERE store_id=?", UUID.class, store);
      auth("Bearer " + retained + ":" + e.secret);
      return Map.of("id", retained, "storeId", store);
    }
    Policy.check(
        ((java.sql.Timestamp) a.get("expires_at")).toInstant().isAfter(Instant.now()),
        "ACTIVATION_EXPIRED");
    var existing = db.queryForList("SELECT id,revoked FROM collector WHERE store_id=?", store);
    if (!existing.isEmpty()) {
      Policy.check((Boolean) existing.getFirst().get("revoked"), "COLLECTOR_ALREADY_ACTIVE");
      db.update(
          "UPDATE collector SET credential_hash=?,revoked=false,version=NULL WHERE" + " store_id=?",
          Policy.hash(e.secret),
          store);
    } else
      db.update(
          "INSERT INTO collector(id,store_id,credential_hash) VALUES(?,?,?)",
          e.installationId,
          store,
          Policy.hash(e.secret));
    db.update(
        "UPDATE activation SET used_by=?,proof_hash=? WHERE id=?",
        e.installationId,
        Policy.hash(e.secret),
        a.get("id"));
    audit("ACTIVATION_USED", store);
    return Map.of(
        "id",
        db.queryForObject("SELECT id FROM collector WHERE store_id=?", UUID.class, store),
        "storeId",
        store);
  }

  Map<String, Object> auth(String header) {
    return auth(header, false);
  }

  Map<String, Object> authLocked(String header) {
    // The initial read only identifies the store; it never authorizes a mutation.
    var initial = auth(header);
    db.queryForMap("SELECT id FROM store WHERE id=? FOR UPDATE", initial.get("store_id"));
    return auth(header, true);
  }

  private Map<String, Object> auth(String header, boolean locked) {
    Policy.check(
        header != null && header.startsWith("Bearer ") && header.length() < 160,
        "DEVICE_UNAUTHORIZED");
    String[] parts = header.substring(7).split(":", -1);
    Policy.check(parts.length == 2, "DEVICE_UNAUTHORIZED");
    UUID id;
    try {
      id = UUID.fromString(parts[0]);
    } catch (Exception e) {
      throw new IllegalArgumentException("DEVICE_UNAUTHORIZED");
    }
    var r =
        db.queryForList(
            "SELECT c.*,s.printer_model,s.printer_serial,s.name AS store_name FROM"
                + " collector c JOIN store s ON s.id=c.store_id WHERE c.id=?"
                + (locked ? " FOR UPDATE OF c" : ""),
            id);
    Policy.check(
        r.size() == 1
            && !(Boolean) r.getFirst().get("revoked")
            && Policy.equal((String) r.getFirst().get("credential_hash"), Policy.hash(parts[1])),
        "DEVICE_UNAUTHORIZED");
    return r.getFirst();
  }

  @PostMapping("/collector/unregister")
  @Transactional
  public Map<String, Boolean> unregister(
      @RequestHeader(value = "Authorization", required = false) String h) {
    var c = authLocked(h);
    db.update("UPDATE collector SET revoked=true WHERE id=?", c.get("id"));
    db.update("UPDATE activation SET revoked=true WHERE store_id=?", c.get("store_id"));
    audit("COLLECTOR_UNINSTALLED", c.get("id"));
    return Map.of("revoked", true);
  }

  record Heartbeat(@NotBlank @Size(max = 40) String version) {}

  @PostMapping("/collector/heartbeat")
  @Transactional
  public Map<String, Object> heartbeat(
      @RequestHeader(value = "Authorization", required = false) String h,
      @Valid @RequestBody Heartbeat b) {
    var c = authLocked(h);
    rate(c.get("id"), "heartbeat", 180);
    db.update("UPDATE collector SET last_seen=now(),version=? WHERE id=?", b.version, c.get("id"));
    return Map.of(
        "store",
        c.get("store_name"),
        "model",
        c.get("printer_model"),
        "serial",
        c.get("printer_serial"),
        "intervalMinutes",
        60);
  }

  record Report(
      @NotNull UUID id,
      @NotNull Instant collectedAt,
      @NotBlank @Size(max = 100) String serial,
      @NotBlank @Size(max = 80) String model,
      @Min(0) long counter,
      @NotBlank @Size(max = 100) String field,
      @NotBlank @Size(max = 4194304) String pdfBase64) {}

  @PostMapping("/collector/reports")
  @Transactional
  public Map<String, Object> report(
      @RequestHeader(value = "Authorization", required = false) String h,
      @Valid @RequestBody Report b) {
    var c = authLocked(h);
    rate(c.get("id"), "report", 60);
    Policy.check(
        c.get("printer_serial").equals(b.serial) && c.get("printer_model").equals(b.model),
        "PRINTER_IDENTITY_MISMATCH");
    Policy.check(b.field.equals("lexmark.monochrome.media.total"), "MODEL_NOT_VALIDATED");
    byte[] pdf = Base64.getDecoder().decode(b.pdfBase64);
    Policy.report(b.counter, b.collectedAt, pdf, Instant.now());
    String hash = Policy.hash(pdf);
    var same = db.queryForList("SELECT * FROM report WHERE id=?", b.id);
    if (!same.isEmpty()) {
      var x = same.getFirst();
      Policy.check(
          x.get("collector_id").equals(c.get("id"))
              && x.get("sha256").equals(hash)
              && ((Number) x.get("counter")).longValue() == b.counter
              && ((java.sql.Timestamp) x.get("collected_at")).toInstant().toEpochMilli()
                  == b.collectedAt.toEpochMilli(),
          "REPORT_ID_CONFLICT");
      return Map.of("id", b.id);
    }
    var old =
        db.queryForList(
            "SELECT counter FROM report WHERE store_id=? AND collected_at<=? ORDER BY"
                + " collected_at DESC LIMIT 1",
            c.get("store_id"),
            java.sql.Timestamp.from(b.collectedAt));
    String warning =
        !old.isEmpty() && ((Number) old.getFirst().get("counter")).longValue() > b.counter
            ? "COUNTER_DECREASED"
            : null;
    db.update(
        "INSERT INTO"
            + " report(id,collector_id,store_id,collected_at,serial,model,counter,field,pdf,sha256,warning)"
            + " VALUES(?,?,?,?,?,?,?,?,?,?,?)",
        b.id,
        c.get("id"),
        c.get("store_id"),
        java.sql.Timestamp.from(b.collectedAt),
        b.serial,
        b.model,
        b.counter,
        b.field,
        pdf,
        hash,
        warning);
    audit("REPORT_RECEIVED", b.id);
    return Map.of("id", b.id);
  }

  @GetMapping("/reports")
  public List<Map<String, Object>> reports(
      @RequestParam UUID storeId, @RequestParam(defaultValue = "0") int page) {
    Policy.check(page >= 0 && page <= 100000, "PAGE_INVALID");
    return db.queryForList(
        "SELECT id,collected_at,received_at,counter,warning,sha256 FROM report WHERE"
            + " store_id=? ORDER BY collected_at DESC LIMIT 25 OFFSET ?",
        storeId,
        page * 25);
  }

  @GetMapping("/reports/{id}/pdf")
  public ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
    byte[] b = db.queryForObject("SELECT pdf FROM report WHERE id=?", byte[].class, id);
    audit("REPORT_DOWNLOADED", id);
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header("Content-Disposition", "attachment; filename=relatorio-" + id + ".pdf")
        .header("Cache-Control", "no-store")
        .body(b);
  }

  @PostMapping("/deliveries/{id}/retry")
  public void retry(@PathVariable UUID id, @RequestParam boolean confirmed) {
    Policy.check(confirmed, "CONFIRMATION_REQUIRED");
    Policy.check(
        db.update(
                "UPDATE delivery SET status='PENDING',finished_at=NULL WHERE id=?"
                    + " AND status='UNKNOWN'",
                id)
            == 1,
        "DELIVERY_NOT_RETRYABLE");
    audit("DELIVERY_RETRY_CONFIRMED", id);
  }

  @GetMapping("/deliveries")
  public List<Map<String, Object>> deliveries() {
    return db.queryForList(
        "SELECT id,store_id,month,status,report_id,created_at,finished_at FROM delivery"
            + " ORDER BY created_at DESC LIMIT 100");
  }

  record Release(
      @Pattern(regexp = "[0-9]+\\.[0-9]+\\.[0-9]+") String version,
      @NotBlank @Size(max = 1000) String url,
      @Pattern(regexp = "[A-Fa-f0-9]{64}") String sha256,
      @Min(1) @Max(536870912) long size) {}

  @PutMapping("/release")
  public void release(@Valid @RequestBody Release r) {
    Policy.check(r.version != null && r.sha256 != null, "RELEASE_INVALID");
    var u = java.net.URI.create(r.url);
    Policy.check(
        u.getScheme().equals("https")
            && u.getHost() != null
            && u.getUserInfo() == null
            && u.getFragment() == null,
        "HTTPS_REQUIRED");
    db.update(
        "INSERT INTO release VALUES(1,?,?,?,?) ON CONFLICT(id) DO UPDATE SET"
            + " version=excluded.version,url=excluded.url,sha256=excluded.sha256,size=excluded.size",
        r.version,
        r.url,
        r.sha256,
        r.size);
    audit("RELEASE_PUBLISHED", r.version);
  }

  @GetMapping("/collector/release")
  public Map<String, Object> release(
      @RequestHeader(value = "Authorization", required = false) String h) {
    auth(h);
    var r = db.queryForList("SELECT version,url,sha256,size FROM release WHERE id=1");
    return r.isEmpty() ? Map.of() : r.getFirst();
  }

  void rate(Object id, String action, int max) {
    Integer n =
        db.queryForObject(
            "INSERT INTO rate_limit(key,window_at,count) VALUES (?,now(),1) ON"
                + " CONFLICT(key) DO UPDATE SET count=CASE WHEN rate_limit.window_at <"
                + " now()-interval '1 hour' THEN 1 ELSE rate_limit.count+1"
                + " END,window_at=CASE WHEN rate_limit.window_at < now()-interval '1"
                + " hour' THEN now() ELSE rate_limit.window_at END RETURNING count",
            Integer.class,
            action + ":" + id);
    Policy.check(n <= max, "RATE_LIMIT");
  }

  void audit(String action, Object subject) {
    db.update("INSERT INTO audit(action,subject) VALUES(?,?)", action, subject.toString());
  }
}
