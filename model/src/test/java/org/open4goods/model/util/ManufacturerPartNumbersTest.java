package org.open4goods.model.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class ManufacturerPartNumbersTest
{
    @Test
    void acceptsPartNumbers()
    {
        for (String value : List.of("CA8406038", "65RP630KX7", "MTP03ZD/A", "QE55Q60DAUXXC", "65pus8808/12", "01928", " CA8406038 "))
        {
            assertTrue(ManufacturerPartNumbers.isPlausible(value), value);
        }
    }

    @Test
    void rejectsLabelsTitlesAndSellerNames()
    {
        // Values read in externalIds.mpn of 0682683991143, 3701542105884 and 4061275240078 (GOU-3843).
        for (String value : List.of("TV LED/LCD", "65RP630 164 cm Reconditionné", "TV LED HD CELED32HD26B7 32 pouces Noir",
                "Stock Electronique", "Super10count", "123consommables", "OCStore", "Arboremedia", "AB", " "))
        {
            assertFalse(ManufacturerPartNumbers.isPlausible(value), value);
        }
        assertFalse(ManufacturerPartNumbers.isPlausible(null));
    }
}
