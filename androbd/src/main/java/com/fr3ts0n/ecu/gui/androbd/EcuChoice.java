/*
 * Yaris Monitor - which computer the app listens to, decided without asking him
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.Set;
import java.util.TreeSet;

/**
 * His K5: with two computers on the bus and no choice saved, the engine computer is
 * used without asking. His own choice is honoured when it is one of the computers
 * this car reported, and it is forgotten for a car which does not have it.
 */
final class EcuChoice
{
	/** the engine computer on an 11 bit bus */
	static final int ENGINE_11 = 0x7E8;
	/** the engine computer on a 29 bit bus */
	static final int ENGINE_29 = 0x18DAF110;

	private EcuChoice()
	{
	}

	/**
	 * @param detected the addresses this car's detection found
	 * @param saved the address he chose for this car, 0 when he chose none
	 * @return the computer to listen to, 0 when the car reported none
	 */
	static int choose(Set<Integer> detected, int saved)
	{
		if (detected == null || detected.isEmpty())
		{
			return 0;
		}
		// his own choice wins, but only on the car it was made for
		if (saved != 0 && detected.contains(Integer.valueOf(saved)))
		{
			return saved;
		}
		// the engine, without asking
		if (detected.contains(Integer.valueOf(ENGINE_11)))
		{
			return ENGINE_11;
		}
		if (detected.contains(Integer.valueOf(ENGINE_29)))
		{
			return ENGINE_29;
		}
		// no engine address among them: the first one, so the app still listens to one
		return new TreeSet<Integer>(detected).first().intValue();
	}
}
