/*
 * Yaris Monitor - the choice is kept for the car it was made on
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * His K5 correction: the computer he chose belongs to a car, kept in the store's
 * meta under ecu_choice_<car id>. Nothing is kept for a car he chose nothing on.
 */
public class EcuChoiceMemoTest
{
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

	@Test
	public void theKeyIsTheCarIdAfterThePrefix()
	{
		assertEquals("ecu_choice_2", EcuChoiceMemo.key(2L));
		assertEquals("ecu_choice_3", EcuChoiceMemo.key(3L));
	}

	@Test
	public void aCarWithoutAChoiceHasNone()
	{
		FakeMeta meta = new FakeMeta();
		EcuChoiceMemo memo = new EcuChoiceMemo(meta);
		assertEquals("the Honda chose nothing", 0, memo.savedFor(3L));
	}

	@Test
	public void theChoiceOfOneCarIsNotTheChoiceOfAnother()
	{
		FakeMeta meta = new FakeMeta();
		EcuChoiceMemo memo = new EcuChoiceMemo(meta);
		memo.remember(2L, 0x7E9);
		assertEquals("the BMW's choice", 0x7E9, memo.savedFor(2L));
		assertEquals("the Honda has none", 0, memo.savedFor(3L));
		assertTrue("kept in the meta of the trips", meta.values.containsKey("ecu_choice_2"));
	}

	@Test
	public void aValueWhichIsNotAnAddressIsNoChoice()
	{
		FakeMeta meta = new FakeMeta();
		meta.values.put("ecu_choice_2", "not a number");
		assertEquals(0, new EcuChoiceMemo(meta).savedFor(2L));
	}

	@Test
	public void noCarAndNoStoreKeepNothing()
	{
		FakeMeta meta = new FakeMeta();
		EcuChoiceMemo memo = new EcuChoiceMemo(meta);
		memo.remember(0L, 0x7E9);
		assertTrue("no car, nothing written", meta.values.isEmpty());
		assertEquals(0, memo.savedFor(0L));
		EcuChoiceMemo none = new EcuChoiceMemo(null);
		none.remember(2L, 0x7E9);
		assertEquals("no store to keep it in", 0, none.savedFor(2L));
	}
}
