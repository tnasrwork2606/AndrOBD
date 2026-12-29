package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * The expected number of answers on the real protocol.
 * <p>
 * His K3: on the BMW the rpm changed only every 2.4 to 2.8 seconds because the
 * adapter waits for more answers after each request. On CAN a live request asks
 * for one answer now ("010C1"); the bit field requests, the lamp, the codes and
 * K-line keep the request they had.
 */
public class CanAnswerCountTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		prot.reset();
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	private void liveData()
	{
		link.advance(20000L);
		// the app asks the adapter for its protocol once the setup has finished
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(1000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		int before = link.liveAnswers();
		long waited = 0L;
		while (link.liveAnswers() < before + 5 && waited < 20000L)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("live data flows", link.liveAnswers() >= before + 5);
	}

	private static boolean carriesCount(String command)
	{
		// a live request is "01" + PID, and the count is one more digit on the end
		return command.length() == 5 && command.startsWith("01");
	}

	@Test
	public void aNoDataForAnotherRequestKeepsTheCount()
	{
		// the lamp (0101) is asked without the count and this car has no value for
		// it: its NO DATA says nothing about the counted live requests
		link.noDataFor("0101");
		// with the planner on, as the trip recorder runs it, the lamp comes back
		// every ten seconds: that is where its NO DATA meets a counted request
		PollPlanner.setEnabled(true);
		PollPlanner.setPairEnabled(true);
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
		PollPlanner.reset();
		liveData();
		link.advance(20000L);
		List<String> sent = link.sent();
		sent = link.sent();
		// the lamp answer which meets a count already in use: that is the one whose
		// NO DATA must not touch the count
		int lamp = -1;
		for (int i = 0; i < sent.size(); i++)
		{
			if (!"0101".equals(sent.get(i)))
			{
				continue;
			}
			boolean countedBefore = false;
			for (int k = 0; k < i; k++)
			{
				if (carriesCount(sent.get(k)))
				{
					countedBefore = true;
					break;
				}
			}
			if (countedBefore)
			{
				lamp = i;
				break;
			}
		}
		assertTrue("the lamp was asked while the count was in use: " + sent, lamp >= 0);
		boolean countedAfter = false;
		for (int i = lamp + 1; i < sent.size(); i++)
		{
			if (carriesCount(sent.get(i)))
			{
				countedAfter = true;
				break;
			}
		}
		assertTrue("the count survives a NO DATA which was not its own: " + sent, countedAfter);
	}

	@Test
	public void twoComputersKeepTheNormalRequest()
	{
		// his Honda rule: with two computers a single counted answer cannot be
		// attributed to the engine computer, so the normal request stays
		link.answerWithHeaders(true);
		link.answerDetectionFromTwoComputers();
		liveData();
		List<String> sent = link.sent();
		for (String command : sent)
		{
			assertFalse("no count with two computers: " + sent, carriesCount(command));
		}
	}

	@Test
	public void aCanLiveRequestAsksForOneAnswer()
	{
		liveData();
		List<String> sent = link.sent();
		boolean counted = false;
		for (String command : sent)
		{
			if (carriesCount(command) && !command.startsWith("0100")
				&& !command.startsWith("0120") && !command.startsWith("0140")
				&& !command.startsWith("0101"))
			{
				counted = true;
			}
		}
		assertTrue("a live request carries the count: " + sent, counted);
	}

	@Test
	public void theBitFieldAndTheLampAreAskedAsBefore()
	{
		liveData();
		for (String command : link.sent())
		{
			assertFalse("0100 is a bit field, never counted: " + command,
				command.startsWith("0100") && command.length() > 4);
			assertFalse("0120 is a bit field: " + command,
				command.startsWith("0120") && command.length() > 4);
			assertFalse("0140 is a bit field: " + command,
				command.startsWith("0140") && command.length() > 4);
			assertFalse("0101 is the lamp: " + command,
				command.startsWith("0101") && command.length() > 4);
		}
	}

	@Test
	public void theCountIsAskedForOnceAndNotAgainAfterARefusal()
	{
		// the adapter does not understand the count: the counted request is not
		// answered, and the normal request comes back for the rest of the connection
		link.noDataFor("010C1", "010D1", "01111", "01101");
		liveData();
		List<String> sent = link.sent();
		int counted = 0;
		int lastCounted = -1;
		for (int i = 0; i < sent.size(); i++)
		{
			if (carriesCount(sent.get(i)))
			{
				counted++;
				lastCounted = i;
			}
		}
		assertTrue("the count was tried", counted > 0);
		for (int i = lastCounted + 1; i < sent.size(); i++)
		{
			assertFalse("after the refusal the normal request is used: " + sent.get(i),
				carriesCount(sent.get(i)));
		}
	}
}
