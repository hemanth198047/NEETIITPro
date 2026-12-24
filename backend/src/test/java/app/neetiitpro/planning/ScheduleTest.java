package app.neetiitpro.planning;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** calendar-rules-v1: free time around busy blocks, and placing plan items into it. */
class ScheduleTest {
  static LocalTime t(String s) { return LocalTime.parse(s); }
  static Schedule.Block b(String a, String z) { return new Schedule.Block(t(a), t(z), "busy", "SCHOOL"); }

  @Test void freeTimeIsTheWindowMinusOverlappingBlocks() {
    var free = Schedule.free(t("17:00"), t("21:30"), List.of(b("18:00", "19:00"), b("18:30", "19:30"), b("06:00", "08:00"), b("21:00", "23:00")));
    assertEquals(List.of(t("17:00"), t("19:30")), free.stream().map(Schedule.Block::start).toList());
    assertEquals(List.of(t("18:00"), t("21:00")), free.stream().map(Schedule.Block::end).toList());
    assertEquals(150, Schedule.minutes(free));
    assertEquals(0, Schedule.minutes(Schedule.free(t("17:00"), t("18:00"), List.of(b("16:00", "19:00")))));
    assertThrows(IllegalArgumentException.class, () -> b("10:00", "09:00"));
  }

  @Test void itemsGoIntoGapsInOrderWithBreaksAndPinsAreKept() {
    var day = Schedule.place(t("17:00"), t("21:30"), List.of(b("18:00", "19:00")),
        List.of(new Schedule.Item("revise", 12, null), new Schedule.Item("repair", 25, null), new Schedule.Item("lesson", 50, null), new Schedule.Item("test", 25, t("20:00"))));
    var at = day.placed().stream().collect(java.util.stream.Collectors.toMap(Schedule.Slot::key, Schedule.Slot::start));
    assertEquals(t("20:00"), at.get("test"), "the pinned item keeps its time");
    assertEquals(t("17:00"), at.get("revise"));
    assertEquals(t("17:17"), at.get("repair"), "a 5-minute break after the first item");
    assertEquals(t("19:00"), at.get("lesson"), "too long for the 43 minutes before school ends, so after it");
    assertTrue(day.unscheduled().isEmpty());
    for (var s1 : day.placed()) for (var s2 : day.placed()) if (s1 != s2) assertFalse(s1.start().isBefore(s2.end()) && s2.start().isBefore(s1.end()), "no overlaps");
    var full = Schedule.place(t("17:00"), t("17:30"), List.of(), List.of(new Schedule.Item("a", 25, null), new Schedule.Item("b", 25, null)));
    assertEquals(List.of("b"), full.unscheduled(), "what does not fit is listed, never squeezed");
    var clash = Schedule.place(t("17:00"), t("21:00"), List.of(b("18:00", "19:00")), List.of(new Schedule.Item("x", 30, t("18:15"))));
    assertEquals(List.of("x"), clash.unscheduled(), "a pin that now clashes with school is not placed on top of it");
    assertEquals(t("23:59"), Schedule.withBreak(t("23:57"), t("23:59")), "never past the limit or midnight");
  }
}
