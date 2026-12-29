/*
 * Yaris Monitor - the command on the line and its kind, in one place (point 8)
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuCodeItem;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * His review of 1383992a, point 8: the queue of commands and the queue of their kinds
 * were kept in step by hand, and two places added to the command queue without adding
 * a kind - the code requests when a page opened, and the custom setup commands. A
 * command then answered with the kind of another one, so a "?" to a code request could
 * be read as a refused filter.
 */
public class CommandKindTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		BenchLink.MutableClock clock = new BenchLink.MutableClock(START);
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
		ObdProt.resetAnswerAddresses();
	}

	private static String source(String path)
	{
		File file = new File(path);
		if (!file.isFile())
		{
			file = new File("../" + path);
		}
		try
		{
			return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
		}
		catch (java.io.IOException failure)
		{
			throw new IllegalStateException("cannot read " + file.getAbsolutePath(), failure);
		}
	}

	/** @return the rows of the Fault Codes page, as the page writes them */
	private List<String> page()
	{
		List<String> out = new ArrayList<String>();
		for (Object one : ObdProt.tCodes.values())
		{
			out.add(CodePage.codeLine((EcuCodeItem) one));
		}
		return out;
	}

	/**
	 * A code request the car answers with "?" is not a refused filter: the filter stays
	 * on the line and the codes of both computers stay on the page.
	 */
	@Test
	public void aRefusedCodeRequestIsNotARefusedFilter()
	{
		link.answerDetectionFromTwoComputers();
		link.answerForComputer(0x7E8, "03", "43010133");
		link.answerForComputer(0x7E9, "03", "43010171");
		// the second computer does not take the pending codes request
		link.questionFor("07");
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		ObdProt.tCodes.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(200000L);

		assertFalse("a \"?\" to a code request is not a refused filter: " + link.sent(),
			prot.isFilterRefused());
		List<String> page = page();
		assertTrue("the engine's code is on the page: " + page, page.toString()
			.contains("Engine P0133"));
		assertTrue("and the second computer's too: " + page + " sent " + link.sent(),
			page.toString().contains("7E9 P0171"));
	}

	/**
	 * The command and its kind go on the queue together: the code requests when a page
	 * opens, and the custom setup commands, are the two places which used to add to the
	 * command queue alone.
	 */
	@Test
	public void everyCommandOnTheQueueHasItsKind()
	{
		String obd = source("library/src/main/java/com/fr3ts0n/ecu/prot/obd/ObdProt.java");
		int codes = obd.indexOf("case OBD_SVC_READ_CODES:");
		int queue = obd.indexOf("queueCodeRequests();", codes);
		assertTrue("the code page queues its requests through one method", queue > codes);
		assertFalse("and not by adding to the queue itself",
			obd.substring(codes, codes + 600).contains("cmdStack.add("));

		String elm = source("library/src/main/java/com/fr3ts0n/ecu/prot/obd/ElmProt.java");
		assertFalse("the custom setup commands are not added to the queue alone either",
			elm.contains("cmdStack.addAll(customInitCommands)"));
		assertTrue("they go on the queue with their kind",
			elm.contains("pushTelegram(custom)"));
	}
}
