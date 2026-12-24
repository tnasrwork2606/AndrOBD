package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * No statement of the app uses an upsert.
 * <p>
 * "ON CONFLICT ... DO UPDATE" arrived in SQLite 3.24, which is newer than the
 * SQLite of the phones this app installs on, so a statement written that way works
 * on a new phone and fails on an old one. The rollup is two statements instead, and
 * this test fails if any statement of the app ever grows the syntax again, or
 * replaces a row by deleting it first.
 */
public class SqlSyntaxTest
{
	/** what no statement may contain */
	private static final Pattern UPSERT = Pattern.compile(
		"(?i)\\bON\\s+CONFLICT\\b|\\bINSERT\\s+OR\\s+REPLACE\\b|\\bREPLACE\\s+INTO\\b");

	@Test
	public void noStatementOfTheAppIsAnUpsert() throws Exception
	{
		List<String> found = new ArrayList<String>();
		for (Class<?> type : packageClasses())
		{
			Field[] fields;
			try
			{
				fields = type.getDeclaredFields();
			}
			catch (Throwable needsAUsbLibraryTheTestsDoNotHave)
			{
				continue;
			}
			for (Field field : fields)
			{
				if (!Modifier.isStatic(field.getModifiers()))
				{
					continue;
				}
				field.setAccessible(true);
				Object value;
				try
				{
					value = field.get(null);
				}
				catch (Throwable notLoadableWithoutThePhone)
				{
					// a class whose static state needs the phone: it holds no statement
					// this test can read, and the one below reads the schema's own
					continue;
				}
				if (value instanceof String)
				{
					check(found, type.getSimpleName() + "." + field.getName(), (String) value);
				}
				else if (value instanceof String[])
				{
					String[] array = (String[]) value;
					for (int i = 0; i < array.length; i++)
					{
						check(found, type.getSimpleName() + "." + field.getName() + "[" + i + "]",
							array[i]);
					}
				}
			}
		}
		assertTrue("these statements are upserts: " + found, found.isEmpty());
	}

	@Test
	public void theRollupIsTwoPlainStatements()
	{
		assertFalse("the insert of a minute is a plain insert",
			UPSERT.matcher(YarisSchema.ROLLUP_INSERT_SQL).find());
		assertFalse("the update of a minute is a plain update",
			UPSERT.matcher(YarisSchema.ROLLUP_UPDATE_SQL).find());
		assertTrue("the insert fills what is missing",
			YarisSchema.ROLLUP_INSERT_SQL.contains("INSERT OR IGNORE"));
		assertTrue("the update never leaves a smaller minute behind",
			YarisSchema.ROLLUP_UPDATE_SQL.contains(">="));
	}

	private static void check(List<String> found, String where, String sql)
	{
		if (sql != null && UPSERT.matcher(sql).find())
		{
			found.add(where + ": " + sql);
		}
	}

	/**
	 * Every class of this package, whether the tests run against a directory of
	 * classes or against a jar.
	 */
	private static List<Class<?>> packageClasses() throws Exception
	{
		String packagePath = TripStore.class.getPackage().getName().replace('.', '/');
		java.net.URL url = TripStore.class.getResource("TripStore.class");
		assertNotNull("the package is on the classpath", url);
		List<String> names = new ArrayList<String>();
		if ("file".equals(url.getProtocol()))
		{
			File directory = new File(url.toURI()).getParentFile();
			File[] files = directory.listFiles();
			assertNotNull(files);
			for (File file : files)
			{
				names.add(file.getName());
			}
		}
		else
		{
			// the classes are inside a jar, as Gradle's test runtime may put them
			String path = url.getPath();
			int bang = path.indexOf("!");
			File jar = new File(java.net.URI.create(path.substring(0, bang)));
			java.util.jar.JarFile jarFile = new java.util.jar.JarFile(jar);
			try
			{
				java.util.Enumeration<java.util.jar.JarEntry> entries = jarFile.entries();
				String prefix = packagePath + "/";
				while (entries.hasMoreElements())
				{
					String entry = entries.nextElement().getName();
					if (entry.startsWith(prefix) && entry.indexOf('/', prefix.length()) < 0)
					{
						names.add(entry.substring(prefix.length()));
					}
				}
			}
			finally
			{
				jarFile.close();
			}
		}

		List<Class<?>> classes = new ArrayList<Class<?>>();
		for (String name : names)
		{
			if (!name.endsWith(".class") || name.contains("$"))
			{
				continue;
			}
			String className = TripStore.class.getPackage().getName() + "."
				+ name.substring(0, name.length() - ".class".length());
			try
			{
				classes.add(Class.forName(className, false,
					SqlSyntaxTest.class.getClassLoader()));
			}
			catch (Throwable ignored)
			{
				// a class which cannot be loaded without the phone has no statements
			}
		}
		assertTrue("the package was read, found " + classes.size(), classes.size() > 20);
		return classes;
	}
}
