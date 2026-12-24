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
 * These tests run the real protocol against a simulated ELM327 at four answers
 * per second, which is his link. In every one of them the number of commands
 * outstanding at any moment must stay one.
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

	@Test
	public void aLostPromptWithTheAnswerReceivedComesBack() throws InterruptedException
	{
		startLiveData();
		// the answer of this command is kept, only its prompt is lost
		int before = link.liveAnswers();
		link.losePrompt();

		// three new live answers have to arrive, so an answer which was already on
		// its way cannot be mistaken for a link which came back
		long stallStart = System.currentTimeMillis();
		long deadline = stallStart + RECOVERY_LIMIT_MS + 2000L;
		while (link.liveAnswers() < before + 3 && System.currentTimeMillis() < deadline)
		{
			Thread.sleep(50L);
		}
		assertTrue("three new live answers arrived after the lost prompt, got "
				+ (link.liveAnswers() - before) + " in "
				+ (System.currentTimeMillis() - stallStart) + " ms",
			link.liveAnswers() >= before + 3);
		assertTrue("and within ten seconds", System.currentTimeMillis() - stallStart
			<= RECOVERY_LIMIT_MS);
		assertEquals("never more than one command outstanding", 1, link.mostOutstanding());
	}

	@Test
	public void aPromptWhichArrivesLateStillLeavesOneChain() throws InterruptedException
	{
		startLiveData();
		link.delayPrompt(3000L);
		long until = System.currentTimeMillis() + 8000L;
		while (System.currentTimeMillis() < until)
		{
			Thread.sleep(50L);
		}
		assertEquals("a late prompt does not create a second chain", 1,
			link.mostOutstanding());
	}

	@Test
	public void endlessStoppedAnswersKeepTheSendRateLimited() throws InterruptedException
	{
		startLiveData();
		link.stopAnswering();
		Thread.sleep(10000L);
		int sent = link.sentIn(10000L);
		// the adapter answers four commands a second, so nothing may go out faster
		assertTrue("no faster than the link, sent " + sent + " commands in ten seconds",
			sent <= 50);
		// and the same command goes back only the bounded number of times
		int run = 1;
		int longest = 1;
		String previous = null;
		for (String command : link.sent())
		{
			run = command.equals(previous) ? run + 1 : 1;
			longest = Math.max(longest, run);
			previous = command;
		}
		assertTrue("a command is not repeated for ever, the longest run was " + longest,
			longest <= ElmProt.MAX_STOPPED_RETRIES + 1);
		assertEquals("never more than one command outstanding", 1, link.mostOutstanding());

		// and when the adapter answers again, live data comes back and stays on one
		// chain: a limited send rate alone would not be enough
		int before = link.liveAnswers();
		link.answerAgain();
		long deadline = System.currentTimeMillis() + RECOVERY_LIMIT_MS;
		while (link.liveAnswers() < before + 5 && System.currentTimeMillis() < deadline)
		{
			Thread.sleep(50L);
		}
		assertTrue("live data came back after the STOPPED answers ended, got "
				+ (link.liveAnswers() - before) + " answers",
			link.liveAnswers() >= before + 5);
		assertEquals("and it stayed on one chain", 1, link.mostOutstanding());
	}

	@Test
	public void askingForTheProtocolNeverCollidesWithALiveRequest()
		throws InterruptedException
	{
		startLiveData();
		for (int i = 0; i < 20; i++)
		{
			prot.sendCommand(ElmProt.CMD.GETPROT, 0);
			Thread.sleep(400L);
		}
		assertEquals("asking for the protocol never puts two commands on the line", 1,
			link.mostOutstanding());
	}
}
