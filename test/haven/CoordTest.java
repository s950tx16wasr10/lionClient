package haven;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

/** Deterministic, headless-safe unit tests for the Coord value type. */
public class CoordTest {
    @Test
    public void add() {
        assertEquals(new Coord(4, 6), new Coord(1, 2).add(new Coord(3, 4)));
        assertEquals(new Coord(5, 7), new Coord(2, 3).add(3, 4));
    }

    @Test
    public void sub() {
        assertEquals(new Coord(1, 1), new Coord(4, 5).sub(new Coord(3, 4)));
    }

    @Test
    public void mul() {
        assertEquals(new Coord(6, 8), new Coord(3, 4).mul(2));
    }

    @Test
    public void equality() {
        assertEquals(new Coord(7, 9), new Coord(7, 9));
        assertNotEquals(new Coord(7, 9), new Coord(9, 7));
    }
}
