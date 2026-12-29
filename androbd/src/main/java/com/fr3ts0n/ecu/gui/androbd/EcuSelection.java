/*
 * Yaris Monitor - which computer this connection listens to
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.Set;

/**
 * His K5: the engine at detection, his own choice for this car when there is one,
 * and a hand choice made before the car is known kept for this connection only
 * and saved for the car once the car is known.
 * <p>
 * The choice is looked up by car id in {@link EcuChoiceMemo}. A saved choice is
 * used only when its address is one of the computers this car reported, so a
 * choice from another car, or a computer which is not on this bus, is ignored and
 * the engine is used.
 */
final class EcuSelection
{
	private final EcuChoiceMemo memo;

	/** the car this connection is on, as the app knows it */
	private long carId;

	/** a computer he chose by hand on this connection, 0 for none */
	private int handChoice;

	/** true once the car of this connection is recognised or he answered */
	private boolean carKnown;

	EcuSelection(EcuChoiceMemo memo)
	{
		this.memo = memo;
	}

	/**
	 * His review of 1383992a, point 9: a new connection starts with nothing of the car
	 * before it. A hand choice and the fact that a car was known used to survive into
	 * the next car, so a choice made for one car could be saved for another.
	 */
	void reset()
	{
		carId = 0L;
		handChoice = 0;
		carKnown = false;
	}

	/**
	 * @param detected the addresses this car's detection found
	 * @param carId the car this connection is on
	 * @return the computer to listen to, 0 when the car reported none
	 */
	int chooseFor(Set<Integer> detected, long carId)
	{
		if (detected == null || detected.isEmpty())
		{
			return 0;
		}
		this.carId = carId;
		// his hand choice belongs to this connection until the car is known
		if (!carKnown && handChoice != 0 && detected.contains(Integer.valueOf(handChoice)))
		{
			return handChoice;
		}
		int saved = memo == null ? 0 : memo.savedFor(carId);
		return EcuChoice.choose(detected, saved);
	}

	/**
	 * The car of this connection is recognised, or he answered the car question.
	 * A hand choice made before that is saved for this car now, and used if this
	 * car really has that computer.
	 *
	 * @param carId the car
	 * @param detected the addresses this car's detection found, may be null
	 * @return the computer to listen to after the car is known, 0 when the car
	 *         reported none
	 */
	int carKnown(long carId, Set<Integer> detected)
	{
		this.carId = carId;
		this.carKnown = true;
		if (handChoice != 0)
		{
			if (memo != null)
			{
				memo.remember(carId, handChoice);
			}
			handChoice = 0;
		}
		return chooseFor(detected, carId);
	}

	/**
	 * @param address the computer he chose by hand now
	 * @param carId the car this connection is on
	 * @return true when the choice is saved for the car at once, false when it is
	 *         kept for this connection until the car is known
	 */
	boolean handChoice(int address, long carId)
	{
		this.carId = carId;
		this.handChoice = address;
		if (carKnown)
		{
			if (memo != null)
			{
				memo.remember(carId, address);
			}
			return true;
		}
		return false;
	}

	/**
	 * His K5 review, item 3: the address the app picked by itself is not his choice.
	 *
	 * @param address the computer which is listened to
	 * @return true when that address is his own choice for this connection, either
	 *         chosen by hand here or saved for this car
	 */
	boolean isHisChoice(int address)
	{
		if (address == 0)
		{
			return false;
		}
		if (handChoice == address)
		{
			return true;
		}
		return memo != null && memo.savedFor(carId) == address;
	}

	/** @return the car this connection is on */
	long getCarId()
	{
		return carId;
	}

	/** @return true when the car of this connection is known */
	boolean isCarKnown()
	{
		return carKnown;
	}
}
