package app.neetiitpro.content;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** [CNT-10] unit and expression checks used by reviewers. */
class MathCheckTest {
  @Test void unitsReduceToSiDimensions() {
    assertEquals("m kg s^-2", MathCheck.describe(MathCheck.parseUnit("N")));
    assertTrue(MathCheck.parseUnit("kg m s^-2").sameDimension(MathCheck.parseUnit("N")));
    assertTrue(MathCheck.parseUnit("m/s^2").sameDimension(MathCheck.parseUnit("m s^-2")));
    assertTrue(MathCheck.parseUnit("mol/L").sameDimension(MathCheck.parseUnit("M")));
    assertEquals("dimensionless", MathCheck.describe(MathCheck.parseUnit("")));
    assertEquals(1000.0, MathCheck.convert(1, "kJ", "J"), 1e-9);
    assertEquals(25.0, MathCheck.convert(90, "km/h", "m/s"), 1e-9);
    assertEquals(0.001, MathCheck.convert(1, "ms", "s"), 1e-12, "m before s is milli");
    assertEquals(1.0, MathCheck.convert(1000, "g", "kg"), 1e-12);
    assertEquals(1.602176634e-19, MathCheck.convert(1, "eV", "J"), 1e-30);
    assertEquals(4.184, MathCheck.convert(1, "cal", "J"), 1e-12);
    assertThrows(IllegalArgumentException.class, () -> MathCheck.convert(1, "N", "J"), "different dimensions");
    assertThrows(IllegalArgumentException.class, () -> MathCheck.parseUnit("furlong"));
    assertThrows(IllegalArgumentException.class, () -> MathCheck.parseUnit("m/s/s"));
    assertThrows(IllegalArgumentException.class, () -> MathCheck.parseUnit("m^x"));
  }

  @Test void expressionsFollowUsualPrecedence() {
    assertEquals(-4.0, MathCheck.eval("-x^2", Map.of("x", 2.0)), 1e-12, "-x^2 means -(x^2)");
    assertEquals(0.5, MathCheck.eval("2^-1", Map.of()), 1e-12);
    assertEquals(-6.0, MathCheck.eval("2*-3", Map.of()), 1e-12);
    assertEquals(512.0, MathCheck.eval("2^3^2", Map.of()), 1e-9, "^ is right-associative");
    assertEquals(14.0, MathCheck.eval("2x+3(x+1)+1", Map.of("x", 2.0)), 1e-12, "implicit multiplication");
    assertEquals(6.0, MathCheck.eval("xy", Map.of("x", 2.0, "y", 3.0)), 1e-12);
    assertEquals(1.0, MathCheck.eval("sin(pi/2)", Map.of()), 1e-12);
    assertEquals(200.0, MathCheck.eval("2e2", Map.of()), 1e-12);
    assertThrows(IllegalArgumentException.class, () -> MathCheck.eval("(x+1", Map.of("x", 1.0)));
    assertThrows(IllegalArgumentException.class, () -> MathCheck.eval("x+", Map.of("x", 1.0)));
  }

  @Test void equivalenceComparesAtManyPoints() {
    assertTrue(MathCheck.equivalent("2*(x+1)", "2x+2"));
    assertTrue(MathCheck.equivalent("(x+y)^2", "x^2+2xy+y^2"));
    assertTrue(MathCheck.equivalent("sin(x)^2+cos(x)^2", "1"));
    assertFalse(MathCheck.equivalent("-x^2", "x^2"));
    assertFalse(MathCheck.equivalent("x^2", "2x"), "agreeing at x=2 alone is not enough");
    assertThrows(IllegalArgumentException.class, () -> MathCheck.equivalent("sqrt(-1-x)", "1"), "never defined, so cannot be compared");
  }
}
