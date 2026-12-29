/*
 * Yaris Monitor - the last measured rate, kept where it outlives a restart
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.Locale;

/**
 * His K3: the stall log must not show 0.0 when nothing is running.
 * <p>
 * While a connection runs the line shows the rate of now. When nothing runs it
 * shows the last rate that was measured, with the car it belongs to and the
 * moment it was measured. That value lives in the store's meta, so a restart of
 * the app does not lose it. It is written at most once a minute and when the
 * connection ends, and a zero is never written.
 */
final class RateMemo
{
	/** the meta key the last rate is kept under */
	static final String KEY = "last_rate";

	/** the meta of one store: the database of the trips */
	interface Meta
	{
		/** @param key the meta key @return its value, or null */
		String get(String key);

		/** @param key the meta key @param value the value to keep */
		void set(String key, String value);
	}

	/** how long a saved value is used before the next one is written */
	static final long SAVE_EVERY_MS = 60000L;

	private final Meta meta;

	RateMemo(Meta meta)
	{
		this.meta = meta;
	}

	/**
	 * @param now the moment
	 * @param lastSavedAt when the last value was written, 0 for never
	 * @return true when a new value may be written now
	 */
	static boolean due(long now, long lastSavedAt)
	{
		return lastSavedAt <= 0L || now - lastSavedAt >= SAVE_EVERY_MS;
	}

	/**
	 * @param rate answers a second
	 * @param car the car the readings belong to, may be empty
	 * @param atMs the moment
	 * @return true when it was written; a zero is never written
	 */
	boolean save(double rate, String car, long atMs)
	{
		if (!(rate > 0.0))
		{
			return false;
		}
		meta.set(KEY, String.format(Locale.US, "%.1f\t%s\t%d", Double.valueOf(rate),
			car == null ? "" : car, Long.valueOf(atMs)));
		return true;
	}

	/**
	 * @return the last saved value as rate, car and moment, or null when there is
	 *         none or it cannot be read
	 */
	String[] read()
	{
		String stored = meta.get(KEY);
		if (stored == null || stored.length() == 0)
		{
			return null;
		}
		String[] parts = stored.split("\t");
		if (parts.length != 3)
		{
			return null;
		}
		try
		{
			double rate = Double.parseDouble(parts[0]);
			long at = Long.parseLong(parts[2]);
			if (!(rate > 0.0) || at <= 0L)
			{
				return null;
			}
			return new String[]{parts[0], parts[1], parts[2]};
		}
		catch (NumberFormatException notANumber)
		{
			return null;
		}
	}
}
