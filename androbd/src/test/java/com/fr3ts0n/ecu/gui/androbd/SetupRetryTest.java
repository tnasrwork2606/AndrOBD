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

/**
 * A setup command whose answer and prompt are both lost.
 * <p>
 * Nothing arrives which could move the queue on, so the protocol takes the
 * command as lost. Moving straight on to the next command leaves the adapter not
 * set up: no ECUs are queried, no live data comes, and the connection ends. Each
 * setup command is lost in turn here, on a real adapter thread, and live data
 * has to arrive within thirty seconds.
 */
public class SetupRetryTest
{
	/** the setup the protocol sends, in the order it sends it */
	private static final String[] SETUP_COMMANDS = {"ATZ", "ATE0", "ATL0", "ATH1", "ATSP0"};

	/** live data has to arrive within this, whatever was lost */
	private static final long LIVE_LIMIT_MS = 30000L;

	private static final long DELAY_MS = 40L;

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setPidDataListener(null);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(true);
		ObdProt.setPidDataListener(null);
	}

	@Test
	public void everySetupCommandCanBeLostOnce()
	{
		for (String lost : SETUP_COMMANDS)
		{
			runSetupLosing(lost);
		}
	}

	/** the reset and the protocol command are the two the review named */
	@Test
	public void theResetAndTheProtocolCommandCanBeLost()
	{
		runSetupLosing("ATZ");
		runSetupLosing("ATSP0");
	}

	/** the adapter is asked again, and never more than twice */
	@Test
	public void aLostSetupCommandIsAskedAgainAtMostTwice()
	{
		ElmProt prot = new ElmProt();
		prot.reset();
		SetupLink link = new SetupLink(prot, DELAY_MS);
		link.loseAnswerOf("ATZ");
		link.loseAnswerOf("ATZ");
		link.loseAnswerOf("ATZ");
		link.loseAnswerOf("ATZ");
		link.start();
		try
		{
			prot.sendCommand(ElmProt.CMD.RESET, 0);
			long start = System.currentTimeMillis();
			while (System.currentTimeMillis() - start < LIVE_LIMIT_MS
				&& prot.getStatus() != ElmProt.STAT.ECU_DETECTED)
			{
				tick(prot);
				sleep(5);
			}
			link.rethrowFailure();
			// the first request plus two retries: three in all, never more
			assertEquals("the reset was asked three times, not for ever", 3, link.sentCount("ATZ"));
		}
		finally
		{
			link.stop();
		}
	}

	private void runSetupLosing(String lostCommand)
	{
		ElmProt prot = new ElmProt();
		prot.reset();
		SetupLink link = new SetupLink(prot, DELAY_MS);
		link.loseAnswerOf(lostCommand);
		link.start();
		try
		{
			prot.sendCommand(ElmProt.CMD.RESET, 0);
			long start = System.currentTimeMillis();
			while (System.currentTimeMillis() - start < LIVE_LIMIT_MS
				&& prot.getStatus() != ElmProt.STAT.ECU_DETECTED)
			{
				tick(prot);
				sleep(5);
			}
			link.rethrowFailure();
			assertEquals("the setup finished after " + lostCommand + " was lost",
				ElmProt.STAT.ECU_DETECTED, prot.getStatus());
			assertTrue(lostCommand + " was asked again", link.sentCount(lostCommand) >= 2);

			prot.setService(ObdProt.OBD_SVC_DATA, false);
			start = System.currentTimeMillis();
			while (System.currentTimeMillis() - start < LIVE_LIMIT_MS && link.liveAnswers() == 0)
			{
				tick(prot);
				sleep(5);
			}
			link.rethrowFailure();
			assertTrue("live data arrived within " + (LIVE_LIMIT_MS / 1000) + " s after "
					+ lostCommand + " was lost (it took "
					+ (System.currentTimeMillis() - start) + " ms after the setup)",
				link.liveAnswers() > 0);
			assertTrue("the whole connection stayed inside " + (LIVE_LIMIT_MS / 1000) + " s",
				System.currentTimeMillis() - start < LIVE_LIMIT_MS);
		}
		finally
		{
			link.stop();
		}
	}

	/** a connection whose setup never finishes is started again */
	@Test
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
		// any text at all means the protocol can still move on by itself
		assertFalse(restart.shouldRestart(true, false, connected, connected + 1_000L,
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
	@Test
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

	private static java.lang.reflect.Method tickMethod;

	private static void tick(ElmProt prot)
	{
		try
		{
			if (tickMethod == null)
			{
				tickMethod = ElmProt.class.getMethod("tick", Long.TYPE);
			}
			tickMethod.invoke(prot, Long.valueOf(System.currentTimeMillis()));
		}
		catch (NoSuchMethodException ex)
		{
			// a build without the tick has nothing to drive
		}
		catch (Exception ex)
		{
			// a tick which fails is no different from one which does nothing
		}
	}

	private static void sleep(long ms)
	{
		try
		{
			Thread.sleep(ms);
		}
		catch (InterruptedException ex)
		{
			Thread.currentThread().interrupt();
		}
	}
}
