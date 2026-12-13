package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.pwp.api.cosmetics.CosmeticRules;
import org.junit.jupiter.api.Test;

/** Аватарки-нашивки сайта и лаунчера (волна 3): сборка кладёт PNG каждого значка из текстур мода (build.gradle). */
class SitePatchIconsTest {
    @Test
    void everyPatchIconIsBundled() throws Exception {
        for (String icon : CosmeticRules.PATCH_ICONS) {
            try (var in = SitePatchIconsTest.class.getResourceAsStream("/site/patch/" + icon + ".png")) {
                assertNotNull(in, "нет /site/patch/" + icon + ".png");
            }
        }
    }
}
