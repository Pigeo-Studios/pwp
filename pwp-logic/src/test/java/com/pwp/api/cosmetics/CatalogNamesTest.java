package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

class CatalogNamesTest {
    private static JsonObject item(String namesJson) {
        JsonObject o = new JsonObject();
        o.addProperty("id", "title_veteran");
        if (namesJson != null) o.addProperty("names_json", namesJson);
        return o;
    }

    @Test
    void languageThenRuThenEnThenId() {
        String j = "{\"name\":{\"ru\":\"Ветеран\",\"en\":\"Veteran\"}}";
        assertEquals("Veteran", CatalogNames.name(item(j), "name", "en_us"));
        assertEquals("Ветеран", CatalogNames.name(item(j), "name", "uk_ua"));
        assertEquals("Veteran", CatalogNames.name(item("{\"name\":{\"en\":\"Veteran\"}}"), "name", "uk_ua"));
        assertEquals("title_veteran", CatalogNames.name(item(null), "name", "ru_ru"));
        assertEquals("title_veteran", CatalogNames.name(item("битый"), "name", "ru_ru"));
        assertEquals("", CatalogNames.name(item(null), "desc", "ru_ru"));
    }

    @Test
    void validateRejectsEmptyAndFormatting() {
        assertEquals("name", CatalogNames.validate(CatalogNames.parse("{}")));
        assertEquals("text", CatalogNames.validate(CatalogNames.parse("{\"name\":{\"ru\":\"§cКрасный\"}}")));
        assertEquals(
                "long", CatalogNames.validate(CatalogNames.parse("{\"name\":{\"ru\":\"" + "я".repeat(65) + "\"}}")));
        assertNull(CatalogNames.validate(
                CatalogNames.parse("{\"name\":{\"en\":\"Veteran\"},\"desc\":{\"en\":\"10 wins\"}}")));
    }
}
