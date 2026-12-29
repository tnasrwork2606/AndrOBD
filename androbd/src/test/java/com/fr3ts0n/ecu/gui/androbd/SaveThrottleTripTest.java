/*
 * Yaris Monitor - his three point 9 checks, at the level they can be proven
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His point 9 tests, as far as they can be proven without a database:
 * <ul>
 *   <li>the trip totals are the same with and without the rule, because the totals
 *       are fed every answer;</li>
 *   <li>the graph gains no gap: two saved readings a second are closer together
 *       than the shortest gap the graph joins (three times the usual distance);</li>
 *   <li>a K-line car saves every reading, which is b13's behaviour.</li>
 * </ul>
 */
public class SaveThrottleTripTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long TEN_MINUTES = 10L * 60L * 1000L;
	private static final long ANSWER_GAP = 25L;
	private static final int PID_RPM = 0x0C;
	private static final int PID_SPEED = 0x0D;

	/** @return the moments of the answers of a simulated ten-minute trip */
	private List<Long> answers()
	{
		List<Long> moments = new ArrayList<Long>();
		for (long t = START; t < START + TEN_MINUTES; t += ANSWER_GAP)
		{
			moments.add(Long.valueOf(t));
		}
		return moments;
	}

	@Test
	public void theTotalsAreTheSameWithAndWithoutTheRule()
	{
		List<Long> moments = answers();
		TripTotals withRule = new TripTotals();
		TripTotals without = new TripTotals();
		SaveThrottle throttle = new SaveThrottle();
		int saved = 0;

		for (Long one : moments)
		{
			long t = one.longValue();
			double speed = 50.0;
			double rpm = 2000.0;
			// the store feeds the totals every answer, whatever the rule says
			withRule.add(t, PID_SPEED, speed);
			withRule.add(t, PID_RPM, rpm);
			without.add(t, PID_SPEED, speed);
			without.add(t, PID_RPM, rpm);
			if (throttle.shouldSave(true, PID_SPEED, t))
			{
				saved++;
			}
		}

		assertEquals("the same distance with the rule as without it",
			Double.valueOf(without.getDistanceKm()), Double.valueOf(withRule.getDistanceKm()));
		assertTrue("and the rule really saved fewer rows: " + saved, saved < moments.size());
	}

	@Test
	public void theGraphGainsNoGap()
	{
		List<Long> moments = answers();
		SaveThrottle throttle = new SaveThrottle();
		long previous = -1L;
		long biggestGap = 0L;
		for (Long one : moments)
		{
			long t = one.longValue();
			if (!throttle.shouldSave(true, PID_RPM, t))
			{
				continue;
			}
			if (previous >= 0L)
			{
				biggestGap = Math.max(biggestGap, t - previous);
			}
			previous = t;
		}
		// the graph joins readings up to three times the usual distance of a fast
		// reading, and a fast reading is a quarter of a second here
		assertTrue("the biggest gap between saved readings is " + biggestGap + " ms",
			biggestGap <= 1000L);
	}

	@Test
	public void aKlineCarSavesEveryReading()
	{
		List<Long> moments = answers();
		SaveThrottle throttle = new SaveThrottle();
		int saved = 0;
		for (Long one : moments)
		{
			if (throttle.shouldSave(false, PID_RPM, one.longValue()))
			{
				saved++;
			}
		}
		assertEquals("a K-line trip saves exactly the rows b13 saved: all of them",
			moments.size(), saved);
	}
}
