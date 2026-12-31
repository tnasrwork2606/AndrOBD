/*
 * Yaris Monitor - a new link gets the whole setup, whatever the car does
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His point 1 after the eight: after a reset the adapter got no ATZ, no echo off and no headers,
 * because the queue filter of the battery rule also held the setup commands back. A real adapter
 * may have lost its settings, and the detection of two computers and the filter depend on the
 * setup. The setup after a new link goes out completely and in b13's order in every waiting
 * state; only the requests to the car are paced.
 */
public class SetupAfterResetTest
{
	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
		clock = new BenchLink.MutableClock(1_700_000_000_000L);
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
		ObdProt.readiness().reset();
	}

	/** @return the commands after the mark, in order */
	private List<String> after(int mark)
	{
		List<String> all = link.sent();
		return new ArrayList<String>(all.subList(Math.min(mark, all.size()), all.size()));
	}

	/** the adapter's own commands of a list, in their order: b13's setup, without the car */
	private static List<String> adapterCommands(List<String> commands)
	{
		List<String> out = new ArrayList<String>();
		for (String one : commands)
		{
			if (one.toUpperCase(java.util.Locale.US).startsWith("AT"))
			{
				out.add(one);
			}
		}
		return out;
	}

	/**
	 * The setup as b13 sends it, measured here on a car which answers: the same connection,
	 * nothing in the way. Every waiting state has to send that same list.
	 */
	private List<String> b13Setup()
	{
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		int mark = link.sentCount();
		prot.reset();
		prot.clearAdapterProtocol();
		link.advance(5000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(15_000L);
		return adapterCommands(after(mark));
	}

	/**
	 * The adapter's own commands of b13's setup which have to go out after a new link, in this
	 * order. The header commands come after the detection has answered, so they are checked
	 * where the connection reaches them.
	 */
	private static final String[] SETUP_ALWAYS = {"ATZ", "ATE0", "ATL0", "ATS0", "ATAT0",
		"ATSP0"};

	private void assertTheSameSetup(List<String> b13, List<String> sent, String when)
	{
		assertFalse("b13 sends a setup at all: " + b13, b13.isEmpty());
		List<String> mine = adapterCommands(sent);
		int at = 0;
		for (String command : SETUP_ALWAYS)
		{
			int found = mine.indexOf(command);
			assertTrue(when + ": " + command + " went out, in the list " + mine, found >= 0);
			assertTrue(when + ": " + command + " went out in b13's order, in the list " + mine,
				found >= at);
			at = found;
		}
	}

	private void aLinkWhichThenGoesQuiet(long silenceMs, boolean refusing)
	{
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		if (refusing)
		{
			link.refuseFrom(clock.now());
		}
		else
		{
			link.noDataFrom(clock.now());
		}
		link.advance(silenceMs);
	}

	/** the whole sequence after the reset, in one place */
	private List<String> afterAReset(long silenceMs, boolean refusing)
	{
		aLinkWhichThenGoesQuiet(silenceMs, refusing);
		if (refusing)
		{
			link.refuseNoMore();
		}
		else
		{
			link.noDataNoMore();
		}
		int mark = link.sentCount();
		prot.reset();
		prot.clearAdapterProtocol();
		link.advance(5000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(15_000L);
		return after(mark);
	}

	@Test
	public void aSilentCarForSixtySecondsStillGetsTheWholeSetup()
	{
		List<String> b13 = b13Setup();
		List<String> sent = afterAReset(60_000L, false);
		assertTheSameSetup(b13, sent, "after sixty seconds of silence");
		assertTrue("and the car is found again: " + prot.getStatus(),
			prot.getStatus() == ElmProt.STAT.ECU_DETECTED
				|| prot.getStatus() == ElmProt.STAT.CONNECTED);
	}

	@Test
	public void aSilentCarForFourMinutesStillGetsTheWholeSetup()
	{
		List<String> b13 = b13Setup();
		assertTheSameSetup(b13, afterAReset(240_000L, false), "after four minutes of silence");
	}

	@Test
	public void aRefusingCarForSixtySecondsStillGetsTheWholeSetup()
	{
		List<String> b13 = b13Setup();
		assertTheSameSetup(b13, afterAReset(60_000L, true),
			"after sixty seconds of a refusing car");
	}

	@Test
	public void aRefusingCarForFourMinutesStillGetsTheWholeSetup()
	{
		List<String> b13 = b13Setup();
		assertTheSameSetup(b13, afterAReset(240_000L, true),
			"after four minutes of a refusing car");
	}

	/** only the requests to the car are paced, not the adapter's own configuration */
	@Test
	public void theCarRequestsStayPacedWhileTheSetupGoesOut()
	{
		List<String> b13 = b13Setup();
		List<String> sent = afterAReset(240_000L, false);
		assertTheSameSetup(b13, sent, "the setup");
		int asks = 0;
		for (String one : sent)
		{
			if (one.startsWith("01") || one.startsWith("09") || one.startsWith("03"))
			{
				asks++;
			}
		}
		assertTrue("the car is not asked over and over: " + sent, asks <= 6);
	}

	/** and after the ten minutes nothing goes out, not even the setup */
	@Test
	public void afterTheTenMinutesNothingGoesOut()
	{
		aLinkWhichThenGoesQuiet(700_000L, false);
		int mark = link.sentCount();
		link.advance(120_000L);
		assertEquals("the app is quiet after it gave up: " + after(mark), mark,
			link.sentCount());
	}
}
