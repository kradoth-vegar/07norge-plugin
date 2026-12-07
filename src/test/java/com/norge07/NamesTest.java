package com.norge07;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class NamesTest
{
	@Test
	public void keyTreatsSeparatorsAndCaseAlike()
	{
		String expected = Names.key("Spiller Navn");
		assertEquals(expected, Names.key("spiller_navn"));
		assertEquals(expected, Names.key("SPILLER-NAVN"));
		assertEquals(expected, Names.key("Spiller Navn"));
		assertEquals(expected, Names.key("<col=ff0000>Spiller Navn</col>"));
		assertEquals(expected, Names.key("  Spiller  Navn "));
	}

	@Test
	public void keyKeepsDifferentNamesApart()
	{
		assertFalse(Names.key("Spiller Navn").equals(Names.key("SpillerNavn")));
	}

	@Test
	public void sameRankIgnoresCaseAndMarkup()
	{
		assertTrue(Names.sameRank("Ruby", "ruby"));
		assertTrue(Names.sameRank("<img=12>Ruby", "Ruby "));
		assertFalse(Names.sameRank("Ruby", "Onyx"));
		assertFalse(Names.sameRank(null, "Ruby"));
	}
}
