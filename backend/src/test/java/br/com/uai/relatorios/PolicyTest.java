package br.com.uai.relatorios;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;

class PolicyTest {
  @Test
  void randomStrongTokens() {
    String a = Policy.token(), b = Policy.token();
    assertEquals(43, a.length());
    assertNotEquals(a, b);
    assertEquals(64, Policy.hash(a).length());
    assertFalse(Policy.equal(a, b));
    assertTrue(Policy.equal(a, a));
  }

  @Test
  void rejectsInvalidReports() {
    Instant now = Instant.now();
    byte[] pdf = "%PDF-test".getBytes();
    assertDoesNotThrow(() -> Policy.report(1, now, pdf, now));
    assertThrows(IllegalArgumentException.class, () -> Policy.report(-1, now, pdf, now));
    assertThrows(
        IllegalArgumentException.class, () -> Policy.report(1, now.plusSeconds(301), pdf, now));
    assertThrows(
        IllegalArgumentException.class,
        () -> Policy.report(1, now.minus(Duration.ofDays(8)), pdf, now));
    assertThrows(
        IllegalArgumentException.class, () -> Policy.report(1, now, "html".getBytes(), now));
  }

  @Test
  void scheduleUsesLocalDate() {
    var n = ZonedDateTime.of(2026, 12, 4, 8, 0, 0, 0, ZoneId.of("America/Sao_Paulo"));
    assertFalse(Policy.due(4, 9, n));
    assertTrue(Policy.due(4, 9, n.plusHours(1)));
    assertTrue(Policy.due(3, 23, n));
    assertFalse(Policy.due(5, 9, n));
  }
  @Test
  void scheduleHonorsMinutes() {
    var n=ZonedDateTime.of(2026,12,4,14,29,59,0,ZoneId.of("America/Sao_Paulo"));
    assertFalse(Policy.due(4,14,30,n));
    assertTrue(Policy.due(4,14,30,n.plusSeconds(1)));
    assertFalse(Policy.due(4,14,59,n.plusMinutes(1)));
    assertTrue(Policy.due(4,14,59,n.plusMinutes(30).plusSeconds(1)));
    assertTrue(Policy.due(4,14,30,n.plusDays(1)));
  }
}
