package br.com.uai.relatorios;

import java.time.*;

final class MonthlyCollection {
  static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

  record Occurrence(YearMonth period, LocalDate nominal, LocalDate actual, Instant at) {}

  static Occurrence occurrence(YearMonth month, int day, int hour, int minute) {
    Policy.check(
        day >= 1 && day <= 31 && hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59,
        "SCHEDULE_FIELDS_INVALID");
    LocalDate nominal = month.atDay(Math.min(day, month.lengthOfMonth()));
    LocalDate actual = nominal;
    while (actual.getDayOfWeek() == DayOfWeek.SATURDAY || actual.getDayOfWeek() == DayOfWeek.SUNDAY)
      actual = actual.plusDays(1);
    return new Occurrence(
        month, nominal, actual, actual.atTime(hour, minute).atZone(ZONE).toInstant());
  }

  static Occurrence next(Instant now, int day, int hour, int minute) {
    YearMonth month = YearMonth.from(now.atZone(ZONE)).minusMonths(1);
    for (int i = 0; i < 4; i++, month = month.plusMonths(1)) {
      var result = occurrence(month, day, hour, minute);
      if (result.at().isAfter(now)) return result;
    }
    throw new IllegalArgumentException("SCHEDULE_FIELDS_INVALID");
  }
}
