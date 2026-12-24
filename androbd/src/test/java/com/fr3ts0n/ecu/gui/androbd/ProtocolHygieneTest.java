package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * The three smaller protocol points of the second review.
 * <p>
 * The answer flag of one command stayed set for the next one, so a prompt which
 * belonged to a lost answer could open the gate for a request which had not been
 * answered. The connection a session belongs to was counted but never read, so an
 * answer which was on its way when a connection ended could be stored in the one
 * which followed. And the adapter's own text, for any command, must never reach
 * the vehicle data path: AUTO,ISO9141-2 is fourteen characters long, which is the
 * length of an ISO multi line answer, so the data path reads a number out of "AU"
 * and throws.
 */
public class ProtocolHygieneTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink.MutableClock clock;
	private final List<Integer> storedPids = new ArrayList<Integer>();

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		prot.addTelegramWriter(new com.fr3ts0n.prot.TelegramWriter()
		{
			@Override
			public int writeTelegram(char[] buffer)
			{
				return writeTelegram(buffer, 0, null);
			}

			@Override
			public int writeTelegram(char[] buffer, int type, Object id)
			{
				return buffer.length;
			}
		});
		storedPids.clear();
		ObdProt.setPidDataListener(new ObdProt.PidDataListener()
		{
			@Override
			public void onPidData(int service, int pid, long timestampMs)
			{
				storedPids.add(Integer.valueOf(pid));
			}
		});
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	/**
	 * An answer arrived, its prompt was lost, and the command was taken as lost. A
	 * prompt which arrives late must not open the gate of the request which went
	 * out after it.
	 */
	@Test
	public void aPromptOfALostAnswerDoesNotOpenTheNextRequest()
	{
		prot.sendTelegram("0100".toCharArray());
		prot.handleTelegram("4100BE3FA813".toCharArray());
		// its prompt never arrives, so the tick takes the command as lost
		clock.nowMs += ElmProt.STALL_TIMEOUT_MS + 1L;
		assertTrue(prot.tick(clock.nowMs));
		assertFalse("the line is not free yet", prot.isCommandOutstanding());
		// the quiet second passes and the queue goes on
		clock.nowMs += ElmProt.QUIET_MS + 100L;
		prot.tick(clock.nowMs);
		prot.sendTelegram("010C".toCharArray());
		assertTrue("a request is on the line", prot.isCommandOutstanding());

		// the prompt of the lost answer arrives now
		prot.handleTelegram(">".toCharArray());
		assertTrue("it must not open the gate of the request which is on the line",
			prot.isCommandOutstanding());
	}

	/**
	 * The adapter's own text for any command is not vehicle data, whatever the
	 * state of the protocol is.
	 */
	@Test
	public void theAdaptersOwnTextIsNeverParsedAsData()
	{
		prot.sendTelegram("ATRV".toCharArray());
		prot.handleTelegram("AUTO,ISO9141-2".toCharArray());
		assertTrue("nothing was stored as a reading", storedPids.isEmpty());
		assertFalse("the text did not make the protocol think it is connected",
			prot.getStatus() == ElmProt.STAT.CONNECTED);
		// and the prompt of that answer still closes the command
		prot.handleTelegram(">".toCharArray());
		assertFalse("the command is finished", prot.isCommandOutstanding());
	}

	/**
	 * An answer which was on its way when the connection ended is not stored in the
	 * connection which follows it.
	 */
	@Test
	public void anAnswerOfAnEarlierConnectionIsIgnored()
	{
		prot.sendTelegram("010C".toCharArray());
		// the connection ends and the next one starts while the answer is on its way
		ObdProt.resetLinkState();
		prot.handleTelegram("410C1B5C".toCharArray());
		assertTrue("the answer of the old connection stored nothing", storedPids.isEmpty());
	}
}
