/*
 * Yaris Monitor - the engine at detection, his choice for this car, his hand
 * choice for this connection
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * His K5 correction, in the order he asked for it: the BMW with a saved choice,
 * then the Honda without one which gives the engine, then the BMW again which
 * gives its own choice. The two cars both report 7E8 and 7E9, which is the case
 * the old app wide preference got wrong.
 */
public class EcuSelectionTest
{
	private static final long BMW = 2L;
	private static final long HONDA = 3L;

	private static final class FakeMeta implements EcuChoiceMemo.Meta
	{
		final Map<String, String> values = new HashMap<String, String>();

		@Override
		public String get(String key)
		{
			return values.get(key);
		}

		@Override
		public void set(String key, String value)
		{
			values.put(key, value);
		}
	}

	private static Set<Integer> addresses(int... list)
	{
		Set<Integer> out = new HashSet<Integer>();
		for (int a : list)
		{
			out.add(Integer.valueOf(a));
		}
		return out;
	}

	@Test
	public void theBmwKeepsItsChoiceAndTheHondaGetsTheEngine()
	{
		FakeMeta meta = new FakeMeta();
		EcuChoiceMemo memo = new EcuChoiceMemo(meta);
		memo.remember(BMW, 0x7E9);

		assertEquals("the BMW's own choice", 0x7E9,
			new EcuSelection(memo).chooseFor(addresses(0x7E8, 0x7E9), BMW));
		assertEquals("the Honda chose nothing, so the engine", 0x7E8,
			new EcuSelection(memo).chooseFor(addresses(0x7E8, 0x7E9), HONDA));
		assertEquals("the BMW again, still its own choice", 0x7E9,
			new EcuSelection(memo).chooseFor(addresses(0x7E8, 0x7E9), BMW));
	}

	@Test
	public void aChoiceForAComputerThisCarDoesNotHaveIsTheEngine()
	{
		FakeMeta meta = new FakeMeta();
		EcuChoiceMemo memo = new EcuChoiceMemo(meta);
		memo.remember(BMW, 0x7E9);
		assertEquals("this BMW has no 7E9", 0x7E8,
			new EcuSelection(memo).chooseFor(addresses(0x7E8, 0x7E1), BMW));
	}

	@Test
	public void aHandChoiceBeforeTheCarIsKnownIsThisConnectionOnly()
	{
		FakeMeta meta = new FakeMeta();
		EcuChoiceMemo memo = new EcuChoiceMemo(meta);
		EcuSelection selection = new EcuSelection(memo);

		assertFalse("nothing saved before the car is known", selection.handChoice(0x7E9, BMW));
		assertTrue("nothing in the meta yet", meta.values.isEmpty());
		assertEquals("this connection listens to his choice", 0x7E9,
			selection.chooseFor(addresses(0x7E8, 0x7E9), BMW));
		assertEquals("and still does when the car is recognised", 0x7E9,
			selection.carKnown(BMW, addresses(0x7E8, 0x7E9)));
		assertEquals("saved for the car once it was known", 0x7E9, memo.savedFor(BMW));
		assertEquals("the Honda still has none", 0, memo.savedFor(HONDA));
	}

	@Test
	public void aHandChoiceOnAKnownCarIsSavedAtOnce()
	{
		FakeMeta meta = new FakeMeta();
		EcuChoiceMemo memo = new EcuChoiceMemo(meta);
		EcuSelection selection = new EcuSelection(memo);
		selection.carKnown(HONDA, addresses(0x7E8, 0x7E9));
		assertTrue(selection.handChoice(0x7E1, HONDA));
		assertEquals("saved for the Honda", 0x7E1, memo.savedFor(HONDA));
		assertEquals("the BMW is untouched", 0, memo.savedFor(BMW));
	}

	@Test
	public void aHandChoiceForAComputerThisCarDoesNotHaveIsNotUsed()
	{
		FakeMeta meta = new FakeMeta();
		EcuSelection selection = new EcuSelection(new EcuChoiceMemo(meta));
		selection.handChoice(0x7E1, BMW);
		assertEquals("7E1 is not on this bus, so the engine", 0x7E8,
			selection.chooseFor(addresses(0x7E8, 0x7E9), BMW));
	}

	@Test
	public void oneComputerAndNoComputer()
	{
		EcuSelection selection = new EcuSelection(new EcuChoiceMemo(new FakeMeta()));
		assertEquals("the only computer", 0x7E9, selection.chooseFor(addresses(0x7E9), BMW));
		assertEquals("nothing to listen to", 0, selection.chooseFor(addresses(), BMW));
	}
}
