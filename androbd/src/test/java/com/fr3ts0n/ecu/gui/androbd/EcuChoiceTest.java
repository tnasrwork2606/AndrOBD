package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * His K5: with two computers and no choice saved the engine is used without asking,
 * his own choice is honoured on the car it was made for, and a choice which this car
 * does not have is not used.
 */
public class EcuChoiceTest
{
	private static Set<Integer> addresses(int... ones)
	{
		Set<Integer> out = new LinkedHashSet<Integer>();
		for (int one : ones)
		{
			out.add(Integer.valueOf(one));
		}
		return out;
	}

	@Test
	public void oneComputerIsUsedAsItIs()
	{
		assertEquals("the only computer", 0x7E9, EcuChoice.choose(addresses(0x7E9), 0));
	}

	@Test
	public void twoComputersTheEngineIsUsedWithoutAsking()
	{
		assertEquals("the engine on 11 bit", 0x7E8,
			EcuChoice.choose(addresses(0x7E9, 0x7E8), 0));
		assertEquals("the engine on 29 bit", 0x18DAF110,
			EcuChoice.choose(addresses(0x18DAF111, 0x18DAF110), 0));
	}

	@Test
	public void hisOwnChoiceWinsOnTheCarItWasMadeFor()
	{
		assertEquals("his choice", 0x7E9, EcuChoice.choose(addresses(0x7E8, 0x7E9), 0x7E9));
	}

	@Test
	public void aChoiceFromAnotherCarIsNotUsed()
	{
		assertEquals("the engine, not another car's address", 0x7E8,
			EcuChoice.choose(addresses(0x7E8, 0x7E9), 0x7A0));
	}

	@Test
	public void noEngineAddressMeansTheFirstOne()
	{
		assertEquals("the first of the list", 0x7E0,
			EcuChoice.choose(addresses(0x7E1, 0x7E0), 0));
	}

	@Test
	public void noComputerAtAllIsZero()
	{
		assertEquals("nothing to listen to", 0, EcuChoice.choose(addresses(), 0));
	}
}
