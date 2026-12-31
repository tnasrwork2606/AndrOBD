/*
 * Yaris Monitor - what the Fault Codes page says, in his K9 words
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.EcuCodeItem;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import java.util.ArrayList;
import java.util.List;

/**
 * His K9: the Fault Codes page is never blank. It says "Reading..." while the car is
 * being asked, then the codes, or "No trouble codes set", or "The car did not
 * answer". "No trouble codes set" is shown only when all three of 03, 07 and 0A
 * answered and none of them has a code, and a car which does not support 0A says so.
 * Every code says whether it is stored, pending or permanent and which computer sent
 * it, and the page says that the ABS and the airbag are not read.
 */
final class CodePage
{
	/** the page heading when there is nothing to list */
	static final String NO_ENGINE_CODES = "No engine or transmission codes";
	/** the note under it, because these services read neither */
	static final String ABS_NOTE = "ABS and airbag are not checked by this app";
	/** the page while the car is being asked */
	static final String READING = "Reading...";
	/** the page when the car was asked and did not answer */
	static final String NO_ANSWER = "The car did not answer";
	/** the line for a car which has no permanent codes service */
	static final String NO_PERMANENT = "Permanent codes: not supported";
	/** his existing wording, shown only when every service answered with nothing */
	static final String NO_CODES = "No trouble codes set";

	/** what the page knows about the read which is running */
	static final class Read
	{
		/** true while the car is still being asked */
		boolean reading;
		/** the three services answered */
		boolean answered03;
		boolean answered07;
		boolean answered0A;
		/** the car answered 0A with a refusal, so it has no permanent codes */
		boolean permanentUnsupported;
		/** how many codes the page holds */
		int codeCount;

		Read reading()
		{
			reading = true;
			return this;
		}

		Read answered(boolean stored, boolean pending, boolean permanent)
		{
			answered03 = stored;
			answered07 = pending;
			answered0A = permanent;
			return this;
		}

		Read permanentUnsupported()
		{
			permanentUnsupported = true;
			return this;
		}

		Read codes(int count)
		{
			codeCount = count;
			return this;
		}
	}

	private CodePage()
	{
	}

	/** @return true when every service which can carry a code has answered */
	static boolean everyServiceAnswered(Read read)
	{
		if (read.permanentUnsupported)
		{
			// his rule: a car without 0A is decided from 03 and 07
			return read.answered03 && read.answered07;
		}
		return read.answered03 && read.answered07 && read.answered0A;
	}

	/**
	 * @param read what the page knows
	 * @return the lines the page shows above the codes, never empty
	 */
	static List<String> header(Read read)
	{
		List<String> lines = new ArrayList<String>();
		if (CarNotReadyRule.saysStartTheEngine(ObdProt.currentTimeMs()))
		{
			// his point 1 after b14: the page was opened before the engine started
			lines.add(CarNotReadyText.MESSAGE);
			return lines;
		}
		if (read.codeCount > 0)
		{
			// the codes are the page; nothing is written above them
			return lines;
		}
		if (read.reading)
		{
			lines.add(READING);
			return lines;
		}
		if (!everyServiceAnswered(read))
		{
			// asked, and at least one service stayed silent
			lines.add(NO_ANSWER);
			return lines;
		}
		lines.add(NO_ENGINE_CODES);
		lines.add(NO_CODES);
		lines.add(ABS_NOTE);
		return lines;
	}

	/** @return the note about the services which are not read, when there are codes */
	static String note(Read read)
	{
		return read.codeCount > 0 ? ABS_NOTE : "";
	}

	/** @return the line about permanent codes, empty when the car has that service */
	static String permanentNote(Read read)
	{
		return read.permanentUnsupported ? NO_PERMANENT : "";
	}

	/** @param service the service which reported the code */
	static String statusName(int service)
	{
		switch (service)
		{
			case ObdProt.OBD_SVC_PENDINGCODES:
				return "pending";
			case ObdProt.OBD_SVC_PERMACODES:
				return "permanent";
			default:
				return "stored";
		}
	}

	/**
	 * @param item the code as it was reported
	 * @return the row the page shows: the computer, the code, what kind it is and
	 *         what it means
	 */
	static String codeLine(EcuCodeItem item)
	{
		if (item == null)
		{
			return "";
		}
		String computer = ObdProt.computerOfCode(item);
		String kind = "stored";
		Object status = item.get(EcuCodeItem.FID_STATUS);
		if (status instanceof Integer)
		{
			kind = statusName(((Integer) status).intValue());
		}
		String code = String.valueOf(item.get(EcuCodeItem.FID_CODE));
		String description = String.valueOf(item.get(EcuCodeItem.FID_DESCRIPT));
		StringBuilder line = new StringBuilder();
		if (computer.length() > 0)
		{
			line.append(computer).append(' ');
		}
		line.append(code).append(" (").append(kind).append(')');
		if (description.length() > 0 && !"null".equals(description))
		{
			line.append(": ").append(description);
		}
		return line.toString();
	}
}
