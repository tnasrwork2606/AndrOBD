/*
 * Yaris Monitor - when the fault lamp tells us something changed
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Watches PID 01 of a running trip: the lamp and the number of stored codes.
 * <p>
 * A mark is saved when the lamp turns on or when the number of codes goes up,
 * and never twice for the same change. A lamp which was already on at the first
 * reading is not a new fault, so it is saved once as a mark which says the lamp
 * was on from the start of the trip.
 * <p>
 * The time of a mark is the time the app saw the change, which can be a few
 * seconds after the fault itself: PID 01 is a slow reading, and the screen says
 * so. Nothing here reads fault codes: the app never leaves live data to do it.
 * <p>
 * Pure Java, so every case is checked without a phone.
 */
public final class FaultMomentDetector
{
	/** the very first reading of the trip has not been seen yet */
	private boolean started;
	private boolean lampOn;
	private int numCodes;

	/**
	 * Forget everything, for a new trip.
	 */
	public void reset()
	{
		started = false;
		lampOn = false;
		numCodes = 0;
	}

	/** @return true when a reading has been seen in this trip */
	public boolean isStarted()
	{
		return started;
	}

	/** @return the lamp state of the last reading */
	public boolean isLampOn()
	{
		return lampOn;
	}

	/** @return the number of codes of the last reading */
	public int getNumCodes()
	{
		return numCodes;
	}

	/**
	 * Feed one PID 01 answer.
	 *
	 * @param tsMs the time the answer arrived
	 * @param lampOn the lamp bit of the answer
	 * @param numCodes the number of stored codes of the answer
	 * @return the mark to save, or null when nothing changed
	 */
	public TripMark onReading(long tsMs, boolean lampOn, int numCodes)
	{
		if (!started)
		{
			started = true;
			this.lampOn = lampOn;
			this.numCodes = numCodes;
			if (lampOn)
			{
				// not a new fault: the lamp was already on when the trip began
				return new TripMark(tsMs, TripMark.KIND_LAMP_AT_START, true, numCodes,
					true, numCodes, "");
			}
			return null;
		}

		boolean lampBefore = this.lampOn;
		int codesBefore = this.numCodes;
		this.lampOn = lampOn;
		this.numCodes = numCodes;

		boolean lampTurnedOn = lampOn && !lampBefore;
		boolean moreCodes = numCodes > codesBefore;
		if (!lampTurnedOn && !moreCodes)
		{
			return null;
		}
		return new TripMark(tsMs, TripMark.KIND_FAULT, lampOn, numCodes,
			lampBefore, codesBefore, "");
	}

	/**
	 * Read the lamp and the number of codes out of the data bytes of a PID 01
	 * answer: the highest bit of the first byte is the lamp, the other seven bits
	 * are the number of stored codes.
	 *
	 * @param data the four data bytes of the answer
	 * @return the number of codes with the lamp bit cleared
	 */
	public static int codesOf(int[] data)
	{
		if (data == null || data.length == 0)
		{
			return 0;
		}
		return data[0] & 0x7F;
	}

	/**
	 * @param data the four data bytes of the answer
	 * @return true when the lamp bit is set
	 */
	public static boolean lampOf(int[] data)
	{
		return data != null && data.length > 0 && (data[0] & 0x80) != 0;
	}
}
