package app.neetiitpro.notify;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;

class QuietHoursTest {
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  static LocalTime t(String s) { return LocalTime.parse(s); }

  @Test void daytimeWindow() {
    assertTrue(QuietHours.isQuiet(t("13:00"), t("12:00"), t("14:00")));
    assertTrue(QuietHours.isQuiet(t("12:00"), t("12:00"), t("14:00")), "start is inclusive");
    assertFalse(QuietHours.isQuiet(t("14:00"), t("12:00"), t("14:00")), "end is exclusive");
    assertFalse(QuietHours.isQuiet(t("09:00"), t("12:00"), t("14:00")));
  }

  @Test void windowThatWrapsMidnight() {
    assertTrue(QuietHours.isQuiet(t("23:30"), t("22:00"), t("06:00")));
    assertTrue(QuietHours.isQuiet(t("02:00"), t("22:00"), t("06:00")));
    assertTrue(QuietHours.isQuiet(t("22:00"), t("22:00"), t("06:00")));
    assertFalse(QuietHours.isQuiet(t("06:00"), t("22:00"), t("06:00")));
    assertFalse(QuietHours.isQuiet(t("15:00"), t("22:00"), t("06:00")));
  }

  @Test void missingOrEqualEndsMeanNoQuietHours() {
    assertFalse(QuietHours.isQuiet(t("03:00"), null, t("06:00")));
    assertFalse(QuietHours.isQuiet(t("03:00"), t("22:00"), null));
    assertFalse(QuietHours.isQuiet(t("03:00"), t("22:00"), t("22:00")));
  }

  @Test void nextAllowedMovesToTheEndOfTheWindow() {
    Instant late = ZonedDateTime.of(2026, 10, 3, 23, 30, 0, 0, IST).toInstant();
    assertEquals(ZonedDateTime.of(2026, 10, 4, 6, 0, 0, 0, IST).toInstant(), QuietHours.nextAllowed(late, IST, t("22:00"), t("06:00")), "before midnight: next morning");
    Instant early = ZonedDateTime.of(2026, 10, 4, 2, 0, 0, 0, IST).toInstant();
    assertEquals(ZonedDateTime.of(2026, 10, 4, 6, 0, 0, 0, IST).toInstant(), QuietHours.nextAllowed(early, IST, t("22:00"), t("06:00")), "after midnight: same morning");
    Instant noon = ZonedDateTime.of(2026, 10, 4, 12, 0, 0, 0, IST).toInstant();
    assertEquals(noon, QuietHours.nextAllowed(noon, IST, t("22:00"), t("06:00")), "outside the window: now");
  }
}
