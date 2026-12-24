package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * A setup command whose answer and prompt are both lost.
 * <p>
 * Nothing arrives which could move the queue on, so the protocol takes the
 * command as lost. Moving straight on to the next command leaves the adapter not
 * set up: no ECUs are queried, no live data comes, and the connection ends. Each
 * setup command is lost in turn here, on the bench clock and the real setup
 * sequence, and live data has to arrive within thirty seconds.
 */
public class SetupRetryTest
{
	/** the setup the protocol sends, in the order it sends it */
	private static final String[] SETUP_COMMANDS =
		{"ATZ", "ATE0", "ATL0", "ATS0", "ATAT0", "ATSP0", "ATH1"};

	/** live data has to arrive within this, on the bench clock */
	private static final long LIVE_LIMIT_MS = 30000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(1_700_000_000_000L);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	@Test(timeout = 60000)
	public void theResetCanBeLost()
	{
		runSetupLosing("ATZ");
	}

	@Test(timeout = 60000)
	public void theEchoCommandCanBeLost()
	{
		runSetupLosing("ATE0");
	}

	@Test(timeout = 60000)
	public void theLineFeedCommandCanBeLost()
	{
		runSetupLosing("ATL0");
	}

	@Test(timeout = 60000)
	public void theHeaderCommandCanBeLost()
	{
		runSetupLosing("ATH1");
	}

	@Test(timeout = 60000)
	public void theProtocolCommandCanBeLost()
	{
		runSetupLosing("ATSP0");
	}

	/** every setup command lost in turn, in one run of the whole sequence */
	@Test(timeout = 60000)
	public void everySetupCommandCanBeLostOnce()
	{
		for (String lost : SETUP_COMMANDS)
		{
			runSetupLosing(lost);
		}
	}

	/** the adapter is asked again, and never more than twice */
	@Test(timeout = 60000)
	public void aLostSetupCommandIsAskedAgainAtMostTwice()
	{
		link.loseAnswerOf("ATZ", 10);
		prot.reset();
		link.advance(60000L);
		assertEquals("the reset was asked three times: once, and twice again, "
			+ link.attempts(), 3, count(link.attempts(), "ATZ"));
	}

	/** the protocol asks for the same command again after it was taken as lost */
	@Test(timeout = 60000)
	public void theLostCommandIsTheOneAskedAgain()
	{
		link.loseAnswerOf("ATSP0", 1);
		prot.reset();
		link.advance(60000L);
		assertEquals("the protocol command was asked twice: " + link.attempts(),
			2, count(link.attempts(), "ATSP0"));
		assertEquals("and the setup finished", ElmProt.STAT.ECU_DETECTED, prot.getStatus());
	}

	private void runSetupLosing(String lostCommand)
	{
		ObdProt.resetAnswerState();
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		link.loseAnswerOf(lostCommand, 1);
		prot.reset();
		// the setup, on the bench clock: the protocol's own limits are reached in
		// a few milliseconds of test time
		link.advance(60000L);
		assertEquals("the setup finished after " + lostCommand + " was lost",
			ElmProt.STAT.ECU_DETECTED, prot.getStatus());
		assertEquals(lostCommand + " was asked again: " + link.attempts(), 2,
			count(link.attempts(), lostCommand));

		// and live data arrives on the same link, within thirty seconds of the
		// moment the setup finished
		prot.setService(ObdProt.OBD_SVC_DATA, false);
		long waited = 0L;
		while (link.liveAnswers() == 0 && waited < LIVE_LIMIT_MS)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("live data arrived within " + (LIVE_LIMIT_MS / 1000) + " s after "
			+ lostCommand + " was lost", link.liveAnswers() > 0);
	}

	/** a connection whose setup never finishes is started again */
	@Test(timeout = 60000)
	public void aSetupWhichNeverFinishesIsStartedAgain()
	{
		SetupRestart restart = new SetupRestart();
		long connected = 100_000L;
		// the first ten seconds are the setup's own business
		assertFalse(restart.shouldRestart(true, false, connected, 0L, connected + 9_000L));
		// twenty nine seconds: still inside the limit
		assertFalse(restart.shouldRestart(true, false, connected, 0L, connected + 29_000L));
		// thirty seconds without a single character from the adapter
		assertTrue(restart.shouldRestart(true, false, connected, 0L, connected + 30_000L));
		// The silence is counted from the later of the connection and the last text
		// (3f6b8a39). This assertion used to say "any text at all means the protocol
		// can still move on by itself", which was true of the rule before that commit:
		// text a moment ago still holds the restart back...
		assertFalse(restart.shouldRestart(true, false, connected, connected + 39_000L,
			connected + 40_000L));
		// ...and text 39 seconds old is a silence of 39 seconds, so the setup is
		// started again, which the old assertion called a restart too early
		assertTrue(restart.shouldRestart(true, false, connected, connected + 1_000L,
			connected + 40_000L));
		// a setup which finished needs nothing
		assertFalse(restart.shouldRestart(true, true, connected, 0L, connected + 40_000L));
		// a link which is down is the reconnect policy's business
		assertFalse(restart.shouldRestart(false, false, connected, 0L, connected + 40_000L));

		// and two restarts are never closer together than twenty seconds
		restart.reset();
		long second = connected + 30_000L;
		assertTrue("the first restart", restart.shouldRestart(true, false, connected, 0L, second));
		restart.onRestart(second);
		assertFalse("never closer than twenty seconds",
			restart.shouldRestart(true, false, connected, 0L, second + 5_000L));
		assertTrue("twenty seconds after the restart",
			restart.shouldRestart(true, false, connected, 0L, second + 20_000L));
	}

	/** ten seconds into a connection the screens say that it is connecting */
	@Test(timeout = 60000)
	public void theConnectingNoticeComesAfterTenSeconds()
	{
		long connected = 500_000L;
		assertFalse("nothing to say in the first seconds",
			LiveDataPolicy.isSetupSlow(true, false, false, connected, connected + 5_000L));
		assertFalse("not before ten seconds",
			LiveDataPolicy.isSetupSlow(true, false, false, connected, connected + 10_000L));
		assertTrue("ten seconds without a finished setup",
			LiveDataPolicy.isSetupSlow(true, false, false, connected, connected + 11_000L));
		assertFalse("a finished setup is not connecting",
			LiveDataPolicy.isSetupSlow(true, true, false, connected, connected + 11_000L));
		assertFalse("the demo plays its own answers",
			LiveDataPolicy.isSetupSlow(true, false, true, connected, connected + 11_000L));
		assertFalse("a closed link is not connecting",
			LiveDataPolicy.isSetupSlow(false, false, false, connected, connected + 11_000L));
	}

	private static int count(java.util.List<String> sent, String command)
	{
		int found = 0;
		for (String one : sent)
		{
			if (one.equalsIgnoreCase(command))
			{
				found++;
			}
		}
		return found;
	}
}
