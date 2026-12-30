/*
 * Yaris Monitor - the copy of the frame the page keeps once live data comes back
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.pvs.PvList;

/**
 * His review of 0d802bba, point 1: the page's copy of the frame is taken here, in the
 * protocol, at the moment the service changes from the freeze frames to another one.
 * The page's own timer runs on its own, so a copy taken from the page came too late:
 * the service's timer had already brought the live data back, and live answers were in
 * the list the page then copied. The copy is taken before anything of the new service
 * is sent and before the page's progress is reset, and it keeps whether the car
 * answered, so the page can say what it found.
 */
public final class FreezeFrameCopy
{
	/** the values of the frame, a copy of its own */
	private final PvList values;
	/** true when the car answered the frame request, NO DATA included */
	private final boolean answered;

	private FreezeFrameCopy(PvList values, boolean answered)
	{
		this.values = values;
		this.answered = answered;
	}

	/**
	 * @param live the list the frame's values are in at this moment
	 * @param answered true when the car answered the frame request
	 * @return a copy of the values which are there now, safe to read from another thread
	 */
	public static FreezeFrameCopy take(PvList live, boolean answered)
	{
		PvList copy = new PvList();
		synchronized (live)
		{
			int at = 0;
			for (Object one : live.values())
			{
				EcuDataPv value = new EcuDataPv();
				value.putAll((java.util.Map) one);
				copy.put(Integer.valueOf(at), value);
				at++;
			}
		}
		return new FreezeFrameCopy(copy, answered);
	}

	/** @return the frame's values, never null */
	public PvList values()
	{
		return values;
	}

	/** @return true when the car answered the frame request, NO DATA included */
	public boolean isAnswered()
	{
		return answered;
	}

	/** @return true when the copy holds values */
	public boolean hasValues()
	{
		return !values.isEmpty();
	}

	/** @return how many values the copy holds */
	public int count()
	{
		return values.size();
	}
}
