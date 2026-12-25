package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * R6: one message stays on until the live data is back.
 * <p>
 * After RESET_ADAPTER the stalled flag goes off at once and the setup notice only
 * comes ten seconds later, so the page was empty in between and nothing explained
 * it. The recovering state covers that gap: it starts when the answers stop or the
 * adapter is set up again, and ends with a new live answer.
 */
public class RecoveryMessageTest
{
	@Test
	public void theGapAfterAResetStillExplainsThePage()
	{
		LiveDataPolicy.Recovery recovery = new LiveDataPolicy.Recovery();
		// the reset starts here, with the last live answer at 1000
		recovery.onTrouble(1000L);
		// nothing is stalled any more, and the setup notice has not come yet
		assertEquals("the page still says that the car is being connected",
			LiveDataPolicy.MESSAGE_CONNECTING,
			LiveDataPolicy.message(false, false, recovery.isShown()));
		// eleven seconds later, still nothing
		assertEquals(LiveDataPolicy.MESSAGE_CONNECTING,
			LiveDataPolicy.message(false, false, recovery.isShown()));
		// a new live answer: the page explains itself again
		recovery.onLiveAnswer(2000L);
		assertFalse(recovery.isShown());
		assertEquals(LiveDataPolicy.MESSAGE_NONE,
			LiveDataPolicy.message(false, false, recovery.isShown()));
	}

	@Test
	public void aStallShowsReconnectingAndKeepsItThroughTheReset()
	{
		LiveDataPolicy.Recovery recovery = new LiveDataPolicy.Recovery();
		recovery.onTrouble(1000L);
		assertEquals("while the answers have stopped",
			LiveDataPolicy.MESSAGE_RECONNECTING,
			LiveDataPolicy.message(true, false, recovery.isShown()));
		// the reset which follows takes the stalled flag away, and the message stays
		assertEquals("and after it",
			LiveDataPolicy.MESSAGE_CONNECTING,
			LiveDataPolicy.message(false, false, recovery.isShown()));
	}

	@Test
	public void anAnswerFromBeforeTheTroubleDoesNotEndIt()
	{
		LiveDataPolicy.Recovery recovery = new LiveDataPolicy.Recovery();
		recovery.onTrouble(1000L);
		// the same last answer is still the last one: nothing came back
		recovery.onLiveAnswer(1000L);
		assertTrue("only a new answer ends it", recovery.isShown());
	}

	@Test
	public void aNewConnectionStartsFromNothing()
	{
		LiveDataPolicy.Recovery recovery = new LiveDataPolicy.Recovery();
		recovery.onTrouble(1000L);
		recovery.reset();
		assertFalse(recovery.isShown());
	}

	/** the page itself cannot be built without a phone: its source is checked here */
	@Test
	public void thePageAsksTheRecoveryState() throws java.io.IOException
	{
		java.io.File file = null;
		for (String candidate : new String[]{
			"androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java",
			"src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java",
			"../androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java"})
		{
			if (new java.io.File(candidate).isFile())
			{
				file = new java.io.File(candidate);
				break;
			}
		}
		assertTrue("the page was found", file != null);
		String source = new String(java.nio.file.Files.readAllBytes(file.toPath()),
			java.nio.charset.Charset.forName("UTF-8"));
		assertTrue("the page uses the one message rule",
			source.contains("LiveDataPolicy.message("));
		assertTrue("and it knows the recovering state", source.contains("isRecovering()"));
	}
}
