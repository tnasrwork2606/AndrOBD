/*
 * Yaris Monitor - a moment in a trip worth going back to
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * One moment in a trip: a fault the app saw, the lamp which was already on at
 * the start of the trip, or a moment the driver marked.
 * <p>
 * It is stored in the {@code app_event} table, which already exists, so no trip
 * data has to be migrated: the kind says which sort of moment it is and the
 * detail carries the values that were seen.
 * <p>
 * Nothing here touches Android, so the text it writes and reads can be checked
 * without a phone.
 */
public final class TripMark
{
	/** the lamp turned on, or the number of codes went up */
	public static final String KIND_FAULT = "fault";
	/** the lamp was already on at the first reading of the trip */
	public static final String KIND_LAMP_AT_START = "lamp_at_start";
	/** the driver marked the moment */
	public static final String KIND_MANUAL = "manual";

	public final long tsMs;
	public final String kind;
	/** lamp state when the change was seen, for a fault or a lamp at start */
	public final boolean lampOn;
	/** number of codes when the change was seen */
	public final int numCodes;
	/** lamp state before the change, meaningless for a manual mark */
	public final boolean wasLampOn;
	/** number of codes before the change */
	public final int wasNumCodes;
	/** a note the driver may add later, never null */
	public final String note;

	public TripMark(long tsMs, String kind, boolean lampOn, int numCodes,
	                boolean wasLampOn, int wasNumCodes, String note)
	{
		this.tsMs = tsMs;
		this.kind = kind;
		this.lampOn = lampOn;
		this.numCodes = numCodes;
		this.wasLampOn = wasLampOn;
		this.wasNumCodes = wasNumCodes;
		this.note = (note == null) ? "" : note;
	}

	/**
	 * @param tsMs the moment
	 * @param wasOn true when the lamp was already on before
	 * @param numCodes how many codes the car reported
	 * @return a mark for the lamp turning on, or for more codes
	 */
	public static TripMark lampOn(long tsMs, boolean wasOn, int numCodes)
	{
		return new TripMark(tsMs, KIND_FAULT, true, numCodes, wasOn, numCodes, "");
	}

	/** @return a driver's mark, which says nothing about the lamp */
	public static TripMark manual(long tsMs)
	{
		return new TripMark(tsMs, KIND_MANUAL, false, 0, false, 0, "");
	}

	/** @return the same mark with a note added later */
	public TripMark withNote(String newNote)
	{
		return new TripMark(tsMs, kind, lampOn, numCodes, wasLampOn, wasNumCodes, newNote);
	}

	/** @return true when the lamp is on in this mark */
	public boolean isLamp()
	{
		return lampOn && !KIND_MANUAL.equals(kind);
	}

	/**
	 * The detail column of the app_event row: the values, in a form which can be
	 * read back without a schema of its own.
	 *
	 * @return the text to store
	 */
	public String toDetail()
	{
		StringBuilder text = new StringBuilder();
		text.append("lamp=").append(lampOn ? 1 : 0);
		text.append(";codes=").append(numCodes);
		text.append(";wasLamp=").append(wasLampOn ? 1 : 0);
		text.append(";wasCodes=").append(wasNumCodes);
		if (note.length() > 0)
		{
			text.append(";note=").append(note.replace(';', ',').replace('\n', ' '));
		}
		return text.toString();
	}

	/**
	 * @param tsMs the time of the stored row
	 * @param kind the stored kind
	 * @param detail the stored detail, may be null or empty
	 * @return the mark the row holds
	 */
	public static TripMark fromDetail(long tsMs, String kind, String detail)
	{
		boolean lamp = false;
		int codes = 0;
		boolean wasLamp = false;
		int wasCodes = 0;
		String note = "";
		if (detail != null)
		{
			for (String part : detail.split(";"))
			{
				int at = part.indexOf('=');
				if (at <= 0)
				{
					continue;
				}
				String key = part.substring(0, at).trim();
				String value = part.substring(at + 1).trim();
				try
				{
					if ("lamp".equals(key))
					{
						lamp = "1".equals(value);
					}
					else if ("codes".equals(key))
					{
						codes = Integer.parseInt(value);
					}
					else if ("wasLamp".equals(key))
					{
						wasLamp = "1".equals(value);
					}
					else if ("wasCodes".equals(key))
					{
						wasCodes = Integer.parseInt(value);
					}
					else if ("note".equals(key))
					{
						note = value;
					}
				}
				catch (NumberFormatException ex)
				{
					// a value which is not a number is read as the default
				}
			}
		}
		String readKind = (kind == null || kind.length() == 0) ? KIND_MANUAL : kind;
		return new TripMark(tsMs, readKind, lamp, codes, wasLamp, wasCodes, note);
	}
}
