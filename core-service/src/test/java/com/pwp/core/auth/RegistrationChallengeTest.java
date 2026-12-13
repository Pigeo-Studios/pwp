package com.pwp.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.gson.JsonObject;
import com.pwp.api.security.RegistrationPow;
import com.pwp.core.CoreApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RegistrationChallengeTest {
    private final CoreApplication.Config saved = CoreApplication.config;

    private void bits(int bits) {
        CoreApplication.Config c = new CoreApplication.Config();
        c.account.powBits = bits;
        CoreApplication.config = c;
    }

    @AfterEach
    void restore() {
        CoreApplication.config = saved;
    }

    private static JsonObject body(String challenge, String nonce) {
        JsonObject o = new JsonObject();
        if (challenge != null) o.addProperty("challenge", challenge);
        if (nonce != null) o.addProperty("nonce", nonce);
        return o;
    }

    @Test
    void solvedOnceThenUsed() {
        bits(10);
        RegistrationPow.Challenge c = RegistrationChallenge.issue();
        assertEquals(10, c.bits());
        JsonObject o = body(c.token(), RegistrationPow.solve(c.salt(), c.bits()));
        assertNull(RegistrationChallenge.verify(o));
        assertEquals(RegistrationPow.USED, RegistrationChallenge.verify(o));
    }

    @Test
    void missingChallengeRefusedUnlessOff() {
        bits(10);
        assertEquals(RegistrationPow.REQUIRED, RegistrationChallenge.verify(body(null, null)));
        bits(0);
        assertNull(RegistrationChallenge.verify(body(null, null)));
    }
}
