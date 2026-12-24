package app.neetiitpro.planning;

import java.time.Duration;
import java.time.LocalTime;
import java.util.*;

/**
 * LRN-01/03 time blocks (calendar-rules-v1), pure and unit-tested. A day has a study window (the hours the student says they
 * usually study); school, coaching and one-off blocks are taken out of it; plan items are then placed into the free gaps in
 * order, each followed by a 5-minute break. Items the student pinned to a time keep it. Nothing here changes what is planned,
 * only when it is suggested.
 */
public final class Schedule {
  private Schedule() {}
  public static final String VERSION = "calendar-rules-v1";
  public static final LocalTime DEFAULT_FROM = LocalTime.of(17, 0), DEFAULT_TO = LocalTime.of(21, 30);
  public static final int BREAK_MINUTES = 5;

  public record Block(LocalTime start, LocalTime end, String label, String kind) {
    public Block { if (!end.isAfter(start)) throw new IllegalArgumentException("a block must end after it starts"); }
    int minutes() { return (int) Duration.between(start, end).toMinutes(); }
  }
  public record Item(String key, int minutes, LocalTime pinned) {}
  public record Slot(String key, LocalTime start, LocalTime end, boolean pinned) {}
  public record Day(List<Slot> placed, List<String> unscheduled, List<Block> free, int freeMinutes) {}

  /** The parts of [from, to) not covered by any busy block, in time order. */
  public static List<Block> free(LocalTime from, LocalTime to, List<Block> busy) {
    List<Block> sorted = new ArrayList<>(busy); sorted.sort(Comparator.comparing(Block::start));
    List<Block> out = new ArrayList<>(); LocalTime cur = from;
    for (Block b : sorted) {
      if (!b.end().isAfter(cur)) continue;
      if (!b.start().isBefore(to)) break;
      if (b.start().isAfter(cur)) out.add(new Block(cur, b.start(), "Free", "FREE"));
      if (b.end().isAfter(cur)) cur = b.end();
      if (!cur.isBefore(to)) break;
    }
    if (cur.isBefore(to)) out.add(new Block(cur, to, "Free", "FREE"));
    return out;
  }

  public static int minutes(List<Block> blocks) { int m = 0; for (Block b : blocks) m += b.minutes(); return m; }

  /** True when [start, start+minutes) lies inside the window and overlaps no busy block. */
  public static boolean fits(LocalTime from, LocalTime to, List<Block> busy, LocalTime start, int minutes) {
    LocalTime end = start.plusMinutes(minutes);
    if (start.isBefore(from) || end.isAfter(to) || !end.isAfter(start)) return false;
    for (Block b : busy) if (start.isBefore(b.end()) && b.start().isBefore(end)) return false;
    return true;
  }

  /** The end of an item plus its break, never past {@code limit} and never wrapping past midnight. */
  static LocalTime withBreak(LocalTime end, LocalTime limit) { LocalTime x = end.plusMinutes(BREAK_MINUTES); return x.isBefore(end) || x.isAfter(limit) ? limit : x; }

  /** Pinned items first (they keep their time if it is still free), then the rest in order into the earliest gap that holds them. */
  public static Day place(LocalTime from, LocalTime to, List<Block> busy, List<Item> items) {
    List<Block> taken = new ArrayList<>(busy); List<Slot> placed = new ArrayList<>(); List<String> unscheduled = new ArrayList<>();
    for (Item it : items) if (it.pinned() != null) {
      if (fits(from, to, taken, it.pinned(), it.minutes())) { LocalTime e = it.pinned().plusMinutes(it.minutes()); placed.add(new Slot(it.key(), it.pinned(), e, true)); taken.add(new Block(it.pinned(), withBreak(e, to), it.key(), "ITEM")); }
      else unscheduled.add(it.key());
    }
    for (Item it : items) if (it.pinned() == null) {
      boolean done = false;
      for (Block g : free(from, to, taken)) {
        if (g.minutes() >= it.minutes()) {
          LocalTime s = g.start(), e = s.plusMinutes(it.minutes());
          placed.add(new Slot(it.key(), s, e, false));
          taken.add(new Block(s, withBreak(e, g.end()), it.key(), "ITEM")); done = true; break;
        }
      }
      if (!done) unscheduled.add(it.key());
    }
    placed.sort(Comparator.comparing(Slot::start));
    List<Block> left = free(from, to, taken);
    return new Day(placed, unscheduled, left, minutes(free(from, to, busy)));
  }
}
