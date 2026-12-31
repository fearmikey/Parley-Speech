package com.fearmikey.parley.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The positions are what Chrome reported for a page with two columns and full-width fields. */
class SameFieldTest {
    private val left = FieldBox(24f, 184f, 336f, 284f)
    private val right = FieldBox(346f, 184f, 656f, 284f)
    private val wide = FieldBox(24f, 326f, 658f, 426f)
    private val below = FieldBox(24f, 468f, 658f, 568f)

    private fun f(text: String?, box: FieldBox? = null, cursor: CursorSpot? = null, id: Int = -1) =
        FieldState("com.android.chrome", id, text, box, cursor)
    private fun at(x: Float, top: Float) = CursorSpot(x, top, top + 32)
    private fun same(a: FieldState, b: FieldState) = SameField.isSame(a, b)

    @Test fun emptyFieldsAreToldApartByPlace() {
        assertTrue(same(f("", wide), f("", wide)))
        assertFalse(same(f("", left), f("", right)))
        assertFalse(same(f("", left), f("", wide)))
        assertFalse(same(f("", wide), f("", below)))
    }

    @Test fun theAppChangedTheText() {
        assertTrue(same(f("ab", wide), f("# ab", wide)))
        assertTrue(same(f("sent message", wide), f("", wide)))
        // A chat box that grew upward to two lines and shrinks again after Send.
        assertTrue(same(f("long text", FieldBox(24f, 900f, 600f, 1000f)), f("", FieldBox(24f, 940f, 600f, 1000f))))
    }

    @Test fun thePageScrolled() {
        assertTrue(same(f("Hello", wide), f("Hello", below)))
        assertFalse(same(f("Hello", left), f("Hello", right)))
        // Too short to tell: two quantity fields.
        assertFalse(same(f("1", wide), f("1", below)))
    }

    @Test fun onlyTheCursorIsKnown() {
        assertTrue(same(f("", cursor = at(32f, 360f)), f("", cursor = at(32f, 360f))))
        assertFalse(same(f("", cursor = at(32f, 218f)), f("", cursor = at(353f, 218f))))
        assertFalse(same(f("", cursor = at(32f, 360f)), f("", cursor = at(32f, 502f))))
        assertTrue(same(f("abc", cursor = at(90f, 360f)), f("", cursor = at(32f, 360f))))
        assertFalse(same(f("abc", cursor = at(90f, 360f)), f("", cursor = at(32f, 502f))))
    }

    @Test fun onlyTheTextIsKnown() {
        assertTrue(same(f(""), f("")))
        assertTrue(same(f("Hello"), f("Hello")))
        assertTrue(same(f("Hello"), f("Hello,")))
        assertFalse(same(f("Hello"), f("Other")))
        assertFalse(same(f("Hello"), f("")))
        assertFalse(same(f(""), f("Hello")))
        assertTrue(same(f(null), f(null)))
    }

    @Test fun aPlaceThatIsNoLongerReportedIsNotTrusted() {
        assertFalse(same(f("", wide), f("")))
        assertFalse(same(f("", cursor = at(32f, 360f)), f("")))
        assertTrue(same(f("Hello", wide), f("Hello")))
        assertTrue(same(f(""), f("", wide)))
    }

    @Test fun anotherAppOrViewIsAnotherField() {
        assertFalse(same(f("Hello", id = 1), f("Hello", id = 2)))
        assertFalse(same(f("Hello"), f("Hello").copy(app = "other")))
    }
}
