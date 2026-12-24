package app.neetiitpro.notify;

import java.time.*;

/** Quiet hours may wrap midnight (for example 22:00 to 06:00). When either end is missing there are no quiet hours. */
public final class QuietHours {
  private QuietHours() {}

  public static boolean isQuiet(LocalTime now, LocalTime start, LocalTime end) {
    if (start == null || end == null || start.equals(end)) return false;
    return start.isBefore(end) ? !now.isBefore(start) && now.isBefore(end) : !now.isBefore(start) || now.isBefore(end);
  }

  /** The earliest instant at or after `now` that is outside quiet hours. */
  public static Instant nextAllowed(Instant now, ZoneId zone, LocalTime start, LocalTime end) {
    ZonedDateTime z = now.atZone(zone);
    if (!isQuiet(z.toLocalTime(), start, end)) return now;
    ZonedDateTime candidate = z.with(end);
    if (!candidate.isAfter(z)) candidate = candidate.plusDays(1);
    return candidate.toInstant();
  }
}
