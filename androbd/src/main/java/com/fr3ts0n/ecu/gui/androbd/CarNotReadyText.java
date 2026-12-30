/*
 * Yaris Monitor - the words for a car which is not ready before the engine starts
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * His point 1 after b14: the car does not answer before the engine starts, so the
 * pages say so instead of showing an empty list or an old number.
 */
final class CarNotReadyText
{
	/** what a page says while the car is not ready */
	static final String MESSAGE = "Car not ready. Start the engine";

	private CarNotReadyText()
	{
		// static use only
	}
}
