package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Point 12: the stall log.
 *
 * <p>One line for each thing the link did, with the time, the last command, the
 * last answer, whether the setup had finished, the attempt number and how it
 * recovered - kept in the existing app_event table, so the schema is untouched.
 * The screen shows the newest twenty, oldest first, and the button copies them.</p>
 */
public class StallLogTest
{
	@Test
	public void aLineCarriesWhatHeAskedFor()
	{
		String line = StallLog.detail(StallLog.KIND_STALL, "010F", "41 0F 4A", true, 2,
			"no live answer for 5123 ms");
		assertTrue(line, line.contains("stall"));
		assertTrue(line, line.contains("command 010F"));
		assertTrue(line, line.contains("answer 41 0F 4A"));
		assertTrue(line, line.contains("setup finished"));
		assertTrue(line, line.contains("attempt 2"));
		assertTrue(line, line.contains("no live answer for 5123 ms"));
	}

	@Test
	public void aLineSaysWhenTheSetupHadNotFinished()
	{
		String line = StallLog.detail(StallLog.KIND_ADAPTER_RESTART, "", null, false, 0,
			"the adapter restarted by itself");
		assertTrue(line, line.contains("command -"));
		assertTrue(line, line.contains("answer -"));
		assertTrue(line, line.contains("setup not finished"));
		assertTrue("no attempt number when there is none: " + line,
			!line.contains("attempt"));
		assertTrue(line, line.contains("the adapter restarted by itself"));
	}

	@Test
	public void everyKindHeNamedIsKept()
	{
		List<String> kinds = new ArrayList<String>();
		for (String kind : StallLog.KINDS)
		{
			kinds.add(kind);
		}
		/* his point 1 and the battery rule added three more: a refused PID, and the car
		   which is not ready beginning and ending */
		assertEquals("stall, recovery, failed search, adapter reset, adapter restart, "
			+ "refused PID, car not ready, car ready", 8, kinds.size());
		assertTrue(kinds.contains(StallLog.KIND_REFUSED));
		assertTrue(kinds.contains(StallLog.KIND_CAR_NOT_READY));
		assertTrue(kinds.contains(StallLog.KIND_CAR_READY));
		assertTrue(kinds.contains(StallLog.KIND_STALL));
		assertTrue(kinds.contains(StallLog.KIND_RECOVERED));
		assertTrue(kinds.contains(StallLog.KIND_SEARCH_FAILED));
		assertTrue(kinds.contains(StallLog.KIND_ADAPTER_RESET));
		assertTrue(kinds.contains(StallLog.KIND_ADAPTER_RESTART));
	}

	@Test
	public void theScreenShowsTheNewestTwentyOldestFirst()
	{
		List<StallLog.Event> events = new ArrayList<StallLog.Event>();
		for (int i = 0; i < 30; i++)
		{
			events.add(new StallLog.Event(1_700_000_000_000L + i * 1000L,
				StallLog.KIND_STALL, StallLog.detail(StallLog.KIND_STALL, "010" + (i % 10),
					"41 0F", true, i, "line " + i)));
		}
		List<StallLog.Event> newest = StallLog.newest(events, 20);
		assertEquals("twenty lines", 20, newest.size());
		assertEquals("the newest is first", 1_700_000_000_000L + 29_000L,
			newest.get(0).tsMs);
		assertEquals("the oldest kept is the tenth", 1_700_000_000_000L + 10_000L,
			newest.get(19).tsMs);

		String text = StallLog.text(newest);
		String[] lines = text.split("\n");
		assertEquals("one line each", 20, lines.length);
		assertTrue("the oldest is written first: " + lines[0],
			lines[0].contains("line 10"));
		assertTrue("the newest is written last: " + lines[19],
			lines[19].contains("line 29"));
		assertTrue("every line starts with its time: " + lines[0],
			lines[0].matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2} .*"));
	}

	@Test
	public void anEmptyLogIsAnEmptyText()
	{
		assertEquals("", StallLog.text(new ArrayList<StallLog.Event>()));
		assertEquals(0, StallLog.newest(null, 20).size());
	}

	@Test
	public void aCarWhichStaysOffForHalfAnHourDoesNotWriteALineEveryFourSeconds()
	{
		StallLog.SearchFailures failures = new StallLog.SearchFailures();
		// thirty minutes of a search every four seconds, and the car never answers
		int lines = 0;
		int retries = 0;
		for (int i = 0; i < 450; i++)
		{
			retries++;
			if (failures.update(retries, false) == 1)
			{
				lines++;
			}
		}
		assertEquals("one line for the first failed search, not one every four seconds",
			1, lines);
		// and one line with the count when the car answers again
		assertEquals("the count line is written when the setup finishes", 2,
			failures.update(retries, true));
		assertEquals("it names every failed search", 450, failures.count());
	}

	@Test
	public void aLineHoldsNoLocationNoVinAndNoAccount()
	{
		String line = StallLog.detail(StallLog.KIND_SEARCH_FAILED, "0100", "NO DATA",
			false, 450, "the car answered again after 450 failed searches");
		String lower = line.toLowerCase(java.util.Locale.US);
		assertTrue("no coordinates: " + line, !lower.contains("lat") && !lower.contains("lon"));
		assertTrue("no vin: " + line, !lower.contains("vin") && !lower.contains("wvin"));
		assertTrue("no address: " + line, !lower.contains("address") && !lower.contains("cairo"));
		assertTrue("no account: " + line, !lower.contains("@") && !lower.contains("account"));
	}
}
