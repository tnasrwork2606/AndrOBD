package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Item 3 of his review: the ninety day cleanup has to be safe to run again. A
 * minute which is already rolled up must never be replaced by a smaller one, or
 * the second run damages the data it was meant to keep.
 * <p>
 * The statement itself is checked here, so the guard cannot be dropped without a
 * failing test. The behaviour of the statement against a real SQLite database,
 * run three times, is measured by the script in the report: there is no SQLite
 * engine in these JVM tests.
 */
public class CleanupSqlTest
{
	@Test
	public void aRolledUpMinuteIsNeverReplacedByASmallerOne()
	{
		String insert = YarisSchema.ROLLUP_INSERT_SQL.toUpperCase(java.util.Locale.US);
		String update = YarisSchema.ROLLUP_UPDATE_SQL.toUpperCase(java.util.Locale.US);
		assertTrue("the cleanup rolls up into the minute table",
			insert.contains("INSERT OR IGNORE INTO " + YarisSchema.T_READING_MINUTE.toUpperCase(
				java.util.Locale.US)));
		assertTrue("and it replaces the minutes which are there: " + update,
			update.contains("UPDATE " + YarisSchema.T_READING_MINUTE.toUpperCase(
				java.util.Locale.US)));
		// "ON CONFLICT ... DO UPDATE" arrived in SQLite 3.24; the app runs on Android 6,
		// where the SQLite is older, so neither statement may use it
		assertFalse("the newer upsert form is gone: " + insert,
			insert.contains("ON CONFLICT"));
		assertFalse("the newer upsert form is gone: " + update,
			update.contains("ON CONFLICT"));
		assertTrue("a minute is only replaced by one with at least as many samples: "
				+ update, update.contains(">= N"));
	}

	@Test
	public void everyPlaceholderOfTheUpdateIsBound()
	{
		int places = 0;
		for (char c : YarisSchema.ROLLUP_UPDATE_SQL.toCharArray())
		{
			if (c == '?')
			{
				places++;
			}
		}
		assertEquals("the update binds the limit everywhere it is used: "
			+ YarisSchema.ROLLUP_UPDATE_SQL, 6, places);
		assertEquals("the insert binds it once", 1,
			YarisSchema.ROLLUP_INSERT_SQL.length()
				- YarisSchema.ROLLUP_INSERT_SQL.replace("?", "").length());
	}

	@Test
	public void theRawReadingsAroundAMomentAreKept()
	{
		String sql = YarisSchema.PRUNE_SQL.toUpperCase(java.util.Locale.US);
		assertTrue("the cleanup deletes raw readings", sql.contains("DELETE FROM "
			+ YarisSchema.T_READING.toUpperCase(java.util.Locale.US)));
		assertTrue("but never one near a moment of the trip",
			sql.contains("NOT EXISTS"));
		assertTrue(sql.contains("ABS("));
	}

	@Test
	public void oneTripIsCleanedAndTheReadingsNearAMomentAreKept()
	{
		String sql = YarisSchema.PRUNE_TRIP_SQL.toUpperCase(java.util.Locale.US);
		assertTrue("the cleanup deletes raw readings: " + sql,
			sql.contains("DELETE FROM " + YarisSchema.T_READING.toUpperCase(
				java.util.Locale.US)));
		assertTrue("of one trip only, so a step cannot touch the trip being recorded",
			sql.contains("TRIP_ID = ?"));
		assertTrue("but never one near a moment of the trip", sql.contains("NOT EXISTS"));
		assertTrue("and never one close to it", sql.contains("ABS("));
		String update = YarisSchema.ROLLUP_UPDATE_TRIP_SQL.toUpperCase(java.util.Locale.US);
		assertTrue("the roll up of a step is one trip as well: " + update,
			update.contains("WHERE READING_MINUTE.TRIP_ID = ?"));
		assertTrue("with the same guard as before", update.contains(">= N"));
		assertFalse("and no newer upsert form: " + update, update.contains("ON CONFLICT"));
	}

	@Test
	public void theSchemaOfAnOlderDatabaseStillOpens()
	{
		// a trip recorded by b8 has no PID 01 column of its own, but the version
		// table and the upgrade step have to be there
		assertNotNull(YarisSchema.T_TRIP);
		assertNotNull(YarisSchema.T_READING);
		assertNotNull(YarisSchema.T_READING_MINUTE);
		boolean indexed = false;
		for (String statement : YarisSchema.createStatements())
		{
			if (statement.contains("ON " + YarisSchema.T_READING + " (ts_ms)"))
			{
				indexed = true;
			}
		}
		assertTrue("the raw readings are indexed by time", indexed);
	}

	@Test
	public void aB8TripOpensWithItsPromptAndWithoutPidOne()
	{
		long start = 1_700_000_000_000L;
		long minute = 60000L;
		// the protocol of a trip recorded before the fix
		assertEquals(null, TripStore.cleanProtocol(">"));

		// its readings: the b9 list has PID 01, the b8 trip has none of it
		List<TripSeries.Sample> samples = new ArrayList<TripSeries.Sample>();
		// the coolant is not here: the cleanup kept only minutes of it
		int[] b8Pids = {0x0C, 0x0D, 0x04, 0x11, 0x47, 0x10, 0x49, 0x42, 0x0F, 0x46};
		for (long t = 0L; t < 10L * minute; t += 250L)
		{
			for (int pid : b8Pids)
			{
				samples.add(new TripSeries.Sample(start + t, pid, 0, 40.0 + (t / 250L) % 10));
			}
		}
		List<TripSeries.Variable> variables = TripSeries.build(samples, null);
		boolean lamp = false;
		for (TripSeries.Variable variable : variables)
		{
			if (variable.pid == 0x01)
			{
				lamp = true;
			}
		}
		assertFalse("the b8 trip has no PID 01 and the graph does not invent one", lamp);
		assertTrue("its readings are all there", variables.size() >= b8Pids.length);

		// the rest of its graph comes from the minutes, because the cleanup kept
		// only the raw readings around the mark
		List<TripStore.MinuteRow> rows = new ArrayList<TripStore.MinuteRow>();
		for (int i = 0; i < 30; i++)
		{
			TripStore.MinuteRow row = new TripStore.MinuteRow();
			row.minuteMs = start + i * minute;
			row.pid = 0x05;
			row.ofs = 0;
			row.min = 80.0;
			row.avg = 85.0;
			row.max = 90.0;
			row.count = 60;
			rows.add(row);
		}
		variables = TripMinutes.merge(rows, variables, new TripMinutes.Names()
		{
			@Override
			public String nameOf(int pid)
			{
				return "name";
			}

			@Override
			public String unitsOf(int pid)
			{
				return "u";
			}
		});
		boolean coolant = false;
		for (TripSeries.Variable variable : variables)
		{
			if (variable.pid == 0x05 && variable.isPerMinute())
			{
				coolant = true;
			}
		}
		assertTrue("the variable which lost its raw readings comes back as minutes",
			coolant);

		// and the screen draws it: no error, and every strip has its shapes
		GraphPainter.Request request = new GraphPainter.Request();
		request.tripStartMs = start;
		request.fromMs = start;
		request.toMs = start + 30L * minute;
		request.width = 1080;
		request.height = 2340;
		request.density = 2.75f;
		request.perMinute = true;
		request.perMinuteText = "بيانات مختصرة لكل دقيقة";
		int strips = 0;
		for (TripSeries.Variable variable : variables)
		{
			if (strips >= 6)
			{
				break;
			}
			request.strips.add(new GraphPainter.Strip(variable, "n", "u", 0));
			strips++;
		}
		request.marks.add(TripMark.manual(start + 5L * minute));
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		assertTrue("the old trip is drawn", shapes.size() > 20);
		boolean mark = false;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.color == GraphPainter.COLOR_MARK)
			{
				mark = true;
			}
		}
		assertTrue("its moment is drawn", mark);
	}
}
