package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * A request which goes out while the answer of a command that was taken as lost
 * may still be on its way.
 * <p>
 * The gate was open in that moment: nothing was on the line, so the new request
 * went out, and then its own answer was thrown away as stale together with the
 * late one. The request was never answered, and every request after it was
 * answered one request behind.
 */
public class StaleGateTest
{
	private static final long START = 1_700_000_000_000L;
	private static final int PID_RPM = 0x0C;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;
	private final List<Integer> storedPids = new ArrayList<Integer>();

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		storedPids.clear();
		ObdProt.setPidDataListener(new ObdProt.PidDataListener()
		{
			@Override
			public void onPidData(int service, int pid, long timestampMs)
			{
				storedPids.add(Integer.valueOf(pid));
			}
		});
		prot.reset();
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	/**
	 * The answer of the request which went out during the stale window is the
	 * request's own answer, and it is stored.
	 */
	@Test
	public void aRequestSentWhileAStaleAnswerIsDueIsAnswered()
	{
		link.advance(20000L);
		// nothing of the protocol's own is asked from here on, so the only answer
		// which can store a value is the one this test asks for
		prot.setService(ObdProt.OBD_SVC_NONE);
		int guard = 0;
		while (prot.isCommandOutstanding() && guard++ < 40)
		{
			link.advance(250L);
		}

		// the line is quiet, so the stale window of an earlier drop is behind us
		link.advance(2000L);
		// one request whose answer and prompt are lost, so the tick takes it as lost
		link.loseAnswerOfNextCommand();
		prot.sendTelegram("010C".toCharArray());
		int dropped = prot.getDroppedCommands();
		long waited = 0L;
		while (prot.getDroppedCommands() == dropped && waited < 20000L)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("the lost request was taken as lost", prot.getDroppedCommands() > dropped);

		// and now a request at the very moment the line is not free yet
		prot.sendTelegram("010C".toCharArray());
		link.advance(4000L);

		assertTrue("the answer of the request was stored, not thrown away as stale",
			storedPids.contains(Integer.valueOf(PID_RPM)));
		assertEquals("the value was stored once", 1,
			storedPids.lastIndexOf(Integer.valueOf(PID_RPM))
				- storedPids.indexOf(Integer.valueOf(PID_RPM)) + 1);
	}
}
