package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * The fault of 24 Dec 09:27, on the bench.
 * <p>
 * On the real car, live data stopped by itself from about 0:08 to 1:05 of trip
 * 09:27 and came back only after the fault codes screen was opened and left.
 * The review found the two ways it happens: a lost answer and prompt leaves the
 * protocol with nothing outstanding and nothing sent, and a second request chain
 * makes the adapter answer STOPPED for ever.
 * <p>
 * This is the one test which runs in real time, on purpose: everything else
 * about the stall is checked on the bench clock in {@link StallClockTest}, so
 * the whole stall class runs in seconds and in one normal Gradle run. This one
 * proves that the real clock and the real sleeping threads behave the same.
 */
public class DataStallTest
{
	/** how long a stall may last before the test fails, as he asked */
	private static final long RECOVERY_LIMIT_MS = 10000L;

	private ElmProt prot;
	private SimulatedLink link;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		prot = new ElmProt();
		link = new SimulatedLink(prot);
		prot.reset();
		link.start();
	}

	@After
	public void tearDown()
	{
		link.stop();
		ObdProt.resetAnswerState();
	}

	/** run the link until it is set up and live data is flowing */
	private void startLiveData() throws InterruptedException
	{
		long deadline = System.currentTimeMillis() + 20000L;
		while (System.currentTimeMillis() < deadline)
		{
			if (prot.getStatus() == ElmProt.STAT.ECU_DETECTED
				|| prot.getStatus() == ElmProt.STAT.CONNECTED)
			{
				break;
			}
			Thread.sleep(50L);
		}
		prot.setService(ObdProt.OBD_SVC_DATA);
		long answers = link.liveAnswers() + 5L;
		deadline = System.currentTimeMillis() + 10000L;
		while (link.liveAnswers() < answers && System.currentTimeMillis() < deadline)
		{
			Thread.sleep(50L);
		}
		assertTrue("live data flows before the fault is injected",
			link.liveAnswers() >= answers);
	}

	/**
	 * @param fromMs the moment the stall began
	 * @return how long live data took to come back, or -1 when it never did
	 */
	private long recoveryMs(long fromMs, long limitMs) throws InterruptedException
	{
		long deadline = System.currentTimeMillis() + limitMs;
		while (System.currentTimeMillis() < deadline)
		{
			if (link.lastLiveAnswerMs() > fromMs)
			{
				return link.lastLiveAnswerMs() - fromMs;
			}
			Thread.sleep(50L);
		}
		return -1L;
	}

	@Test
	public void aLostAnswerAndPromptComesBackWithinTenSeconds() throws InterruptedException
	{
		startLiveData();
		long stallStart = System.currentTimeMillis();
		link.loseAnswerAndPrompt();

		long recovered = recoveryMs(stallStart, RECOVERY_LIMIT_MS + 2000L);
		assertTrue("live data came back after a lost answer and prompt, was "
			+ recovered + " ms", recovered >= 0L && recovered <= RECOVERY_LIMIT_MS);
		assertEquals("never more than one command outstanding", 1, link.mostOutstanding());
	}

}
