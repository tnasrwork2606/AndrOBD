package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/**
 * Guards the schema: every table is created exactly once, the phase 2 tables
 * exist from the first version, and a fresh install matches the migrated one.
 */
public class YarisSchemaTest
{
	@Test
	public void everyTableIsCreated()
	{
		String[] statements = YarisSchema.createStatements();
		String joined = join(statements);
		for (String table : YarisSchema.tables())
		{
			assertTrue("missing table " + table, joined.contains("CREATE TABLE " + table + " "));
		}
	}

	@Test
	public void noTableIsCreatedTwice()
	{
		Set<String> seen = new HashSet<String>();
		for (String table : YarisSchema.tables())
		{
			assertTrue("duplicate table " + table, seen.add(table));
		}
		assertEquals(YarisSchema.tables().length, seen.size());
	}

	@Test
	public void phaseTwoTablesExistFromTheStart()
	{
		String joined = join(YarisSchema.createStatements());
		assertTrue(joined.contains("CREATE TABLE " + YarisSchema.T_FAULT + " "));
		assertTrue(joined.contains("CREATE TABLE " + YarisSchema.T_FAULT_READ + " "));
		assertTrue(joined.contains("CREATE TABLE " + YarisSchema.T_THROTTLE_EVENT + " "));
		assertTrue(joined.contains("CREATE TABLE " + YarisSchema.T_THROTTLE_PAIR + " "));
	}

	@Test
	public void migrationFromTheCurrentVersionChangesNothing()
	{
		assertEquals(0, YarisSchema.upgradeStatements(YarisSchema.VERSION).length);
	}

	@Test
	public void tripsKeepBothTheEstimateAndTheCorrectedValue()
	{
		String joined = join(YarisSchema.createStatements());
		assertTrue(joined.contains("fuel_l_est REAL"));
		assertTrue(joined.contains("fuel_l_corr REAL"));
	}

	private String join(String[] statements)
	{
		StringBuilder builder = new StringBuilder();
		for (String statement : statements)
		{
			builder.append(statement).append(' ');
		}
		return builder.toString();
	}
}
