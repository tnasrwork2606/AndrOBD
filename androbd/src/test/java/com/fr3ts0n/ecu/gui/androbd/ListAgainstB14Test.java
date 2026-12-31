/*
 * Yaris Monitor - the command list and its times, to be compared with b14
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
 * His point 1 after the push: after good answers, the list of commands and their times has
 * to be the same as b14's for sixty seconds and for a hundred and eighteen. This prints the
 * list; the same print runs on 197cba74 and the two are compared line by line.
 */
public class ListAgainstB14Test
{
	private static final long START = 1_700_000_000_000L;
	private static final long[] LENGTHS = {60000L, 118000L};
	private static final String[] ANSWERS = {"NO DATA", "UNABLE TO CONNECT", "no prompt"};
	private static final String[] CARS = {"Yaris", "BMW"};

	/** the lines this build sends, in the same shape as b14's list */
	private final java.util.List<String> lines = new java.util.ArrayList<String>();

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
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

	private void newBench(String car)
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
		PollPlanner.reset();
		PollPlanner.setEnabled(true);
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

	private void print(String car, String answer, long lengthMs)
	{
		newBench(car);
		prot.reset();
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		long from = clock.nowMs;
		if ("NO DATA".equals(answer))
		{
			link.noDataFrom(clock.nowMs);
		}
		else if ("UNABLE TO CONNECT".equals(answer))
		{
			link.carOff("UNABLE TO CONNECT", Long.MAX_VALUE);
		}
		else
		{
			link.silent(true);
		}
		link.advance(lengthMs);
		List<String> sent = link.sent();
		List<Long> at = link.sentAt();
		for (int i = 0; i < sent.size(); i++)
		{
			long when = at.get(i).longValue();
			if (when < from)
			{
				continue;
			}
			lines.add("LIST|" + car + "|" + answer + "|" + lengthMs + "|"
				+ (when - from) + "|" + sent.get(i));
		}
	}

	@Test
	public void theLists()
	{
		for (String car : CARS)
		{
			for (String answer : ANSWERS)
			{
				for (long lengthMs : LENGTHS)
				{
					print(car, answer, lengthMs);
				}
			}
		}
	}
}
