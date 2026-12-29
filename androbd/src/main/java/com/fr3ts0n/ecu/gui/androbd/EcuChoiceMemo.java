/*
 * Yaris Monitor - the computer he chose, kept for the car he chose it on
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * His K5 correction: the choice belongs to a car, not to the app.
 * <p>
 * The app has known the car by its id since K1, from the fingerprint or from his
 * own answer, so the choice is kept in the store's meta under
 * {@code ecu_choice_<car id>}. No new table, no column, and no VIN: the key is the
 * car id the app already uses for the trips. The old app wide preference is not
 * read any more, so a choice made on one car can never be used on another.
 */
final class EcuChoiceMemo
{
	/** the prefix of the meta key, followed by the car id */
	static final String PREFIX = "ecu_choice_";

	/** the meta of one store: the database of the trips */
	interface Meta
	{
		/** @param key the meta key @return its value, or null */
		String get(String key);

		/** @param key the meta key @param value the value to keep */
		void set(String key, String value);
	}

	/** the meta, null when there is no store to keep it in */
	private final Meta meta;

	EcuChoiceMemo(Meta meta)
	{
		this.meta = meta;
	}

	/**
	 * @param carId the car
	 * @return the meta key that car's choice is kept under
	 */
	static String key(long carId)
	{
		return PREFIX + carId;
	}

	/**
	 * @param carId the car
	 * @return the address he chose on that car, 0 when he chose none or it cannot
	 *         be read
	 */
	int savedFor(long carId)
	{
		if (meta == null || carId <= 0L)
		{
			return 0;
		}
		String stored = meta.get(key(carId));
		if (stored == null)
		{
			return 0;
		}
		try
		{
			int address = Integer.parseInt(stored.trim());
			return address > 0 ? address : 0;
		}
		catch (NumberFormatException notANumber)
		{
			return 0;
		}
	}

	/**
	 * @param carId the car
	 * @param address the computer he chose on it
	 */
	void remember(long carId, int address)
	{
		if (meta == null || carId <= 0L || address <= 0)
		{
			return;
		}
		meta.set(key(carId), String.valueOf(address));
	}
}
