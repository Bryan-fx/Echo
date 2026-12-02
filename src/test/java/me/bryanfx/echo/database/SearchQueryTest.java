package me.bryanfx.echo.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SearchQueryTest {

    @Test
    void pluralAndSpacedMaterialsGetVariants() {
        assertTrue(SearchQuery.variants("Diamonds").containsAll(java.util.List.of("diamonds", "diamond")));
        assertTrue(SearchQuery.variants("diamond ore").contains("diamond_ore"));
    }

    @Test
    void shortWordsAreNotSingularized() {
        assertEquals(java.util.List.of("gas"), SearchQuery.variants("gas"));
    }

    @Test
    void likeWildcardsAreEscaped() {
        assertEquals("50!%!_!!", SearchQuery.escapeLike("50%_!"));
    }
}
