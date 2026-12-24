package app.neetiitpro;

import static org.junit.jupiter.api.Assertions.*;

import app.neetiitpro.platform.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** LRN-01/03: study hours, weekly timetable, one-off blocks, suggested times, pinning, forecasts and the .ics export. */
class CalendarIT {
  static ApiSupport.Resp call(String m, String path, String who, JsonNode body) throws Exception { return ApiSupport.call(m, path, ApiSupport.token(who), body); }
  static ObjectNode o() { return Json.obj(); }
  static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  @Test void theTimetableShortensThePlanAndTimesAvoidBusyHours() throws Exception {
    String s = PlanningIT.newStudent("cal");
    assertEquals(400, call("PUT", "/api/v1/me/study-profile", s, PlanningIT.profile(20, 7).put("studyFrom", "18:00")).status(), "both ends or neither");
    assertEquals(400, call("PUT", "/api/v1/me/study-profile", s, PlanningIT.profile(20, 7).put("studyFrom", "21:00").put("studyTo", "18:00")).status());
    assertEquals(200, call("PUT", "/api/v1/me/study-profile", s, PlanningIT.profile(20, 7).put("studyFrom", "17:00").put("studyTo", "18:00")).status());
    int today = LocalDate.now(IST).getDayOfWeek().getValue();
    assertEquals(400, call("POST", "/api/v1/me/timetable", s, o().put("dayOfWeek", 8).put("start", "08:00").put("end", "14:00").put("label", "School")).status());
    assertEquals(400, call("POST", "/api/v1/me/timetable", s, o().put("dayOfWeek", today).put("start", "14:00").put("end", "08:00").put("label", "School")).status());
    var tt = call("POST", "/api/v1/me/timetable", s, o().put("dayOfWeek", today).put("start", "17:00").put("end", "17:10").put("kind", "COACHING").put("label", "Coaching"));
    assertEquals(201, tt.status(), tt.body().toString());
    var plan = call("GET", "/api/v1/plan/today", s, null).body();
    assertTrue(plan.get("messages").toString().contains("50 free minutes"), plan.toString());
    assertTrue(plan.get("plannedMinutes").asInt() <= 42, "at most 85% of the 50 free minutes: " + plan.get("plannedMinutes"));
    assertTrue(plan.get("items").size() > 0, "a new student still gets the next lesson: " + plan);

    var cal = call("GET", "/api/v1/plan/calendar?days=3", s, null);
    assertEquals(200, cal.status(), cal.body().toString());
    JsonNode d0 = cal.body().at("/days/0");
    assertEquals(50, d0.get("freeMinutes").asInt());
    assertEquals("17:00", d0.at("/busy/0/start").asText());
    for (JsonNode sl : d0.get("slots")) assertTrue(LocalTime.parse(sl.get("start").asText()).compareTo(LocalTime.parse("17:10")) >= 0, "nothing during coaching: " + sl);
    assertEquals(400, call("GET", "/api/v1/plan/calendar?days=30", s, null).status());

    // pin a planned item; a clash with coaching is refused
    String today0 = LocalDate.now(IST).toString();
    assertEquals(201, call("POST", "/api/v1/me/calendar-blocks", s, o().put("date", today0).put("start", "17:50").put("end", "18:00").put("label", "Dinner")).status());
    assertEquals(400, call("POST", "/api/v1/me/calendar-blocks", s, o().put("date", LocalDate.now(IST).minusDays(1).toString()).put("start", "10:00").put("end", "11:00").put("label", "Past")).status());
    {
      JsonNode item = null; for (JsonNode x : plan.get("items")) if (item == null && x.get("minutes").asInt() <= 35) item = x; // other test classes may have put a short assigned test first
      assertNotNull(item, plan.toString());
      long iid = item.get("id").asLong(); int mins = item.get("minutes").asInt();
      String intoDinner = LocalTime.of(17, 50).minusMinutes(mins).plusMinutes(5).toString();
      var bad = call("POST", "/api/v1/plan/items/" + iid + "/schedule", s, o().put("startTime", "17:05"));
      assertEquals(409, bad.status()); assertEquals("CLASHES", bad.body().get("error").asText());
      assertEquals(409, call("POST", "/api/v1/plan/items/" + iid + "/schedule", s, o().put("startTime", "16:00")).status(), "outside the study hours");
      assertEquals(409, call("POST", "/api/v1/plan/items/" + iid + "/schedule", s, o().put("startTime", intoDinner)).status(), "would run into the dinner block");
      var pin = call("POST", "/api/v1/plan/items/" + iid + "/schedule", s, o().put("startTime", "17:10"));
      assertEquals(200, pin.status(), pin.body().toString());
      JsonNode slot = null; for (JsonNode x : call("GET", "/api/v1/plan/calendar?days=1", s, null).body().at("/days/0/slots")) if (x.path("id").asLong() == iid) slot = x;
      assertNotNull(slot); assertEquals("17:10", slot.get("start").asText()); assertTrue(slot.get("pinned").asBoolean());
      String pinned = null; for (JsonNode x : call("GET", "/api/v1/plan/today", s, null).body().get("items")) if (x.get("id").asLong() == iid) pinned = x.get("startTime").asText();
      assertEquals("17:10", pinned);
      assertEquals(200, call("POST", "/api/v1/plan/items/" + iid + "/schedule", s, o().putNull("startTime")).status());
    }
    String other = PlanningIT.newStudent("cal-other");
    assertEquals(404, call("POST", "/api/v1/plan/items/" + plan.at("/items/0/id").asLong() + "/schedule", other, o().putNull("startTime")).status(), "only your own plan");
    assertEquals(404, call("DELETE", "/api/v1/me/timetable/" + tt.body().get("id").asText(), other, null).status());
    assertEquals(1, call("GET", "/api/v1/me/timetable", s, null).body().get("timetable").size());
    assertEquals(0, call("GET", "/api/v1/me/timetable", other, null).body().get("timetable").size());
    assertEquals(200, call("DELETE", "/api/v1/me/timetable/" + tt.body().get("id").asText(), s, null).status());
  }

  @Test void theWeekAheadIsAForecastThatIsNeverSavedAndDoesNotRepeat() throws Exception {
    String s = PlanningIT.newStudent("fc");
    assertEquals(200, call("PUT", "/api/v1/me/study-profile", s, PlanningIT.profile(40, 7)).status());
    call("GET", "/api/v1/plan/today", s, null);
    long before = PrivacyIT.count("SELECT count(*) AS n FROM plan_items WHERE user_id = ?", PrivacyIT.uid(s));
    var week = call("GET", "/api/v1/plan/week", s, null).body();
    assertTrue(week.get("forecastNote").asText().contains("forecast"));
    assertEquals(before, PrivacyIT.count("SELECT count(*) AS n FROM plan_items WHERE user_id = ?", PrivacyIT.uid(s)), "a forecast writes nothing");
    Set<String> lessons = new HashSet<>(); int forecastDays = 0;
    for (int i = 1; i < 7; i++) {
      JsonNode d = week.at("/days/" + i);
      if (!d.path("forecast").asBoolean()) continue;
      forecastDays++;
      int sum = 0; for (JsonNode it : d.get("items")) { assertEquals("FORECAST", it.get("status").asText()); sum += it.get("minutes").asInt(); if (it.get("kind").asText().equals("LESSON")) assertTrue(lessons.add(it.get("ref").asText()), "a lesson is forecast once, not every day"); }
      assertEquals(sum, d.get("plannedMinutes").asInt());
    }
    assertTrue(forecastDays >= 1, week.toString());
    String[] ics = ApiSupport.raw("/api/v1/plan/calendar.ics", ApiSupport.token(s));
    assertEquals("200", ics[0]); assertTrue(ics[2].startsWith("text/calendar"), ics[2]);
    String text = ics[1];
    assertTrue(text.startsWith("BEGIN:VCALENDAR\r\n") && text.contains("BEGIN:VEVENT") && text.contains("DTSTART:") && text.trim().endsWith("END:VCALENDAR"), text);
    assertFalse(text.contains("@demo.neetiitpro.local"), "no email or personal data in the calendar file");
  }
}
