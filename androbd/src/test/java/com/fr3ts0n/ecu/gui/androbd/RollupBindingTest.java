package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * F2: the values of the per-trip update are bound in the order it asks for them.
 * <p>
 * The trip id was bound as the last of the seven values, but it is the fifth one
 * in the statement: the four sub-selects of the SET clause come first, then the
 * WHERE of the row itself. Against a real SQLite the wrong order updated no row at
 * all, so a minute which was already there was never refreshed. The real engine
 * run is in the report; here the order is checked against the statement itself.
 */
public class RollupBindingTest
{
	/** @return how many placeholders come before the row's own trip id */
	private int tripPlaceholderIndex()
	{
		String sql = YarisSchema.ROLLUP_UPDATE_TRIP_SQL;
		int where = sql.indexOf("WHERE " + YarisSchema.T_READING_MINUTE + ".trip_id = ?");
		if (where <= 0)
		{
			throw new AssertionError("the statement filters the row by its own trip id: " + sql);
		}
		int places = 0;
		for (int i = 0; i < where; i++)
		{
			if (sql.charAt(i) == '?')
			{
				places++;
			}
		}
		return places;
	}

	@Test
	public void theTripIdIsBoundWhereTheStatementAsksForIt()
	{
		long threshold = 1_700_000_000_000L;
		long trip = 7L;
		Object[] args = TripStore.rollupUpdateArgs(threshold, trip);
		int at = tripPlaceholderIndex();
		assertEquals("the statement has seven values", 7, args.length);
		assertEquals("the trip id is bound at its own place", Long.valueOf(trip), args[at]);
		for (int i = 0; i < args.length; i++)
		{
			if (i != at)
			{
				assertEquals("and every other value is the cutoff",
					Long.valueOf(threshold), args[i]);
			}
		}
	}

	@Test
	public void everyPlaceholderOfTheTripUpdateIsBound()
	{
		int places = 0;
		for (char c : YarisSchema.ROLLUP_UPDATE_TRIP_SQL.toCharArray())
		{
			if (c == '?')
			{
				places++;
			}
		}
		assertEquals("seven placeholders, seven values", places,
			TripStore.rollupUpdateArgs(1L, 2L).length);
		assertEquals("the row's own trip comes before its two guards", 4,
			tripPlaceholderIndex());
	}
}
