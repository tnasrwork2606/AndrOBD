/*
 * Yaris Monitor - a new connection starts with nothing of the car before it (point 9)
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;

import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/**
 * His review of 1383992a, point 9: EcuSelection kept the hand choice and the fact that
 * a car was known from one connection into the next, so a computer he chose for one car
 * could be saved for another one, and the second car's own choice was never looked up.
 * <p>
 * The test drives the app's own path, EcuPath.select, which is what the page calls.
 */
public class EcuSelectionResetTest
{
	/** the two computers of the bus */
	private Set<Integer> detected;

	@Before
	public void setUp()
	{
		detected = new HashSet<Integer>();
		detected.add(Integer.valueOf(0x7E8));
		detected.add(Integer.valueOf(0x7E9));
	}

	/** a memo which remembers nothing: the saved choices are another test's */
	private static EcuSelection selection()
	{
		return new EcuSelection(new EcuChoiceMemo(new EcuChoiceMemo.Meta()
		{
			@Override
			public String get(String key)
			{
				return null;
			}

			@Override
			public void set(String key, String value)
			{
				// nothing is saved here
			}
		}));
	}

	/**
	 * His hand choice for one car is not used on the next connection.
	 */
	@Test
	public void aHandChoiceIsNotCarriedIntoTheNextCar()
	{
		EcuSelection selection = selection();
		ElmProt elm = new ElmProt();
		// the first connection starts, and he chooses the second computer by hand
		EcuPath.select(elm, detected, 11L, selection);
		selection.handChoice(0x7E9, 11L);
		assertEquals("his choice is used on the connection he made it",
			0x7E9, selection.chooseFor(detected, 11L));

		// the next car: the engine is listened to again
		assertEquals("the next car starts with the engine", 0x7E8,
			EcuPath.select(elm, detected, 22L, selection));
	}

	/**
	 * A car which was known on one connection is not known on the next, so a hand choice
	 * made there is kept for that connection and not saved for the car.
	 */
	@Test
	public void aKnownCarIsNotCarriedIntoTheNextCar()
	{
		EcuSelection selection = selection();
		ElmProt elm = new ElmProt();
		// the first connection starts, and then the car is known
		EcuPath.select(elm, detected, 11L, selection);
		selection.carKnown(11L, detected);
		assertTrue("the first car is known", selection.isCarKnown());

		EcuPath.select(elm, detected, 22L, selection);
		assertFalse("the next connection starts with no car known",
			selection.isCarKnown());
		assertFalse("so his hand choice is kept for this connection, not saved for the car",
			selection.handChoice(0x7E9, 22L));
	}
}
