package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.prot.TelegramWriter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * How long a command on the line may take.
 * <p>
 * The limit ran from the earlier of two moments instead of the later one: text
 * from before the command was sent counted against it, and text which arrived
 * after it did not renew it. A twenty second protocol search which said
 * SEARCHING every three seconds was cut at fifteen seconds, and a request sent
 * into a line which had been quiet was dropped at once instead of being given a
 * second to answer.
 */
public class CommandLimitTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink.MutableClock clock;
	private final java.util.List<String> sent = new java.util.ArrayList<String>();

	/** move the bench clock, which the protocol takes its own time from */
	private void advance(long ms)
	{
		clock.nowMs += ms;
	}

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		// a line which swallows what it is given: the test delivers the text itself
		prot.addTelegramWriter(new TelegramWriter()
		{
			@Override
			public int writeTelegram(char[] buffer)
			{
				return writeTelegram(buffer, 0, null);
			}

			@Override
			public int writeTelegram(char[] buffer, int type, Object id)
			{
				sent.add(new String(buffer).trim());
				return buffer.length;
			}
		});
	}

	@After
	public void tearDown()
	{
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	/**
	 * A long protocol search: one command on the line, and the adapter says it is
	 * still working every three seconds. Text renews the limit, so the search is
	 * not cut at fifteen seconds.
	 */
	@Test
	public void aSearchWhichKeepsSayingItIsWorkingIsNotCut()
	{
		prot.sendTelegram("0100".toCharArray());
		int dropped = prot.getDroppedCommands();
		for (int second = 3; second <= 21; second += 3)
		{
			advance(3000L);
			prot.handleTelegram("SEARCHING...".toCharArray());
			prot.tick(clock.now());
			assertEquals("nothing was dropped " + second + " s into the search",
				dropped, prot.getDroppedCommands());
		}
		assertTrue("the command was still on the line", prot.isCommandOutstanding());
	}

	/**
	 * Text from before the request does not count against it: the limit runs from
	 * the moment the request went out.
	 */
	@Test
	public void textFromBeforeTheRequestDoesNotCountAgainstIt()
	{
		// a line which has been quiet for ten seconds
		advance(10000L);
		prot.handleTelegram("SEARCHING...".toCharArray());
		advance(10000L);
		prot.sendTelegram("0100".toCharArray());
		int dropped = prot.getDroppedCommands();
		advance(300L);
		prot.tick(clock.now());
		assertEquals("a request is not dropped 300 ms after it went out",
			dropped, prot.getDroppedCommands());
	}

	/**
	 * A request which goes out into a line that had already been quiet is dropped
	 * after a second: not at once, and not after the full two seconds either.
	 */
	@Test
	public void aRequestIntoASilentLineIsDroppedWithinASecond()
	{
		ElmProt silentProt = new ElmProt();
		BenchLink link = new BenchLink(silentProt, clock);
		silentProt.reset();
		link.advance(20000L);
		assertTrue("the setup finished", silentProt.getStatus() == ElmProt.STAT.ECU_DETECTED
			|| silentProt.getStatus() == ElmProt.STAT.CONNECTED);
		// the adapter stops answering, and the line goes quiet
		link.silent(true);
		link.advance(5000L);
		int guard = 0;
		while (silentProt.isCommandOutstanding() && guard++ < 40)
		{
			link.advance(250L);
		}
		link.advance(5000L);
		int dropped = silentProt.getDroppedCommands();
		silentProt.sendTelegram("0100".toCharArray());
		link.advance(300L);
		assertEquals("not dropped 300 ms after it went out",
			dropped, silentProt.getDroppedCommands());
		link.advance(800L);
		assertTrue("dropped within a second",
			silentProt.getDroppedCommands() > dropped);
	}

	/** the numbers themselves, as the tick uses them */
	@Test
	public void theLimitIsMeasuredFromTheLaterMoment()
	{
		// a setup command may take fifteen seconds
		assertEquals(ElmProt.SETUP_TIMEOUT_MS,
			prot.limitOfOutstanding(clock.now()));
		// the same command, with text arriving two seconds after it went out
		long sentAt = clock.now();
		advance(2000L);
		prot.handleTelegram("SEARCHING...".toCharArray());
		assertEquals("text renews the limit", 0L, prot.unansweredFor(sentAt, clock.now()));
		advance(3000L);
		assertEquals("three seconds after the text", 3000L,
			prot.unansweredFor(sentAt, clock.now()));
		// text from before the request does not shorten it either
		long later = clock.now();
		advance(1000L);
		assertEquals("one second after the request", 1000L,
			prot.unansweredFor(later, clock.now()));
	}
}
