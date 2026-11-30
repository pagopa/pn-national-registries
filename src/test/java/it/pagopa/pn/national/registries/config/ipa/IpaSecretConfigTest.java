package it.pagopa.pn.national.registries.config.ipa;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IpaSecretConfigTest {

    @Test
    void getIpaSecretConfigTest() {
        var config = new NationalRegistriesConfig();
        var ipa = new NationalRegistriesConfig.Ipa();
        ipa.setSecret("ipa");
        config.setIpa(ipa);
        var secrets = new IpaSecretConfig(config);
        assertEquals("ipa", secrets.getIpaSecret());
    }
}
