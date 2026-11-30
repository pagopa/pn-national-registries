package it.pagopa.pn.national.registries.config.anpr;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnprSecretConfigTest {

    @Test
    void getAnprSecretConfigTest() {
        var config = new NationalRegistriesConfig();
        var anpr = new NationalRegistriesConfig.Anpr();
        anpr.setPdndClientSecret("pdnd");
        anpr.setTrustSecret("trust");
        config.setAnpr(anpr);
        var secrets = new AnprSecretConfig(config);
        assertEquals("pdnd", secrets.getPdndSecretName());
        assertEquals("trust", secrets.getTrustSecret());
    }
}
