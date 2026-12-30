/*
 * Yaris Monitor - what the Freeze Frames page says when the car has no frame
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.pvs.PvList;

/**
 * His review of 1383992a, point 7: the Freeze Frames page said nothing at all when the
 * car had no frame stored, and nothing when the car did not answer either, so the page
 * looked the same in both cases and in the case where the values were still on their
 * way.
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
	 * His first fix after cee5254b: the Freeze Frames page and the live data use the same
	 * list, so once the supervisor brought the live data back, live answers went into the
	 * page and "No freeze frame stored" disappeared. The page keeps its own copy from the
	 * moment it is done, and shows only that copy until he leaves the page or opens it
	 * again. The live data and the trip go on in the background.
	 */
	static final class Keeper
	{
		/** the page's own values, null while the page still shows the live list */
		private PvList kept;

		/** @return true when the page has its own copy */
		boolean isKept()
		{
			return kept != null;
		}

		/**
		 * @param live the live list
		 * @return the list the page shows
		 */
		PvList values(PvList live)
		{
			return kept != null ? kept : live;
		}

		/** @param live the live list @return how many values the page shows */
		int count(PvList live)
		{
			return values(live).size();
		}

		/**
		 * @param done true when the page has read its values, or its ten seconds are over
		 * @param live the live list
		 * @return true when the copy was taken now
		 */
		boolean freezeIfDone(boolean done, PvList live)
		{
			if (!done || kept != null)
			{
				return false;
			}
			kept = copy(live);
			return true;
		}

		/** a new look at the page shows the live list again until it is done */
		void reset()
		{
			kept = null;
		}

		/**
		 * @param live the live list
		 * @return a copy of the values which are there now
		 */
		private static PvList copy(PvList live)
		{
			PvList out = new PvList();
			int at = 0;
			for (Object one : live.values())
			{
				EcuDataPv copy = new EcuDataPv();
				copy.putAll((java.util.Map) one);
				out.put(Integer.valueOf(at), copy);
				at++;
			}
			return out;
		}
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
