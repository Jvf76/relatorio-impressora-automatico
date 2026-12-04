package br.com.uai.relatorios;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

public final class Policy {
  public static String hash(String s) {
    return hash(s.getBytes(StandardCharsets.UTF_8));
  }

  public static String hash(byte[] b) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    } catch (Exception e) {
      throw new IllegalStateException();
    }
  }

  public static String token() {
    byte[] b = new byte[32];
    new SecureRandom().nextBytes(b);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }

  public static boolean equal(String a, String b) {
    return a != null
        && b != null
        && MessageDigest.isEqual(
            a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }

  public static void check(boolean ok, String code) {
    if (!ok) throw new IllegalArgumentException(code);
  }

  public static void report(long counter, Instant collected, byte[] pdf, Instant now) {
    check(counter >= 0, "COUNTER_INVALID");
    check(
        !collected.isAfter(now.plusSeconds(300))
            && !collected.isBefore(now.minus(Duration.ofDays(7))),
        "COLLECTION_TIME_INVALID");
    check(
        pdf.length > 5
            && pdf.length <= 3 * 1024 * 1024
            && new String(pdf, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"),
        "PDF_INVALID");
  }

  public static boolean due(int day, int hour, ZonedDateTime now) {
    return due(day, hour, 0, now);
  }

  public static boolean due(int day, int hour, int minute, ZonedDateTime now) {
    return now.getDayOfMonth() > day || (now.getDayOfMonth() == day
        && !now.toLocalTime().isBefore(LocalTime.of(hour, minute)));
  }
}
