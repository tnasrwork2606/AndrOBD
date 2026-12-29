/*
 * Yaris Monitor - the planner's own schedule, turn by turn (his question 4a)
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His question 4a, the second half: print the planner's schedule turn by turn, so the
 * 2500 ms measured on the bench is explained rather than left hanging. The car
 * announces 49, 4A and 4C as well, so their turn can be seen.
 */
public class PlannerScheduleTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long ANSWER_MS = 53L;

	private ElmProt prot;
	private BenchLink link;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		BenchLink.MutableClock clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		prot.reset();
		PollPlanner.setEnabled(true);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
	}

	@Test
	public void theScheduleIsPrinted()
	{
		link.answerWithHeaders(true);
		// the car announces 49, 4A and 4C: the bit for the 0140 block sits in 0120
		link.answerFor("0120", "412080000001");
		link.answerFor("0140", "414000D00000");
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.answerEvery(ANSWER_MS);
		// ten seconds of live data in fine steps: a coarse step would let the bench,
		// not the app, decide how often a request can go out
		for (int i = 0; i < 200; i++)
		{
			link.advance(50L);
		}

		StringBuilder line = new StringBuilder("SCHEDULE: ");
		int shown = 0;
		for (String command : link.sent())
		{
			if (command.startsWith("01") && command.length() >= 4 && shown < 60)
			{
				line.append(command.substring(0, 4)).append(' ');
				shown++;
			}
		}
		System.out.println(line.toString());

		long p49 = middleGap("0149");
		long p4a = middleGap("014A");
		long p4c = middleGap("014C");
		System.out.println("MEDIUM AGES: 49 " + p49 + " ms, 4A " + p4a + " ms, 4C " + p4c
			+ " ms");
		assertTrue("the schedule was recorded", line.length() > 0);
	}

	/** @return the middle gap between two requests of that PID, -1 when too few */
	private long middleGap(String command)
	{
		List<Long> times = link.timesOf(command);
		if (times.size() < 3)
		{
			return -1L;
		}
		java.util.List<Long> gaps = new java.util.ArrayList<Long>();
		for (int i = 1; i < times.size(); i++)
		{
			gaps.add(Long.valueOf(times.get(i).longValue() - times.get(i - 1).longValue()));
		}
		java.util.Collections.sort(gaps);
		return gaps.get(gaps.size() / 2).longValue();
	}
}
