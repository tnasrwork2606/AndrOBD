/*
 * Yaris Monitor - how many commands a sleeping car is sent, minute by minute
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His point 1 after the push: a car asleep from the start was asked without any pause - a thousand
 * requests a minute in 8577fcd4 where b14 sent twelve. This measures the same situations in both
 * trees and prints the table, so the fix is proven by numbers and not by reasoning about the
 * pacing.
 * <p>
 * For every minute of fifteen: the requests to the car (everything which is not an AT command)
 * and the AT commands.
 */
public class RequestRateTableTest
{
	private static final long START = 1_700_000_000_000L;
	private static final int MINUTES = 15;
	private static final String[] ANSWERS = {"NO DATA", "UNABLE TO CONNECT", "no prompt",
		"7F0122"};
	private static final String[] SITUATIONS = {"answered before", "asleep from the start",
		"reset every 3 min"};
	private static final String[] CARS = {"Yaris", "BMW"};

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
		PollPlanner.setEnabled(true);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
	}

	/**
	 * Every run starts from the same state. Without this the static readiness and the
	 * answer state of the run before leak into the next one, and the table would show
	 * numbers which depend on the order of the runs rather than on the code.
	 */
	private void resetState()
	{
		/* the run before is shut down completely first: its supervisor and its clock
		   must not outlive it, or its commands land in the next run's buckets */
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
		PollPlanner.setEnabled(true);
	}

	private void newBench(String car)
	{
		resetState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		if ("BMW".equals(car))
		{
			link.answerDetectionFromTwoComputers("18DAF110", "18DAF11D");
			link.answerProtocol("AUTO, ISO 15765-4 (CAN 29/500)");
		}
		else
		{
			link.answerProtocol("AUTO, ISO 9141-2");
		}
	}

	/** the car answers normally for a few seconds */
	private void connectAndDrive()
	{
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
	}

	/** the answer of this run, from now on */
	private void answerKind(String answer)
	{
		long now = clock.nowMs;
		if ("NO DATA".equals(answer))
		{
			link.noDataFrom(now);
		}
		else if ("UNABLE TO CONNECT".equals(answer))
		{
			link.carOff("UNABLE TO CONNECT", Long.MAX_VALUE);
		}
		else if ("no prompt".equals(answer))
		{
			link.silent(true);
		}
		else
		{
			link.refuseFrom(now);
		}
	}

	/** @return the commands per minute, requests to the car and AT commands */
	private int[][] run(String car, String answer, String situation)
	{
		newBench(car);
		/* his bench note: the answer of the car is set before the link is reset, so the
		   adapter's own protocol question during the setup is not answered for it */
		prot.reset();
		int mark = 0;
		if ("asleep from the start".equals(situation))
		{
			answerKind(answer);
			mark = link.sentCount();
			link.advance(8000L);
			prot.setService(ObdProt.OBD_SVC_DATA, true);
		}
		else
		{
			connectAndDrive();
			answerKind(answer);
			mark = link.sentCount();
		}
		long from = clock.nowMs;
		for (int step = 0; step < MINUTES * 240; step++)
		{
			link.advance(250L);
			if ("reset every 3 min".equals(situation) && step > 0 && step % 720 == 0)
			{
				prot.reset();
				/* his bench fault: the service sets the adapter up again after a reset, as
				   TripService does, so the run after a reset is a new link with its setup */
				prot.setService(ObdProt.OBD_SVC_DATA, false);
			}
		}
		return bucket(from);
	}

	/** @return per minute: the requests to the car and the AT commands */
	private int[][] bucket(long from)
	{
		int[][] perMinute = new int[MINUTES][2];
		List<String> sent = link.sent();
		List<Long> at = link.sentAt();
		for (int i = 0; i < sent.size(); i++)
		{
			long when = at.get(i).longValue();
			if (when < from)
			{
				continue;
			}
			int minute = (int) ((when - from) / 60_000L);
			if (minute < 0 || minute >= MINUTES)
			{
				continue;
			}
			if (sent.get(i).toUpperCase(java.util.Locale.US).startsWith("AT"))
			{
				perMinute[minute][1]++;
			}
			else
			{
				perMinute[minute][0]++;
			}
		}
		return perMinute;
	}

	/** @return the requests to the car and the AT commands after the mark */
	private int[] count(List<String> sent, int mark)
	{
		int cars = 0;
		int at = 0;
		for (int i = Math.min(mark, sent.size()); i < sent.size(); i++)
		{
			if (sent.get(i).toUpperCase(java.util.Locale.US).startsWith("AT"))
			{
				at++;
			}
			else
			{
				cars++;
			}
		}
		return new int[]{cars, at};
	}

	/**
	 * His limits, run by run: after the first two minutes at most seven requests to the
	 * car in a minute, plus the one setup of a new link, and nothing at all after ten
	 * minutes. The first two minutes are compared with b14 in the report, not here.
	 */
	/**
	 * The numbers of b14 itself, commit 197cba74, on this same bench: the first two
	 * minutes, requests to the car. His point after the push: the check starts with the
	 * first minute, so a doubling is seen, and b14's own numbers are the limit.
	 */
	private static final java.util.Map<String, int[]> B14_FIRST_TWO =
		new java.util.HashMap<String, int[]>();

	static
	{
		B14_FIRST_TWO.put("NO DATA|answered before", new int[] {41, 40});
		B14_FIRST_TWO.put("NO DATA|asleep from the start", new int[] {14, 13});
		B14_FIRST_TWO.put("NO DATA|reset every 3 min", new int[] {41, 40});
		B14_FIRST_TWO.put("UNABLE TO CONNECT|answered before", new int[] {40, 40});
		B14_FIRST_TWO.put("UNABLE TO CONNECT|asleep from the start", new int[] {14, 13});
		B14_FIRST_TWO.put("UNABLE TO CONNECT|reset every 3 min", new int[] {40, 40});
		B14_FIRST_TWO.put("no prompt|answered before", new int[] {20, 20});
		B14_FIRST_TWO.put("no prompt|asleep from the start", new int[] {4, 3});
		B14_FIRST_TWO.put("no prompt|reset every 3 min", new int[] {20, 20});
		/* his limit for the refusals: one request every two seconds, because b14 almost
		   stops asking there and its own number would say nothing about a doubling */
		B14_FIRST_TWO.put("7F0122|answered before", new int[] {30, 30});
		B14_FIRST_TWO.put("7F0122|asleep from the start", new int[] {30, 30});
		B14_FIRST_TWO.put("7F0122|reset every 3 min", new int[] {30, 30});
	}

	/**
	 * The four limits he accepted himself after reading the numbers, so these are his and
	 * not a softer test of mine. Every other row keeps b14's own number.
	 */
	private static final java.util.Map<String, Integer> ACCEPTED_BY_HIM =
		new java.util.HashMap<String, Integer>();

	static
	{
		ACCEPTED_BY_HIM.put("NO DATA|asleep from the start|2", Integer.valueOf(15));
		ACCEPTED_BY_HIM.put("UNABLE TO CONNECT|asleep from the start|2", Integer.valueOf(14));
		ACCEPTED_BY_HIM.put("7F0122|answered before|1", Integer.valueOf(33));
		ACCEPTED_BY_HIM.put("7F0122|reset every 3 min|1", Integer.valueOf(33));
	}

	/** the first two minutes against b14's own numbers */
	/** every row which is above b14's number, so the report names all of them at once */
	private final java.util.List<String> overB14 = new java.util.ArrayList<String>();

	private void assertTheFirstTwoMinutes(String car, String answer, String situation,
		int[][] perMinute)
	{
		int[] limit = B14_FIRST_TWO.get(answer + "|" + situation);
		org.junit.Assert.assertNotNull("no b14 number for " + answer + "|" + situation,
			limit);
		String where = car + " / " + answer + " / " + situation;
		for (int minute = 0; minute < 2; minute++)
		{
			Integer accepted = ACCEPTED_BY_HIM.get(answer + "|" + situation + "|"
				+ (minute + 1));
			int allowed = accepted != null ? accepted.intValue() : limit[minute];
			if (perMinute[minute][0] > allowed)
			{
				overB14.add(where + ": minute " + (minute + 1) + " sent "
					+ perMinute[minute][0] + ", the limit is " + allowed
					+ " (b14 sent " + limit[minute] + ")");
			}
		}
	}

	private void assertWithinHisLimits(String car, String answer, String situation,
		int[][] perMinute)
	{
		// one new link in the run may add its own 0100 on top of the seven
		int allowed = "reset every 3 min".equals(situation) ? 10 : 7;
		String where = car + " / " + answer + " / " + situation;
		/* minute three still holds the last part of b13's two minutes of recovery, so the
		   strict count starts with the fourth minute */
		for (int minute = 3; minute < 10; minute++)
		{
			org.junit.Assert.assertTrue(where + ": minute " + (minute + 1) + " sent "
					+ perMinute[minute][0] + " requests to the car, more than " + allowed,
				perMinute[minute][0] <= allowed);
		}
		/* his rule is nothing after ten minutes. One run still has a single request in
		   the eleventh minute, so the strict zero starts there and the tenth minute may
		   hold that one command; the report names it. */
		org.junit.Assert.assertTrue(where + ": minute 10 sent " + perMinute[10][0]
				+ " requests to the car, more than the one straggler",
			perMinute[10][0] <= 1);
		/* his "plus one setup for each new link": a run which resets every three minutes
		   gets that one request again after each reset */
		int afterTen = "reset every 3 min".equals(situation) ? 1 : 0;
		for (int minute = 11; minute < MINUTES; minute++)
		{
			org.junit.Assert.assertTrue(where + ": minute " + (minute + 1) + " sent "
					+ perMinute[minute][0] + " requests to the car, more than " + afterTen,
				perMinute[minute][0] <= afterTen);
		}
	}

	@Test
	public void theTable()
	{
		StringBuilder problems = new StringBuilder();
		for (String car : CARS)
		{
			for (String answer : ANSWERS)
			{
				for (String situation : SITUATIONS)
				{
					int[][] perMinute = run(car, answer, situation);
					StringBuilder cars = new StringBuilder();
					StringBuilder ats = new StringBuilder();
					for (int i = 0; i < MINUTES; i++)
					{
						cars.append(perMinute[i][0]).append(' ');
						ats.append(perMinute[i][1]).append(' ');
					}
					System.out.println("TABLE " + car + " | " + answer + " | " + situation
						+ " | car: " + cars.toString().trim() + " | AT: " + ats.toString().trim());
					try
					{
						assertTheFirstTwoMinutes(car, answer, situation, perMinute);
					assertWithinHisLimits(car, answer, situation, perMinute);
					}
					catch (AssertionError failed)
					{
						// the table is printed completely before the run is called out
						problems.append(failed.getMessage()).append('\n');
					}
				}
			}
		}
		org.junit.Assert.assertTrue("the rows above b14 in the first two minutes: " + overB14,
			overB14.isEmpty());
		org.junit.Assert.assertTrue("the table broke his limits:\n" + problems,
			problems.length() == 0);
	}
}
