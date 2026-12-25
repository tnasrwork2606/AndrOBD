package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * G1: a number compared with an expression has to be cast when it is bound as text.
 * <p>
 * {@link TripStore#oldestTripToClean(long)} uses rawQuery, which binds every value
 * as TEXT. A plain column such as ts_ms has INTEGER affinity and coerces the text
 * back, but an expression such as ABS(a - b) has none: SQLite then compares a
 * number with a string, which is always true, so every reading looked kept near a
 * mark and no trip was ever cleaned on a phone.
 */
public class TextBindingTest
{
	@Test
	public void theMarkWindowIsCastToANumber()
	{
		String sql = YarisSchema.OLDEST_TRIP_TO_CLEAN_SQL.toUpperCase(java.util.Locale.US);
		assertTrue("the window is bound as text by rawQuery: it must be cast: " + sql,
			sql.contains("CAST(? AS INTEGER)"));
		assertTrue("and it is still the mark window", sql.contains("ABS("));
	}

	@Test
	public void everyExpressionComparedWithABoundValueIsCast()
	{
		// the statements which are run with rawQuery: a bound value next to a plain
		// column is fine, one next to an expression is not
		for (String sql : new String[]{YarisSchema.OLDEST_TRIP_TO_CLEAN_SQL})
		{
			String upper = sql.toUpperCase(java.util.Locale.US);
			assertTrue("no bare expression comparison is left: " + upper,
				!upper.contains("ABS(") || upper.contains("CAST("));
		}
	}
}
