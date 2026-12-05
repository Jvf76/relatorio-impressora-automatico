package br.com.uai.relatorios;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;

class MonthlyCollectionTest {
  @Test
  void saturdaySundayAndWeekday() {
    assertEquals(
        LocalDate.of(2026, 12, 7),
        MonthlyCollection.occurrence(YearMonth.of(2026, 12), 5, 14, 37).actual());
    assertEquals(
        LocalDate.of(2027, 9, 6),
        MonthlyCollection.occurrence(YearMonth.of(2027, 9), 5, 14, 37).actual());
    assertEquals(
        LocalDate.of(2027, 1, 5),
        MonthlyCollection.occurrence(YearMonth.of(2027, 1), 5, 14, 37).actual());
  }

  @Test
  void shortMonthLeapYearAndYearRollover() {
    assertEquals(
        LocalDate.of(2027, 3, 1),
        MonthlyCollection.occurrence(YearMonth.of(2027, 2), 31, 9, 0).actual());
    assertEquals(
        LocalDate.of(2028, 2, 29),
        MonthlyCollection.occurrence(YearMonth.of(2028, 2), 31, 9, 0).actual());
    assertEquals(
        LocalDate.of(2024, 1, 1),
        MonthlyCollection.occurrence(YearMonth.of(2023, 12), 31, 9, 0).actual());
  }

  @Test
  void shiftedDateStillBelongsToOriginalMonthAndKeepsTime() {
    var o = MonthlyCollection.next(Instant.parse("2027-03-01T11:00:00Z"), 31, 9, 37);
    assertEquals(YearMonth.of(2027, 2), o.period());
    assertEquals(Instant.parse("2027-03-01T12:37:00Z"), o.at());
    assertEquals(YearMonth.of(2027, 3), MonthlyCollection.next(o.at(), 31, 9, 37).period());
  }

  @Test
  void manyMonthsNeverRunOnWeekendOrDriftFromConfiguredDay() {
    for (int y = 2026; y < 2036; y++)
      for (int m = 1; m <= 12; m++)
        for (int d = 1; d <= 31; d++) {
          var month = YearMonth.of(y, m);
          var o = MonthlyCollection.occurrence(month, d, 14, 37);
          assertTrue(o.actual().getDayOfWeek().getValue() <= 5);
          assertEquals(Math.min(d, month.lengthOfMonth()), o.nominal().getDayOfMonth());
          assertTrue(java.time.temporal.ChronoUnit.DAYS.between(o.nominal(), o.actual()) <= 2);
        }
  }
}
