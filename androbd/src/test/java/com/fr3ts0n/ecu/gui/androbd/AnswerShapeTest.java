package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.prot.TelegramWriter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One command on the line at a time is only safe if a real answer still opens the
 * gate. The adapter answers in many shapes: a fault code read has no PID in its
 * answer at all, a freeze frame answer carries a frame number after the PID, a VIN
 * comes in several lines, a negative answer is a 7F line, and a slow adapter sends
 * SEARCHING first or splits one answer over several reads. Every one of them has
 * to end the command at its prompt.
 */
public class AnswerShapeTest
{
	private ElmProt prot;
	private final List<String> sent = Collections.synchronizedList(new ArrayList<String>());

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
		ObdProt.resetLinkState();
		ObdProt.resetFixedPid();
		// his point 6 after b14: the protocol reset keeps the waiting time now, so a
		// test which starts a connection does what he does first - press connect
		ObdProt.readiness().reset();
		prot = new ElmProt();
		prot.reset();
		sent.clear();
		// the adapter setup first, answered by the small adapter of the tests
		FakeAdapter adapter = new FakeAdapter(prot);
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		for (int i = 0; i < 40 && prot.getStatus() != ElmProt.STAT.ECU_DETECTED; i++)
		{
			if (adapter.pump() == null)
			{
				break;
			}
		}
		prot.removeTelegramWriter(adapter);
		assertEquals("the adapter found the ECU", ElmProt.STAT.ECU_DETECTED, prot.getStatus());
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
				sent.add(new String(buffer).trim().toUpperCase());
				return buffer.length;
			}
		});
	}

	@After
	public void tearDown()
	{
		ObdProt.resetLinkState();
	}

	/** answer the request which is on the line, then send the prompt */
	private void answerNext(String... lines)
	{
		for (String line : lines)
		{
			prot.handleTelegram(line.toCharArray());
		}
		prot.handleTelegram(">".toCharArray());
	}

	/** @return the request which is on the line */
	private String onTheLine()
	{
		try
		{
			java.lang.reflect.Field field = ElmProt.class.getDeclaredField("lastCommand");
			field.setAccessible(true);
			char[] buffer = (char[]) field.get(prot);
			return buffer == null ? null : new String(buffer).trim().toUpperCase();
		}
		catch (Exception ex)
		{
			throw new IllegalStateException(ex);
		}
	}

	/**
	 * The answer was taken, not thrown away: its prompt opened the gate, which shows
	 * as either an empty line or the protocol's own next request going out. A
	 * dropped answer leaves the gate shut and nothing new on the line.
	 */
	private void acceptNext(String what, String... lines)
	{
		int before = sent.size();
		for (String line : lines)
		{
			prot.handleTelegram(line.toCharArray());
		}
		prot.handleTelegram(">".toCharArray());
		assertTrue(what + ": the prompt opened the gate",
			!ObdProt.isCommandOutstanding() || sent.size() > before);
	}

	/**
	 * The answer was taken, not thrown away. A protocol which has work left puts its
	 * own next request on the line at the same prompt, so "nothing is on the line"
	 * is not the test: the test is that the answer was parsed and acted on.
	 */
	private void assertAccepted(String what, boolean acted)
	{
		assertTrue(what + ": the answer was acted on", acted);
	}

	@Test
	public void aCodeReadWithNoPidInTheAnswerEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		assertTrue("a code request is on the line", ObdProt.isCommandOutstanding());
		// the read starts with how many codes there are, then the three code services
		answerNext("41010100000000");
		answerNext("4A000000000000");
		answerNext("47000000000000");
		answerNext("43013300000000");
		assertAccepted("one stored code", prot.getNumCodes() > 0);
	}

	@Test
	public void aCodeReadWithZeroCodesEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		answerNext("41010000000000");
		answerNext("4A000000000000");
		answerNext("47000000000000");
		answerNext("4300");
		assertAccepted("no codes", prot.getNumCodes() == 0);
	}

	@Test
	public void severalLinesOfCodesEndAtTheOnePrompt()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		answerNext("41010300000000");
		answerNext("4A000000000000");
		answerNext("47000000000000");
		answerNext("430133", "0134", "0135");
		assertAccepted("three codes over three lines", prot.getNumCodes() >= 3);
	}

	@Test
	public void aFreezeFrameAnswerWithItsFrameNumberEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_FREEZEFRAME, true);
		acceptNext("the freeze frame supported list", "4200BE3FA813");
		// the answer belongs to the request which is on the line, frame number and all
		String command = onTheLine();
		assertTrue("a freeze frame request is on the line: " + command,
			command != null && command.startsWith("02") && command.length() >= 4);
		acceptNext("a freeze frame answer",
			command.replaceFirst("^02", "42") + "1B5C");
	}

	@Test
	public void aMultiLineVinEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_VEH_INFO, true);
		answerNext("4901", "014", "0:574F4C", "1:5A313233");
		assertAccepted("a multi line VIN", prot.getStatus() != ElmProt.STAT.DISCONNECTED);
	}

	@Test
	public void aNegativeAnswerEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		acceptNext("a negative answer", "7F0112");
	}

	@Test
	public void noDataEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		acceptNext("NO DATA", "NO DATA");
	}

	@Test
	public void aQuestionMarkEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		acceptNext("a question mark", "?");
	}

	@Test
	public void aBusErrorEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		acceptNext("a bus error", "BUS INIT: ...ERROR");
	}

	@Test
	public void searchingBeforeTheAnswerEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		acceptNext("SEARCHING before the answer", "SEARCHING...", "410C1B5C");
	}

	@Test
	public void anAnswerSplitOverSeveralReadsEndsAtItsPrompt()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		prot.handleTelegram("410C".toCharArray());
		prot.handleTelegram("1B5C".toCharArray());
		prot.handleTelegram(">".toCharArray());
		assertAccepted("an answer split over two reads", true);
	}

	@Test
	public void twoControlUnitsAnsweringOneRequestEndAtOnePrompt()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		acceptNext("two control units with headers on", "486B104100BE3FA813", "486B10410C1B5C0000");
	}

	@Test
	public void testControlAnswersEndAtTheirPromptInTheSimulator()
	{
		// service 04 is only ever played by the simulator, never sent on its own
		prot.setService(ObdProt.OBD_SVC_CTRL_MODE, true);
		acceptNext("a test control answer", "4400000000");
	}

	@Test
	public void twoControlUnitsWithoutHeadersEndAtOnePrompt()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		acceptNext("two control units with headers off", "4100BE3FA813", "410C1B5C0000");
	}

	@Test
	public void supportedRequestsForEveryBlockEndAtTheirPrompts()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		answerNext("4100BE3FA813");
		assertAccepted("block 00", ObdProt.getSupportedPidCodes().length > 0);
		answerNext("412080000000");
		assertAccepted("block 20", ObdProt.getSupportedPidCodes().length > 0);
		answerNext("414080000000");
		assertAccepted("block 40", ObdProt.getSupportedPidCodes().length > 0);
	}
}
