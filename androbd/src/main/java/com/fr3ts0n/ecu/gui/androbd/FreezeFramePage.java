/*
 * Yaris Monitor - what the Freeze Frames page shows, and what it says when the car
 * has no frame
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.FreezeFrameCopy;
import com.fr3ts0n.pvs.PvList;

/**
 * His review of 1383992a, point 7: the Freeze Frames page said nothing at all when the
 * car had no frame stored, and nothing when the car did not answer either, so the page
 * looked the same in both cases and in the case where the values were still on their
 * way.
 * <p>
 * His review of 0d802bba, point 1: the page shows the copy the protocol took when the
 * service left the freeze frames, and nothing else, as soon as that copy is there. The
 * decision lives here so a test can drive it with the service's timer and the page's
 * timer at different offsets.
 */
final class FreezeFramePage
{
	/** the car answered the frame request and has no frame stored */
	static final String NO_FRAME = "No freeze frame stored";

	/** the car said nothing at all */
	static final String NO_ANSWER = "No answer";

	/** the frame was asked and nothing has come back yet */
	static final String READING = "Reading...";

	/** how long the page waits for an answer before it says that none came */
	static final long ANSWER_WAIT_MS = 10000L;

	private FreezeFramePage()
	{
	}

	/**
	 * His point 4 after b14: the line of the freeze frame page belongs to that page. On
	 * every other page the title is the connection's own, so "No freeze frame stored" is
	 * never left standing on Vehicle Info, OBD Data or Fault Codes.
	 *
	 * @param service the service the screen is showing now
	 * @param pageLine the line the freeze frame page shows
	 * @param connectionText the title the connection has on its own
	 * @return the subtitle the screen shows
	 */
	static String subtitle(int service, String pageLine, String connectionText)
	{
		if (service != com.fr3ts0n.ecu.prot.obd.ObdProt.OBD_SVC_FREEZEFRAME)
		{
			return connectionText;
		}
		return pageLine == null || pageLine.length() == 0 ? null : pageLine;
	}

	/** what the page shows: the values, and the line above them */
	static final class Shown
	{
		/** the list the page shows */
		final PvList values;
		/** the line above the values, empty when the values are the page */
		final String line;

		Shown(PvList values, String line)
		{
			this.values = values;
			this.line = line;
		}
	}

	/**
	 * @param copy the protocol's copy of the frame, null while the page is reading
	 * @param live the live list
	 * @param answered true when the car answered the frame request
	 * @param askedAtMs when the page asked for the frame, 0 when it has not asked yet
	 * @param nowMs the moment
	 * @return what the page shows now
	 */
	static Shown shown(FreezeFrameCopy copy, PvList live, boolean answered,
	                   long askedAtMs, long nowMs)
	{
		if (!com.fr3ts0n.ecu.prot.obd.ObdProt.isCarReady())
		{
			// his point 1 after b14: the page was opened before the engine started
			return new Shown(live, CarNotReadyText.MESSAGE);
		}
		if (copy != null)
		{
			/* his review of 0d802bba, point 1: the protocol took the copy when the
			   service left the freeze frames, so the page shows that copy and its own
			   line - never a live value - until he leaves the page or opens it again */
			return new Shown(copy.values(), finalLine(copy.hasValues(), copy.isAnswered()));
		}
		return new Shown(live, line(!live.isEmpty(), answered, askedAtMs, nowMs));
	}

	/**
	 * @param valuesArrived true when the frame's values have arrived
	 * @param answered true when the car answered the frame request, NO DATA included
	 * @return the line the page shows once the frame is over, empty when it has values
	 */
	static String finalLine(boolean valuesArrived, boolean answered)
	{
		if (valuesArrived)
		{
			// the values are the page
			return "";
		}
		// the frame is over: either it answered and has none, or it said nothing at all
		return answered ? NO_FRAME : NO_ANSWER;
	}

	/**
	 * @param valuesArrived true when the frame's values have arrived
	 * @param answered true when the car answered the frame request, NO DATA included
	 * @param askedAtMs when the page asked for the frame, 0 when it has not asked yet
	 * @param nowMs the moment
	 * @return the line the page shows above the values, empty when the values are there
	 */
	static String line(boolean valuesArrived, boolean answered, long askedAtMs, long nowMs)
	{
		if (valuesArrived)
		{
			// the values are the page
			return "";
		}
		if (answered)
		{
			// it answered and the frame is not there: NO DATA means no frame stored
			return NO_FRAME;
		}
		if (askedAtMs > 0L && nowMs - askedAtMs >= ANSWER_WAIT_MS)
		{
			// his ten second rule: the page is over, so the car did not answer
			return NO_ANSWER;
		}
		return READING;
	}
}
