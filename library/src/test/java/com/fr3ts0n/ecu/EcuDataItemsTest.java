package com.fr3ts0n.ecu;

import com.fr3ts0n.pvs.ProcessVar;
import com.fr3ts0n.pvs.PvChangeEvent;
import com.fr3ts0n.pvs.PvChangeListener;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Test class for dynamic conversion ranges via PID 0x4F
 * - Lambda
 * - O2 Voltage
 * - O2 Current
 *
 * Test values are described in J1979-DA PID $4F description
 */
class EcuDataItemsTest
	implements PvChangeListener
{

	/**
	 * The conversion system is static state shared by every test in the JVM.
	 * Start each test from the app default and hand the default back afterwards,
	 * so one test switching to imperial cannot change the next one.
	 */
	@BeforeEach
	@AfterEach
	void resetConversionSystem()
	{
		EcuDataItem.cnvSystem = EcuDataItem.SYSTEM_METRIC;
	}

	/**
	 * A fresh set of data items per test: the dynamic conversion factor learned
	 * from PID 0x4F is remembered inside this object, so a shared one carried the
	 * factor of one test into the next.
	 */
	private EcuDataItems items;
	Number resultValue = 0;

	@BeforeEach
	void freshDataItems()
	{
		// The conversion factors learned from PID 0x4F are kept on the items in
		// this static map, and the conversions of a new instance are wired to
		// whatever is in it at that moment. Empty it first so every test builds
		// its own items and its own factors.
		EcuDataItems.byMnemonic.clear();
		items = new EcuDataItems();
	}

	/**
	 * Test Dynamic Lambda PID 0x24 AB
	 * @Verifies AndrOBD/#173
	 */
	@Test
	void updateDataItems_Lambda()
	{
		ProcessVar pv = items.getPidDataItems(0x01, 0x24).get(0).pv;
		pv.addPvChangeListener(this, PvChangeEvent.PV_MODIFIED);

		// Dynamic factor undefined: Static conversion factor
		items.updateDataItems(0x01,0x24, new char[]{0x7D,0x00,0x9C,0x40});
		assertEquals(0.976, resultValue.doubleValue(), 0.001);

		// Dynamic factor 0: conversion factor unchanged
		items.updateDataItems(0x01,0x4F, new char[]{0x00,0x00,0x00,0x00});
		items.updateDataItems(0x01,0x24, new char[]{0x7D,0x00,0x9C,0x40});
		assertEquals(0.976, resultValue.doubleValue(), 0.001);

		// Dynamic factor 4: Changed lambda factor
		items.updateDataItems(0x01,0x4F, new char[]{0x04,0x00,0x00,0x00});
		items.updateDataItems(0x01,0x24, new char[]{0x7D,0x00,0x9C,0x00});
		assertEquals(1.953, resultValue.doubleValue(),0.001);

		pv.removePvChangeListener(this);
	}

	/**
	 * Test dynamic O2 voltage PID 0x24 CD
	 * @Verifies AndrOBD/#173
	 */
	@Test
	void updateDataItems_O2Voltage()
	{
		ProcessVar pv = items.getPidDataItems(0x01, 0x24).get(1).pv;
		pv.addPvChangeListener(this, PvChangeEvent.PV_MODIFIED);

		// Dynamic factor undefined: Static conversion factor
		items.updateDataItems(0x01,0x24, new char[]{0x7D,0x00,0x9C,0x40});
		assertEquals(4.883, resultValue.doubleValue(), 0.01);

		// Dynamic factor 0: conversion factor unchanged
		items.updateDataItems(0x01,0x4F, new char[]{0x00,0x00,0x00,0x00});
		items.updateDataItems(0x01,0x24, new char[]{0x7D,0x00,0x9C,0x40});
		assertEquals(4.883, resultValue.doubleValue(), 0.01);

		// Dynamic factor 4: Changed o2 voltage factor
		items.updateDataItems(0x01,0x4F, new char[]{0x04,0x10,0x00,0x00});
		items.updateDataItems(0x01,0x24, new char[]{0x7D,0x00,0x9C,0x40});
		assertEquals(9.766, resultValue.doubleValue(),0.01);

		pv.removePvChangeListener(this);
	}

	/**
	 * Test dynamic O2 current PID 0x34 CD
	 * @Verifies AndrOBD/#173
	 */
	@Test
	void updateDataItems_O2Current()
	{
		ProcessVar pv = items.getPidDataItems(0x01, 0x34).get(1).pv;
		pv.addPvChangeListener(this, PvChangeEvent.PV_MODIFIED);

		// Dynamic factor undefined: Static conversion factor
		items.updateDataItems(0x01,0x34, new char[]{0x7D,0x00,0x5C,0x40});
		assertEquals(-35.75, resultValue.doubleValue(), 0.01);

		// Dynamic factor 0: conversion factor unchanged
		items.updateDataItems(0x01,0x4F, new char[]{0x00,0x00,0x00,0x00});
		items.updateDataItems(0x01,0x34, new char[]{0x7D,0x00,0x5C,0x40});
		assertEquals(-35.75, resultValue.doubleValue(), 0.01);

		// Dynamic factor 4: Changed o2 voltage factor
		items.updateDataItems(0x01,0x4F, new char[]{0x04,0x10,0x40,0x00});
		items.updateDataItems(0x01,0x34, new char[]{0x7D,0x00,0x5C,0x40});
		assertEquals(-17.875, resultValue.doubleValue(),0.01);

		pv.removePvChangeListener(this);
	}

	/**
	 * Test dynamic change of conversion system (metric/imperial)
	 * @Verifies AndrOBD/#230
	 */
	@Test
	void TestConversionSystem()
	{
		EcuDataPv pv = items.getPidDataItems(0x01, 0x05).get(0).pv;
		pv.addPvChangeListener(this, PvChangeEvent.PV_MODIFIED);

		// Check metric conversion + Units
		EcuDataItem.cnvSystem = EcuDataItem.SYSTEM_METRIC;
		items.updateDataItems(0x01,0x05, new char[]{0x10,0x00,0x00,0x00});
		assertEquals(-24.0, resultValue.doubleValue(),0.01);
		assertEquals("°C", pv.get(EcuDataPv.FID_UNITS));

		// Check imperial conversion + Units
		EcuDataItem.cnvSystem = EcuDataItem.SYSTEM_IMPERIAL;
		items.updateDataItems(0x01,0x05, new char[]{0x10,0x00,0x00,0x00});
		assertEquals(-11.2, resultValue.doubleValue(),0.01);
		assertEquals("°F", pv.get(EcuDataPv.FID_UNITS));

		pv.removePvChangeListener(this);
	}

	/**
	 * Handle PV change event
	 * - store changed value to test result
	 *
	 * @param event Change event
	 */
	@Override
	public void pvChanged(PvChangeEvent event)
	{
		/* Store changed value as result */
		resultValue = (Number)event.getValue();
	}
}